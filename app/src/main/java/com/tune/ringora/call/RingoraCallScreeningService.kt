package com.tune.ringora.call

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.Call
import android.telecom.CallScreeningService
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class RingoraCallScreeningService : CallScreeningService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var activeAnnouncementTts: TextToSpeech? = null

    override fun onScreenCall(callDetails: Call.Details) {
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSilenceCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        val number = callDetails.handle?.schemeSpecificPart
        try {
            if (!number.isNullOrBlank()) {
                if (
                    checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
                ) {
                    // Preserve existing individual-first, global-ALL-fallback rotation.
                    rotateIncomingCallRingtone(number)
                }
            }
        } catch (_: Exception) {
            // Ringtone preparation must never block the incoming call.
        }

        // Release the screened call immediately so Android/ColorOS can start its ringtone.
        // The one-shot TTS announcement is layered over that ringtone, not played before it.
        try {
            respondToCall(callDetails, response)
        } catch (_: Exception) {
            // Continue with best-effort announcement if response delivery throws.
        }

        val announcementEnabled = getSharedPreferences(
            "ringora_caller_announcement", Context.MODE_PRIVATE
        ).getBoolean("enabled", false)
        if (announcementEnabled && !number.isNullOrBlank()) {
            // Give the phone UI a moment to begin the actual assigned ringtone.
            mainHandler.postDelayed({ announceCallerOnce(number) }, 350L)
        }
    }

    /** Speaks one complete selected phrase once while the phone's ringtone is playing. */
    private fun announceCallerOnce(incomingNumber: String) {
        val prefs = getSharedPreferences("ringora_caller_announcement", Context.MODE_PRIVATE)
        val gender = prefs.getString("voiceGender", "FEMALE") ?: "FEMALE"
        val phraseIndex = prefs.getInt("announcementPhraseIndex", 0).coerceIn(0, 4)
        val phrases = listOf(
            "Attention! You have an incoming call from {name}.",
            "An incoming call is waiting for you. {name} is calling.",
            "Your phone is ringing. You have a call from {name}.",
            "Incoming call detected. The caller is {name}.",
            "You are receiving a call from {name}. Please respond."
        )
        val callerName = findContactName(incomingNumber) ?: "an unknown number"
        val spokenText = phrases[phraseIndex].replace("{name}", callerName)
        val languageTag = "en-IN"
        val speechRate = prefs.getFloat("speechRate", 0.72f).coerceIn(0.5f, 1.0f)
        val pitch = prefs.getFloat("pitch", 1.02f).coerceIn(0.7f, 1.3f)
        val announcementVolume = prefs.getFloat("announcementVolume", 0.40f).coerceIn(0.0f, 1.0f)

        try {
            activeAnnouncementTts?.stop()
            activeAnnouncementTts?.shutdown()
            var created: TextToSpeech? = null
            created = TextToSpeech(this) { status ->
                val tts = created ?: return@TextToSpeech
                if (status != TextToSpeech.SUCCESS) {
                    try { tts.shutdown() } catch (_: Exception) { }
                    if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                    return@TextToSpeech
                }
                try {
                    val languageResult = tts.setLanguage(Locale.forLanguageTag(languageTag))
                    if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                        languageResult == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts.shutdown()
                        if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                        return@TextToSpeech
                    }
                    val selectedVoice = findRingoraGenderVoice(tts, gender)
                    if (selectedVoice == null) {
                        tts.shutdown()
                        if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                        return@TextToSpeech
                    }
                    tts.voice = selectedVoice
                    tts.setSpeechRate(speechRate)
                    tts.setPitch(if (gender == "MALE") pitch.coerceAtMost(1.0f) else pitch.coerceAtLeast(1.0f))
                    tts.setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                try { tts.shutdown() } catch (_: Exception) { }
                                if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                try { tts.shutdown() } catch (_: Exception) { }
                                if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                            }
                        }
                    })
                    activeAnnouncementTts = tts
                    // Single utterance: phrase and caller name are spoken together exactly once.
                    val speechParams = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, announcementVolume)
                    }
                    val result = tts.speak(
                        spokenText,
                        TextToSpeech.QUEUE_FLUSH,
                        speechParams,
                        "ringora-caller-announcement-once"
                    )
                    if (result == TextToSpeech.ERROR) {
                        tts.shutdown()
                        if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                    }
                } catch (_: Exception) {
                    try { tts.shutdown() } catch (_: Exception) { }
                    if (activeAnnouncementTts === tts) activeAnnouncementTts = null
                }
            }
            activeAnnouncementTts = created
        } catch (_: Exception) {
            try { activeAnnouncementTts?.shutdown() } catch (_: Exception) { }
            activeAnnouncementTts = null
        }
    }

    /** Returns only the explicitly saved en-IN voice; never guesses gender from its ID. */
    private fun findRingoraGenderVoice(
        tts: TextToSpeech,
        gender: String
    ): android.speech.tts.Voice? {
        val prefs = getSharedPreferences("ringora_caller_announcement", Context.MODE_PRIVATE)
        val selectedId = if (gender == "MALE") {
            prefs.getString("maleVoiceId", null)
        } else {
            prefs.getString("femaleVoiceId", null)
        } ?: return null

        return tts.voices.orEmpty().firstOrNull { voice ->
            voice.name == selectedId &&
                    voice.locale.language.equals("en", ignoreCase = true) &&
                    voice.locale.country.equals("IN", ignoreCase = true)
        }
    }

    private fun findContactName(phoneNumber: String): String? {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(phoneNumber)
        )
        val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)
        return try {
            contentResolver.query(lookupUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: Exception) {
            null
        }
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

        // Individual contact playlists always take priority over ALL.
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

            individual.put("nextIndex", nextIndex(tracks.length(), selectedIndex, mode))
            individual.put("nextSong", titleForSourceUri(sourceUri))
            individual.put("customRingtoneUri", ringtoneUri)
            individual.put("customRingtoneTitle", titleForSourceUri(sourceUri))
            playlistsPrefs.edit().putString("playlists", playlists.toString()).apply()
            updateGlobalManagedContact(contactId, add = false)
            return
        }

        // No individual playlist: use ALL only when global rotation is enabled.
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
        val ids = prefs.getStringSet("managedContactIds", emptySet())?.toMutableSet() ?: mutableSetOf()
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
        return if (mode == "SHUFFLE") selectedIndex else (selectedIndex + 1) % size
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
