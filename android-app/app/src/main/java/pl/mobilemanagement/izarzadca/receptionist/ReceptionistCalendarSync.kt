package pl.mobilemanagement.izarzadca.receptionist

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.util.TimeZone

/**
 * Native device-calendar bridge matching iOS EventKit sync.
 * Uses the writable default calendar on the device (Google, Outlook, Samsung, etc.).
 */
object ReceptionistCalendarSync {
    private const val PREFS = "serviceapp_receptionist_prefs"
    private const val SYNCED_IDS = "device_calendar_synced_booking_ids"

    fun hasPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Inserts confirmed, not-yet-synced bookings. Returns the number newly inserted. */
    fun syncBookings(
        context: Context,
        bookings: List<ReceptionistApi.BookingRecord>,
        durationMinutes: Int,
        startMillis: (String) -> Long?
    ): Int {
        if (!hasPermissions(context)) return 0
        val resolver = context.contentResolver
        val calendarId = try {
            val projection = arrayOf(CalendarContract.Calendars._ID)
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.VISIBLE}=1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL}>=?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        } catch (_: SecurityException) {
            null
        } ?: return 0

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val synced = prefs.getStringSet(SYNCED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        var inserted = 0
        for (booking in bookings) {
            val id = booking.id.trim()
            if (id.isEmpty() || id in synced || booking.status.equals("cancelled", true)) continue
            val start = startMillis(booking.startsAt) ?: continue
            val notes = listOfNotNull(
                booking.callerPhone.takeIf { it.isNotBlank() },
                booking.callerEmail?.takeIf { it.isNotBlank() },
                booking.notes?.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, "ServiceApp: ${booking.callerName.ifBlank { "AI Receptionist" }}")
                put(CalendarContract.Events.DESCRIPTION, notes)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, start + maxOf(15, durationMinutes) * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 0)
            }
            try {
                if (resolver.insert(CalendarContract.Events.CONTENT_URI, values) != null) {
                    synced.add(id)
                    inserted++
                }
            } catch (_: SecurityException) {
                break
            } catch (_: Exception) {
                // A single invalid calendar provider entry must not block other bookings.
            }
        }
        if (inserted > 0) prefs.edit().putStringSet(SYNCED_IDS, synced).apply()
        return inserted
    }
}
