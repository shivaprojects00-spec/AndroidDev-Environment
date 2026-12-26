package com.shiva.nativeapp

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID
import java.util.concurrent.TimeUnit

data class FixerPendingMessage(
    val clientMessageId: String,
    val userId: String,
    val conversationId: String,
    val body: String,
    val createdAt: Long,
    val failureReason: String? = null
)

class FixerOutbox(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "fixer_outbox.db",
    null,
    3
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE pending_messages (" +
                "client_message_id TEXT PRIMARY KEY, " +
                "user_id TEXT NOT NULL, " +
                "conversation_id TEXT NOT NULL, " +
                "body TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL, " +
                "failure_reason TEXT)"
        )
        db.execSQL("CREATE INDEX ix_pending_conversation ON pending_messages(user_id, conversation_id, created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE pending_messages ADD COLUMN user_id TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE pending_messages ADD COLUMN failure_reason TEXT")
        }
    }

    fun enqueue(userId: String, conversationId: String, body: String, clientMessageId: String = UUID.randomUUID().toString().replace("-", "")): String {
        val values = ContentValues().apply {
            put("client_message_id", clientMessageId)
            put("user_id", userId)
            put("conversation_id", conversationId)
            put("body", FixerSessionStore.encryptLocal(body))
            put("created_at", System.currentTimeMillis())
            putNull("failure_reason")
        }
        writableDatabase.insertWithOnConflict("pending_messages", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        return clientMessageId
    }

    fun pending(userId: String, conversationId: String? = null): List<FixerPendingMessage> {
        // Purge stale unsent items before either the UI or retry worker can read the queue.
        // The local encrypted retry queue follows the same 20-day rolling retention.
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(20)
        writableDatabase.delete("pending_messages", "created_at <= ?", arrayOf(cutoff.toString()))
        val db = readableDatabase
        val cursor = if (conversationId == null) {
            db.query("pending_messages", null, "user_id = ?", arrayOf(userId), null, null, "created_at ASC")
        } else {
            db.query("pending_messages", null, "user_id = ? AND conversation_id = ?", arrayOf(userId, conversationId), null, null, "created_at ASC")
        }
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    add(
                        FixerPendingMessage(
                            it.getString(it.getColumnIndexOrThrow("client_message_id")),
                            it.getString(it.getColumnIndexOrThrow("user_id")),
                            it.getString(it.getColumnIndexOrThrow("conversation_id")),
                            FixerSessionStore.decryptLocal(it.getString(it.getColumnIndexOrThrow("body"))),
                            it.getLong(it.getColumnIndexOrThrow("created_at")),
                            it.getString(it.getColumnIndexOrThrow("failure_reason"))
                        )
                    )
                }
            }
        }
    }

    fun markFailed(clientMessageId: String, reason: String) {
        val values = ContentValues().apply { put("failure_reason", reason.take(160)) }
        writableDatabase.update("pending_messages", values, "client_message_id = ?", arrayOf(clientMessageId))
    }

    fun clearFailure(clientMessageId: String) {
        val values = ContentValues().apply { putNull("failure_reason") }
        writableDatabase.update("pending_messages", values, "client_message_id = ?", arrayOf(clientMessageId))
    }

    fun remove(clientMessageId: String) {
        writableDatabase.delete("pending_messages", "client_message_id = ?", arrayOf(clientMessageId))
    }
}
