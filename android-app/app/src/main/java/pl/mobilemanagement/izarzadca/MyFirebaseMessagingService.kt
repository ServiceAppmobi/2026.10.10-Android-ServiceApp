package pl.mobilemanagement.izarzadca

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import pl.mobilemanagement.izarzadca.tabs.MainActivity


class MyFirebaseMessagingService : FirebaseMessagingService() {

    private fun notificationTextWithoutBrand(value: String?): String {
        return (value ?: "")
            .replace(Regex("(?i)\\bServiceApp\\b"), "")
            .trim { it.isWhitespace() || it in "•·—–:-|" }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val alert = message.data[ALERT]

        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(ALERT, alert)
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)

        message.notification?.let {
            val notification = NotificationCompat.Builder(this, DEFAULT_CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(notificationTextWithoutBrand(it.title).ifBlank { null })
                    .setContentText(notificationTextWithoutBrand(it.body).ifBlank { null })
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .build()

            val notificationId = message.messageId?.hashCode() ?: 1
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(notificationId, notification)
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
    }

    companion object {
        private const val TAG = "MyFirebaseMessagingServ"
        private const val DEFAULT_CHANNEL_ID = "default_channel"
        private const val DEFAULT_CHANNEL_NAME = "notifications"
        const val ALERT = "alert"

        @JvmStatic
        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(DEFAULT_CHANNEL_ID, DEFAULT_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
                (context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
            }
        }
    }

}