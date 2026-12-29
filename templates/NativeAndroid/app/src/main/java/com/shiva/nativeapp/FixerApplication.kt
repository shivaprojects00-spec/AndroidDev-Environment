package com.shiva.nativeapp

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

class FixerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val apiKey = BuildConfig.FIXER_FIREBASE_API_KEY
        val appId = BuildConfig.FIXER_FIREBASE_APP_ID
        val projectId = BuildConfig.FIXER_FIREBASE_PROJECT_ID
        val senderId = BuildConfig.FIXER_FIREBASE_SENDER_ID
        if (apiKey.isNotBlank() && appId.isNotBlank() && projectId.isNotBlank() && senderId.isNotBlank()) {
            val options = FirebaseOptions.Builder()
                .setApiKey(apiKey)
                .setApplicationId(appId)
                .setProjectId(projectId)
                .setGcmSenderId(senderId)
                .build()
            if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this, options)
        }
    }
}
