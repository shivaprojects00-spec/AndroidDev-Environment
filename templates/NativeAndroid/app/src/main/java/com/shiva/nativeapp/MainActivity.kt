package com.shiva.nativeapp
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import org.json.JSONObject
import java.util.UUID
import java.net.URL
@Composable private fun ProfileAvatar(photoData:String?,username:String,size:Int){
 val bitmap=remember(photoData){runCatching{photoData?.let{val bytes=Base64.decode(it,Base64.DEFAULT);BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()}}.getOrNull()}
 Box(Modifier.size(size.dp).background(Color(0xFFE9DFFF),CircleShape),contentAlignment=Alignment.Center){if(bitmap!=null)Image(bitmap=bitmap,contentDescription="Profile photo",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop) else Text(username.take(1).uppercase(),color=Purple,fontWeight=FontWeight.Bold,fontSize=(size/2).sp)}
}
private fun bitmapToProfileData(bitmap:Bitmap):String{var scaled=Bitmap.createScaledBitmap(bitmap,256,256,true);val out=ByteArrayOutputStream();var quality=85;while(true){out.reset();scaled.compress(Bitmap.CompressFormat.JPEG,quality,out);if(out.size()<=40_000)break;if(quality>25){quality-=10}else{val next=Bitmap.createScaledBitmap(scaled,(scaled.width*0.8f).toInt().coerceAtLeast(96),(scaled.height*0.8f).toInt().coerceAtLeast(96),true);if(next===scaled)break;scaled=next;quality=75}};return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)}
private fun sanitizeFixerUsername(value:String):String=value.filter { it in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_" }.take(24)
private fun isValidFixerPassword(value:String):Boolean=value.length>=10 && value.any{it.isLetter()} && value.any{it.isDigit()} && value.any{!it.isLetterOrDigit()}
private fun indianMobileDigits(value:String):String{val digits=value.filter{it.isDigit()};return (if(digits.length==12&&digits.startsWith("91"))digits.drop(2) else digits).take(10)}
private fun isValidFixerBaseUrl(value:String):Boolean=runCatching{val u=URL(value.trim());u.protocol=="https"||(u.protocol=="http"&&(u.host=="127.0.0.1"||u.host=="localhost"))}.getOrDefault(false)
private val Purple=Color(0xFF6845E8);private val Page=Color(0xFFF8F8FC);private val Ink=Color(0xFF17172A);private val Muted=Color(0xFF85859A)
class MainActivity:FragmentActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{FixerApp()}}}
@Composable private fun FixerApp(){
 val ctx= LocalContext.current;val scope= rememberCoroutineScope();val clipboard=LocalClipboardManager.current
 val notificationPermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ }
 var session by remember{mutableStateOf(FixerSessionStore.load(ctx))};var sessionUnlocked by remember{mutableStateOf(FixerSessionStore.load(ctx)==null)};var biometricAttempt by remember{mutableIntStateOf(0)}
 var showSplash by remember{mutableStateOf(true)}
 LaunchedEffect(Unit){delay(1200);showSplash=false}
 var mode by remember{mutableStateOf("Log in")};var base by remember{mutableStateOf(FixerSessionStore.lastBaseUrl(ctx).ifBlank { "https://fixer-api-opj8.onrender.com" })};var user by remember{mutableStateOf("")};var identifier by remember{mutableStateOf("")};var phone by remember{mutableStateOf("")};var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var newPassword by remember{mutableStateOf("")};var recovery by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var info by remember{mutableStateOf("")};var recoveryKey by remember{mutableStateOf("")}
 LaunchedEffect(session?.token,biometricAttempt){
  val current=session
  if(current==null){sessionUnlocked=true}
  else{
   sessionUnlocked=false
   val activity=ctx as? FragmentActivity
   val authenticators=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
   if(activity!=null && Build.VERSION.SDK_INT>=30 && BiometricManager.from(ctx).canAuthenticate(authenticators)==BiometricManager.BIOMETRIC_SUCCESS){
    val prompt=BiometricPrompt(activity,ContextCompat.getMainExecutor(ctx),object:BiometricPrompt.AuthenticationCallback(){
     override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){sessionUnlocked=true;error=""}
     override fun onAuthenticationError(code:Int,errString:CharSequence){error="Unlock FIXER to continue: "+errString}
    })
    val promptInfo=BiometricPrompt.PromptInfo.Builder().setTitle("Unlock FIXER")
     .setSubtitle("Use fingerprint or your phone screen lock")
     .setAllowedAuthenticators(authenticators).build()
    prompt.authenticate(promptInfo)
   }else{
    sessionUnlocked=true
    info="Biometric/device-lock prompt is unavailable on this Android version or device."
   }
  }
 }
 var inbox by remember{mutableStateOf(emptyList<FixerConversation>())};var inboxLoaded by remember{mutableStateOf(false)};var archivedMode by remember{mutableStateOf(false)};var blockedIds by remember{mutableStateOf(emptySet<String>())};var blockedNames by remember{mutableStateOf(emptyMap<String,String>())};var query by remember{mutableStateOf("")};var searchMessage by remember{mutableStateOf("")};var results by remember{mutableStateOf(emptyList<FixerPeer>())};var selectedPeer by remember{mutableStateOf<FixerPeer?>(null)};var active by remember{mutableStateOf<FixerConversation?>(null)};var messages by remember{mutableStateOf(emptyList<FixerMessage>())};var myId by remember{mutableStateOf(session?.userId.orEmpty())};var showSettings by remember{mutableStateOf(false)};var profileScreen by remember{mutableStateOf(false)};var publicProfile by remember{mutableStateOf<FixerProfile?>(null)};var myProfile by remember{mutableStateOf<FixerProfile?>(null)};var profileName by remember{mutableStateOf("")};var profileBio by remember{mutableStateOf("")};var profilePhoto by remember{mutableStateOf<String?>(null)};var profilePhotoChanged by remember{mutableStateOf(false)};var showAccountSwitcher by remember{mutableStateOf(false)};var settingsDialog by remember{mutableStateOf("")};var currentPasswordInput by remember{mutableStateOf("")};var newPasswordInput by remember{mutableStateOf("")};var privacySettings by remember{mutableStateOf(FixerPrivacySettings())};val chatThemes=remember{mutableStateMapOf<String,String>()}
 val cameraLauncher=rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()){bitmap->if(bitmap!=null){profilePhoto=bitmapToProfileData(bitmap);profilePhotoChanged=true}}
 val cameraPermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)cameraLauncher.launch(null) else error="Camera permission is needed to take a profile photo."}
 val galleryLauncher=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)runCatching{ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it)}?.let{bitmap->profilePhoto=bitmapToProfileData(bitmap);profilePhotoChanged=true}}.onFailure{error="Could not read selected photo."}}
 val realtime = remember { FixerRealtime() }
 fun expireSession() {
  FixerOutboxScheduler.cancel(ctx)
  FixerSessionStore.clear(ctx)
  archivedMode=false
  session = null
  blockedIds = emptySet()
  error = "Session expired. Sign in again to continue."
 }
 val latestActive by rememberUpdatedState(active)
 suspend fun task(block:suspend()->Unit){busy=true;error="";try{block()}catch(e:Exception){if(e is FixerApiException && e.statusCode==401 && session!=null)expireSession() else error=e.message?:"Something went wrong"}finally{busy=false}}
 suspend fun refreshInbox(s:FixerSession,archived:Boolean=archivedMode){inbox=withContext(Dispatchers.IO){FixerApi.conversations(s.baseUrl,s.token,archived)};inboxLoaded=true}
 suspend fun refreshMessages(s:FixerSession,c:FixerConversation){
  val serverMessages=withContext(Dispatchers.IO){FixerApi.messages(s.baseUrl,s.token,c.id)}
  val queued=withContext(Dispatchers.IO){FixerOutbox(ctx).use{it.pending(s.userId,c.id)}}
  messages=serverMessages+queued.map{FixerMessage("local:"+it.clientMessageId,s.userId,it.body,false,null,null,true,it.failureReason)}
  withContext(Dispatchers.IO){serverMessages.filter{it.senderId!=s.userId}.forEach{runCatching{FixerApi.markRead(s.baseUrl,s.token,it.id)}}}
 }
 fun logoutNow(){
  val current=session ?: return
  FixerOutboxScheduler.cancel(ctx)
  FixerSessionStore.clear(ctx)
  session=null;sessionUnlocked=true;inbox=emptyList();inboxLoaded=false;archivedMode=false;active=null;messages=emptyList();results=emptyList();selectedPeer=null;settingsDialog="";blockedIds=emptySet();blockedNames=emptyMap();showSettings=false
  error="";info="";busy=false
  scope.launch(Dispatchers.IO){runCatching{FixerApi.clearPushToken(current.baseUrl,current.token)}}
 }
 LaunchedEffect(session?.token){val current=session;if(current!=null)runCatching{val p=withContext(Dispatchers.IO){FixerApi.myProfile(current.baseUrl,current.token)};myProfile=p;profileName=p.displayName;profileBio=p.bio;profilePhoto=p.photoData}}
 LaunchedEffect(session?.token){val current=session;if(current!=null)runCatching{privacySettings=withContext(Dispatchers.IO){FixerApi.privacySettings(current.baseUrl,current.token)}}}
 LaunchedEffect(session?.token){session?.let{s->
  inboxLoaded=false
  if(Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
   notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
  }
  scope.launch(Dispatchers.IO){runCatching{FixerPushNotifications.syncToken(ctx,s)}}
  runCatching{refreshInbox(s);blockedNames=withContext(Dispatchers.IO){FixerApi.blockedUserDetails(s.baseUrl,s.token)};blockedIds=blockedNames.keys}.onFailure{inboxLoaded=true;if(it is FixerApiException && it.statusCode==401)expireSession() else error=it.message?:"Unable to load inbox"}
 }}
 LaunchedEffect(session?.token, active?.id) {
  val currentSession=session
  val opened=active
  if(currentSession!=null && opened!=null){
   while(true){
    delay(5000)
    runCatching{refreshMessages(currentSession,opened);refreshInbox(currentSession)}.onFailure{if(it is FixerApiException && it.statusCode==401)expireSession()}
   }
  }
 }
 DisposableEffect(session?.token) {
  val current = session
  if (current != null) {
   FixerOutboxScheduler.enqueue(ctx)
   realtime.start(current) { raw ->
    runCatching {
     val event = JSONObject(raw)
     val type = event.optString("type")
     if (type == "session.expired") {
      scope.launch {
       expireSession()
      }
     } else if (type == "message.new" || type == "message.delivered" || type == "message.read") {
      scope.launch {
       runCatching {
        val pushedMessage = event.optJSONObject("message")
        val incomingConversation = pushedMessage?.optString("conversation_id").orEmpty()
        val incomingMessageId = pushedMessage?.optString("id").orEmpty()
        if (type == "message.new" && incomingMessageId.isNotBlank()) {
         withContext(Dispatchers.IO) {
          FixerApi.markDelivered(current.baseUrl,current.token,incomingMessageId)
         }
        }
        refreshInbox(current)
        val opened = latestActive
        if (opened != null && (incomingConversation.isBlank() || incomingConversation == opened.id)) {
         refreshMessages(current, opened)
        }
       }.onFailure { error = it.message ?: "Live update failed" }
      }
     }
    }
   }
  }
  onDispose { realtime.stop() }
 }
 MaterialTheme(colorScheme=lightColorScheme(primary=Purple,background=Page,surface=Color.White,onBackground=Ink,onSurface=Ink)){
  if(showSplash){Box(Modifier.fillMaxSize().background(Color.White),contentAlignment=Alignment.Center){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center,modifier=Modifier.fillMaxWidth()){Image(painterResource(R.drawable.fixer_logo),"FIXER logo",Modifier.size(104.dp),contentScale=ContentScale.Fit);Spacer(Modifier.width(14.dp));Text("FIXER",fontSize=36.sp,fontWeight=FontWeight.ExtraBold,color=Ink,letterSpacing=2.sp)}}}else if(session==null){
   Column(Modifier.fillMaxSize().background(Page).padding(horizontal=24.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
    Text("FIXER",fontSize=36.sp,fontWeight=FontWeight.ExtraBold,color=Ink)
    Text("A calmer space for meaningful conversations.",color=Muted,fontSize=13.sp)
    Spacer(Modifier.height(24.dp))
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(26.dp),colors=CardDefaults.cardColors(containerColor=Color.White),elevation=CardDefaults.cardElevation(defaultElevation=3.dp)) { Column(Modifier.padding(18.dp)) {
     Text("Welcome",fontSize=23.sp,fontWeight=FontWeight.Bold,color=Ink)
     val savedAccounts=FixerSessionStore.savedAccounts(ctx)
     if(savedAccounts.isNotEmpty()){
      Text("Switch to a saved account",fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=8.dp))
      Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
       savedAccounts.forEach{saved->AssistChip(onClick={
        val restored=FixerSessionStore.activate(ctx,saved)
        if(restored!=null){session=restored;myId=restored.userId;error="";info=""}
       },label={Text("@"+saved)})}
      }
     }
     Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
      listOf("Log in","Create account","Forgot Password","Existing device").forEach{tab->FilterChip(mode==tab,{mode=tab;error="";info=""},label={Text(tab,fontSize=11.sp)})}
     }
     if(mode=="Create account"){
      OutlinedTextField(user,{user=sanitizeFixerUsername(it)},Modifier.fillMaxWidth(),label={Text("Unique username")},singleLine=true)
      OutlinedTextField(phone,{phone=indianMobileDigits(it)},Modifier.fillMaxWidth(),label={Text("Indian mobile number (+91)")},prefix={Text("+91 ")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true)
      OutlinedTextField(email,{email=it.take(254)},Modifier.fillMaxWidth(),label={Text("Email address")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),singleLine=true)
      OutlinedTextField(password,{password=it.take(128)},Modifier.fillMaxWidth(),label={Text("Password (10+ chars, letters + numbers + symbols)")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
     }else if(mode=="Existing device"){
      OutlinedTextField(user,{user=sanitizeFixerUsername(it)},Modifier.fillMaxWidth(),label={Text("Existing username")},singleLine=true)
      Text("Use this on a device already registered to your account. Then update account details in settings.",color=Muted,fontSize=11.sp)
     }else{
      OutlinedTextField(identifier,{identifier=it.take(254)},Modifier.fillMaxWidth(),label={Text("Phone number, email or username")},singleLine=true)
      if(mode=="Log in"){
       OutlinedTextField(password,{password=it.take(128)},Modifier.fillMaxWidth(),label={Text("Password")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
      }else{
       OutlinedTextField(recovery,{recovery=it.take(128)},Modifier.fillMaxWidth(),label={Text("Recovery key")},singleLine=true)
       OutlinedTextField(newPassword,{newPassword=it.take(128)},Modifier.fillMaxWidth(),label={Text("New password (10+ characters)")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
       Text("Recovery key is used only in this Forgot Password section.",color=Muted,fontSize=11.sp)
      }
     }
     Spacer(Modifier.height(14.dp))
     Button(onClick={scope.launch{task{
      val data=withContext(Dispatchers.IO){
       when(mode){
        "Create account"->FixerApi.registerAccount(base,user,"+91"+indianMobileDigits(phone),email,password)
        "Existing device"->FixerApi.loginDevice(base,user)
        "Forgot Password"->FixerApi.forgotPassword(base,identifier,recovery,newPassword)
        else->FixerApi.loginPassword(base,identifier,password)
       }
      }
      if(mode=="Forgot Password"){
       recoveryKey=data.optString("recovery_key")
       info="Password reset successful. Old devices have been signed out. Save the new recovery key."
       recovery=""
       newPassword=""
      }else{
       val token=data.getString("access_token")
       val u=data.getJSONObject("user").getString("username")
       myId=data.getJSONObject("user").getString("id")
       FixerSessionStore.save(ctx,base,u,myId,token)
       session=FixerSession(base.trimEnd('/'),u,myId,token)
       if(mode=="Create account")recoveryKey=data.optString("recovery_key")
       password=""
      }
     }}},enabled=!busy&&isValidFixerBaseUrl(base)&&when(mode){
      "Create account"->user.length>=3&&indianMobileDigits(phone).length==10&&email.contains("@")&&isValidFixerPassword(password)
      "Existing device"->user.length>=3
      "Forgot Password"->identifier.length>=3&&recovery.length>=12&&isValidFixerPassword(newPassword)
      else->identifier.length>=3&&password.isNotBlank()
     },modifier=Modifier.fillMaxWidth()){
      Text(if(busy)"Please wait…" else when(mode){"Create account"->"Create account";"Existing device"->"Continue on this device";"Forgot Password"->"Reset password";else->"Log in"})
     }
     if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
     if(info.isNotBlank())Text(info,color=Purple,fontSize=12.sp)
     Text("Account details remain saved. Chat messages expire after 20 days.",color=Muted,fontSize=11.sp,modifier=Modifier.padding(top=12.dp))
    }}
   }
   }
   else if(session!=null && !sessionUnlocked){
    Column(Modifier.fillMaxSize().background(Page).padding(24.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
     Text("FIXER is locked",fontSize=26.sp,fontWeight=FontWeight.Bold,color=Ink)
     Text("Unlock with fingerprint or your phone screen lock.",color=Muted)
     if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
     Button(onClick={biometricAttempt++},modifier=Modifier.fillMaxWidth()){Text("Unlock FIXER")}
    }
   }
   else if(profileScreen){
    Column(Modifier.fillMaxSize().background(Page).padding(20.dp)){
     Row(verticalAlignment=Alignment.CenterVertically){Text("Edit profile",fontSize=25.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));TextButton(enabled=!busy,onClick={scope.launch{task{val current=session!!;if(profilePhotoChanged&&profilePhoto==null)withContext(Dispatchers.IO){FixerApi.removeProfilePhoto(current.baseUrl,current.token)};withContext(Dispatchers.IO){FixerApi.updateProfile(current.baseUrl,current.token,profileName,profileBio,if(profilePhotoChanged)profilePhoto else null,"image/jpeg")};val updated=withContext(Dispatchers.IO){FixerApi.myProfile(current.baseUrl,current.token)};if(profilePhotoChanged&&updated.photoData!=profilePhoto)throw FixerApiException("Profile photo could not be verified after saving. Please try again.");myProfile=updated;profileName=updated.displayName;profileBio=updated.bio;profilePhoto=updated.photoData;profilePhotoChanged=false;info="Profile updated.";profileScreen=false}}}){Text(if(busy)"Saving…" else "Done")}}
     Row(Modifier.fillMaxWidth().padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically){
      ProfileAvatar(profilePhoto,session!!.username,92);Spacer(Modifier.width(16.dp))
      Column(Modifier.weight(1f)){Text("Profile photo",fontWeight=FontWeight.SemiBold);Text("Visible to people who view your profile.",fontSize=12.sp,color=Muted)
       Row{TextButton(onClick={galleryLauncher.launch("image/*")}){Text("Gallery")};TextButton(onClick={if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)cameraLauncher.launch(null) else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)}){Text("Camera")}}
       if(profilePhoto!=null)TextButton(onClick={profilePhoto=null;profilePhotoChanged=true}){Text("Remove photo")}
      }
     }
     OutlinedTextField(profileName,{profileName=it.take(48)},Modifier.fillMaxWidth(),label={Text("Name")},singleLine=true)
     Spacer(Modifier.height(10.dp))
     OutlinedTextField(profileBio,{profileBio=it.take(160)},Modifier.fillMaxWidth(),label={Text("Bio")},placeholder={Text("Write a little about yourself")},minLines=3,maxLines=4)
     Text(profileBio.length.toString()+"/160",Modifier.align(Alignment.End),fontSize=11.sp,color=Muted)
     Spacer(Modifier.height(14.dp))
     Text("Changes are saved when you tap Done.",fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=8.dp))
     Text("Your username is public. Your phone number and email stay private.",fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=12.dp))
     if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
    }
   }
   else if (showSettings) {
   Column(Modifier.fillMaxSize().background(Page).padding(20.dp)) {
    Row(verticalAlignment=Alignment.CenterVertically) { Text("Settings",fontSize=26.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));TextButton(onClick={showSettings=false}){Text("Done")} }
    Text("@"+session!!.username,color=Muted,fontSize=13.sp)
    Card(Modifier.fillMaxWidth().clickable{profileScreen=true}.padding(vertical=8.dp),colors=CardDefaults.cardColors(containerColor=Color.White)){
     Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){ProfileAvatar(myProfile?.photoData,session!!.username,54);Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text("Edit profile",fontWeight=FontWeight.SemiBold);Text("Profile photo, name and public bio",color=Muted,fontSize=12.sp)};Text("›",color=Muted,fontSize=22.sp)}
    }
    Spacer(Modifier.height(16.dp))
    Text("Account credentials are managed during sign-up, login and password recovery. They are not profile fields.",color=Muted,fontSize=12.sp)
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
    if(info.isNotBlank())Text(info,color=Purple,fontSize=12.sp)
    Spacer(Modifier.height(16.dp))
    listOf("Privacy settings","Blocked accounts","Change password","Account recovery","Notifications","Chat appearance","Storage and data","Help and support").forEach { item ->
     Card(Modifier.fillMaxWidth().padding(vertical=4.dp),colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(16.dp)) { Row(Modifier.fillMaxWidth().clickable { settingsDialog=item }.padding(16.dp),verticalAlignment=Alignment.CenterVertically) { Text(item,Modifier.weight(1f),fontWeight=FontWeight.Medium);Text("›",color=Muted,fontSize=22.sp) } }
    }
    Spacer(Modifier.weight(1f))
    OutlinedButton(onClick={ logoutNow() },modifier=Modifier.fillMaxWidth()) { Text("Log out") }
   }
  } else if (active == null) {
   Column(Modifier.fillMaxSize().background(Page)) {
    Row(
     Modifier.fillMaxWidth().background(Color.White).padding(16.dp),
     verticalAlignment = Alignment.CenterVertically
    ) {
     Row(Modifier.weight(1f).clickable{profileScreen=true}.padding(end=8.dp),verticalAlignment=Alignment.CenterVertically){ProfileAvatar(myProfile?.photoData,session!!.username,48);Spacer(Modifier.width(10.dp));Column{Text(myProfile?.displayName?.ifBlank{session!!.username}?:session!!.username,fontSize=19.sp,fontWeight=FontWeight.Bold);Text("@"+session!!.username,color=Muted,fontSize=12.sp)}}
     TextButton(onClick = { scope.launch { task { refreshInbox(session!!,archivedMode) } } }) { Text("Refresh") }
     TextButton(onClick = { val next=!archivedMode;archivedMode=next;scope.launch{task{refreshInbox(session!!,next)}} }) { Text(if(archivedMode)"Inbox" else "Archived") }
     TextButton(onClick = { showSettings=true }) { Text("Settings") }
     TextButton(onClick = { logoutNow() }) { Text("Logout") }
    }

    Column(Modifier.padding(16.dp)) {
     Text("Find people", fontWeight = FontWeight.Bold, fontSize = 19.sp)
     Row(verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
       value = query,
       onValueChange = { query = it; searchMessage=""; results=emptyList() },
       modifier = Modifier.weight(1f),
       label = { Text("Search username") },
       singleLine = true
      )
      Button(
       onClick = {
        scope.launch {
         task {
          val term=query.trim().removePrefix("@").trim()
          results=if(term.isBlank()) emptyList() else withContext(Dispatchers.IO){FixerApi.search(session!!.baseUrl,session!!.token,term)}
          searchMessage=if(term.isBlank()) "" else if(results.isEmpty()) "Account not found" else ""
          selectedPeer=null
         }
        }
       },
       enabled = !busy && query.trim().removePrefix("@").isNotBlank()
      ) { Text("Search") }
     }

     results.forEach { peer ->
      Row(modifier=Modifier.fillMaxWidth().clickable{selectedPeer=peer}.padding(8.dp),verticalAlignment=Alignment.CenterVertically){
       ProfileAvatar(peer.photoData,peer.username,44);Spacer(Modifier.width(10.dp))
       Column(Modifier.weight(1f)){Text(peer.displayName.ifBlank{peer.username},fontWeight=FontWeight.SemiBold);Text("@"+peer.username,color=Muted,fontSize=12.sp)}
       TextButton(onClick = {
        scope.launch {
         task {
          val id = withContext(Dispatchers.IO) {
           FixerApi.openConversation(session!!.baseUrl, session!!.token, peer.username)
          }
          val conversation = FixerConversation(id, peer.username, "", peer.id)
          active = conversation
          refreshMessages(session!!, conversation)
         }
        }
       }) { Text("Message") }
      }
     }
    }

    HorizontalDivider()
    Text("Your conversations", Modifier.padding(16.dp), fontWeight = FontWeight.Bold, fontSize = 19.sp)
    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(horizontal=16.dp,vertical=6.dp))
    if (inbox.isEmpty()) Text(if(!inboxLoaded) "Loading your conversations…" else "No chats yet. Search a username to start.", Modifier.padding(18.dp), color = Muted)
    LazyColumn {
     items(inbox) { conversation ->
      Row(
       Modifier.fillMaxWidth().clickable {
        scope.launch {
         task {
          active = conversation
          refreshMessages(session!!, conversation)
         }
        }
       }.padding(16.dp),
       verticalAlignment = Alignment.CenterVertically
      ) {
       Box(
        Modifier.size(44.dp).background(Color(0xFFE9DFFF), CircleShape),
        contentAlignment = Alignment.Center
       ) {
        Text(conversation.peer.take(1).uppercase(), color = Purple, fontWeight = FontWeight.Bold)
       }
       Spacer(Modifier.width(12.dp))
       Column(Modifier.weight(1f)) {
        Text(conversation.peer, fontWeight = FontWeight.SemiBold)
        Text(conversation.lastMessage.ifBlank { "Start a conversation" }, color = Muted, fontSize = 12.sp)
       }
       TextButton(enabled=!busy,onClick={scope.launch{task{
        val current=session!!
        withContext(Dispatchers.IO){if(archivedMode)FixerApi.unarchiveConversation(current.baseUrl,current.token,conversation.id) else FixerApi.archiveConversation(current.baseUrl,current.token,conversation.id)}
        refreshInbox(current,archivedMode)
        info=if(archivedMode)"Chat restored to inbox." else "Chat archived."
       }}}){Text(if(archivedMode)"Unarchive" else "Archive")}
      }
      HorizontalDivider()
     }
    }
   }
  } else {
   var draft by remember(active?.id) { mutableStateOf("") }
   var showThemePicker by remember(active?.id) { mutableStateOf(false) }
   val activeTheme = chatThemes[active!!.id] ?: FixerSessionStore.chatTheme(ctx,active!!.id,FixerSessionStore.defaultChatTheme(ctx))
   val chatBackground = when(activeTheme) { "Love" -> Color(0xFFFFF0F4); "Ocean" -> Color(0xFFEAF4FA); "Forest" -> Color(0xFFEDF5EF); "Midnight" -> Color(0xFFECEEF5); else -> Page }
   val ownBubble = when(activeTheme) { "Love" -> Color(0xFFFFDCE8); "Ocean" -> Color(0xFFD8EAF7); "Forest" -> Color(0xFFDCEBDD); "Midnight" -> Color(0xFFDDE1EF); else -> Color(0xFFEDE7FF) }
   var moreMenuExpanded by remember(active?.id) { mutableStateOf(false) }
   var showReportDialog by remember(active?.id) { mutableStateOf(false) }
   var showBlockConfirm by remember(active?.id) { mutableStateOf(false) }
   var reportReason by remember(active?.id) { mutableStateOf("") }
   var editingMessageId by remember(active?.id) { mutableStateOf<String?>(null) }
   var editDraft by remember(active?.id) { mutableStateOf("") }
   var deletingMessageId by remember(active?.id) { mutableStateOf<String?>(null) }
   val isPeerBlocked = active!!.peerId in blockedIds
   val messageListState = rememberLazyListState()
   LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) messageListState.animateScrollToItem(messages.lastIndex)
   }
   Column(Modifier.fillMaxSize().background(chatBackground).then(
    if(activeTheme=="Love") Modifier.drawBehind {
     val stepX=96.dp.toPx();val stepY=88.dp.toPx();val heartW=14.dp.toPx();val heartH=16.dp.toPx()
     var row=0
     var y=28.dp.toPx()
     while(y<size.height){
      var x=24.dp.toPx()+(row%2)*stepX/2
      while(x<size.width){
       val path=Path().apply {
        moveTo(x,y+heartH*0.42f)
        cubicTo(x-heartW*1.15f,y-heartH*0.35f,x-heartW*0.55f,y-heartH*0.9f,x,y-heartH*0.35f)
        cubicTo(x+heartW*0.55f,y-heartH*0.9f,x+heartW*1.15f,y-heartH*0.35f,x,y+heartH*0.42f)
       }
       drawPath(path,Color(0x55E8799A),style=Stroke(width=1.dp.toPx()))
       x+=stepX
      }
      y+=stepY;row++
     }
    } else Modifier
   )) {
    Row(
     Modifier.fillMaxWidth().background(Color.White).padding(10.dp),
     verticalAlignment = Alignment.CenterVertically
    ) {
     TextButton(onClick = {
      active = null
      messages = emptyList()
      scope.launch { task { refreshInbox(session!!,archivedMode) } }
     }) { Text("Back") }
     Column(Modifier.weight(1f)) { Text(active!!.peer, fontSize = 17.sp, fontWeight = FontWeight.Bold);Text("Private conversation",fontSize=11.sp,color=Muted) }
     TextButton(onClick = { showThemePicker=true }) { Text("Theme") }
     TextButton(onClick = { scope.launch { task { refreshMessages(session!!, active!!) } } }) { Text("Refresh") }
     Box {
      TextButton(onClick = { moreMenuExpanded = true }) { Text("More") }
      DropdownMenu(expanded = moreMenuExpanded, onDismissRequest = { moreMenuExpanded = false }) {
       DropdownMenuItem(
        text = { Text(if (isPeerBlocked) "Unblock user" else "Block user") },
        onClick = {
         moreMenuExpanded = false
         if (isPeerBlocked) {
          scope.launch {
           task {
            val current = session!!
            val peerId = active!!.peerId
            withContext(Dispatchers.IO) { FixerApi.unblockUser(current.baseUrl,current.token,peerId) }
            blockedIds = blockedIds - peerId
            info = "User unblocked."
           }
          }
         } else {
          showBlockConfirm = true
         }
        }
       )
       DropdownMenuItem(
        text = { Text("Report user") },
        onClick = {
         moreMenuExpanded = false
         reportReason = ""
         showReportDialog = true
        }
       )
      }
     }
    }

    if (isPeerBlocked) Text("You blocked this user. Unblock them to send messages.",color=Muted,modifier=Modifier.padding(horizontal=16.dp,vertical=6.dp))
    if (info.isNotBlank()) Text(info,color=Purple,modifier=Modifier.padding(horizontal=16.dp,vertical=4.dp))
    LazyColumn(state=messageListState,modifier=Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
     items(messages) { message ->
      Row(
       Modifier.fillMaxWidth(),
       horizontalArrangement = if (message.senderId == myId) Arrangement.End else Arrangement.Start
      ) {
       Surface(
        color = if (message.senderId == myId) ownBubble else Color.White,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(vertical = 4.dp).widthIn(max = 300.dp)
       ) {
        Column(Modifier.padding(12.dp)) {
         Text(
          if (message.deleted) "Message deleted" else message.body,
          color = Ink
         )
         if (message.senderId == myId) {
          Text(
           when {
            message.pending && message.failureReason != null -> "Not sent"
            message.pending -> "Queued · sending when connected"
            message.readAt != null -> "Read"
            message.deliveredAt != null -> "Delivered"
            else -> "Sent"
           },
           color = Muted,
           fontSize = 10.sp,
           modifier = Modifier.align(Alignment.End)
          )
          if (message.failureReason != null && message.pending) {
           Text("Not sent: " + message.failureReason, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
           Row {
            TextButton(onClick = {
             val pendingId = message.id.removePrefix("local:")
             scope.launch {
              task {
               withContext(Dispatchers.IO) {
                FixerOutbox(ctx).use { it.clearFailure(pendingId) }
               }
               FixerOutboxScheduler.enqueue(ctx)
               refreshMessages(session!!, active!!)
              }
             }
            }) { Text("Retry") }
            TextButton(onClick = {
             val pendingId = message.id.removePrefix("local:")
             scope.launch {
              task {
               withContext(Dispatchers.IO) {
                FixerOutbox(ctx).use { it.remove(pendingId) }
               }
               FixerOutboxScheduler.enqueue(ctx)
               refreshMessages(session!!, active!!)
              }
             }
            }) { Text("Remove") }
           }
          }
         }
         if (!message.pending && !message.deleted) {
          Row {
           if (message.senderId == myId) {
            TextButton(onClick = {
             editingMessageId = message.id
             editDraft = message.body
            }) { Text("Edit") }
            TextButton(onClick = { deletingMessageId = message.id }) { Text("Delete") }
           }
           TextButton(onClick = {
            scope.launch {
             task {
              withContext(Dispatchers.IO) {
               FixerApi.addReaction(session!!.baseUrl, session!!.token, message.id, "👍")
              }
              refreshMessages(session!!, active!!)
             }
            }
           }) { Text("👍") }
          }
         }
        }
       }
      }
     }
    }

    if (showThemePicker) {
     AlertDialog(onDismissRequest={showThemePicker=false},title={Text("Chat theme")},text={Column { listOf("Classic","Love","Ocean","Forest","Midnight").forEach { theme -> Row(Modifier.fillMaxWidth().clickable { chatThemes[active!!.id]=theme;FixerSessionStore.saveChatTheme(ctx,active!!.id,theme);showThemePicker=false }.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) { Text(theme,Modifier.weight(1f),fontWeight=if(activeTheme==theme)FontWeight.Bold else FontWeight.Normal);if(activeTheme==theme)Text("Selected",color=Purple,fontSize=12.sp) } } }},confirmButton={TextButton(onClick={showThemePicker=false}){Text("Close")}})
    }

    if (editingMessageId != null) {
     AlertDialog(
      onDismissRequest = { editingMessageId = null },
      title = { Text("Edit message") },
      text = {
       OutlinedTextField(
        value = editDraft,
        onValueChange = { editDraft = it.take(10000) },
        label = { Text("Message") },
        maxLines = 4
       )
      },
      confirmButton = {
       TextButton(
        enabled = editDraft.trim().isNotEmpty() && !busy,
        onClick = {
         val id = editingMessageId!!
         val body = editDraft.trim()
         editingMessageId = null
         scope.launch {
          task {
           withContext(Dispatchers.IO) {
            FixerApi.editMessage(session!!.baseUrl, session!!.token, id, body)
           }
           refreshMessages(session!!, active!!)
          }
         }
        }
       ) { Text("Save") }
      },
      dismissButton = { TextButton(onClick = { editingMessageId = null }) { Text("Cancel") } }
     )
    }

    if (deletingMessageId != null) {
     AlertDialog(
      onDismissRequest = { deletingMessageId = null },
      title = { Text("Delete message?") },
      text = { Text("This message will be replaced with a deleted notice.") },
      confirmButton = {
       TextButton(onClick = {
        val id = deletingMessageId!!
        deletingMessageId = null
        scope.launch {
         task {
          withContext(Dispatchers.IO) {
           FixerApi.deleteMessage(session!!.baseUrl, session!!.token, id)
          }
          refreshMessages(session!!, active!!)
         }
        }
       }) { Text("Delete") }
      },
      dismissButton = { TextButton(onClick = { deletingMessageId = null }) { Text("Cancel") } }
     )
    }

    if (showBlockConfirm) {
     AlertDialog(
      onDismissRequest = { showBlockConfirm = false },
      title = { Text("Block ${active!!.peer}?") },
      text = { Text("You will not be able to send messages to this user. You can unblock them later.") },
      confirmButton = {
       TextButton(onClick = {
        showBlockConfirm = false
        scope.launch {
         task {
          val current = session!!
          val peerId = active!!.peerId
          withContext(Dispatchers.IO) { FixerApi.blockUser(current.baseUrl,current.token,peerId) }
          blockedIds = blockedIds + peerId
          info = "User blocked. Messaging is disabled."
         }
        }
       }) { Text("Block") }
      },
      dismissButton = { TextButton(onClick = { showBlockConfirm = false }) { Text("Cancel") } }
     )
    }

    if (showReportDialog) {
     AlertDialog(
      onDismissRequest = { showReportDialog = false },
      title = { Text("Report ${active!!.peer}") },
      text = {
       Column {
        Text("Tell us why you are reporting this account.")
        OutlinedTextField(
         value = reportReason,
         onValueChange = { reportReason = it.take(500) },
         label = { Text("Reason") },
         maxLines = 4
        )
       }
      },
      confirmButton = {
       TextButton(
        enabled = reportReason.trim().length >= 3 && !busy,
        onClick = {
         val reason = reportReason.trim()
         showReportDialog = false
         scope.launch {
          task {
           val current = session!!
           val peerId = active!!.peerId
           withContext(Dispatchers.IO) {
            FixerApi.reportUser(current.baseUrl,current.token,peerId,reason)
           }
           info = "Report submitted. Thank you."
          }
         }
        }
       ) { Text("Submit report") }
      },
      dismissButton = {
       TextButton(onClick = { showReportDialog = false }) { Text("Cancel") }
      }
     )
    }

    if (error.isNotBlank()) {
     Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
    }

    Row(
     Modifier.fillMaxWidth().background(Color.White).padding(8.dp),
     verticalAlignment = Alignment.CenterVertically
    ) {
     OutlinedTextField(
      value = draft,
      onValueChange = { draft = it.take(10000) },
      modifier = Modifier.weight(1f),
      placeholder = { Text("Message…") },
      maxLines = 4,
      enabled = !isPeerBlocked
     )
     Spacer(Modifier.width(8.dp))
     Button(
      onClick = {
       val body = draft.trim()
       if (body.isNotEmpty()) {
        scope.launch {
         task {
          val current=session!!
          val conversation=active!!
          val clientId=UUID.randomUUID().toString().replace("-","")
          withContext(Dispatchers.IO) {
           FixerOutbox(ctx).use { it.enqueue(current.userId,conversation.id,body,clientId) }
          }
          messages=messages+FixerMessage("local:"+clientId,current.userId,body,false,null,null,true)
          FixerOutboxScheduler.enqueue(ctx)
          draft = ""
         }
        }
       }
      },
      enabled = !busy && !isPeerBlocked && draft.isNotBlank()
     ) { Text("Send") }
    }
   }
  }

     if(settingsDialog.isNotBlank()){
    val section=settingsDialog
    AlertDialog(
     onDismissRequest={settingsDialog=""},
     title={Text(section,fontWeight=FontWeight.Bold)},
     text={
      when(section){
       "Change password" -> Column {
        OutlinedTextField(currentPasswordInput,{currentPasswordInput=it.take(128)},Modifier.fillMaxWidth(),label={Text("Current password")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(newPasswordInput,{newPasswordInput=it.take(128)},Modifier.fillMaxWidth(),label={Text("New password (10+ chars, letters, numbers, symbol)")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
        Text("Your current password is checked before the change is saved.",fontSize=11.sp,color=Muted)
       }
       "Privacy settings" -> Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Profile photo");Text("Show your photo on your public profile",fontSize=11.sp,color=Muted)};Switch(checked=privacySettings.profilePhotoVisible,onCheckedChange={privacySettings=privacySettings.copy(profilePhotoVisible=it)})}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("About");Text("Show your bio on your public profile",fontSize=11.sp,color=Muted)};Switch(checked=privacySettings.aboutVisible,onCheckedChange={privacySettings=privacySettings.copy(aboutVisible=it)})}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Read receipts");Text("Allow others to know when you have read messages",fontSize=11.sp,color=Muted)};Switch(checked=privacySettings.readReceiptsEnabled,onCheckedChange={privacySettings=privacySettings.copy(readReceiptsEnabled=it)})}
       }
       "Blocked accounts" -> Column {
        Text("Blocked accounts: "+blockedIds.size)
        if(blockedIds.isEmpty())Text("You have not blocked anyone.")
        else blockedIds.forEach { id ->
         Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
          Text("@"+(blockedNames[id] ?: "Unknown account"),Modifier.weight(1f),fontSize=13.sp)
          TextButton(enabled=!busy,onClick={
           scope.launch{task{
            val current=session!!
            withContext(Dispatchers.IO){FixerApi.unblockUser(current.baseUrl,current.token,id)}
            blockedIds=blockedIds-id
            blockedNames=blockedNames-id
            info="Account unblocked."
           }}
          }){Text("Unblock")}
         }
        }
        Text("Unblock only the accounts you choose.",fontSize=11.sp,color=Muted)
       }
       "Account recovery" -> Text("Your recovery key is shown only after account creation or a successful password reset. Keep it somewhere safe. If you lose access, use Forgot Password on the sign-in screen with your recovery key. FIXER does not display your existing recovery key in your profile.")
       "Notifications" -> Column {
        Text(if(Build.VERSION.SDK_INT>=33) "Grant notification permission here. You can also manage it in Android Settings." else "Notification permission is managed by your device.")
        Spacer(Modifier.height(8.dp))
        Text(if(com.google.firebase.FirebaseApp.getApps(ctx).isNotEmpty()) "Firebase app configuration is present in this build. Actual push delivery also requires valid server-side Firebase credentials." else "Firebase is not configured in this build. Push notifications will not arrive until Firebase configuration is added.",fontSize=12.sp,color=Muted)
       }
       "Chat appearance" -> Column {
        Text("Choose the default theme for new and uncustomized chats.")
        listOf("Classic","Love","Ocean","Forest","Midnight").forEach { theme ->
         TextButton(onClick={FixerSessionStore.saveDefaultChatTheme(ctx,theme);chatThemes["default"]=theme;settingsDialog="";info="Default chat theme updated."}) { Text((if(FixerSessionStore.defaultChatTheme(ctx)==theme)"✓ " else "")+theme) }
        }
       }
       "Storage and data" -> Text("Messages and reactions expire after 20 days. Account details and password hashes are retained. Offline outgoing messages are encrypted on this device and expire after the same retention period.")
       else -> Text("For help with FIXER, contact shivaprojects00@gmail.com. Never share your password or recovery key with anyone.")
      }
     },
     confirmButton={
      TextButton(onClick={
       when(section){
        "Change password" -> {
         scope.launch{task{
          if(!isValidFixerPassword(newPasswordInput))throw FixerApiException("New password must be at least 10 characters and include letters, numbers and a symbol.")
          val current=session!!
          withContext(Dispatchers.IO){FixerApi.changePassword(current.baseUrl,current.token,currentPasswordInput,newPasswordInput)}
          currentPasswordInput="";newPasswordInput="";settingsDialog="";info="Password changed successfully."
         }}
        }
        "Privacy settings" -> {scope.launch{task{val current=session!!;privacySettings=withContext(Dispatchers.IO){FixerApi.updatePrivacySettings(current.baseUrl,current.token,privacySettings)};settingsDialog="";info="Privacy settings saved."}}}
        "Blocked accounts" -> {
         if(blockedIds.isEmpty())settingsDialog="" else scope.launch{task{
          val current=session!!
          blockedIds.toList().forEach{id->withContext(Dispatchers.IO){FixerApi.unblockUser(current.baseUrl,current.token,id)}}
          blockedNames=emptyMap()
          blockedIds=emptySet();settingsDialog="";info="All blocked accounts were unblocked."
         }}
        }
        "Notifications" -> {if(Build.VERSION.SDK_INT>=33)notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);settingsDialog=""}
        else -> settingsDialog=""
       }
      },enabled=section!="Change password"||(currentPasswordInput.isNotBlank()&&newPasswordInput.isNotBlank()&&!busy)){Text(if(section=="Blocked accounts"&&blockedIds.isNotEmpty())"Unblock all" else if(section=="Change password")"Update password" else "Done")}
     }
    )
   }
   if(selectedPeer!=null){val peer=selectedPeer!!
    AlertDialog(onDismissRequest={selectedPeer=null},
     title={Row(verticalAlignment=Alignment.CenterVertically){ProfileAvatar(peer.photoData,peer.username,52);Spacer(Modifier.width(10.dp));Column{Text(peer.displayName.ifBlank{peer.username},fontWeight=FontWeight.Bold);Text("@"+peer.username,color=Muted,fontSize=12.sp)}}},
     text={Text(peer.bio.ifBlank{"No bio added yet."})},
     confirmButton={TextButton(onClick={selectedPeer=null;scope.launch{task{publicProfile=withContext(Dispatchers.IO){FixerApi.publicProfile(session!!.baseUrl,session!!.token,peer.username)}}}}){Text("View profile")}},
     dismissButton={TextButton(onClick={selectedPeer=null;scope.launch{task{val current=session!!;val id=withContext(Dispatchers.IO){FixerApi.openConversation(current.baseUrl,current.token,peer.username)};active=FixerConversation(id,peer.username,"",peer.id);refreshMessages(current,active!!)}}}){Text("Message")}}
    )
   }
   if(publicProfile!=null){val profile=publicProfile!!
    AlertDialog(onDismissRequest={publicProfile=null},
     title={Row(verticalAlignment=Alignment.CenterVertically){ProfileAvatar(profile.photoData,profile.username,64);Spacer(Modifier.width(12.dp));Column{Text(profile.displayName.ifBlank{profile.username},fontWeight=FontWeight.Bold);Text("@"+profile.username,color=Muted,fontSize=12.sp)}}},
     text={Text(profile.bio.ifBlank{"No bio added yet."})},
     confirmButton={TextButton(onClick={scope.launch{task{val current=session!!;val id=withContext(Dispatchers.IO){FixerApi.openConversation(current.baseUrl,current.token,profile.username)};active=FixerConversation(id,profile.username,"",profile.id);refreshMessages(current,active!!);publicProfile=null}}}){Text("Message")}},
     dismissButton={TextButton(onClick={publicProfile=null}){Text("Close")}}
    )
   }
   if(showAccountSwitcher){
   val accounts=FixerSessionStore.savedAccounts(ctx).filter{it!=session?.username}
   AlertDialog(
    onDismissRequest={showAccountSwitcher=false},
    title={Text("Switch account")},
    text={Column{if(accounts.isEmpty())Text("No other saved accounts on this device.") else accounts.forEach{account->TextButton(onClick={
     val restored=FixerSessionStore.activate(ctx,account)
     if(restored!=null){session=restored;myId=restored.userId;active=null;messages=emptyList();inbox=emptyList();inboxLoaded=false;archivedMode=false;results=emptyList();error="";info=""}
     showAccountSwitcher=false
    }){Text("@"+account)} }}},
    confirmButton={TextButton(onClick={showAccountSwitcher=false}){Text("Close")}},
    dismissButton={TextButton(onClick={showAccountSwitcher=false;session=null;sessionUnlocked=true;active=null;error="";info=""}){Text("Add account")}}
   )
  }
  if (recoveryKey.isNotBlank()) {
   AlertDialog(
    onDismissRequest = {},
    title = { Text("Your one-time recovery key") },
    text = { SelectionContainer { Text("Save this key safely. It cannot be shown again.\n\n"+recoveryKey, fontWeight = FontWeight.SemiBold) } },
    confirmButton = {
     Row {
      TextButton(onClick = { clipboard.setText(AnnotatedString(recoveryKey)) }) { Text("Copy key") }
      TextButton(onClick = { recoveryKey = "" }) { Text("I saved it") }
     }
    }
   )
  }
 }
}
