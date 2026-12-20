package pl.mobilemanagement.izarzadca.receptionist

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.TimeZone

/**
 * Native device-calendar bridge matching iOS EventKit sync.
 * Uses the writable default calendar on the device (Google, Outlook, Samsung, etc.).
 */
object ReceptionistCalendarSync {
    private const val PREFS = "serviceapp_receptionist_prefs"
    private const val SYNCED_IDS = "device_calendar_synced_booking_ids"
    private const val EVENT_URIS = "device_calendar_event_uris_json"

    fun hasPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /**
     * Inserts confirmed bookings and reconciles events already created by this
     * integration. Reschedules update the existing event; cancelled/unconfirmed
     * bookings remove it. Legacy IDs without a stored event URI are left alone
     * to avoid creating duplicates of events from older app versions.
     */
    @Synchronized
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
                CalendarContract.Calendars.VISIBLE + "=1 AND " +
                    CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">=?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                CalendarContract.Calendars.IS_PRIMARY + " DESC, " + CalendarContract.Calendars._ID + " ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        } catch (_: SecurityException) {
            null
        } ?: return 0

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legacySynced = prefs.getStringSet(SYNCED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val eventUris = try {
            JSONObject(prefs.getString(EVENT_URIS, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        var inserted = 0
        var changed = false

        for (booking in bookings) {
            val id = booking.id.trim()
            if (id.isEmpty()) continue
            val storedUri = eventUris.optString(id).takeIf { it.isNotBlank() && it != "null" }
            val confirmed = booking.status.equals("confirmed", true) ||
                booking.status.equals("booked", true) ||
                booking.status.equals("scheduled", true)

            if (!confirmed) {
                if (storedUri != null) {
                    val deletionSucceeded = try {
                        resolver.delete(Uri.parse(storedUri), null, null)
                        true
                    } catch (_: Exception) {
                        // Keep the URI so a later sync can retry the failed deletion.
                        false
                    }
                    if (deletionSucceeded) {
                        eventUris.remove(id)
                        legacySynced.remove(id)
                        changed = true
                    }
                }
                // A legacy ID without an event URI is retained so a later
                // reactivation cannot create a duplicate calendar entry.
                continue
            }

            val start = startMillis(booking.startsAt) ?: continue
            val notes = listOfNotNull(
                "ServiceAppBookingId:" + id,
                booking.callerPhone.takeIf { it.isNotBlank() },
                booking.callerEmail?.takeIf { it.isNotBlank() },
                booking.notes?.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, "ServiceApp: " + booking.callerName.ifBlank { "AI Receptionist" })
                put(CalendarContract.Events.DESCRIPTION, notes)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, start + maxOf(15, durationMinutes) * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 0)
            }

            if (storedUri != null) {
                try {
                    val updated = resolver.update(Uri.parse(storedUri), values, null, null)
                    if (updated > 0) {
                        changed = true
                        continue
                    }
                } catch (_: Exception) {
                    // A provider error does not mean the event was deleted.
                    // Preserve its URI and retry on the next sync rather than
                    // inserting a duplicate calendar event.
                    continue
                }
                // A zero-row update means the provider no longer has this event;
                // only then is it safe to discard the mapping and recreate it.
                eventUris.remove(id)
                legacySynced.remove(id)
                changed = true
            } else if (id in legacySynced) {
                // Older versions stored only IDs, not event URIs; do not duplicate.
                continue
            }

            try {
                val created = resolver.insert(CalendarContract.Events.CONTENT_URI, values)
                if (created != null) {
                    eventUris.put(id, created.toString())
                    legacySynced.add(id)
                    inserted++
                    changed = true
                }
            } catch (_: SecurityException) {
                break
            } catch (_: Exception) {
                // A single invalid calendar provider entry must not block other bookings.
            }
        }

        if (changed) {
            prefs.edit()
                .putString(EVENT_URIS, eventUris.toString())
                .putStringSet(SYNCED_IDS, legacySynced)
                .apply()
        }
        return inserted
    }
}
