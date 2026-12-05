
package com.tune.ringora.call

import android.net.Uri
import android.telecom.Call
import android.telecom.CallScreeningService
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import org.json.JSONArray
import org.json.JSONObject

class RingoraCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        try {
            // CallScreeningService is invoked for incoming calls.
            val number = callDetails.handle?.schemeSpecificPart
            if (!number.isNullOrBlank() &&
                checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
            ) {
                rotateIncomingCallRingtone(number)
            }
        } catch (_: Exception) {
            // Never block or reject the incoming call because ringtone rotation failed.
        }

        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSilenceCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        respondToCall(callDetails, response)
    }

    private fun rotateIncomingCallRingtone(incomingNumber: String) {
        val contactId = findContactId(incomingNumber) ?: return
        val playlistsPrefs = getSharedPreferences("ringora_playlists", Context.MODE_PRIVATE)
        val playlistJson = playlistsPrefs.getString("playlists", "[]") ?: "[]"
        val playlists = JSONArray(playlistJson)

        var individualIndex = -1
        for (i in 0 until playlists.length()) {
            val item = playlists.optJSONObject(i) ?: continue
            if (item.optString("contactId") == contactId) {
                individualIndex = i
                break
            }
        }

        // Option B priority: a contact-specific playlist always wins.
        // If one exists but has no tracks, do not silently use the global playlist.
        if (individualIndex >= 0) {
            val individual = playlists.getJSONObject(individualIndex)
            val tracks = individual.optJSONArray("trackUris") ?: JSONArray()
            if (tracks.length() == 0) return
            val mode = individual.optString("rotationMode", "SEQUENTIAL")
            val currentIndex = individual.optInt("nextIndex", 0)
            val selectedIndex = chooseIndex(tracks.length(), currentIndex, mode)
            val sourceUri = tracks.optString(selectedIndex).takeIf { it.isNotBlank() } ?: return
            val ringtoneUri = registeredRingtoneFor(sourceUri) ?: return
            if (!setContactRingtone(contactId, ringtoneUri)) return

            val nextIndex = nextIndex(tracks.length(), selectedIndex, mode)
            individual.put("nextIndex", nextIndex)
            individual.put("nextSong", titleForSourceUri(sourceUri))
            individual.put("customRingtoneUri", ringtoneUri)
            individual.put("customRingtoneTitle", titleForSourceUri(sourceUri))
            playlistsPrefs.edit().putString("playlists", playlists.toString()).apply()
            updateGlobalManagedContact(contactId, add = false)
            return
        }

        // No individual playlist: use ALL only when the global toggle is enabled.
        val globalPrefs = getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
        if (!globalPrefs.getBoolean("enabled", false)) return
        val global = try {
            JSONObject(globalPrefs.getString("playlist", null) ?: return)
        } catch (_: Exception) {
            return
        }
        val tracks = global.optJSONArray("trackUris") ?: return
        if (tracks.length() == 0) return

        val mode = global.optString("rotationMode", "SEQUENTIAL")
        val currentIndex = global.optInt("nextIndex", 0)
        val selectedIndex = chooseIndex(tracks.length(), currentIndex, mode)
        val sourceUri = tracks.optString(selectedIndex).takeIf { it.isNotBlank() } ?: return
        val ringtoneUri = registeredRingtoneFor(sourceUri) ?: return
        if (!setContactRingtone(contactId, ringtoneUri)) return

        global.put("nextIndex", nextIndex(tracks.length(), selectedIndex, mode))
        global.put("nextSong", titleForSourceUri(sourceUri))
        globalPrefs.edit().putString("playlist", global.toString()).apply()
        updateGlobalManagedContact(contactId, add = true)
    }

    private fun updateGlobalManagedContact(contactId: String, add: Boolean) {
        val prefs = getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("managedContactIds", emptySet())?.toMutableSet()
            ?: mutableSetOf()
        if (add) ids.add(contactId) else ids.remove(contactId)
        prefs.edit().putStringSet("managedContactIds", ids).apply()
    }

    private fun chooseIndex(size: Int, currentIndex: Int, mode: String): Int {
        if (size <= 1) return 0
        return if (mode == "SHUFFLE") {
            (0 until size).filter { it != currentIndex.coerceIn(0, size - 1) }.random()
        } else {
            currentIndex.coerceIn(0, size - 1)
        }
    }

    private fun nextIndex(size: Int, selectedIndex: Int, mode: String): Int {
        if (size <= 1) return 0
        return if (mode == "SHUFFLE") {
            selectedIndex
        } else {
            (selectedIndex + 1) % size
        }
    }

    private fun registeredRingtoneFor(sourceUri: String): String? {
        val prefs = getSharedPreferences("ringora_ringtone_map", Context.MODE_PRIVATE)
        val uri = prefs.getString(sourceUri, null) ?: return null
        return try {
            contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { uri }
        } catch (_: Exception) {
            null
        }
    }

    private fun setContactRingtone(contactId: String, ringtoneUri: String): Boolean {
        return try {
            val contactUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUri)
            }
            contentResolver.update(contactUri, values, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun findContactId(phoneNumber: String): String? {
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(phoneNumber)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup._ID)
        return try {
            contentResolver.query(lookupUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun titleForSourceUri(sourceUri: String): String {
        return try {
            val saved = getSharedPreferences("ringora_music", Context.MODE_PRIVATE)
                .getString("tracks", "[]") ?: "[]"
            val array = JSONArray(saved)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (item.optString("uri") == sourceUri) {
                    return item.optString("title", "Ringora ringtone")
                }
            }
            "Ringora ringtone"
        } catch (_: Exception) {
            "Ringora ringtone"
        }
    }
}
