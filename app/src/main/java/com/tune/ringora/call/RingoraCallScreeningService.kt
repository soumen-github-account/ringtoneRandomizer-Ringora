package com.tune.ringora.call

import android.net.Uri
import android.telecom.Call
import android.telecom.CallScreeningService
import android.provider.ContactsContract
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.Manifest
import android.telephony.PhoneNumberUtils
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Experimental Phase 7 integration.
 * Does not replace the user's default Phone app. It uses Android's user-selected
 * call-screening role to receive incoming-call details before the call is presented.
 * All audio files must be pre-registered by Ringora before a call arrives.
 */
class RingoraCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        try {
            if (callDetails.callDirection == Call.Details.DIRECTION_INCOMING) {
                val number = callDetails.handle
                    ?.takeIf { it.scheme == "tel" }
                    ?.schemeSpecificPart

                if (!number.isNullOrBlank() && hasRequiredPermissions()) {
                    rotateContactRingtone(number)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Rotation attempt failed; allowing the call with its current ringtone", e)
        } finally {
            // Never block, reject, or silence the call. The existing Phone app handles it.
            try {
                val response = CallResponse.Builder()
                    .setDisallowCall(false)
                    .setRejectCall(false)
                    .setSilenceCall(false)
                    .setSkipCallLog(false)
                    .setSkipNotification(false)
                    .build()
                respondToCall(callDetails, response)
            } catch (e: Exception) {
                Log.e(TAG, "Could not send screening response", e)
            }
        }
    }

    private fun hasRequiredPermissions(): Boolean {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }

    private fun rotateContactRingtone(incomingNumber: String) {
        val contactId = findContactId(incomingNumber) ?: return
        val prefs = getSharedPreferences("ringora_playlists", Context.MODE_PRIVATE)
        val raw = prefs.getString("playlists", "[]") ?: "[]"
        val playlists = JSONArray(raw)
        val ringtoneMap = getSharedPreferences("ringora_ringtone_map", Context.MODE_PRIVATE)

        for (i in 0 until playlists.length()) {
            val item = playlists.optJSONObject(i) ?: continue
            if (item.optString("contactId") != contactId) continue

            val trackUris = item.optJSONArray("trackUris") ?: return
            if (trackUris.length() == 0) return

            val ready = ArrayList<Pair<String, String>>()
            for (j in 0 until trackUris.length()) {
                val sourceUri = trackUris.optString(j)
                val ringtoneUri = ringtoneMap.getString(sourceUri, null)
                if (!sourceUri.isNullOrBlank() && !ringtoneUri.isNullOrBlank()) {
                    ready.add(sourceUri to ringtoneUri)
                }
            }
            if (ready.isEmpty()) return

            val currentIndex = item.optInt("nextIndex", 0).coerceIn(0, ready.lastIndex)
            val selected = ready[currentIndex]
            val nextIndex = if (item.optString("rotationMode", "SEQUENTIAL") == "SHUFFLE" && ready.size > 1) {
                (ready.indices.filter { it != currentIndex }).random()
            } else {
                (currentIndex + 1) % ready.size
            }

            val contactUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
            val contactValues = ContentValues().apply {
                put(ContactsContract.Contacts.CUSTOM_RINGTONE, selected.second)
            }
            val updated = contentResolver.update(contactUri, contactValues, null, null)
            if (updated > 0) {
                item.put("nextIndex", nextIndex)
                item.put("nextSong", titleForSourceUri(selected.first))
                item.put("customRingtoneUri", selected.second)
                item.put("customRingtoneTitle", titleForSourceUri(selected.first))
                prefs.edit().putString("playlists", playlists.toString()).apply()
                Log.i(TAG, "Prepared next ringtone for contact $contactId")
            }
            return
        }
    }

    private fun findContactId(number: String): String? {
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup.NUMBER)
        contentResolver.query(lookupUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val candidate = cursor.getString(0) ?: continue
                val storedNumber = cursor.getString(1) ?: continue
                if (PhoneNumberUtils.compare(this, number, storedNumber)) return candidate
            }
        }
        return null
    }

    private fun titleForSourceUri(sourceUri: String): String {
        // Titles are kept in the music library JSON; the source URI remains the stable key.
        val tracksJson = getSharedPreferences("ringora_music", Context.MODE_PRIVATE)
            .getString("tracks", "[]") ?: "[]"
        val tracks = JSONArray(tracksJson)
        for (i in 0 until tracks.length()) {
            val track: JSONObject = tracks.optJSONObject(i) ?: continue
            if (track.optString("uri") == sourceUri) return track.optString("title", "Unknown song")
        }
        return "Ringora song"
    }

    companion object {
        private const val TAG = "RingoraCallRotation"
    }
}
