package net.muhku.vankilapako.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.edit
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import net.muhku.vankilapako.BuildConfig
import net.muhku.vankilapako.R
import net.muhku.vankilapako.game.PushChoice
import net.muhku.vankilapako.game.PushChoiceStore
import net.muhku.vankilapako.game.PushPhone

const val CHANNEL = "news"

class FirebasePhone(private val context: Context) : PushPhone {
    override val available = BuildConfig.FIREBASE_APP_ID.isNotEmpty()

    override fun isAllowed(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(CHANNEL)
        return manager.areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE
    }

    override suspend fun address(): String = withTimeoutOrNull(10_000) {
        suspendCancellableCoroutine { waiting ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { waiting.resume(it) }
                .addOnFailureListener { waiting.resumeWithException(it) }
        }
    } ?: throw IOException("Google didn't answer")

    companion object {
        /** Must run whenever the app's process starts, also when a message starts it. */
        fun setUp(context: Context) {
            if (BuildConfig.FIREBASE_APP_ID.isEmpty()) return
            val options = FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(context, options)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.notifications), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }
}

class PreferencesPushChoice(context: Context) : PushChoiceStore {
    private val preferences = context.getSharedPreferences("push", Context.MODE_PRIVATE)

    // Stored as fixed words, because minifying may rename the enum's.
    override var choice: PushChoice
        get() = when (preferences.getString("choice", null)) {
            "on" -> PushChoice.ON
            "off" -> PushChoice.OFF
            else -> PushChoice.UNASKED
        }
        set(value) = preferences.edit {
            when (value) {
                PushChoice.ON -> putString("choice", "on")
                PushChoice.OFF -> putString("choice", "off")
                PushChoice.UNASKED -> remove("choice")
            }
        }
}
