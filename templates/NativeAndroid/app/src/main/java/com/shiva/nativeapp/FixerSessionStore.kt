package com.shiva.nativeapp
import android.content.Context
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
data class FixerSession(val baseUrl:String,val username:String,val userId:String,val token:String)
object FixerSessionStore {
 private const val PREFS="fixer_session";private const val ALIAS="fixer_session_key"
 private fun key():SecretKey{
  val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
  val gen=KeyGenerator.getInstance("AES","AndroidKeyStore")
  gen.init(android.security.keystore.KeyGenParameterSpec.Builder(ALIAS,android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
  return gen.generateKey()
 }
 private fun encrypt(v:String):String{val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());return Base64.encodeToString(c.iv+c.doFinal(v.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)}
 private fun decrypt(v:String):String{val a=Base64.decode(v,Base64.NO_WRAP);val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,a.copyOfRange(0,12)));return String(c.doFinal(a.copyOfRange(12,a.size)),Charsets.UTF_8)}
 fun load(ctx:Context):FixerSession?{val p=ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE);val v=p.getString("token",null)?:return null;return try{FixerSession(p.getString("base","").orEmpty(),p.getString("user","").orEmpty(),p.getString("user_id","").orEmpty(),decrypt(v))}catch(_:Exception){clear(ctx);null}}
 fun save(ctx:Context,b:String,u:String,id:String,t:String){ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("base",b.trim().trimEnd('/')).putString("user",u).putString("user_id",id).putString("token",encrypt(t)).apply()}
 fun lastBaseUrl(ctx:Context):String=ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString("base","").orEmpty()
 fun encryptLocal(value:String):String=encrypt(value)
 fun decryptLocal(value:String):String=decrypt(value)
 fun defaultChatTheme(ctx:Context):String=ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString("default_chat_theme","Classic").orEmpty().ifBlank{"Classic"}
 fun saveDefaultChatTheme(ctx:Context,theme:String){ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("default_chat_theme",theme).apply()}
 fun chatTheme(ctx:Context,conversationId:String,defaultTheme:String="Classic"):String=ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString("theme_"+conversationId,defaultTheme).orEmpty().ifBlank{defaultTheme}
 fun saveChatTheme(ctx:Context,conversationId:String,theme:String){ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("theme_"+conversationId,theme).apply()}
 fun clear(ctx:Context){ctx.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove("token").remove("user").remove("user_id").apply()}
}
