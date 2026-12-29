"use strict";

const STORAGE_KEY = "fixer.preview.state.v2";
const people = [
  {id:"aarav",name:"Aarav Mehta",username:"aarav_demo",initial:"A",tone:"avatar-person",bio:"A little patience can change a conversation."},
  {id:"maya",name:"Maya Kapoor",username:"maya_demo",initial:"M",tone:"avatar-purple",bio:"Choosing clarity and kindness."},
  {id:"riya",name:"Riya Sen",username:"riya_demo",initial:"R",tone:"avatar-rose",bio:"Here for honest conversations."}
];
const seedChats = [
  {id:"aarav",person:"aarav",time:"9:42",preview:"I think we can talk this through.",unread:true,archived:false,pinned:false,messages:[
    {id:"a1",from:"them",body:"Hey Shiva, do you have a minute?",time:"9:31",status:"read",reactions:["👋"]},
    {id:"a2",from:"me",body:"Of course. I want to understand your side too.",time:"9:34",status:"read",reactions:[]},
    {id:"a3",from:"them",body:"I think we can talk this through.",time:"9:42",status:"read",reactions:["🤝"]}
  ]},
  {id:"maya",person:"maya",time:"Yesterday",preview:"Thank you for listening.",unread:true,archived:false,pinned:false,messages:[
    {id:"m1",from:"them",body:"I needed some time to think.",time:"Yesterday",status:"read",reactions:[]},
    {id:"m2",from:"me",body:"Take your time. No pressure.",time:"Yesterday",status:"read",reactions:["💙"]},
    {id:"m3",from:"them",body:"Thank you for listening.",time:"Yesterday",status:"read",reactions:[]}
  ]},
  {id:"riya",person:"riya",time:"Mon",preview:"That means a lot.",unread:false,archived:false,pinned:false,messages:[
    {id:"r1",from:"me",body:"I appreciate you being honest.",time:"Mon",status:"read",reactions:[]},
    {id:"r2",from:"them",body:"That means a lot.",time:"Mon",status:"read",reactions:["💛"]}
  ]}
];
const $ = id => document.getElementById(id);
const serverPeople = new Map();
const person = id => serverPeople.get(id) || people.find(p=>p.id===id) || null;
const nowLabel = () => new Date().toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"});
const makeId = () => globalThis.crypto?.randomUUID?.() || "local_"+Date.now().toString(36)+"_"+Math.random().toString(36).slice(2,9);
const escapeHtml = value => String(value).replace(/[&<>"']/g,ch=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[ch]));
const clone = value => JSON.parse(JSON.stringify(value));
const API_BASE = "https://fixer-preview-api.onrender.com";
const ACCOUNT_SESSIONS_KEY = "fixer.preview.accounts.v1";
const ACTIVE_ACCOUNT_KEY = "fixer.preview.active-account.v1";
function readAccountSessions(){try{return JSON.parse(sessionStorage.getItem(ACCOUNT_SESSIONS_KEY)||"[]").filter(x=>x&&x.user&&x.user.id&&x.access_token);}catch(_){return [];}}
function activeAccount(){const id=sessionStorage.getItem(ACTIVE_ACCOUNT_KEY);return readAccountSessions().find(x=>x.user.id===id)||null;}
function accountStateKey(){const account=activeAccount();return account?STORAGE_KEY+".account."+account.user.id:STORAGE_KEY;}
function blankAccountState(username){return {chats:[],profile:{name:username||"FIXER user",bio:""},theme:"Classic",privacy:{photo:true,about:true,receipts:true},drafts:{},activity:[],notifications:{messages:true,badges:true,sound:false,quiet:false}};}
let state = loadState();
let activeId = state.activeId || "";
let filter = "inbox";
let view = "chats";
let authMode = "login";
let replyTo = null;
let toastTimer = null;
let typingTimer = null;
let messagingPollTimer = null;
let messagingSocket = null;
let messagingReconnectTimer = null;
let remoteTypingTimer = null;
let messagingSyncBusy = false;
let messagingSyncGeneration = 0;

function loadState(){
  try{
    const saved = localStorage.getItem(accountStateKey());
    if(!saved) return activeAccount()?blankAccountState(activeAccount().user.username):{chats:clone(seedChats),profile:{name:"Shiva",bio:"Here to make things right, one conversation at a time."},theme:"Classic",privacy:{photo:true,about:true,receipts:true},drafts:{},activity:[],notifications:{messages:true,badges:true,sound:false,quiet:false}};
    const parsed = JSON.parse(saved);
    if(!Array.isArray(parsed.chats) || !parsed.profile) throw new Error("Invalid preview state");
    return {...parsed,chats:parsed.chats,privacy:parsed.privacy||{photo:true,about:true,receipts:true},drafts:parsed.drafts||{},activity:parsed.activity||[],notifications:parsed.notifications||{messages:true,badges:true,sound:false,quiet:false}};
  }catch(error){
    console.warn("FIXER preview state reset:",error);
    return activeAccount()?blankAccountState(activeAccount().user.username):{chats:clone(seedChats),profile:{name:"Shiva",bio:"Here to make things right, one conversation at a time."},theme:"Classic",privacy:{photo:true,about:true,receipts:true},drafts:{},activity:[],notifications:{messages:true,badges:true,sound:false,quiet:false}};
  }
}
function persist(){
  try{localStorage.setItem(accountStateKey(),JSON.stringify({...state,activeId}));updateStorageMeter();}
  catch(error){notify("Browser storage is full. Export or clear preview data.");console.error("Preview persistence failed:",error);}
}
function notify(message){
  if(state.notifications?.quiet)return;
  const toast=$("toast");if(!toast)return;
  toast.textContent=message;toast.classList.add("show");clearTimeout(toastTimer);
  toastTimer=setTimeout(()=>toast.classList.remove("show"),2600);
}
function addActivity(title,detail){
  state.activity.unshift({id:makeId(),title,detail,time:new Date().toLocaleString()});
  state.activity=state.activity.slice(0,30);persist();renderActivity();
}
function initials(name){return (name.trim()[0]||"S").toUpperCase();}
function currentChat(){return state.chats.find(c=>c.id===activeId)||null;}
function setView(next){
  const allowed=["chats","contacts","profile","settings","activity","notifications","security","storage","help"];
  if(!allowed.includes(next))return;
  view=next;
  document.querySelectorAll(".view").forEach(el=>el.classList.toggle("active",el.id==="view-"+next));
  document.querySelectorAll(".nav-item").forEach(el=>el.classList.toggle("active",el.dataset.view===next));
  const titles={chats:["Messages","YOUR SPACE"],contacts:["Find people","CONNECT"],profile:["My profile","YOUR IDENTITY"],settings:["Settings","PREFERENCES"],activity:["Activity","UPDATES"],notifications:["Notifications","ALERT PREFERENCES"],security:["Security","ACCOUNT PROTECTION"],storage:["Storage & data","DATA CONTROL"],help:["Help centre","SUPPORT"]};
  $("page-title").textContent=titles[next][0];$("eyebrow").textContent=titles[next][1];
  if(next==="chats")renderChats();
  if(next==="activity")renderActivity();
  if(next==="notifications")renderNotificationSettings();
  if(next==="storage")updateStorageMeter();
}
function renderChats(){
  const query=$("chat-filter").value.trim().toLowerCase();
  const list=state.chats.filter(c=>c.archived===(filter==="archived")&&((person(c.person)?.name||"")+" "+(person(c.person)?.username||"")+" "+c.preview).toLowerCase().includes(query))
    .sort((a,b)=>Number(Boolean(b.pinned))-Number(Boolean(a.pinned)));
  $("conversation-list").innerHTML=list.map(c=>{
    const p=person(c.person);if(!p)return "";
    return '<button class="conversation-item '+(c.id===activeId?"selected":"")+'" data-chat="'+escapeHtml(c.id)+'"><div class="avatar '+p.tone+'">'+p.initial+'</div><div class="conversation-meta"><div class="conversation-topline"><strong>'+escapeHtml(p.name)+'</strong><time>'+escapeHtml(c.time)+'</time></div><span class="conversation-preview">'+(c.pinned?"⌖ ":"")+escapeHtml(c.preview)+'</span></div>'+(c.unread?'<span class="unread-dot"></span>':'')+'</button>';
  }).join("");
  $("empty-list").classList.toggle("hidden",list.length>0);
  $("nav-count").textContent=state.notifications?.badges===false?"":state.chats.filter(c=>!c.archived&&c.unread).length;
  renderActiveChat();
}
function renderActiveChat(){
  const chat=currentChat();if(!chat){$("active-name").textContent="Select a conversation";$("active-avatar").textContent="F";$("message-stream").innerHTML='<div class="empty-search">Your server inbox is ready. Find a person to start a conversation.</div>';$("message-input").value="";return;}
  const p=person(chat.person);if(!p)return;
  $("active-name").textContent=p.name;$("active-avatar").textContent=p.initial;$("active-avatar").className="avatar "+p.tone;
  $("chat-context").innerHTML='<span>✦</span> A calm space to talk things through.';
  $("archive-chat").title=chat.archived?"Restore to inbox":"Archive conversation";
  $("archive-chat").textContent=chat.archived?"↶":"▱";
  $("pin-chat").textContent=chat.pinned?"⌖":"⌗";$("pin-chat").title=chat.pinned?"Unpin conversation":"Pin conversation";
  const search=$("message-search-query")?.value.trim().toLowerCase()||"";
  const matches=chat.messages.filter(m=>!search||m.body.toLowerCase().includes(search));
  $("message-search-count").textContent=search?matches.length+" match(es)":"";
  const stream=$("message-stream");const stickToBottom=stream.scrollHeight-stream.scrollTop-stream.clientHeight<80;stream.innerHTML=matches.map(m=>renderMessage(m,p)).join("")||'<div class="empty-search">No messages yet. Send the first message.</div>';if(stickToBottom)stream.scrollTop=stream.scrollHeight;
  $("message-input").value=state.drafts[chat.id]||"";
  if(replyTo){$("reply-preview").classList.remove("hidden");$("reply-label").textContent="Replying to: "+replyTo.body.slice(0,90);}
  else $("reply-preview").classList.add("hidden");
}
function renderMessage(message,p){
  const mine=message.from==="me";
  const reactions=(message.reactions||[]).map(emoji=>'<button class="reaction-chip" data-reaction="'+escapeHtml(message.id)+'" data-emoji="'+escapeHtml(emoji)+'">'+escapeHtml(emoji)+'</button>').join("");
  const status=mine?({queued:" · Queued",sent:" · Sent",delivered:" · Delivered",read:" · Read"}[message.status]||""):"";
  return '<article class="message-row '+(mine?"mine":"")+'" data-message="'+escapeHtml(message.id)+'">'+(!mine?'<div class="avatar message-avatar '+p.tone+'">'+p.initial+'</div>':'')+'<div class="bubble-wrap"><div class="bubble">'+(message.reply?'<div class="quoted-message">'+escapeHtml(message.reply)+'</div>':"")+escapeHtml(message.body)+(message.edited?' <span class="edited-tag">edited</span>':"")+'</div><div class="message-meta"><span class="message-time">'+escapeHtml(message.time)+status+'</span><div class="message-actions"><button title="Reply" data-action="reply" data-id="'+escapeHtml(message.id)+'">↩</button><button title="React" data-action="react" data-id="'+escapeHtml(message.id)+'">☺</button>'+(mine?'<button title="Edit" data-action="edit" data-id="'+escapeHtml(message.id)+'">✎</button><button title="Delete" data-action="delete" data-id="'+escapeHtml(message.id)+'">⌫</button>':"")+'<button title="Copy" data-action="copy" data-id="'+escapeHtml(message.id)+'">▢</button></div></div>'+(reactions?'<div class="reaction-list">'+reactions+'</div>':"")+'</div></article>';
}
async function openChat(id){
  const chat=state.chats.find(c=>c.id===id);if(!chat)return;
  activeId=id;chat.unread=0;replyTo=null;persist();setView("chats");renderChats();
  if(serverMode())await loadServerMessages(chat,true);
}
function updatePreview(chat,message){
  chat.preview=message.body;chat.time=message.time;
}
async function sendMessage(body){
  const chat=currentChat();if(!chat)return;
  const clean=body.trim();if(!clean)return;
  const offline=typeof navigator!=="undefined"&&navigator.onLine===false;
  const clientId=makeId().replace(/[^A-Za-z0-9_-]/g,"_");
  const message={id:clientId,client_message_id:clientId,from:"me",body:clean,time:nowLabel(),status:offline?"queued":(serverMode()?"sending":"sent"),reactions:[],reply:replyTo?.body||null};
  chat.messages.push(message);updatePreview(chat,message);replyTo=null;state.drafts[chat.id]="";persist();renderChats();
  if(serverMode()&&!offline){try{await sendServerMessage(chat,message);notify("Message saved on FIXER server.");}catch(error){message.status=(!error.status||error.status===429||error.status===503)?"queued":"failed";persist();renderChats();notify(error.message||"Message could not be sent.");}}
  else if(serverMode())notify("Offline. Message queued for retry.");
  else notify(offline?"Message queued locally until connection returns.":"Preview message added locally.");
  addActivity("Message "+message.status,"To "+(person(chat.person)?.name||"contact")+": "+clean.slice(0,72));
}
function setConnectionState(detail){
  const online=typeof navigator==="undefined"||navigator.onLine!==false;
  $("connection-state").textContent=serverMode()?(online?(detail||"Connected · server-synced inbox"):"Offline · messages queued for retry"):(online?"Preview sample mode · local only":"Offline · local sample queue");
  $("connection-state").classList.toggle("offline-state",!online||Boolean(detail));
}
async function flushLocalQueue(){
  if(typeof navigator!=="undefined"&&navigator.onLine===false)return;
  if(serverMode()){await flushServerQueue();await refreshServerConversations();setConnectionState();return;}
  let count=0;
  state.chats.forEach(chat=>chat.messages.forEach(message=>{if(message.from==="me"&&message.status==="queued"){message.status="sent";count++;}}));
  if(count){persist();renderChats();notify(count+" locally queued preview message(s) marked sent.");}
  setConnectionState();
}
function renderNotificationSettings(){
  const values=state.notifications||{messages:true,badges:true,sound:false,quiet:false};
  for(const [key,id] of [["messages","notify-messages"],["badges","notify-badges"],["sound","notify-sound"],["quiet","notify-quiet"]])$(id).checked=values[key]===true;
}
function renderActivity(){
  const feed=$("activity-feed");if(!feed)return;
  feed.innerHTML=state.activity.length?state.activity.map(a=>'<div class="activity-item"><span class="activity-mark">•</span><div><b>'+escapeHtml(a.title)+'</b><p>'+escapeHtml(a.detail)+'</p><small>'+escapeHtml(a.time)+'</small></div></div>').join(""):'<div class="hint-card">No activity yet. Send a preview message or change a setting to see updates here.</div>';
}
function updateStorageMeter(){
  let bytes=0;try{bytes=new Blob([localStorage.getItem(STORAGE_KEY)||""]).size;}catch(_){}
  const kb=bytes/1024;$("storage-size").textContent=kb.toFixed(1)+" KB";
  $("storage-fill").style.width=Math.min(100,kb/512*100)+"%";
}
async function renderContacts(query){
  const q=query.trim().replace(/^@/,"").toLowerCase();
  if(serverMode()){
    if(!q){$("people-results").innerHTML='<div class="hint-card">Enter a username to search FIXER accounts.</div>';return;}
    $("people-results").innerHTML='<div class="hint-card">Searching the FIXER directory…</div>';
    try{const result=await serverCall("/users/search?q="+encodeURIComponent(q));const found=result.users||[];found.forEach(rememberServerPerson);$("people-results").innerHTML=found.length?found.map(user=>{const p=rememberServerPerson(user);return '<div class="person-result"><div class="avatar '+p.tone+'">'+escapeHtml(p.initial)+'</div><div class="person-result-copy"><b>'+escapeHtml(p.name)+'</b><small>@'+escapeHtml(p.username)+' · '+escapeHtml(p.bio)+'</small></div><button class="primary-btn" data-start="'+escapeHtml(p.username)+'">Message</button></div>';}).join(""):'<div class="hint-card">No FIXER account found for that username.</div>';}catch(error){$("people-results").innerHTML='<div class="hint-card">'+escapeHtml(error.message)+'</div>';}return;
  }
  const found=q?people.filter(p=>p.username.includes(q)||p.name.toLowerCase().includes(q)):[];
  $("people-results").innerHTML=found.length?found.map(p=>'<div class="person-result"><div class="avatar '+p.tone+'">'+p.initial+'</div><div class="person-result-copy"><b>'+escapeHtml(p.name)+'</b><small>@'+escapeHtml(p.username)+' · '+escapeHtml(p.bio)+'</small></div><button class="primary-btn" data-start="'+p.id+'">Message</button></div>').join(""):'<div class="hint-card">'+(q?"No sample account found. Try aarav_demo, maya_demo or riya_demo.":"Enter a username to search sample contacts.")+'</div>';
}
function showInfo(title,body){
  $("info-title").textContent=title;$("info-body").textContent=body;$("info-dialog").showModal();
}

function base64Encode(bytes){let binary="";for(const byte of new Uint8Array(bytes))binary+=String.fromCharCode(byte);return btoa(binary);}
function derInteger(bytes){let value=Array.from(bytes);while(value.length>1&&value[0]===0)value.shift();if(value[0]&128)value.unshift(0);return [2,value.length,...value];}
function rawEcdsaToDer(raw){const bytes=new Uint8Array(raw);if(bytes.length!==64)throw new Error("Unexpected device signature format");const body=[...derInteger(bytes.slice(0,32)),...derInteger(bytes.slice(32))];return new Uint8Array([48,body.length,...body]);}
async function createDeviceProof(){const pair=await crypto.subtle.generateKey({name:"ECDSA",namedCurve:"P-256"},true,["sign","verify"]);const publicKey=base64Encode(await crypto.subtle.exportKey("spki",pair.publicKey));return {public_key:publicKey,sign:async message=>base64Encode(rawEcdsaToDer(await crypto.subtle.sign({name:"ECDSA",hash:"SHA-256"},pair.privateKey,new TextEncoder().encode(message))))};}
async function apiRequest(path,body,token,method){const response=await fetch(API_BASE+path,{method:method||(body?"POST":"GET"),headers:{...(body?{"Content-Type":"application/json"}:{}),...(token?{Authorization:"Bearer "+token}:{})},body:body?JSON.stringify(body):undefined,mode:"cors",credentials:"omit"});let data={};try{data=await response.json();}catch(_){}if(!response.ok){const error=new Error(typeof data.detail==="string"?data.detail:"Server request failed ("+response.status+")");error.status=response.status;throw error;}return data;}

function serverSession(){return activeAccount();}
function serverMode(){return Boolean(serverSession()?.access_token);}
function formatMessageTime(value){if(!value)return "";const date=new Date(value);return Number.isNaN(date.getTime())?"":date.toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"});}
function rememberServerPerson(user){const name=user.display_name||user.username||"FIXER user";const entry={id:user.id,name,username:user.username,initial:initials(name),tone:"avatar-person",bio:user.bio||""};serverPeople.set(user.id,entry);return entry;}
function mapServerMessage(message,account){const mine=message.sender_user_id===account.user.id;return {id:message.id,client_message_id:message.client_message_id,from:mine?"me":"them",body:message.deleted?"This message was deleted":message.body,time:formatMessageTime(message.created_at),created_at:message.created_at,status:mine?(message.read_at?"read":message.delivered_at?"delivered":"sent"):(message.read_at?"read":message.delivered_at?"delivered":"sent"),edited:Boolean(message.edited_at),deleted:Boolean(message.deleted),reactions:(message.reactions||[]).map(item=>item.emoji),server:true};}
async function serverCall(path,body,method){const account=serverSession();if(!account)throw new Error("Please log in to use live messaging.");return apiRequest(path,body,account.access_token,method);}
async function loadServerMessages(chat,markRead=true,generation=messagingSyncGeneration){if(!serverMode()||!chat)return;try{const data=await serverCall("/conversations/"+encodeURIComponent(chat.id)+"/messages?limit=50");if(generation!==messagingSyncGeneration)return;const account=serverSession();chat.messages=(data.messages||[]).map(item=>mapServerMessage(item,account));chat.lastSyncedAt=Date.now();chat.hasMore=Boolean(data.has_more);chat.nextCursor=data.next_cursor||null;for(const message of chat.messages){if(message.from!=="them"||message.deleted)continue;if(message.status==="sent"){try{await serverCall("/messages/"+encodeURIComponent(message.id)+"/delivered",null,"POST");}catch(_){}}if(markRead&&document.visibilityState==="visible"&&view==="chats"&&activeId===chat.id&&message.status!=="read"){try{await serverCall("/messages/"+encodeURIComponent(message.id)+"/read",null,"POST");message.status="read";}catch(_){}}}persist();renderChats();}catch(error){setConnectionState(error.message);}}
async function refreshServerConversations(generation=messagingSyncGeneration){if(!serverMode()||messagingSyncBusy)return;messagingSyncBusy=true;try{const [inbox,archived]=await Promise.all([serverCall("/conversations"),serverCall("/conversations?archived=true")]);if(generation!==messagingSyncGeneration)return;const previous=new Map(state.chats.map(chat=>[chat.id,chat]));const rows=[...(inbox.conversations||[]),...(archived.conversations||[])];state.chats=rows.map(item=>{const peer=item.participants?.[0]||{id:"unknown-"+item.conversation_id,username:"unknown"};const profile=rememberServerPerson(peer);const last=item.last_message;return {id:item.conversation_id,person:profile.id,time:last?formatMessageTime(last.created_at):"",preview:last?(last.deleted?"Message deleted":last.body):"No messages yet",unread:Number(item.unread_count||0),archived:Boolean(item.archived),pinned:Boolean(previous.get(item.conversation_id)?.pinned),messages:previous.get(item.conversation_id)?.messages||[],lastSyncedAt:previous.get(item.conversation_id)?.lastSyncedAt||0,hasMore:previous.get(item.conversation_id)?.hasMore||false,nextCursor:previous.get(item.conversation_id)?.nextCursor||null,storage_available:item.storage_available!==false};});if(!state.chats.some(chat=>chat.id===activeId))activeId=state.chats.find(chat=>!chat.archived)?.id||state.chats[0]?.id||"";persist();renderChats();const active=state.chats.find(chat=>chat.id===activeId);if(active&&Date.now()-(active.lastSyncedAt||0)>7000)await loadServerMessages(active,true,generation);setConnectionState();}catch(error){setConnectionState(error.message);}finally{messagingSyncBusy=false;}}

async function loadOlderMessages(chat){if(!serverMode()||!chat||!chat.hasMore||!chat.nextCursor||chat.loadingOlder)return;chat.loadingOlder=true;const stream=$("message-stream");const oldHeight=stream.scrollHeight;const oldTop=stream.scrollTop;try{const data=await serverCall("/conversations/"+encodeURIComponent(chat.id)+"/messages?limit=50&before_id="+encodeURIComponent(chat.nextCursor));const account=serverSession();const older=(data.messages||[]).map(item=>mapServerMessage(item,account));const known=new Set(chat.messages.map(item=>item.id));chat.messages=[...older.filter(item=>!known.has(item.id)),...chat.messages];chat.hasMore=Boolean(data.has_more);chat.nextCursor=data.next_cursor||null;persist();renderActiveChat();stream.scrollTop=stream.scrollHeight-oldHeight+oldTop;}catch(error){notify(error.message||"Older messages could not be loaded.");}finally{chat.loadingOlder=false;}}
async function sendServerMessage(chat,message){const result=await serverCall("/conversations/"+encodeURIComponent(chat.id)+"/messages",{client_message_id:message.client_message_id,body:message.body},"POST");const saved=result.message;message.id=saved.id;message.created_at=saved.created_at;message.time=formatMessageTime(saved.created_at);message.status="sent";message.server=true;chat.preview=saved.body;chat.time=message.time;persist();renderChats();return saved;}
async function flushServerQueue(){if(!serverMode()||navigator.onLine===false)return;for(const chat of state.chats){for(const message of chat.messages){if(message.from==="me"&&message.status==="queued"&&message.client_message_id){try{await sendServerMessage(chat,message);}catch(error){if(error.status&&error.status!==429&&error.status!==503)message.status="failed";persist();break;}}}}}

function sendTyping(active){const chat=currentChat();if(!serverMode()||!chat||!messagingSocket||messagingSocket.readyState!==WebSocket.OPEN)return;try{messagingSocket.send(JSON.stringify({type:active?"typing.start":"typing.stop",conversation_id:chat.id}));}catch(_){}}
function connectMessagingSocket(generation){if(!serverMode()||generation!==messagingSyncGeneration)return;if(messagingSocket){try{messagingSocket.close();}catch(_){}}const token=serverSession().access_token;const socketUrl=API_BASE.replace(/^http/,"ws")+"/ws";try{const socket=new WebSocket(socketUrl,["fixer.v1","bearer."+token]);messagingSocket=socket;socket.onopen=()=>{if(generation===messagingSyncGeneration)setConnectionState();};socket.onmessage=event=>{if(generation!==messagingSyncGeneration)return;let payload;try{payload=JSON.parse(event.data);}catch(_){return;}if(payload.type==="message.new"){refreshServerConversations(generation).then(()=>{const chat=state.chats.find(item=>item.id===payload.message?.conversation_id);if(chat)loadServerMessages(chat,true,generation);});}else if(payload.type==="message.delivered"||payload.type==="message.read"){for(const chat of state.chats){const message=chat.messages.find(item=>item.id===payload.message_id);if(message)message.status=payload.type==="message.read"?"read":"delivered";}persist();renderActiveChat();}else if(payload.type==="typing"&&payload.conversation_id===activeId&&payload.user_id!==serverSession()?.user.id){$("typing-state").textContent=payload.active?"@"+payload.username+" is typing…":"";clearTimeout(remoteTypingTimer);if(payload.active)remoteTypingTimer=setTimeout(()=>$("typing-state").textContent="",payload.expires_in_ms||5000);}else if(payload.type==="connected"){setConnectionState();}};socket.onclose=()=>{if(generation!==messagingSyncGeneration)return;setConnectionState("Reconnecting live connection · sync fallback active");clearTimeout(messagingReconnectTimer);messagingReconnectTimer=setTimeout(()=>connectMessagingSocket(generation),2500);};socket.onerror=()=>{try{socket.close();}catch(_){}};}catch(error){setConnectionState("Live connection unavailable · sync fallback active");}}
async function startMessagingSync(){messagingSyncGeneration++;const generation=messagingSyncGeneration;if(messagingPollTimer){clearInterval(messagingPollTimer);messagingPollTimer=null;}clearTimeout(messagingReconnectTimer);if(messagingSocket){try{messagingSocket.close();}catch(_){}messagingSocket=null;}if(!serverMode()){setConnectionState();return;}await refreshServerConversations(generation);connectMessagingSocket(generation);messagingPollTimer=setInterval(()=>{if(document.visibilityState==="visible"&&serverMode())refreshServerConversations(generation);},8000);}
function saveAccountSession(result){const account={user:result.user,access_token:result.access_token};const sessions=readAccountSessions().filter(x=>x.user.id!==account.user.id);sessions.unshift(account);sessionStorage.setItem(ACCOUNT_SESSIONS_KEY,JSON.stringify(sessions.slice(0,3)));sessionStorage.setItem(ACTIVE_ACCOUNT_KEY,account.user.id);return account;}
function syncAccountUI(){const account=activeAccount();const name=account?.user.username||"Preview guest";const initial=(name[0]||"F").toUpperCase();document.querySelectorAll(".mini-user strong").forEach(el=>el.textContent=name);document.querySelectorAll(".mini-user small").forEach(el=>el.textContent=account?"@"+name:"Sample workspace");document.querySelectorAll(".avatar-me").forEach(el=>el.textContent=initial);const profileInputs=$("profile-form")?.querySelectorAll("input");if(profileInputs?.length>1)profileInputs[1].value=account?"@"+name:"@shiva_demo";if($("display-name"))$("display-name").value=state.profile.name||name;startMessagingSync();}
function switchToAccount(id){const account=readAccountSessions().find(x=>x.user.id===id);if(!account)return;sessionStorage.setItem(ACTIVE_ACCOUNT_KEY,id);state=loadState();activeId=state.activeId||"";replyTo=null;syncAccountUI();renderChats();renderActivity();updateStorageMeter();$("switcher-dialog")?.close();notify("Switched to @"+account.user.username);}
function ensureSwitcherDialog(){if($("switcher-dialog"))return;const dialog=document.createElement("dialog");dialog.id="switcher-dialog";dialog.className="modal compact-modal";dialog.innerHTML='<form method="dialog" class="modal-close"><button aria-label="Close">×</button></form><div class="eyebrow">ACCOUNT SWITCHER</div><h2>Your accounts</h2><p class="modal-subtitle">Switch between up to three accounts in this browser tab.</p><div id="switcher-list" class="switcher-list"></div><button type="button" class="primary-btn full-btn" id="switcher-add">＋ Add another account</button><button type="button" class="text-btn full-btn" id="switcher-signout">Sign out this account</button>';document.body.appendChild(dialog);$("switcher-add").addEventListener("click",()=>{dialog.close();openAuth("login");});$("switcher-signout").addEventListener("click",()=>{const current=activeAccount();if(!current)return;const sessions=readAccountSessions().filter(x=>x.user.id!==current.user.id);sessionStorage.setItem(ACCOUNT_SESSIONS_KEY,JSON.stringify(sessions));if(sessions.length){sessionStorage.setItem(ACTIVE_ACCOUNT_KEY,sessions[0].user.id);state=loadState();activeId=state.activeId||"";}else{sessionStorage.removeItem(ACTIVE_ACCOUNT_KEY);state=loadState();activeId=state.activeId||"";}syncAccountUI();renderChats();renderActivity();dialog.close();notify("Signed out of this account.");});}
function openSwitcher(){ensureSwitcherDialog();const list=$("switcher-list");const sessions=readAccountSessions();const current=activeAccount();list.innerHTML=sessions.length?sessions.map(a=>'<button type="button" class="switcher-account '+(a.user.id===current?.user.id?'current':'')+'" data-switch-account="'+escapeHtml(a.user.id)+'"><span class="switcher-avatar">'+escapeHtml((a.user.username[0]||"F").toUpperCase())+'</span><span><b>@'+escapeHtml(a.user.username)+'</b><small>'+(a.user.id===current?.user.id?'Active account':'Tap to switch')+'</small></span><span class="switcher-check">'+(a.user.id===current?.user.id?'✓':'')+'</span></button>').join(""):'<div class="hint-card">No signed-in accounts yet. Create or log in to add one.</div>';list.querySelectorAll("[data-switch-account]").forEach(button=>button.addEventListener("click",()=>switchToAccount(button.dataset.switchAccount)));$("switcher-signout").disabled=!current;$("switcher-dialog").showModal();}
async function submitAuth(event){event.preventDefault();const submit=$("auth-submit");const inputs=[...$("auth-fields").querySelectorAll("input")];const values=inputs.map(x=>x.value.trim());submit.disabled=true;submit.textContent="Connecting…";try{if(authMode==="register"){const [phone,username,email,password]=values;const device=await createDeviceProof();const challenge=await apiRequest("/auth/challenge/register",{username,public_key:device.public_key});const signature=await device.sign(challenge.challenge);const result=await apiRequest("/auth/register-account",{challenge_id:challenge.challenge_id,signature,phone_number:phone,email,password});const account=saveAccountSession(result);state=blankAccountState(account.user.username);activeId="";persist();syncAccountUI();$("auth-dialog").close();renderChats();notify("Account created: @"+account.user.username);addActivity("Account created","Your account is connected to the isolated preview server.");}else if(authMode==="login"){const [identifier,password]=values;const device=await createDeviceProof();const challenge=await apiRequest("/auth/password-challenge",{identifier,public_key:device.public_key});const signature=await device.sign(challenge.challenge);const result=await apiRequest("/auth/password-login",{challenge_id:challenge.challenge_id,signature,password});const account=saveAccountSession(result);state=loadState();activeId=state.activeId||"";syncAccountUI();$("auth-dialog").close();renderChats();notify("Logged in: @"+account.user.username);addActivity("Account login","Signed in to the isolated preview account.");}else{const [identifier,recovery_key,new_password]=values;const result=await apiRequest("/auth/forgot-password",{identifier,recovery_key,new_password});$("auth-dialog").close();showInfo("Password reset complete","New recovery key (save it securely): "+result.recovery_key);}}catch(error){notify(error.message||"Account request failed.");}finally{submit.disabled=false;renderAuth();}}

function openAuth(mode){authMode=mode;renderAuth();$("auth-dialog").showModal();}
function renderAuth(){
  document.querySelectorAll(".auth-tab").forEach(b=>b.classList.toggle("active",b.dataset.auth===authMode));
  $("auth-title").textContent=({login:"Welcome back",register:"Create your account",forgot:"Reset your password"})[authMode];
  const fields=authMode==="login"?'<label>Phone number or username<input autocomplete="username" placeholder="Phone or username" required></label><label>Password<input type="password" autocomplete="current-password" placeholder="Your password" required></label>':authMode==="register"?'<label>Mobile number<input type="tel" autocomplete="tel" placeholder="+91 00000 00000" required></label><label>Username<input autocomplete="username" placeholder="Choose a unique username" required minlength="3"></label><label>Email address<input type="email" autocomplete="email" placeholder="you@example.com" required></label><label>Password<input type="password" autocomplete="new-password" placeholder="At least 10 characters" required minlength="10"></label>':'<label>Phone number or username<input placeholder="Your registered details" required></label><label>Recovery key<input autocomplete="off" placeholder="Enter recovery key" required></label><label>New password<input type="password" autocomplete="new-password" placeholder="Choose a new password" required minlength="10"></label>';
  $("auth-fields").innerHTML=fields;$("auth-submit").textContent=authMode==="forgot"?"Reset password":authMode==="register"?"Create account":"Log in";$("auth-dialog").querySelector(".modal-subtitle").textContent="Connect to the isolated FIXER preview account service.";$("auth-dialog").querySelector(".modal-foot").textContent="Credentials are sent only to the isolated preview API over HTTPS.";
}
function applyTheme(name){
  const themes={Classic:"#3568c8",Love:"#b76b8c",Ocean:"#287f9d",Forest:"#43866c",Midnight:"#5e68a8"};
  document.documentElement.style.setProperty("--blue",themes[name]||themes.Classic);state.theme=name;persist();
}
function downloadJson(filename,data){
  const blob=new Blob([JSON.stringify(data,null,2)],{type:"application/json"});
  const url=URL.createObjectURL(blob);const link=document.createElement("a");
  link.href=url;link.download=filename;document.body.appendChild(link);link.click();link.remove();URL.revokeObjectURL(url);
}

document.querySelectorAll(".nav-item").forEach(button=>button.addEventListener("click",()=>setView(button.dataset.view)));
document.querySelectorAll("[data-go]").forEach(button=>button.addEventListener("click",()=>setView(button.dataset.go)));
document.querySelectorAll("[data-filter]").forEach(button=>button.addEventListener("click",()=>{
  filter=button.dataset.filter;document.querySelectorAll("[data-filter]").forEach(item=>item.classList.toggle("selected",item===button));renderChats();
}));
$("conversation-list").addEventListener("click",event=>{const button=event.target.closest("[data-chat]");if(button)openChat(button.dataset.chat);});
$("chat-filter").addEventListener("input",renderChats);
$("message-form").addEventListener("submit",event=>{
  event.preventDefault();const input=$("message-input");const body=input.value.trim();if(!body)return;
  sendMessage(body);input.value="";
});
$("message-input").addEventListener("input",event=>{
  const chat=currentChat();if(chat){state.drafts[chat.id]=event.target.value;persist();}
  clearTimeout(typingTimer);if(serverMode())sendTyping(true);$("typing-state").textContent="";typingTimer=setTimeout(()=>{if(serverMode())sendTyping(false);$("typing-state").textContent="";},1200);
});
$("message-stream").addEventListener("scroll",()=>{const chat=currentChat();if(chat&&$("message-stream").scrollTop<45)loadOlderMessages(chat);});
$("message-stream").addEventListener("click",async event=>{
  const button=event.target.closest("[data-action],[data-reaction]");if(!button)return;
  const chat=currentChat();if(!chat)return;
  const id=button.dataset.id||button.dataset.reaction;const message=chat.messages.find(item=>item.id===id);if(!message)return;
  if(button.dataset.reaction){const emoji=button.dataset.emoji;if(serverMode()){try{await serverCall("/messages/"+encodeURIComponent(message.id)+"/reactions?emoji="+encodeURIComponent(emoji),null,"DELETE");await loadServerMessages(chat,false);}catch(error){notify(error.message||"Reaction update failed.");}return;}message.reactions=(message.reactions||[]).filter(item=>item!==emoji);persist();renderActiveChat();return;}
  const action=button.dataset.action;
  if(action==="reply"){replyTo={id:message.id,body:message.body};$("reply-preview").classList.remove("hidden");$("reply-label").textContent="Replying to: "+message.body.slice(0,90);$("message-input").focus();}
  if(action==="react"){const emoji=prompt("Choose a reaction: 👍 ❤️ 😂 🙏 🤝");if(emoji){if(serverMode()){try{await serverCall("/messages/"+encodeURIComponent(message.id)+"/reactions",{emoji:emoji.slice(0,8)},"POST");await loadServerMessages(chat,false);}catch(error){notify(error.message||"Reaction update failed.");}}else{message.reactions=[...(message.reactions||[]),emoji.slice(0,8)];persist();renderActiveChat();}}}
  if(action==="edit"){
    if(message.from!=="me")return;
    const next=prompt("Edit message",message.body);if(next!==null&&next.trim()){if(serverMode()){try{await serverCall("/messages/"+encodeURIComponent(message.id),{body:next.trim()},"PATCH");await loadServerMessages(chat,false);await refreshServerConversations();notify("Message edited on server.");}catch(error){notify(error.message||"Message edit failed.");}}else{message.body=next.trim();message.edited=true;updatePreview(chat,message);persist();renderChats();addActivity("Message edited","A preview message was edited.");}}
  }
  if(action==="delete"){
    if(message.from!=="me"||!confirm("Delete this message?"))return;
    if(serverMode()){try{await serverCall("/messages/"+encodeURIComponent(message.id),null,"DELETE");await loadServerMessages(chat,false);await refreshServerConversations();notify("Message deleted on server.");}catch(error){notify(error.message||"Message delete failed.");}}else{message.body="This message was deleted";message.deleted=true;message.reactions=[];persist();renderChats();addActivity("Message deleted","A preview message was deleted locally.");}
  }
  if(action==="copy"){
    const text=message.body;
    if(navigator.clipboard?.writeText){navigator.clipboard.writeText(text).then(()=>notify("Message copied.")).catch(()=>showInfo("Copy unavailable","Clipboard access was blocked by the browser."));}
    else showInfo("Copy unavailable","Clipboard access is not supported in this browser.");
  }
});
$("cancel-reply").addEventListener("click",()=>{replyTo=null;$("reply-preview").classList.add("hidden");});
$("search-in-chat").addEventListener("click",()=>{$("chat-search").classList.toggle("hidden");$("message-search-query").focus();});
$("close-message-search").addEventListener("click",()=>{$("message-search-query").value="";$("chat-search").classList.add("hidden");renderActiveChat();});
$("message-search-query").addEventListener("input",renderActiveChat);
$("archive-chat").addEventListener("click",async()=>{
  const chat=currentChat();if(!chat)return;const next=!chat.archived;
  if(serverMode()){try{await serverCall("/conversations/"+encodeURIComponent(chat.id)+"/archive",null,next?"POST":"DELETE");await refreshServerConversations();filter=next?"archived":"inbox";document.querySelectorAll("[data-filter]").forEach(item=>item.classList.toggle("selected",item.dataset.filter===filter));notify(next?"Conversation archived.":"Conversation restored.");}catch(error){notify(error.message||"Archive action failed.");}return;}
  chat.archived=next;filter=next?"archived":"inbox";document.querySelectorAll("[data-filter]").forEach(item=>item.classList.toggle("selected",item.dataset.filter===filter));persist();renderChats();notify(next?"Conversation archived in preview.":"Conversation restored to inbox.");
});
$("pin-chat").addEventListener("click",()=>{const chat=currentChat();if(!chat)return;chat.pinned=!chat.pinned;persist();renderChats();notify(chat.pinned?"Conversation pinned.":"Conversation unpinned.");});
$("chat-details").addEventListener("click",()=>{
  const chat=currentChat();if(!chat)return;const p=person(chat.person);
  showInfo("Conversation details",p.name+" · @"+p.username+"\n"+chat.messages.length+" sample messages\nPinned: "+(chat.pinned?"Yes":"No")+"\nArchived: "+(chat.archived?"Yes":"No")+"\nAll data is local preview data.");
});
$("attach-demo").addEventListener("click",()=>showInfo("Attachments","The backend currently has no verified attachment-message endpoint. Photo and file sharing remain a separate foundation; this control will not pretend to upload files."));
$("new-chat").addEventListener("click",()=>setView("contacts"));
$("people-search").addEventListener("submit",event=>{event.preventDefault();renderContacts($("people-query").value);});
$("people-results").addEventListener("click",async event=>{
  const button=event.target.closest("[data-start]");if(!button)return;
  const target=button.dataset.start;
  if(serverMode()){
    button.disabled=true;
    try{const result=await serverCall("/conversations",{username:target},"POST");await refreshServerConversations();filter="inbox";document.querySelectorAll("[data-filter]").forEach(item=>item.classList.toggle("selected",item.dataset.filter==="inbox"));await openChat(result.conversation_id);setView("chats");}
    catch(error){notify(error.message||"Conversation could not be started.");}
    finally{button.disabled=false;}
    return;
  }
  const id=target;let chat=state.chats.find(item=>item.person===id);
  if(!chat){chat={id,person:id,time:"Now",preview:"New conversation",unread:0,archived:false,pinned:false,messages:[]};state.chats.unshift(chat);}
  filter="inbox";document.querySelectorAll("[data-filter]").forEach(item=>item.classList.toggle("selected",item.dataset.filter==="inbox"));persist();openChat(chat.id);
});
$("display-name").value=state.profile.name||"Shiva";$("bio").value=state.profile.bio||"";$("profile-avatar").textContent=initials(state.profile.name||"Shiva");document.querySelector(".mini-user strong").textContent=state.profile.name||"Shiva";
$("profile-form").addEventListener("submit",event=>{
  event.preventDefault();const name=$("display-name").value.trim();if(!name){notify("Enter a display name.");return;}
  state.profile.name=name;state.profile.bio=$("bio").value.trim();$("profile-avatar").textContent=initials(name);document.querySelector(".mini-user strong").textContent=name;
  $("profile-status").textContent="Saved in this browser preview.";persist();addActivity("Profile updated","Display name or about text changed.");notify("Preview profile saved.");
});
$("privacy-expand").addEventListener("click",()=>{
  $("privacy-panel").classList.toggle("hidden");$("privacy-expand").textContent=$("privacy-panel").classList.contains("hidden")?"Manage →":"Hide ↑";
});
document.querySelectorAll(".toggle-row:not(.notification-toggle) input").forEach((input,index)=>{
  const keys=["photo","about","receipts"];input.checked=state.privacy[keys[index]]!==false;
  input.addEventListener("change",()=>{state.privacy[keys[index]]=input.checked;persist();addActivity("Privacy preference changed",keys[index]+" visibility is "+(input.checked?"on":"off")+".");notify("Preview privacy preference saved.");});
});
for(const [key,id] of [["messages","notify-messages"],["badges","notify-badges"],["sound","notify-sound"],["quiet","notify-quiet"]]){
  $(id).checked=state.notifications?.[key]===true;
  $(id).addEventListener("change",event=>{state.notifications={...(state.notifications||{}),[key]:event.target.checked};persist();addActivity("Notification preference changed",key+" is "+(event.target.checked?"on":"off")+".");if(key!=="quiet")notify("Notification preference saved locally.");});
}
$("theme-select").value=state.theme||"Classic";applyTheme($("theme-select").value);
$("theme-select").addEventListener("change",event=>{applyTheme(event.target.value);notify(event.target.value+" theme applied.");});
$("help-preview").addEventListener("click",()=>setView("help"));
$("sessions-info").addEventListener("click",()=>showInfo("Device sessions","This preview has no authenticated sessions. The production backend's device-key registration and signed login challenge need a separate live integration test."));
$("blocked-info").addEventListener("click",()=>showInfo("Blocked accounts","Block and unblock endpoints exist in the backend. The preview will connect them after isolated API authentication is implemented."));
$("export-preview").addEventListener("click",()=>{downloadJson("fixer-preview-data.json",{chats:state.chats,profile:state.profile,activity:state.activity,exported_at:new Date().toISOString()});notify("Preview data exported.");});
$("clear-preview").addEventListener("click",()=>{
  if(!confirm("Clear locally saved preview messages, profile and settings?"))return;
  localStorage.removeItem(STORAGE_KEY);state=loadState();activeId="aarav";filter="inbox";replyTo=null;persist();renderChats();notify("Local preview data reset.");
});
document.querySelectorAll("[data-help]").forEach(button=>button.addEventListener("click",()=>{
  const topics={
    messages:"Use the controls below each message to reply, react, edit your own message, delete your own message or copy its text. Search filters the open conversation. Pin and archive act on the selected conversation.",
    privacy:"This browser preview uses sample data only. It does not authenticate a real account, store data on the FIXER server or provide end-to-end encryption.",
    offline:"When the browser reports offline, new sample messages receive a Queued state. When the browser reports online again, the local simulation marks them Sent. This is not a production delivery guarantee.",
    feedback:"Use the browser preview feedback form in a later checkpoint. For now, record the exact screen and action that needs testing."
  };
  showInfo(button.querySelector("b").textContent,topics[button.dataset.help]);
}));
$("auth-open").addEventListener("click",()=>openAuth("login"));

document.querySelectorAll(".auth-tab").forEach(button=>button.addEventListener("click",()=>{authMode=button.dataset.auth;renderAuth();}));
$("auth-form").addEventListener("submit",submitAuth);
$("account-menu").addEventListener("click",openSwitcher);
syncAccountUI();
window.addEventListener("online",flushLocalQueue);
window.addEventListener("offline",setConnectionState);
document.addEventListener("visibilitychange",()=>{if(document.visibilityState==="visible"&&serverMode())refreshServerConversations();});
renderChats();renderActivity();setConnectionState();updateStorageMeter();
