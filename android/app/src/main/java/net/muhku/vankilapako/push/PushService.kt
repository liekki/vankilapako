package net.muhku.vankilapako.push

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.muhku.vankilapako.BuildConfig
import net.muhku.vankilapako.MainActivity
import net.muhku.vankilapako.R
import net.muhku.vankilapako.game.ApiClient
import net.muhku.vankilapako.game.KeystoreTokenStore
import net.muhku.vankilapako.game.PushModel

/** Receives what the server sends. The server writes the texts. */
class PushService : FirebaseMessagingService() {
    @SuppressLint("MissingPermission") // Checked with isAllowed.
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.data["title"] ?: return
        val text = message.data["text"] ?: return
        if (gameOpen || !FirebasePhone(this).isAllowed()) return
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(message.data["quiet"] == "true")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // A new reminder replaces an old one, but every escape is news of its own.
        val tag = if (message.data["kind"] == "reminder") "reminder" else text
        NotificationManagerCompat.from(this).notify(tag, 0, notification)
    }

    /** Google gave this phone a new address. Runs in the background, where waiting is fine. */
    override fun onNewToken(token: String) {
        val model = PushModel(
            ApiClient(BuildConfig.BASE_URL), KeystoreTokenStore(applicationContext),
            FirebasePhone(applicationContext), PreferencesPushChoice(applicationContext),
        )
        runBlocking(Dispatchers.Default) { model.registerAgain() }
    }

    companion object {
        /** Nothing is shown while the game is on screen. */
        @Volatile var gameOpen = false
    }
}
