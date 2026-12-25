package pl.mobilemanagement.izarzadca

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import pl.mobilemanagement.izarzadca.tabs.MainActivity
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi
import java.util.Locale

/**
 * Displays both notification-payload and data-only FCM messages.
 * Data keys are preserved on the tap intent so MainActivity can route the user
 * to the relevant ServiceApp area.
 */
class MyFirebaseMessagingService : FirebaseMessagingService() {

    private fun notificationTextWithoutBrand(value: String): String =
        value.replace(Regex("(?i)\\bServiceApp\\b"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim { it.isWhitespace() || it in "•·—–:-|" }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val data = message.data
        val title = message.notification?.title
            ?: data["title"]
            ?: data["Title"]
            ?: ""
        val body = message.notification?.body
            ?: data["body"]
            ?: data["message"]
            ?: data["alert"]
            ?: data["Message"]
            ?: return
        val actionKey = data.keys.firstOrNull { key ->
            key.equals("ProviderServicePending", true) ||
                key.equals("ClientServiceAccepted", true) ||
                key.equals("ProviderServiceClosed", true) ||
                key.equals("ProviderServiceRating", true) ||
                key.equals("ServicePromotion", true)
        }
        val type = (data["type"] ?: data["Type"] ?: data["notificationType"]
            ?: data["NotificationType"] ?: data["eventType"] ?: actionKey ?: "").trim()
        val actionIdentifier = actionKey?.let { data[it] }

        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(ALERT, data[ALERT])
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            actionIdentifier?.let { putExtra(EXTRA_NOTIFICATION_ID, it) }
            data.forEach { (key, value) -> putExtra("notification_data_$key", value) }
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(
            this,
            (message.messageId ?: data.hashCode().toString()).hashCode(),
            intent,
            flags
        )

        val channelId = channelFor(type)
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(notificationTextWithoutBrand(title))
            .setContentText(notificationTextWithoutBrand(body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationTextWithoutBrand(body)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val notificationId = message.messageId?.hashCode()
            ?: (type + body + data.hashCode()).hashCode()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(notificationId, notification)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // FCM can rotate tokens while the app is in the background. Re-register
        // immediately for an authenticated user instead of waiting for MainActivity.
        try {
            val component = App.component
            if (component != null && component.provideTokenDataSource().hasToken()) {
                component.provideNotificationRegisterService().registerFromTokenRefresh()
            }
            // AI Receptionist has its own tenant-scoped push subscription
            // in addition to the app-wide device registration.
            ReceptionistApi.registerCurrentFcmToken(applicationContext)
        } catch (error: Exception) {
            // A later authenticated app start will retry registration.
            android.util.Log.e("ServiceAppFCM", "Unable to register refreshed FCM token", error)
        }
    }

    private fun channelFor(type: String): String {
        val normalized = type.lowercase(Locale.US)
        return when {
            normalized.contains("receptionist") || normalized.contains("missed_call") -> RECEPTIONIST_CHANNEL_ID
            normalized.contains("promotion") || normalized.contains("partner") -> PROMOTIONS_CHANNEL_ID
            normalized.contains("enquiry") || normalized.contains("savedsearch") || normalized.contains("saved_search") -> ENQUIRIES_CHANNEL_ID
            else -> ORDERS_CHANNEL_ID
        }
    }

    companion object {
        private const val DEFAULT_CHANNEL_ID = "default_channel"
        private const val DEFAULT_CHANNEL_NAME = "ServiceApp"
        private const val ORDERS_CHANNEL_ID = "serviceapp_orders"
        private const val ENQUIRIES_CHANNEL_ID = "serviceapp_enquiries"
        private const val PROMOTIONS_CHANNEL_ID = "serviceapp_promotions"
        private const val RECEPTIONIST_CHANNEL_ID = "serviceapp_receptionist"

        const val ALERT = "alert"
        const val EXTRA_NOTIFICATION_TYPE = "serviceapp_notification_type"
        const val EXTRA_NOTIFICATION_ID = "serviceapp_notification_id"

        @JvmStatic
        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                listOf(
                    NotificationChannel(DEFAULT_CHANNEL_ID, DEFAULT_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH),
                    NotificationChannel(ORDERS_CHANNEL_ID, context.getString(R.string.notification_channel_orders), NotificationManager.IMPORTANCE_HIGH),
                    NotificationChannel(ENQUIRIES_CHANNEL_ID, context.getString(R.string.notification_channel_enquiries), NotificationManager.IMPORTANCE_HIGH),
                    NotificationChannel(PROMOTIONS_CHANNEL_ID, context.getString(R.string.notification_channel_promotions), NotificationManager.IMPORTANCE_DEFAULT),
                    NotificationChannel(RECEPTIONIST_CHANNEL_ID, context.getString(R.string.notification_channel_receptionist), NotificationManager.IMPORTANCE_HIGH)
                ).forEach(manager::createNotificationChannel)
            }
        }
    }
}
