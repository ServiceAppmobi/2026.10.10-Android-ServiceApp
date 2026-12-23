package pl.mobilemanagement.izarzadca

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import pl.mobilemanagement.izarzadca.tabs.MainActivity
import pl.mobilemanagement.izarzadca.common.notification.NotificationTextSanitizer
import java.util.Locale
import javax.inject.Inject

/**
 * ServiceApp notification delivery.
 *
 * Keeps the existing FCM registration contract and mirrors the iOS notification
 * categories, foreground banner event, deduplication and tap payload routing.
 */
class MyFirebaseMessagingService : FirebaseMessagingService() {

    @Inject lateinit var notificationRegisterService: pl.mobilemanagement.izarzadca.common.notification.api.NotificationRegisterService

    override fun onCreate() {
        super.onCreate()
        App.component.inject(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val payload = HashMap<String, String>()
        payload.putAll(message.data)
        message.messageId?.let { if (!payload.containsKey("messageId")) payload["messageId"] = it }

        val rawTitle = message.notification?.title
            ?: first(payload, "title", "Title")
        val rawBody = message.notification?.body
            ?: first(payload, "body", "message", "Body", "Message")

        val type = normalizedType(payload)
        if (type == "arrival_wakeup") return
        val fallbackTypes = setOf("geofence_arrival", "arrival", "geofence_demand", "demand",
            "promotionreminder", "promotion_reminder", "savedsearchavailable", "saved_search_available",
            "servicepromotion", "service_promotion", "partner_proximity", "partner_nearby",
            "newenquiry", "new_enquiry", "orderaccepted", "order_accepted", "ordercompleted",
            "order_completed", "orderexpired", "order_expired", "servicecalendarreminder",
            "calendar_reminder", "whatsappinvite", "whatsapp_invite")
        if (rawTitle.isBlank() && rawBody.isBlank() && type !in fallbackTypes) return
        if (!shouldPresent(payload, type)) return

        val resolved = resolveContent(payload, type, rawTitle, rawBody)
        val safeTitle = NotificationTextSanitizer.withoutBrand(resolved.first)
            .ifBlank { getString(R.string.notif_channel_orders) }
        val safeBody = NotificationTextSanitizer.withoutBrand(resolved.second)
        if (safeTitle.isBlank() && safeBody.isBlank()) return

        val notificationId = stableNotificationId(payload, type)
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ALERT, payload["alert"] ?: payload["Alert"])
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_NOTIFICATION_PAYLOAD, payload)
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(this, notificationId, tapIntent, pendingFlags)

