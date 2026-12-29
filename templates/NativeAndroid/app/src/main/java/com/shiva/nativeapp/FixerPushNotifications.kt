package com.shiva.nativeapp

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

object FixerPushNotifications {
    fun syncToken(context: Context, session: FixerSession) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        val token = Tasks.await(FirebaseMessaging.getInstance().token, 20, TimeUnit.SECONDS)
        FixerApi.savePushToken(session.baseUrl, session.token, token)
        context.getSharedPreferences("fixer_push", Context.MODE_PRIVATE).edit()
            .putString("fcm_token", token).apply()
    }
}
