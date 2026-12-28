package com.shiva.nativeapp
import org.json.JSONArray
import org.json.JSONObject
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
data class FixerPrivacySettings(val profilePhotoVisible:Boolean=true,val aboutVisible:Boolean=true,val readReceiptsEnabled:Boolean=true)
data class FixerProfile(val id:String,val username:String,val displayName:String,val bio:String,val photoData:String?,val photoMime:String?)
data class FixerPeer(val id:String,val username:String,val displayName:String="",val bio:String="",val photoData:String?=null,val photoMime:String?=null)
data class FixerConversation(val id:String,val peer:String,val lastMessage:String,val peerId:String="")
data class FixerMessage(val id:String,val senderId:String,val body:String,val deleted:Boolean,val deliveredAt:String?,val readAt:String?,val pending:Boolean=false,val failureReason:String?=null)
class FixerApiException(message:String,val statusCode:Int=0):Exception(message)
object FixerApi {
 private fun call(base:String,path:String,method:String="GET",token:String?=null,body:JSONObject?=null):JSONObject {
  val clean=base.trim().trimEnd('/')
  val parsed=URL(clean)
  val localHost=parsed.host=="127.0.0.1"||parsed.host=="localhost"
  if(parsed.protocol!="https"&&!(parsed.protocol=="http"&&localHost)) throw FixerApiException("Use HTTPS, or HTTP only for localhost testing")
  val c=URL(clean+path).openConnection() as HttpURLConnection
  try {
   c.requestMethod=method;c.connectTimeout=15000;c.readTimeout=15000
   c.setRequestProperty("Accept","application/json")
   if(token!=null)c.setRequestProperty("Authorization","Bearer "+token)
   if(body!=null){c.doOutput=true;c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
   val status=c.responseCode
   val text=(if(status in 200..299)c.inputStream else c.errorStream)?.bufferedReader()?.use{it.readText()}.orEmpty()
   val json=try { if(text.isBlank()) JSONObject() else JSONObject(text) } catch(parseError:Exception) {
    Log.e("FIXER_API","Non-JSON response for "+method+" "+path+" (HTTP "+status+"): "+text.take(1200),parseError)
    throw FixerApiException("FIXER server is temporarily unavailable. Please try again.",status)
   }
   if(status !in 200..299) {
    val detail=json.optString("detail").ifBlank { "Request could not be completed. Please try again." }
    Log.w("FIXER_API","API request failed: "+method+" "+path+" HTTP "+status+" — "+detail)
    throw FixerApiException(detail,status)
   }
   return json
  } catch(e:FixerApiException){throw e}catch(e:Exception){
   Log.e("FIXER_API","Network/API failure for "+method+" "+path,e)
   throw FixerApiException("Unable to connect to FIXER. Check your internet and try again.")
  }finally{c.disconnect()}
 }
 private fun deviceAuth(b:String,u:String,purpose:String,recoveryKey:String?=null):JSONObject {
  val publicKey=FixerDeviceIdentity.publicKey()
  val challenge=call(b,"/auth/challenge/"+purpose,"POST",body=JSONObject().put("username",u).put("public_key",publicKey))
  val challengeId=challenge.getString("challenge_id")
  val signature=FixerDeviceIdentity.sign(challenge.getString("challenge"))
  val proof=JSONObject().put("challenge_id",challengeId).put("signature",signature)
  return when(purpose){
   "register"->call(b,"/auth/register-device","POST",body=proof)
   "login"->call(b,"/auth/login-device","POST",body=proof)
   "recover"->call(b,"/auth/recover-device","POST",body=proof.put("recovery_key",recoveryKey))
   else->throw FixerApiException("Unknown device authentication mode")
  }
 }

 fun registerAccount(b:String,u:String,phone:String,email:String,password:String):JSONObject {
  val publicKey=FixerDeviceIdentity.publicKey()
  val challenge=call(b,"/auth/challenge/register","POST",body=JSONObject().put("username",u).put("public_key",publicKey))
  val proof=JSONObject().put("challenge_id",challenge.getString("challenge_id"))
   .put("signature",FixerDeviceIdentity.sign(challenge.getString("challenge")))
   .put("phone_number",phone).put("email",email).put("password",password)
  return call(b,"/auth/register-account","POST",body=proof)
 }
 fun loginPassword(b:String,identifier:String,password:String):JSONObject {
  val challenge=call(b,"/auth/password-challenge","POST",body=JSONObject()
   .put("identifier",identifier).put("public_key",FixerDeviceIdentity.publicKey()))
  val proof=JSONObject().put("challenge_id",challenge.getString("challenge_id"))
   .put("signature",FixerDeviceIdentity.sign(challenge.getString("challenge"))).put("password",password)
  return call(b,"/auth/password-login","POST",body=proof)
 }
 fun forgotPassword(b:String,identifier:String,key:String,newPassword:String):JSONObject =
  call(b,"/auth/forgot-password","POST",body=JSONObject().put("identifier",identifier)
   .put("recovery_key",key).put("new_password",newPassword))

 fun updateAccount(b:String,t:String,phone:String,email:String,password:String):JSONObject = call(b,"/auth/account","PUT",t,JSONObject().put("phone_number",phone).put("email",email).put("password",password))
 fun changePassword(b:String,t:String,current:String,next:String){call(b,"/auth/change-password","POST",t,JSONObject().put("current_password",current).put("new_password",next))}
 fun registerDevice(b:String,u:String)=deviceAuth(b,u,"register")
 fun loginDevice(b:String,u:String)=deviceAuth(b,u,"login")
 fun recoverDevice(b:String,u:String,key:String)=deviceAuth(b,u,"recover",key)
 fun savePushToken(b:String,t:String,pushToken:String){call(b,"/devices/push-token","PUT",t,JSONObject().put("token",pushToken))}
 fun clearPushToken(b:String,t:String){call(b,"/devices/push-token","DELETE",t)}
 private fun parseProfile(x:JSONObject)=FixerProfile(x.optString("id"),x.optString("username"),x.optString("display_name"),x.optString("bio"),x.optString("photo_data").takeIf{it.isNotBlank()&&it!="null"},x.optString("photo_mime").takeIf{it.isNotBlank()&&it!="null"})
 fun privacySettings(b:String,t:String):FixerPrivacySettings {val p=call(b,"/users/me/privacy",token=t).getJSONObject("privacy");return FixerPrivacySettings(p.optBoolean("profile_photo_visible",true),p.optBoolean("about_visible",true),p.optBoolean("read_receipts_enabled",true))}
 fun updatePrivacySettings(b:String,t:String,p:FixerPrivacySettings):FixerPrivacySettings {val x=call(b,"/users/me/privacy","PUT",t,JSONObject().put("profile_photo_visible",p.profilePhotoVisible).put("about_visible",p.aboutVisible).put("read_receipts_enabled",p.readReceiptsEnabled)).getJSONObject("privacy");return FixerPrivacySettings(x.optBoolean("profile_photo_visible",true),x.optBoolean("about_visible",true),x.optBoolean("read_receipts_enabled",true))}
 fun myProfile(b:String,t:String)=parseProfile(call(b,"/users/me/profile",token=t).getJSONObject("profile"))
 fun publicProfile(b:String,t:String,username:String)=parseProfile(call(b,"/users/"+java.net.URLEncoder.encode(username,"UTF-8")+"/profile",token=t).getJSONObject("profile"))
 fun updateProfile(b:String,t:String,name:String,bio:String,photoData:String?,photoMime:String?):FixerProfile {
  val body=JSONObject().put("display_name",name).put("bio",bio)
  if(photoData!=null){body.put("photo_data",photoData).put("photo_mime",photoMime?: "image/jpeg")}
  return parseProfile(call(b,"/users/me/profile","PUT",t,body).getJSONObject("profile"))
 }
 fun removeProfilePhoto(b:String,t:String){call(b,"/users/me/profile/photo","DELETE",t)}
 fun search(b:String,t:String,q:String):List<FixerPeer>{val term=q.trim().removePrefix("@").trim();if(term.isBlank())return emptyList();val a=call(b,"/users/search?q="+java.net.URLEncoder.encode(term,"UTF-8"),token=t).optJSONArray("users")?:JSONArray();return (0 until a.length()).map{val x=a.getJSONObject(it);FixerPeer(x.getString("id"),x.getString("username"),x.optString("display_name"),x.optString("bio"),x.optString("photo_data").takeIf{v->v.isNotBlank()&&v!="null"},x.optString("photo_mime").takeIf{v->v.isNotBlank()&&v!="null"})}}
 fun openConversation(b:String,t:String,u:String)=call(b,"/conversations","POST",t,JSONObject().put("username",u)).getString("conversation_id")
 fun conversations(b:String,t:String,archived:Boolean=false):List<FixerConversation>{val suffix=if(archived)"?archived=true" else "";val a=call(b,"/conversations"+suffix,token=t).optJSONArray("conversations")?:JSONArray();return (0 until a.length()).map{val x=a.getJSONObject(it);val p=x.optJSONArray("participants")?:JSONArray();FixerConversation(x.getString("conversation_id"),if(p.length()>0)p.getJSONObject(0).optString("username") else "Conversation",x.optJSONObject("last_message")?.optString("body").orEmpty(),if(p.length()>0)p.getJSONObject(0).optString("id") else "")}}
 fun archiveConversation(b:String,t:String,id:String){call(b,"/conversations/"+id+"/archive","POST",t)}
 fun unarchiveConversation(b:String,t:String,id:String){call(b,"/conversations/"+id+"/archive","DELETE",t)}
 fun messages(b:String,t:String,id:String):List<FixerMessage>{val a=call(b,"/conversations/"+id+"/messages",token=t).optJSONArray("messages")?:JSONArray();return (0 until a.length()).map{val x=a.getJSONObject(it);FixerMessage(x.getString("id"),x.getString("sender_user_id"),x.optString("body"),x.optBoolean("deleted"),x.optString("delivered_at").takeIf{it.isNotBlank()},x.optString("read_at").takeIf{it.isNotBlank()})}}
 fun send(b:String,t:String,id:String,body:String,clientMessageId:String=UUID.randomUUID().toString().replace("-",""))=call(b,"/conversations/"+id+"/messages","POST",t,JSONObject().put("client_message_id",clientMessageId).put("body",body)).getJSONObject("message").let{FixerMessage(it.getString("id"),it.getString("sender_user_id"),it.optString("body"),it.optBoolean("deleted"),it.optString("delivered_at").takeIf{x->x.isNotBlank()},it.optString("read_at").takeIf{x->x.isNotBlank()})}
 fun blockedUserDetails(b:String,t:String):Map<String,String>{val a=call(b,"/users/blocks","GET",t).getJSONArray("blocked_users");return (0 until a.length()).associate{val row=a.getJSONObject(it);row.getString("id") to row.getString("username")}}\n fun blockedUsers(b:String,t:String):Set<String>{val a=call(b,"/users/blocks","GET",t).getJSONArray("blocked_users");return (0 until a.length()).map{a.getJSONObject(it).getString("id")}.toSet()}
 fun blockUser(b:String,t:String,userId:String){call(b,"/users/"+userId+"/block","POST",t)}
 fun unblockUser(b:String,t:String,userId:String){call(b,"/users/"+userId+"/block","DELETE",t)}
 fun reportUser(b:String,t:String,userId:String,reason:String){call(b,"/users/"+userId+"/report","POST",t,JSONObject().put("reason",reason))}
 fun markDelivered(b:String,t:String,id:String){call(b,"/messages/"+id+"/delivered","POST",t)}
 fun editMessage(b:String,t:String,id:String,body:String):FixerMessage {
  val x=call(b,"/messages/"+id,"PATCH",t,JSONObject().put("body",body)).getJSONObject("message")
  return FixerMessage(x.getString("id"),x.getString("sender_user_id"),x.optString("body"),x.optBoolean("deleted"),x.optString("delivered_at").takeIf{it.isNotBlank()},x.optString("read_at").takeIf{it.isNotBlank()})
 }
 fun deleteMessage(b:String,t:String,id:String){call(b,"/messages/"+id,"DELETE",t)}
 fun addReaction(b:String,t:String,id:String,emoji:String){call(b,"/messages/"+id+"/reactions","POST",t,JSONObject().put("emoji",emoji))}
 fun removeReaction(b:String,t:String,id:String,emoji:String){call(b,"/messages/"+id+"/reactions?emoji="+java.net.URLEncoder.encode(emoji,"UTF-8"),"DELETE",t)}
 fun markRead(b:String,t:String,id:String){call(b,"/messages/"+id+"/read","POST",t)}
}