        val channelId = channelFor(type)
        ensureChannels()
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(safeTitle)
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setColor(ContextCompat.getColor(this, R.color.main))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setGroup(NOTIFICATION_GROUP)
            .setOnlyAlertOnce(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

        try {
            NotificationManagerCompat.from(this).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Android 13+ notification permission may still be awaiting the user's decision.
        }

        // iOS displays the matching Premium Blue banner while the app is active.
        val foreground = Intent(ACTION_IN_APP_NOTIFICATION).setPackage(packageName).apply {
            putExtra(EXTRA_TITLE, safeTitle)
            putExtra(EXTRA_BODY, safeBody)
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_NOTIFICATION_PAYLOAD, payload)
        }
        sendBroadcast(foreground)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // Re-register refreshed FCM tokens using the existing backend contract.
        val sessionToken = getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getString("token", null)
        if (!sessionToken.isNullOrBlank() && sessionToken != "null" && ::notificationRegisterService.isInitialized) {
            notificationRegisterService.register(true, null)
        }
    }

    private fun shouldPresent(data: Map<String, String>, type: String): Boolean {
        val prefs = getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val isInvite = type == "whatsappinvite" || type == "whatsapp_invite"
        val token = prefs.getString("token", null)
        if (!isInvite && (token.isNullOrBlank() || token == "null")) return false

        val accountType = prefs.getString("account_type", "") ?: ""
        val providerOnly = type in setOf(
            "geofence_demand", "demand", "newenquiry", "new_enquiry",
            "promotionreminder", "promotion_reminder"
        )
        if (providerOnly && !accountType.contains(PROVIDER_ID)) return false

        val messageId = first(data, "messageId", "notificationId", "gcm.message_id")
        val orderId = first(data, "orderId", "serviceRequestId", "id", "OrderId")
        val stage = first(data, "stage", "radiusMeters", "distanceMeters", "Stage").lowercase(Locale.ROOT)
        val arrival = type == "geofence_arrival" || type == "arrival"
        val seen = prefs.getStringSet(KEY_SEEN, emptySet())?.toMutableSet() ?: mutableSetOf()

        if (arrival && orderId.isNotBlank()) {
            val is200 = stage == "200" || stage.contains("200m") || stage == "arrived"
            val is2000 = stage == "2000" || stage.contains("2000") || stage.contains("approaching")
            val shown200 = prefs.getStringSet(KEY_ARRIVAL_200, emptySet()) ?: emptySet()
            if (is2000 && orderId in shown200) return false
            val key = "arrival_${orderId}_${if (is200) "200" else if (is2000) "2000" else stage}"
            if (!seen.add(key)) return false
            if (is200) {
                val updated = shown200.toMutableSet().apply { add(orderId) }.toList().takeLast(80).toSet()
                prefs.edit().putStringSet(KEY_ARRIVAL_200, updated).apply()
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(stableId("arrival_${orderId}_2000"))
            }
        }
        if (messageId.isNotBlank() && !seen.add("msg_$messageId")) return false
        prefs.edit().putStringSet(KEY_SEEN, seen.toList().takeLast(120).toSet()).apply()
        return true
    }

    private fun resolveContent(
        data: Map<String, String>,
        type: String,
        suppliedTitle: String,
        suppliedBody: String
    ): Pair<String, String> {
        val title = suppliedTitle.ifBlank {
            when (type) {
                "geofence_arrival", "arrival" -> {
                    val stage = first(data, "stage", "radiusMeters", "distanceMeters", "Stage").lowercase(Locale.ROOT)
                    val is200 = stage == "200" || stage.contains("200m") || stage == "arrived"
                    getString(if (is200) R.string.notif_arrival_200_title else R.string.notif_arrival_2000_title)
                }
                "geofence_demand", "demand" -> getString(R.string.notif_demand_title)
                "servicepromotion", "service_promotion", "partner_proximity", "partner_nearby" -> getString(R.string.notif_promo_title)
                "promotionreminder", "promotion_reminder" -> getString(R.string.notif_promo_reminder_title)
                "savedsearchavailable", "saved_search_available" -> getString(R.string.notif_saved_search_title)
                "newenquiry", "new_enquiry" -> getString(R.string.notif_new_enquiry_title)
                "orderaccepted", "order_accepted" -> getString(R.string.notif_order_accepted_title)
                "ordercompleted", "order_completed" -> getString(R.string.notif_order_completed_title)
                "orderexpired", "order_expired" -> getString(R.string.notif_order_expired_title)
                "servicecalendarreminder", "calendar_reminder" -> getString(R.string.notif_calendar_title)
                "whatsappinvite", "whatsapp_invite" -> getString(R.string.notif_whatsapp_title)
                else -> getString(R.string.app_name)
            }
        }
        val body = suppliedBody.ifBlank {
            when (type) {
                "geofence_arrival", "arrival" -> {
                    val stage = first(data, "stage", "radiusMeters", "distanceMeters", "Stage").lowercase(Locale.ROOT)
                    val is200 = stage == "200" || stage.contains("200m") || stage == "arrived"
                    getString(if (is200) R.string.notif_arrival_200_body else R.string.notif_arrival_2000_body)
                }
                "geofence_demand", "demand" -> getString(R.string.notif_demand_body, first(data, "openRequestsCount", "count", "requestsCount").ifBlank { "1+" })
                "promotionreminder", "promotion_reminder" -> getString(R.string.notif_promo_reminder_body)
                "savedsearchavailable", "saved_search_available" -> {
                    val serviceName = first(data, "serviceName", "service", "ServiceName")
                    if (serviceName.isBlank()) getString(R.string.notif_saved_search_title)
                    else getString(R.string.notif_saved_search_body, serviceName)
                }
                else -> ""
            }
        }
        return title to body
    }

    private fun normalizedType(data: Map<String, String>): String =
        first(data, "type", "Type", "notificationType", "NotificationType", "eventType", "action")
            .trim().lowercase(Locale.ROOT)

    private fun first(data: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val value = data[key]
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    private fun channelFor(type: String): String = when (type) {
        "geofence_arrival", "arrival", "arrival_wakeup" -> CHANNEL_ARRIVAL
        "geofence_demand", "demand" -> CHANNEL_DEMAND
        "servicepromotion", "service_promotion", "partner_proximity", "partner_nearby", "promotionreminder", "promotion_reminder" -> CHANNEL_PROMOTIONS
        "savedsearchavailable", "saved_search_available" -> CHANNEL_SAVED_SEARCH
        "newenquiry", "new_enquiry", "orderaccepted", "order_accepted",
        "ordercompleted", "order_completed", "orderexpired", "order_expired" -> CHANNEL_ORDERS
        "servicecalendarreminder", "calendar_reminder" -> CHANNEL_CALENDAR
        "whatsappinvite", "whatsapp_invite" -> CHANNEL_SOCIAL
        else -> DEFAULT_CHANNEL_ID
    }

    private fun stableNotificationId(data: Map<String, String>, type: String): Int {
        val orderId = first(data, "orderId", "serviceRequestId", "id", "OrderId")
        val stage = first(data, "stage", "radiusMeters", "distanceMeters", "Stage")
        val key = if ((type == "geofence_arrival" || type == "arrival") && orderId.isNotBlank()) {
            val is200 = stage == "200" || stage.contains("200m", true) || stage.equals("arrived", true)
            "arrival_${orderId}_${if (is200) "200" else "2000"}"
        } else {
            first(data, "messageId", "notificationId", "gcm.message_id").ifBlank { "$type:${data.hashCode()}" }
        }
        return stableId(key)
    }

    private fun stableId(value: String): Int = value.hashCode().let { if (it == 0) 1 else it }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_ARRIVAL, getString(R.string.notif_channel_arrival), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_DEMAND, getString(R.string.notif_channel_demand), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_ORDERS, getString(R.string.notif_channel_orders), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_PROMOTIONS, getString(R.string.notif_channel_promotions), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_SAVED_SEARCH, getString(R.string.notif_channel_saved_search), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_CALENDAR, getString(R.string.notif_channel_calendar), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_SOCIAL, getString(R.string.notif_channel_social), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(DEFAULT_CHANNEL_ID, DEFAULT_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
        )
        channels.forEach { channel ->
            channel.enableVibration(true)
            channel.enableLights(true)
            channel.lightColor = 0xFF3F9CFF.toInt()
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ALERT = "alert"
        const val ACTION_IN_APP_NOTIFICATION = "pl.mobilemanagement.izarzadca.ACTION_IN_APP_NOTIFICATION"
        const val EXTRA_TITLE = "serviceapp.notification.title"
        const val EXTRA_BODY = "serviceapp.notification.body"
        const val EXTRA_NOTIFICATION_TYPE = "serviceapp.notification.type"
        const val EXTRA_NOTIFICATION_ID = "serviceapp.notification.id"
        const val EXTRA_NOTIFICATION_PAYLOAD = "serviceapp.notification.payload"

        private const val PREFERENCES_NAME = "izarzadca_preference"
        private const val PROVIDER_ID = "100000006"
        private const val KEY_SEEN = "serviceapp_seen_notification_ids"
        private const val KEY_ARRIVAL_200 = "serviceapp_arrival_200_shown"
        private const val NOTIFICATION_GROUP = "serviceapp_notifications"
        private const val DEFAULT_CHANNEL_ID = "default_channel"
        private const val DEFAULT_CHANNEL_NAME = "notifications"
        private const val CHANNEL_ARRIVAL = "serviceapp_arrival"
        private const val CHANNEL_DEMAND = "serviceapp_demand"
        private const val CHANNEL_ORDERS = "serviceapp_orders"
        private const val CHANNEL_PROMOTIONS = "serviceapp_promotions"
        private const val CHANNEL_SAVED_SEARCH = "serviceapp_saved_search"
        private const val CHANNEL_CALENDAR = "serviceapp_calendar"
        private const val CHANNEL_SOCIAL = "serviceapp_social"

        @JvmStatic
        fun clearSessionNotificationState(context: Context) {
            NotificationManagerCompat.from(context).cancelAll()
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit()
                .remove(KEY_SEEN)
                .remove(KEY_ARRIVAL_200)
                .apply()
        }

        @JvmStatic
        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channels = listOf(
                NotificationChannel(CHANNEL_ARRIVAL, context.getString(R.string.notif_channel_arrival), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_DEMAND, context.getString(R.string.notif_channel_demand), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_ORDERS, context.getString(R.string.notif_channel_orders), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_PROMOTIONS, context.getString(R.string.notif_channel_promotions), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_SAVED_SEARCH, context.getString(R.string.notif_channel_saved_search), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_CALENDAR, context.getString(R.string.notif_channel_calendar), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_SOCIAL, context.getString(R.string.notif_channel_social), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(DEFAULT_CHANNEL_ID, DEFAULT_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
            )
            channels.forEach { channel ->
                channel.enableVibration(true)
                channel.enableLights(true)
                channel.lightColor = 0xFF3F9CFF.toInt()
                manager.createNotificationChannel(channel)
            }
        }
    }
}
