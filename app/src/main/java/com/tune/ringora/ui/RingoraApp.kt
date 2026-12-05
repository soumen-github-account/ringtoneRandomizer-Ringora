package com.tune.ringora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import com.tune.ringora.ui.theme.RingoraTheme

import android.Manifest
import android.content.Context
import android.content.ContentValues
import android.content.pm.PackageManager
import android.app.role.RoleManager
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.ContactsContract
import android.provider.MediaStore
import android.os.Bundle
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay
import com.tune.ringora.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource

private enum class Tab(
    val title: String,
    val symbol: String
) {
    HOME("Home", "⌂"),
    CONTACTS("Contacts", "♙"),
    PLAYLISTS("Playlists", "♫"),
    LIBRARY("Library", "♪"),
    SETTINGS("Settings", "⚙")
}

private data class Playlist(
    val name: String,
    val songs: Int = 0,
    val nextSong: String = "No song added",
    val trackUris: List<String> = emptyList(),
    val contactId: String? = null,
    val phoneNumber: String? = null,
    val rotationMode: String = "SEQUENTIAL",
    val nextIndex: Int = 0,
    val customRingtoneUri: String? = null,
    val customRingtoneTitle: String? = null
)

private data class PhoneContact(
    val id: String,
    val name: String,
    val phoneNumber: String
)

private data class MusicTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val duration: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RingoraApp() {

    var darkMode by remember { mutableStateOf(true) }

    var selectedTab by remember {
        mutableStateOf(Tab.HOME)
    }

    val context = LocalContext.current
    val roleManager = context.getSystemService(RoleManager::class.java)
    var screeningRoleHeld by remember {
        mutableStateOf(roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true)
    }
    val screeningRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        screeningRoleHeld = roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
    }
    fun requestScreeningRole() {
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            screeningRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
        }
    }
    var hasContactsPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val phoneContacts = remember { mutableStateListOf<PhoneContact>() }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
    }

    LaunchedEffect(hasContactsPermission) {
        if (hasContactsPermission) {
            phoneContacts.clear()
            phoneContacts.addAll(loadPhoneContacts(context))
        } else {
            phoneContacts.clear()
        }
    }

    val tracks = remember {
        mutableStateListOf<MusicTrack>().apply {
            addAll(loadSavedTracks(context))
        }
    }

    val playlists = remember {
        mutableStateListOf<Playlist>().apply {
            val saved = loadPlaylists(context)
            val normalized = deduplicateContactPlaylists(saved)

            // Start with an empty list when the user has not created any playlists.
            // Do not insert sample contacts or demo playlists.
            addAll(normalized)
            if (normalized.size != saved.size) savePlaylists(context, normalized)
        }
    }

    var globalPlaylist by remember { mutableStateOf(loadGlobalPlaylist(context)) }
    var globalRotationEnabled by remember { mutableStateOf(loadGlobalRotationEnabled(context)) }
    var showGlobalPlaylistDialog by remember { mutableStateOf(false) }

    fun persistGlobalRotation(enabled: Boolean, playlist: Playlist) {
        globalRotationEnabled = enabled
        globalPlaylist = playlist
        saveGlobalRotation(context, enabled, playlist)
    }

    var ringtoneStatus by remember { mutableStateOf<String?>(null) }
    var pendingRingtoneRequest by remember { mutableStateOf<Pair<Playlist, MusicTrack>?>(null) }

    fun applyContactRingtone(request: Pair<Playlist, MusicTrack>) {
        val contactId = request.first.contactId
        if (contactId.isNullOrBlank()) {
            ringtoneStatus = "This playlist is not linked to a phone contact. Select a real contact first."
            return
        }
        val result = copyTrackAndSetContactRingtone(context, contactId, request.second)
        ringtoneStatus = result.message
        if (result.success && result.uri != null) {
            val index = playlists.indexOfFirst { it.contactId == contactId }
            if (index >= 0) {
                playlists[index] = playlists[index].copy(
                    customRingtoneUri = result.uri,
                    customRingtoneTitle = request.second.title
                )
                savePlaylists(context, playlists)
            }
        }
        pendingRingtoneRequest = null
    }

    val writeContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val request = pendingRingtoneRequest
        if (granted && request != null) {
            applyContactRingtone(request)
        } else if (!granted) {
            ringtoneStatus = "Contact permission was denied. Ringora could not change this contact's ringtone."
            pendingRingtoneRequest = null
        }
    }

    var selectedPlaylist by remember {
        mutableStateOf<Playlist?>(null)
    }

    var showAddDialog by remember {
        mutableStateOf(false)
    }

    var newName by remember {
        mutableStateOf("")
    }

    RingoraTheme(darkTheme = darkMode) {

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,

            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Text(
                                "◉",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 25.sp
                            )

                            Column {
                                Text(
                                    "Ringora",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp
                                )
                                Text(
                                    "SMART RINGTONE EXPERIENCE",
                                    fontSize = 9.sp,
                                    letterSpacing = 1.2.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },

                    actions = {
                        TextButton(
                            onClick = { darkMode = !darkMode }
                        ) {
                            Text(if (darkMode) "☀" else "☾", fontSize = 22.sp)
                        }
                    },

                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },

            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    Tab.entries.forEach { tab ->

                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },

                            icon = {
                                Text(
                                    tab.symbol,
                                    fontSize = 22.sp
                                )
                            },

                            label = {
                                Text(tab.title, fontSize = 11.sp)
                            },

                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                }
            }
        ) { padding ->

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {

                when (selectedTab) {

                    Tab.HOME -> HomeScreen(
                        onOpenContacts = {
                            selectedTab = Tab.CONTACTS
                        },
                        onOpenLibrary = {
                            selectedTab = Tab.LIBRARY
                        }
                    )

                    Tab.CONTACTS -> ContactsScreen(
                        playlists = playlists,
                        phoneContacts = phoneContacts,
                        hasContactsPermission = hasContactsPermission,
                        onRequestContacts = {
                            if (hasContactsPermission) {
                                phoneContacts.clear()
                                phoneContacts.addAll(loadPhoneContacts(context))
                            } else {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        },
                        onContactClick = { contact ->
                            // Enforce one playlist per real phone contact. If older saved
                            // data already contains duplicates, merge them before opening.
                            val matching = playlists.filter { it.contactId == contact.id }
                            if (matching.isNotEmpty()) {
                                val merged = mergeContactPlaylists(matching)
                                val firstIndex = playlists.indexOfFirst { it.contactId == contact.id }
                                for (i in playlists.indices.reversed()) {
                                    if (playlists[i].contactId == contact.id) playlists.removeAt(i)
                                }
                                val insertAt = firstIndex.coerceIn(0, playlists.size)
                                playlists.add(insertAt, merged)
                                savePlaylists(context, playlists)
                                selectedPlaylist = merged
                            } else {
                                val linkedPlaylist = Playlist(
                                    name = contact.name,
                                    contactId = contact.id,
                                    phoneNumber = contact.phoneNumber
                                )
                                playlists.add(linkedPlaylist)
                                savePlaylists(context, playlists)
                                selectedPlaylist = linkedPlaylist
                            }
                        }
                    )

                    Tab.PLAYLISTS -> SavedPlaylistsScreen(
                        playlists = playlists,
                        globalPlaylist = globalPlaylist,
                        globalRotationEnabled = globalRotationEnabled,
                        onGlobalClick = { showGlobalPlaylistDialog = true },
                        onAdd = { showAddDialog = true },
                        onPlaylistClick = { selectedPlaylist = it }
                    )

                    Tab.LIBRARY -> LibraryScreen(
                        tracks = tracks,
                        onRemoveTrack = { track ->
                            // Find Ringora's copied ringtone before removing its map entry.
                            val ringtonePrefs = context.getSharedPreferences(
                                "ringora_ringtone_map", Context.MODE_PRIVATE
                            )
                            val registeredRingtone = ringtonePrefs.getString(track.uri, null)

                            // If this removed song is currently set on any linked contact,
                            // clear that contact's custom ringtone so the phone default is used.
                            playlists.indices.forEach { index ->
                                val playlist = playlists[index]
                                val isCurrentRemovedRingtone = registeredRingtone != null &&
                                        playlist.customRingtoneUri == registeredRingtone
                                if (isCurrentRemovedRingtone && !playlist.contactId.isNullOrBlank()) {
                                    clearContactCustomRingtone(context, playlist.contactId!!)
                                }
                            }

                            val remainingTracks = tracks.filterNot { it.uri == track.uri }
                            playlists.indices.forEach { index ->
                                val playlist = playlists[index]
                                val remainingUris = playlist.trackUris.filterNot { it == track.uri }
                                val isCurrentRemovedRingtone = registeredRingtone != null &&
                                        playlist.customRingtoneUri == registeredRingtone
                                val safeIndex = if (remainingUris.isEmpty()) 0
                                else playlist.nextIndex.coerceIn(0, remainingUris.lastIndex)
                                val nextTitle = remainingTracks.firstOrNull {
                                    it.uri == remainingUris.getOrNull(safeIndex)
                                }?.title ?: "No song added"

                                playlists[index] = playlist.copy(
                                    songs = remainingUris.size,
                                    trackUris = remainingUris,
                                    nextIndex = safeIndex,
                                    nextSong = nextTitle,
                                    customRingtoneUri = if (isCurrentRemovedRingtone) null else playlist.customRingtoneUri,
                                    customRingtoneTitle = if (isCurrentRemovedRingtone) null else playlist.customRingtoneTitle
                                )
                            }
                            savePlaylists(context, playlists)

                            val remainingGlobalUris = globalPlaylist.trackUris.filterNot { it == track.uri }
                            val safeGlobalIndex = if (remainingGlobalUris.isEmpty()) 0
                            else globalPlaylist.nextIndex.coerceIn(0, remainingGlobalUris.lastIndex)
                            globalPlaylist = globalPlaylist.copy(
                                songs = remainingGlobalUris.size,
                                trackUris = remainingGlobalUris,
                                nextIndex = safeGlobalIndex,
                                nextSong = tracks.firstOrNull {
                                    it.uri == remainingGlobalUris.getOrNull(safeGlobalIndex)
                                }?.title ?: "No song added"
                            )
                            saveGlobalRotation(context, globalRotationEnabled, globalPlaylist)

                            // Remove the cached MediaStore ringtone copy and its lookup entry.
                            ringtonePrefs.edit().remove(track.uri).apply()
                            registeredRingtone?.let { cachedUri ->
                                try { context.contentResolver.delete(Uri.parse(cachedUri), null, null) }
                                catch (_: Exception) { }
                            }

                            tracks.removeAll { it.uri == track.uri }
                            saveTracks(context, tracks)

                            // Release only Ringora's read grant; the original phone audio file stays untouched.
                            try {
                                context.contentResolver.releasePersistableUriPermission(
                                    Uri.parse(track.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) { }
                        }
                    )

                    Tab.SETTINGS -> SettingsScreen(
                        darkMode = darkMode,
                        onThemeChange = { darkMode = it },
                        screeningRoleHeld = screeningRoleHeld,
                        onEnableCallScreening = { requestScreeningRole() }
                    )
                }
            }
        }

        if (showAddDialog) {

            AlertDialog(
                onDismissRequest = {
                    showAddDialog = false
                },

                title = {
                    Text("Create Playlist")
                },

                text = {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Contact name") },
                        singleLine = true
                    )
                },

                confirmButton = {
                    TextButton(
                        onClick = {
                            val name = newName.trim()

                            if (name.isNotEmpty() &&
                                playlists.none { it.name.equals(name, true) }
                            ) {
                                playlists.add(
                                    Playlist(name)
                                )
                                savePlaylists(context, playlists)
                                newName = ""
                                showAddDialog = false
                            }
                        }
                    ) {
                        Text("Create")
                    }
                },

                dismissButton = {
                    TextButton(
                        onClick = {
                            showAddDialog = false
                        }
                    ) {
                        Text("Cancel")
                    }
                },

                properties = DialogProperties(
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                )
            )
        }

        if (showGlobalPlaylistDialog) {
            GlobalPlaylistDialog(
                tracks = tracks,
                initialPlaylist = globalPlaylist,
                initiallyEnabled = globalRotationEnabled,
                onDismiss = { showGlobalPlaylistDialog = false },
                onSave = { enabled, updatedPlaylist ->
                    if (!enabled) clearGlobalManagedContactRingtones(context)
                    val validTracks = updatedPlaylist.trackUris.mapNotNull { uri ->
                        tracks.firstOrNull { it.uri == uri }
                    }
                    val preparedTracks = validTracks.filter { registerTrackForRotation(context, it) != null }
                    val preparedUris = preparedTracks.map { it.uri }
                    val safeIndex = if (preparedUris.isEmpty()) 0
                    else updatedPlaylist.nextIndex.coerceIn(0, preparedUris.lastIndex)
                    val savedPlaylist = updatedPlaylist.copy(
                        songs = preparedUris.size,
                        trackUris = preparedUris,
                        nextIndex = safeIndex,
                        nextSong = preparedTracks.firstOrNull { it.uri == preparedUris.getOrNull(safeIndex) }
                            ?.title ?: "No song added"
                    )
                    persistGlobalRotation(enabled && preparedUris.isNotEmpty(), savedPlaylist)
                    showGlobalPlaylistDialog = false
                }
            )
        }

        selectedPlaylist?.let { playlist ->
            val selectedUris = remember(playlist.name) {
                mutableStateListOf<String>().apply {
                    addAll(playlist.trackUris)
                }
            }
            var selectedMode by remember(playlist.name) {
                mutableStateOf(playlist.rotationMode)
            }
            var lastTestedSong by remember(playlist.name) {
                mutableStateOf<String?>(null)
            }
            var rotationPrepStatus by remember(playlist.name) {
                mutableStateOf<String?>(null)
            }
            var showUnassignConfirm by remember(playlist.name, playlist.contactId) {
                mutableStateOf(false)
            }

            AlertDialog(
                onDismissRequest = { selectedPlaylist = null },
                title = { Text("Playlist — ${playlist.name}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Assign Songs", fontWeight = FontWeight.SemiBold)
                        if (tracks.isEmpty()) {
                            Text("Import songs from the Library first.")
                        } else {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 230.dp)
                            ) {
                                items(tracks, key = { it.uri }) { track ->
                                    val checked = track.uri in selectedUris

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (checked) selectedUris.remove(track.uri)
                                                else selectedUris.add(track.uri)
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                if (isChecked) {
                                                    if (track.uri !in selectedUris) selectedUris.add(track.uri)
                                                } else {
                                                    selectedUris.remove(track.uri)
                                                }
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(track.title)
                                            Text(
                                                track.artist,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (!playlist.contactId.isNullOrBlank()) {
                                            TextButton(
                                                onClick = {
                                                    val request = playlist to track
                                                    pendingRingtoneRequest = request
                                                    if (context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                                                        applyContactRingtone(request)
                                                    } else {
                                                        writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
                                                    }
                                                }
                                            ) { Text("Set ringtone") }
                                        }
                                    }
                                }
                            }
                        }

                        playlist.customRingtoneTitle?.let { title ->
                            Text(
                                "Contact ringtone: $title",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        ringtoneStatus?.let { message ->
                            Text(
                                message,
                                fontSize = 11.sp,
                                color = if (message.startsWith("Ringtone set")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        if (!playlist.contactId.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = { showUnassignConfirm = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Unassign Contact")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val validUris = selectedUris.filter { uri -> tracks.any { it.uri == uri } }
                                val playlistIndex = playlists.indexOfFirst { it.contactId == playlist.contactId && it.name == playlist.name }
                                if (playlistIndex >= 0) {
                                    val safeIndex = if (validUris.isEmpty()) 0 else playlist.nextIndex.coerceIn(0, validUris.lastIndex)
                                    val nextTitle = tracks.firstOrNull { it.uri == validUris.getOrNull(safeIndex) }?.title ?: "No song added"
                                    playlists[playlistIndex] = playlist.copy(
                                        songs = validUris.size,
                                        trackUris = validUris,
                                        rotationMode = selectedMode,
                                        nextIndex = safeIndex,
                                        nextSong = nextTitle
                                    )
                                    savePlaylists(context, playlists)
                                }
                                val validTracks = validUris.mapNotNull { uri -> tracks.firstOrNull { it.uri == uri } }
                                if (validTracks.isEmpty()) {
                                    rotationPrepStatus = "Assign at least one song first."
                                } else {
                                    var prepared = 0
                                    validTracks.forEach { track ->
                                        if (registerTrackForRotation(context, track) != null) prepared++
                                    }
                                    rotationPrepStatus = "Prepared $prepared of ${validTracks.size} songs for call rotation."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Prepare assigned songs for rotation") }
                        rotationPrepStatus?.let {
                            Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }

                        Divider()
                        Text("Rotation Mode", fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selectedMode == "SEQUENTIAL",
                                onClick = { selectedMode = "SEQUENTIAL" }
                            )
                            Text("Sequential", modifier = Modifier.clickable {
                                selectedMode = "SEQUENTIAL"
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selectedMode == "SHUFFLE",
                                onClick = { selectedMode = "SHUFFLE" }
                            )
                            Text("Shuffle", modifier = Modifier.clickable {
                                selectedMode = "SHUFFLE"
                            })
                        }

                        Text(
                            "Next in queue: ${playlist.nextSong}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        lastTestedSong?.let { tested ->
                            Text("Last rotation test: $tested", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val validUris = selectedUris.filter { uri -> tracks.any { it.uri == uri } }
                                if (validUris.isNotEmpty()) {
                                    val chosenIndex = playlist.nextIndex.coerceIn(0, validUris.lastIndex)
                                    val chosenTrack = tracks.firstOrNull { it.uri == validUris[chosenIndex] }
                                    val upcomingIndex = if (selectedMode == "SHUFFLE" && validUris.size > 1) {
                                        (validUris.indices.filter { it != chosenIndex }).random()
                                    } else {
                                        (chosenIndex + 1) % validUris.size
                                    }
                                    val upcomingTrack = tracks.firstOrNull { it.uri == validUris[upcomingIndex] }
                                    lastTestedSong = chosenTrack?.title
                                    val updated = playlist.copy(
                                        songs = validUris.size,
                                        trackUris = validUris,
                                        rotationMode = selectedMode,
                                        nextIndex = upcomingIndex,
                                        nextSong = upcomingTrack?.title ?: "No song added"
                                    )
                                    val playlistIndex = playlists.indexOfFirst { it.name == playlist.name }
                                    if (playlistIndex != -1) {
                                        playlists[playlistIndex] = updated
                                        savePlaylists(context, playlists)
                                        selectedPlaylist = updated
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Test Next Song")
                        }
                        Text(
                            "This tests the playlist order inside Ringora. It does not change incoming-call ringtones yet.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val validUris = selectedUris.filter { uri -> tracks.any { it.uri == uri } }
                            val index = playlists.indexOfFirst { it.name == playlist.name }
                            if (index != -1) {
                                val safeNextIndex = if (validUris.isEmpty()) 0 else playlist.nextIndex.coerceIn(0, validUris.lastIndex)
                                val nextTitle = tracks.firstOrNull {
                                    it.uri == validUris.getOrNull(safeNextIndex)
                                }?.title ?: "No song added"
                                playlists[index] = playlist.copy(
                                    songs = validUris.size,
                                    trackUris = validUris,
                                    nextSong = nextTitle,
                                    rotationMode = selectedMode,
                                    nextIndex = if (validUris.isEmpty()) 0 else safeNextIndex
                                )
                                savePlaylists(context, playlists)
                            }
                            selectedPlaylist = null
                        }
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { selectedPlaylist = null }) { Text("Cancel") }
                }
            )

            if (showUnassignConfirm) {
                AlertDialog(
                    onDismissRequest = { showUnassignConfirm = false },
                    title = { Text("Unassign Contact?") },
                    text = {
                        Text(
                            "Unassign ${playlist.name}? Its saved playlist will be removed from Ringora. " +
                                    "Your imported songs will remain in the Music Library, and this contact's default phone ringtone will be restored."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val contactIdToClear = playlist.contactId
                                val cleared = !contactIdToClear.isNullOrBlank() &&
                                        clearContactCustomRingtone(context, contactIdToClear)
                                if (cleared) {
                                    // Remove this contact's playlist from Saved Playlists.
                                    // Do not touch imported tracks in the Music Library.
                                    playlists.removeAll {
                                        it.contactId == contactIdToClear
                                    }
                                    savePlaylists(context, playlists)
                                    showUnassignConfirm = false
                                    selectedPlaylist = null
                                } else {
                                    ringtoneStatus = "Could not reset this contact's ringtone. Check WRITE_CONTACTS permission and try again."
                                    showUnassignConfirm = false
                                }
                            }
                        ) {
                            Text("Unassign")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showUnassignConfirm = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

// Splash Screen
@Composable
fun RingoraEntry() {
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(2200)
        showSplash = false
    }

    if (showSplash) {
        RingoraSplashScreen()
    } else {
        RingoraApp()
    }
}

@Composable
fun RingoraSplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080A16)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ringora_logo),
                contentDescription = "Ringora Logo",
                modifier = Modifier.size(210.dp),
                contentScale = ContentScale.Fit
            )

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "Every Call Has a Soundtrack.",
                color = Color(0xFFE3E2F5),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(45.dp))

            // Animated loading indicator
            CircularProgressIndicator(
                modifier = Modifier.size(25.dp),
                color = Color(0xFF9B7BFF),
                strokeWidth = 2.5.dp
            )

            Spacer(modifier = Modifier.height(55.dp))

            Text(
                text = "DESIGNED & DEVELOPED BY",
                color = Color(0xFF777A91),
                fontSize = 9.sp,
                letterSpacing = 2.sp
            )

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                text = "Soumen Das",
                color = Color(0xFFD8D2FF),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// HOME SCREEN

@Composable
private fun HomeScreen(
    onOpenContacts: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "Your Call. Your Music.",
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "A personal soundtrack for every contact.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "THE RINGORA EXPERIENCE",
                            fontSize = 10.sp,
                            letterSpacing = 1.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                        )
                        Text("♫", fontSize = 30.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        "Every call has\na soundtrack.",
                        fontSize = 29.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "Give the people in your life a sound that feels like them.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        ) {
                            Text(
                                "PERSONAL",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                fontSize = 9.sp,
                                letterSpacing = 1.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        ) {
                            Text(
                                "MUSIC-POWERED",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                fontSize = 9.sp,
                                letterSpacing = 0.7.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Incoming Call Demo", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "See how a personalized call can look",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            "PREVIEW",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(23.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "INCOMING CALL",
                                fontSize = 9.sp,
                                letterSpacing = 1.3.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "DEMO",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(54.dp),
                                shape = RoundedCornerShape(27.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "M",
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("Mom", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "Mobile · Sample contact",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("♫", fontSize = 27.sp, color = MaterialTheme.colorScheme.primary)
                        }

                        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(38.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "♫",
                                        fontSize = 20.sp,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("Perfect", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "Ed Sheeran · Sample track",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "Sequential",
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val waveHeights = listOf(9, 17, 24, 13, 20, 28, 15, 23, 11, 26, 18, 9, 21, 28, 14, 19, 10, 24, 16, 8)
                            waveHeights.forEach { barHeight ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(barHeight.dp)
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                                            RoundedCornerShape(50)
                                        )
                                )
                            }
                        }

                        Text(
                            "Illustrative preview only · No real call or audio is triggered",
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("How Ringora Works", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                val steps = listOf(
                    Triple("01", "Choose a contact", "Select someone from your phone contacts."),
                    Triple("02", "Pick your music", "Choose songs from your personal library."),
                    Triple("03", "Enjoy the moment", "Give incoming calls a personal sound.")
                )
                steps.forEach { step ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(17.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.14f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    step.first,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(step.second, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    step.third,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text("Quick Actions", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenContacts,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(15.dp),
                        contentPadding = PaddingValues(vertical = 13.dp)
                    ) {
                        Text("♙  Contacts", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onOpenLibrary,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(15.dp),
                        contentPadding = PaddingValues(vertical = 13.dp)
                    ) {
                        Text("♫  Music Library", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

// HOME OVERVIEW CARD — all figures come from saved user data.
@Composable
private fun RotationCard(
    playlistCount: Int,
    assignedCount: Int,
    songCount: Int
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("RINGORA OVERVIEW", fontSize = 10.sp, letterSpacing = 1.5.sp,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("♫", fontSize = 30.sp, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                "Every contact,\na different tune.",
                fontSize = 25.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                "Manage your playlists and make incoming calls more personal.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                OverviewStat("PLAYLISTS", playlistCount.toString(), Modifier.weight(1f))
                OverviewStat("ASSIGNED", assignedCount.toString(), Modifier.weight(1f))
                OverviewStat("SONGS", songCount.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun OverviewStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface)
            Text(label, fontSize = 8.sp, letterSpacing = 0.8.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// PLAYLIST CARD

@Composable
private fun PlaylistCard(playlist: Playlist) {

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)
        )
    ) {

        Row(
            modifier = Modifier.padding(17.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Surface(
                shape = RoundedCornerShape(13.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    "♫",
                    modifier = Modifier.padding(13.dp),
                    fontSize = 23.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    playlist.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )

                Text(
                    "${playlist.songs} songs • Next: ${playlist.nextSong}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                "›",
                fontSize = 28.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

// CONTACTS SCREEN

@Composable
private fun ContactsScreen(
    playlists: List<Playlist>,
    phoneContacts: List<PhoneContact>,
    hasContactsPermission: Boolean,
    onRequestContacts: () -> Unit,
    onContactClick: (PhoneContact) -> Unit
) {
    var contactSearchQuery by remember { mutableStateOf("") }
    val filteredContacts = remember(phoneContacts, contactSearchQuery) {
        val query = contactSearchQuery.trim()
        val normalizedQuery = query.filter { it.isDigit() }
        if (query.isBlank()) {
            phoneContacts
        } else {
            phoneContacts.filter { contact ->
                contact.name.contains(query, ignoreCase = true) ||
                        (normalizedQuery.isNotEmpty() &&
                                contact.phoneNumber.filter { it.isDigit() }.contains(normalizedQuery))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Text("Contacts", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text(
            "Choose a phone contact to create or manage its ringtone playlist.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))

        if (!hasContactsPermission) {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Connect your phone contacts", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ringora needs contact access to show names and phone numbers.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onRequestContacts, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow Contact Access")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Phone Contacts (${phoneContacts.size})", fontWeight = FontWeight.Bold)
                TextButton(onClick = onRequestContacts) { Text("Refresh") }
            }
            if (phoneContacts.isEmpty()) {
                Text(
                    "No contacts with phone numbers were found.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            } else {
                OutlinedTextField(
                    value = contactSearchQuery,
                    onValueChange = { contactSearchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Search by name or mobile number") },
                    leadingIcon = { Text("⌕", fontSize = 22.sp) },
                    trailingIcon = {
                        if (contactSearchQuery.isNotEmpty()) {
                            TextButton(onClick = { contactSearchQuery = "" }) {
                                Text("Clear")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(12.dp))
                if (filteredContacts.isEmpty()) {
                    Text(
                        "No contacts found for ‘$contactSearchQuery’.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredContacts, key = { it.id }) { contact ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onContactClick(contact) },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("♙", fontSize = 24.sp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(contact.name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            contact.phoneNumber,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    val assigned = playlists.any { it.contactId == contact.id }
                                    Text(
                                        if (assigned) "Assigned ✓" else "Assign ›",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// SAVED PLAYLISTS SCREEN

@Composable
private fun SavedPlaylistsScreen(
    playlists: List<Playlist>,
    globalPlaylist: Playlist,
    globalRotationEnabled: Boolean,
    onGlobalClick: () -> Unit,
    onAdd: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Saved Playlists", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Manage playlists created for your contacts.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onAdd) { Text("+ Create") }
        }
        Spacer(Modifier.height(16.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onGlobalClick() },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            ),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🌐", fontSize = 25.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("ALL CONTACTS", fontWeight = FontWeight.Bold)
                    Text(
                        "${globalPlaylist.trackUris.size} songs • " +
                                if (globalRotationEnabled) "Global rotation ON" else "Global rotation OFF",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(Modifier.height(8.dp))

        if (playlists.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("♫", fontSize = 36.sp, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text("No saved playlists yet", fontWeight = FontWeight.Bold)
                    Text(
                        "Assign a playlist to a contact from the Contacts tab, or create one here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onAdd) { Text("Create Playlist") }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(
                    items = playlists,
                    key = { index, playlist ->
                        "playlist_${playlist.contactId ?: "unassigned"}_${playlist.name}_$index"
                    }
                ) { _, playlist ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlaylistClick(playlist) },
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("♫", fontSize = 24.sp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(playlist.name, fontWeight = FontWeight.Bold)
                                Text(
                                    buildString {
                                        append("${playlist.trackUris.size} assigned songs")
                                        playlist.phoneNumber?.let { append(" • $it") }
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalPlaylistDialog(
    tracks: List<MusicTrack>,
    initialPlaylist: Playlist,
    initiallyEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (Boolean, Playlist) -> Unit
) {
    val selectedUris = remember(initialPlaylist.trackUris) {
        mutableStateListOf<String>().apply { addAll(initialPlaylist.trackUris) }
    }
    var selectedMode by remember(initialPlaylist.rotationMode) {
        mutableStateOf(initialPlaylist.rotationMode)
    }
    var enabled by remember(initiallyEnabled) { mutableStateOf(initiallyEnabled) }
    var status by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ALL Contacts — Global Rotation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    "This playlist is used for contacts that do not have their own Ringora playlist.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Enable ALL rotation", fontWeight = FontWeight.SemiBold)
                        Text("Individual contact playlists always take priority.", fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Divider()
                Text("Choose songs", fontWeight = FontWeight.SemiBold)
                if (tracks.isEmpty()) {
                    Text("Import songs from the Library first.", fontSize = 12.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 210.dp)) {
                        items(tracks, key = { it.uri }) { track ->
                            val checked = track.uri in selectedUris
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (checked) selectedUris.remove(track.uri)
                                    else selectedUris.add(track.uri)
                                }.padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { value ->
                                        if (value && track.uri !in selectedUris) selectedUris.add(track.uri)
                                        if (!value) selectedUris.remove(track.uri)
                                    }
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, fontSize = 13.sp)
                                    Text(track.artist, fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Divider()
                Text("Rotation Mode", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selectedMode == "SEQUENTIAL",
                        onClick = { selectedMode = "SEQUENTIAL" })
                    Text("Sequential", modifier = Modifier.clickable { selectedMode = "SEQUENTIAL" })
                    Spacer(Modifier.width(12.dp))
                    RadioButton(selected = selectedMode == "SHUFFLE",
                        onClick = { selectedMode = "SHUFFLE" })
                    Text("Shuffle", modifier = Modifier.clickable { selectedMode = "SHUFFLE" })
                }
                Text("Next in queue: ${initialPlaylist.nextSong}", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                status?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val validUris = selectedUris.filter { uri -> tracks.any { it.uri == uri } }
                val safeIndex = if (validUris.isEmpty()) 0
                else initialPlaylist.nextIndex.coerceIn(0, validUris.lastIndex)
                val nextTitle = tracks.firstOrNull { it.uri == validUris.getOrNull(safeIndex) }
                    ?.title ?: "No song added"
                val updated = initialPlaylist.copy(
                    name = "ALL Contacts",
                    songs = validUris.size,
                    trackUris = validUris,
                    rotationMode = selectedMode,
                    nextIndex = safeIndex,
                    nextSong = nextTitle,
                    contactId = null,
                    phoneNumber = null
                )
                if (enabled && validUris.isEmpty()) {
                    status = "Add at least one song before enabling global rotation."
                } else {
                    onSave(enabled, updated)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// LIBRARY SCREEN

@Composable
private fun LibraryScreen(
    tracks: SnapshotStateList<MusicTrack>,
    onRemoveTrack: (MusicTrack) -> Unit
) {
    val context = LocalContext.current
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var currentUri by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isPreparing by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteTrack by remember { mutableStateOf<MusicTrack?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer?.let { player ->
                try {
                    if (player.isPlaying) player.stop()
                } catch (_: IllegalStateException) {
                }
                player.release()
            }
            mediaPlayer = null
        }
    }

    fun playOrPause(track: MusicTrack) {
        playbackError = null
        val uriString = track.uri

        if (currentUri == uriString && mediaPlayer != null) {
            val player = mediaPlayer ?: return
            if (isPreparing) return
            try {
                if (isPlaying) {
                    player.pause()
                    isPlaying = false
                } else {
                    player.start()
                    isPlaying = true
                }
            } catch (_: IllegalStateException) {
                playbackError = "Unable to play this audio file. Try importing it again."
                isPlaying = false
            }
            return
        }

        mediaPlayer?.let { oldPlayer ->
            try {
                if (oldPlayer.isPlaying) oldPlayer.stop()
            } catch (_: IllegalStateException) {
            }
            oldPlayer.release()
        }

        isPlaying = false
        isPreparing = true
        currentUri = uriString

        val newPlayer = MediaPlayer()
        mediaPlayer = newPlayer

        try {
            newPlayer.setDataSource(context, Uri.parse(uriString))
            newPlayer.setOnPreparedListener { preparedPlayer ->
                if (mediaPlayer === preparedPlayer) {
                    isPreparing = false
                    preparedPlayer.start()
                    isPlaying = true
                }
            }
            newPlayer.setOnCompletionListener { completedPlayer ->
                if (mediaPlayer === completedPlayer) {
                    isPlaying = false
                    isPreparing = false
                    currentUri = null
                    mediaPlayer?.release()
                    mediaPlayer = null
                }
            }
            newPlayer.setOnErrorListener { failedPlayer, _, _ ->
                if (mediaPlayer === failedPlayer) {
                    isPlaying = false
                    isPreparing = false
                    currentUri = null
                    playbackError = "This audio file could not be played. Check that it is still available."
                    failedPlayer.release()
                    mediaPlayer = null
                }
                true
            }
            newPlayer.prepareAsync()
        } catch (_: Exception) {
            newPlayer.release()
            mediaPlayer = null
            currentUri = null
            isPlaying = false
            isPreparing = false
            playbackError = "Unable to open this audio file. Try importing it again."
        }
    }

    fun stopPreview() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: IllegalStateException) {
            }
            player.release()
        }
        mediaPlayer = null
        currentUri = null
        isPlaying = false
        isPreparing = false
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                if (tracks.none { it.uri == uri.toString() }) {
                    val track = readMusicMetadata(context, uri)
                    tracks.add(track)
                    saveTracks(context, tracks)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Text("Music Library", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text(
            "Your personal ringtone collection.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = { audioPicker.launch(arrayOf("audio/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Import Music")
        }

        Spacer(Modifier.height(20.dp))
        Text("Imported Songs (${tracks.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(
            "Tap Preview to listen before assigning a song.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        playbackError?.let { message ->
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
        }

        if (tracks.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(25.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("♫", fontSize = 55.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("No songs imported yet", fontWeight = FontWeight.Bold)
                    Text(
                        "Import audio files from your phone.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tracks, key = { it.uri }) { track ->
                    val isCurrentTrack = currentUri == track.uri
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "♫",
                                fontSize = 27.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    track.artist,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatDuration(track.duration),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { playOrPause(track) }) {
                                Text(
                                    when {
                                        isCurrentTrack && isPreparing -> "Loading…"
                                        isCurrentTrack && isPlaying -> "Pause"
                                        else -> "Preview"
                                    }
                                )
                            }
                            TextButton(onClick = { pendingDeleteTrack = track }) {
                                Text("Remove", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (currentUri != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { stopPreview() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Stop Preview")
            }
        }
    }

    pendingDeleteTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTrack = null },
            title = { Text("Remove Song?") },
            text = {
                Text(
                    "\"${track.title}\" will be removed from your Ringora Library " +
                            "and every playlist. The original audio file on your phone will not be deleted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (currentUri == track.uri) {
                            stopPreview()
                        }
                        onRemoveTrack(track)
                        pendingDeleteTrack = null
                    }
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTrack = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun readMusicMetadata(
    context: Context,
    uri: Uri
): MusicTrack {

    val retriever = MediaMetadataRetriever()

    return try {

        retriever.setDataSource(context, uri)

        val title = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_TITLE
        ) ?: getFileName(context, uri)

        val artist = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_ARTIST
        ) ?: "Unknown Artist"

        val duration = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L

        MusicTrack(
            uri = uri.toString(),
            title = title,
            artist = artist,
            duration = duration
        )

    } finally {
        retriever.release()
    }
}


private fun getFileName(
    context: Context,
    uri: Uri
): String {

    var name = "Unknown Song"

    val cursor = context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )

    cursor?.use {
        if (it.moveToFirst()) {
            name = it.getString(0) ?: name
        }
    }

    return name
}


private fun formatDuration(duration: Long): String {

    val totalSeconds = duration / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60

    return "%d:%02d".format(minutes, seconds)
}


private fun saveTracks(
    context: Context,
    tracks: List<MusicTrack>
) {

    val jsonArray = org.json.JSONArray()

    tracks.forEach { track ->

        val jsonObject = org.json.JSONObject().apply {
            put("uri", track.uri)
            put("title", track.title)
            put("artist", track.artist)
            put("duration", track.duration)
        }

        jsonArray.put(jsonObject)
    }

    context.getSharedPreferences(
        "ringora_music",
        Context.MODE_PRIVATE
    ).edit()
        .putString("tracks", jsonArray.toString())
        .apply()
}


private fun loadSavedTracks(
    context: Context
): List<MusicTrack> {

    return try {

        val savedData = context.getSharedPreferences(
            "ringora_music",
            Context.MODE_PRIVATE
        ).getString("tracks", "[]")

        val jsonArray = org.json.JSONArray(savedData)

        List(jsonArray.length()) { index ->

            val item = jsonArray.getJSONObject(index)

            MusicTrack(
                uri = item.getString("uri"),
                title = item.getString("title"),
                artist = item.getString("artist"),
                duration = item.getLong("duration")
            )
        }

    } catch (e: Exception) {
        emptyList()
    }
}


// SETTINGS SCREEN


@Composable
private fun SettingsScreen(
    darkMode: Boolean,
    onThemeChange: (Boolean) -> Unit,
    screeningRoleHeld: Boolean,
    onEnableCallScreening: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 20.dp,
            bottom = 30.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    "Settings",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Personalize your Ringora experience.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        "Appearance",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Dark Mode")
                            Text(
                                "Switch between light and dark themes.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Switch(
                            checked = darkMode,
                            onCheckedChange = onThemeChange
                        )
                    }
                }
            }
        }

        item {
            CallerAnnouncementSettingsCard()
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Incoming Call Rotation",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        if (screeningRoleHeld)
                            "Call screening role is enabled."
                        else
                            "Enable Ringora as the call-screening app (not the default Phone app).",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onEnableCallScreening,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !screeningRoleHeld
                    ) {
                        Text(
                            if (screeningRoleHeld)
                                "Call screening enabled"
                            else
                                "Enable call screening"
                        )
                    }

                    Text(
                        "Experimental: Android/ColorOS may not apply a contact ringtone update before the current call starts ringing.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            SettingsItem(
                "♫",
                "Ringtone Preferences",
                "Rotation preferences"
            )
        }

        item {
            SettingsItem(
                "♙",
                "Contact Management",
                "Manage assigned contacts"
            )
        }

        item {
            SettingsItem(
                "ⓘ",
                "About Ringora",
                "Version 1.0.0"
            )
        }

        item {
            AboutDeveloperSection()
        }
    }
}

@Composable
private fun CallerAnnouncementSettingsCard() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("ringora_caller_announcement", Context.MODE_PRIVATE)
    }
    val announcementOptions = listOf(
        "Attention! You have an incoming call from {name}.",
        "An incoming call is waiting for you. {name} is calling.",
        "Your phone is ringing. You have a call from {name}.",
        "Incoming call detected. The caller is {name}.",
        "You are receiving a call from {name}. Please respond."
    )
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var selectedVoice by remember { mutableStateOf(prefs.getString("voiceGender", "FEMALE") ?: "FEMALE") }
    var selectedPhraseIndex by remember {
        mutableIntStateOf(prefs.getInt("announcementPhraseIndex", 0).coerceIn(0, announcementOptions.lastIndex))
    }
    var announcementVolume by remember {
        mutableStateOf(prefs.getFloat("announcementVolume", 0.40f).coerceIn(0.0f, 1.0f))
    }
    var femaleVoiceId by remember { mutableStateOf(prefs.getString("femaleVoiceId", null)) }
    var maleVoiceId by remember { mutableStateOf(prefs.getString("maleVoiceId", null)) }
    var voiceIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var voicesLoading by remember { mutableStateOf(true) }
    var previewStatus by remember { mutableStateOf<String?>(null) }
    var previewEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var femaleMenuExpanded by remember { mutableStateOf(false) }
    var maleMenuExpanded by remember { mutableStateOf(false) }

    fun saveSettings(
        newEnabled: Boolean = enabled,
        newVoice: String = selectedVoice,
        newPhraseIndex: Int = selectedPhraseIndex,
        newFemaleId: String? = femaleVoiceId,
        newMaleId: String? = maleVoiceId,
        newAnnouncementVolume: Float = announcementVolume
    ) {
        enabled = newEnabled
        selectedVoice = newVoice
        selectedPhraseIndex = newPhraseIndex.coerceIn(0, announcementOptions.lastIndex)
        femaleVoiceId = newFemaleId
        maleVoiceId = newMaleId
        announcementVolume = newAnnouncementVolume.coerceIn(0.0f, 1.0f)
        prefs.edit()
            .putBoolean("enabled", newEnabled)
            .putString("voiceGender", newVoice)
            .putInt("announcementPhraseIndex", selectedPhraseIndex)
            .putString("femaleVoiceId", newFemaleId)
            .putString("maleVoiceId", newMaleId)
            .putFloat("announcementVolume", announcementVolume)
            .putString("languageTag", "en-IN")
            .putFloat("speechRate", 0.72f)
            .putFloat("pitch", 1.02f)
            .apply()
    }

    DisposableEffect(Unit) {
        onDispose {
            previewEngine?.stop()
            previewEngine?.shutdown()
            previewEngine = null
        }
    }

    LaunchedEffect(Unit) {
        var discoveryEngine: TextToSpeech? = null
        discoveryEngine = TextToSpeech(context) { status ->
            val engine = discoveryEngine ?: return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                val result = engine.setLanguage(Locale.forLanguageTag("en-IN"))
                val available = engine.voices.orEmpty()
                    .filter {
                        it.locale.language.equals("en", ignoreCase = true) &&
                                it.locale.country.equals("IN", ignoreCase = true)
                    }
                    .map { it.name }
                    .distinct()
                    .sorted()
                voiceIds = available
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED || available.isEmpty()
                ) {
                    previewStatus = "No English (India) TTS voices found. Check Google Speech Services voice data."
                } else {
                    if (femaleVoiceId?.let { it !in available } == true) femaleVoiceId = null
                    if (maleVoiceId?.let { it !in available } == true) maleVoiceId = null
                }
            } else {
                previewStatus = "Text-to-speech is unavailable on this device."
            }
            engine.shutdown()
            voicesLoading = false
        }
    }

    fun previewVoice(voiceId: String?, gender: String) {
        if (voiceId.isNullOrBlank()) {
            previewStatus = "Select the voice matching Voice I (Female) or Voice III (Male) first."
            return
        }
        previewEngine?.stop()
        previewEngine?.shutdown()
        previewStatus = "Preparing voice preview…"
        var created: TextToSpeech? = null
        created = TextToSpeech(context) { status ->
            val engine = created ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                previewStatus = "Text-to-speech is unavailable."
                engine.shutdown()
                return@TextToSpeech
            }
            val languageResult = engine.setLanguage(Locale.forLanguageTag("en-IN"))
            val exactVoice = engine.voices.orEmpty().firstOrNull {
                it.name == voiceId && it.locale.language.equals("en", true) &&
                        it.locale.country.equals("IN", true)
            }
            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED || exactVoice == null
            ) {
                previewStatus = "Selected English (India) voice is unavailable. Choose another voice."
                engine.shutdown()
                return@TextToSpeech
            }
            engine.voice = exactVoice
            engine.setSpeechRate(0.72f)
            engine.setPitch(if (gender == "MALE") 0.98f else 1.08f)
            previewEngine = engine
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { previewStatus = "Playing preview…" }
                override fun onDone(utteranceId: String?) {
                    previewStatus = "Preview complete."
                    engine.shutdown()
                    if (previewEngine === engine) previewEngine = null
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    previewStatus = "Voice preview could not be played."
                    engine.shutdown()
                    if (previewEngine === engine) previewEngine = null
                }
            })
            val previewText = announcementOptions[selectedPhraseIndex].replace("{name}", "Rahul")
            val previewParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, announcementVolume)
            }
            val speakResult = engine.speak(previewText, TextToSpeech.QUEUE_FLUSH, previewParams, "ringora-preview")
            if (speakResult == TextToSpeech.ERROR) {
                previewStatus = "Voice preview could not be started."
                engine.shutdown()
                previewEngine = null
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Caller Name Announcement", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "The selected announcement is spoken once over the incoming ringtone. The ringtone continues after the voice finishes.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Enable announcement", fontWeight = FontWeight.SemiBold)
                    Text("Voice and ringtone play together", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = { saveSettings(newEnabled = it) })
            }
            HorizontalDivider()
            Text("Announcement phrase", fontWeight = FontWeight.SemiBold)
            announcementOptions.forEachIndexed { index, phrase ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = selectedPhraseIndex == index,
                        onClick = { saveSettings(newPhraseIndex = index) }
                    )
                    Column(Modifier.weight(1f)) {
                        Text("Option ${index + 1}", fontWeight = FontWeight.Medium)
                        Text(
                            phrase.replace("{name}", "Rahul"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Announcement volume", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${(announcementVolume * 100).toInt()}%", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = announcementVolume,
                onValueChange = { saveSettings(newAnnouncementVolume = it) },
                valueRange = 0.0f..1.0f,
                steps = 19
            )
            Text(
                "Controls announcement voice only. Your ringtone volume stays unchanged.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Text("Announcement language", fontWeight = FontWeight.SemiBold)
            Text("English (India) · Calm pace · One announcement per call", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Choose your preferred voice", fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedVoice == "FEMALE", onClick = { saveSettings(newVoice = "FEMALE") })
                Text("Female voice · Voice I", modifier = Modifier.clickable { saveSettings(newVoice = "FEMALE") })
            }
            Box {
                OutlinedButton(onClick = { femaleMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(femaleVoiceId ?: if (voicesLoading) "Loading English (India) voices…" else "Select female voice (Voice I)")
                }
                DropdownMenu(expanded = femaleMenuExpanded, onDismissRequest = { femaleMenuExpanded = false }) {
                    voiceIds.forEach { id ->
                        DropdownMenuItem(text = { Text(id) }, onClick = {
                            saveSettings(newFemaleId = id)
                            femaleMenuExpanded = false
                        })
                    }
                }
            }
            OutlinedButton(onClick = { previewVoice(femaleVoiceId, "FEMALE") }, modifier = Modifier.fillMaxWidth(), enabled = femaleVoiceId != null) {
                Text("Preview selected female voice and phrase")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedVoice == "MALE", onClick = { saveSettings(newVoice = "MALE") })
                Text("Male voice · Voice III", modifier = Modifier.clickable { saveSettings(newVoice = "MALE") })
            }
            Box {
                OutlinedButton(onClick = { maleMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(maleVoiceId ?: if (voicesLoading) "Loading English (India) voices…" else "Select male voice (Voice III)")
                }
                DropdownMenu(expanded = maleMenuExpanded, onDismissRequest = { maleMenuExpanded = false }) {
                    voiceIds.forEach { id ->
                        DropdownMenuItem(text = { Text(id) }, onClick = {
                            saveSettings(newMaleId = id)
                            maleMenuExpanded = false
                        })
                    }
                }
            }
            OutlinedButton(onClick = { previewVoice(maleVoiceId, "MALE") }, modifier = Modifier.fillMaxWidth(), enabled = maleVoiceId != null) {
                Text("Preview selected male voice and phrase")
            }
            Text(
                "Choose the ID matching Voice I for Female and Voice III for Male. Preview each voice to confirm. Android's internal voice IDs may not match Settings labels by order.",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            previewStatus?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun SettingsItem(
    icon: String,
    title: String,
    subtitle: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        shape = RoundedCornerShape(15.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                icon,
                fontSize = 23.sp,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.width(14.dp))

            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AboutDeveloperSection() {

    val uriHandler = LocalUriHandler.current

    // Replace these with your actual details
    val developerName = "Soumen Das"
    val developerRole = "Android App Developer"

    val portfolioUrl = "https://portfolio-soumen-dev.netlify.app/"
    val githubUrl = "https://github.com/soumen-github-account"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            Text(
                "About the Developer",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            // Developer Profile
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                // Replace this Box with your profile image later
                // Developer Profile Image
                Image(
                    painter = painterResource(id = R.drawable.developer_photo),
                    contentDescription = "Developer Profile Photo",
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )

                Spacer(Modifier.width(14.dp))

                Column {
                    Text(
                        developerName,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        developerRole,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        "Creator of Ringora",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()

            Text(
                "Connect with Developer",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Portfolio
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        uriHandler.openUri(portfolioUrl)
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🌐", fontSize = 19.sp)
                Spacer(Modifier.width(12.dp))

                Column {
                    Text("Portfolio Website", fontWeight = FontWeight.Medium)
                    Text(
                        "Visit my personal portfolio",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.weight(1f))
                Text("↗", color = MaterialTheme.colorScheme.primary)
            }

            // GitHub
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        uriHandler.openUri(githubUrl)
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⌘", fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))

                Column {
                    Text("GitHub", fontWeight = FontWeight.Medium)
                    Text(
                        "Explore my projects",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.weight(1f))
                Text("↗", color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()

            // App Copyright
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "Ringora",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    "Your Ringtone. Your Rotation.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    "Version 1.0.0",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    "© 2026 Ringora. All rights reserved.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    "Made with care ♥",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

private fun loadPhoneContacts(context: Context): List<PhoneContact> {
    if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
        PackageManager.PERMISSION_GRANTED
    ) return emptyList()

    val contacts = LinkedHashMap<String, PhoneContact>()
    val projection = arrayOf(
        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER
    )

    return try {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID
            )
            val nameIndex = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            )
            val numberIndex = cursor.getColumnIndexOrThrow(
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )

            while (cursor.moveToNext()) {
                val id = cursor.getString(idIndex) ?: continue
                val name = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                    ?: "Unknown Contact"
                val number = cursor.getString(numberIndex)?.takeIf { it.isNotBlank() }
                    ?: continue
                if (!contacts.containsKey(id)) {
                    contacts[id] = PhoneContact(id, name, number)
                }
            }
        }
        contacts.values.toList()
    } catch (e: Exception) {
        e.printStackTrace()
        emptyList()
    }
}


/** Merge legacy duplicate playlists that point to the same phone contact.
 * A real contact can have only one Ringora playlist; unassigned/manual playlists remain separate.
 */
private fun mergeContactPlaylists(items: List<Playlist>): Playlist {
    val first = items.first()
    val mergedUris = items.flatMap { it.trackUris }.distinct()
    val safeIndex = if (mergedUris.isEmpty()) 0 else first.nextIndex.coerceIn(0, mergedUris.lastIndex)
    return first.copy(
        songs = mergedUris.size,
        trackUris = mergedUris,
        nextIndex = safeIndex,
        nextSong = first.nextSong,
        phoneNumber = first.phoneNumber ?: items.firstNotNullOfOrNull { it.phoneNumber },
        customRingtoneUri = first.customRingtoneUri ?: items.firstNotNullOfOrNull { it.customRingtoneUri },
        customRingtoneTitle = first.customRingtoneTitle ?: items.firstNotNullOfOrNull { it.customRingtoneTitle }
    )
}

private fun deduplicateContactPlaylists(items: List<Playlist>): List<Playlist> {
    val result = mutableListOf<Playlist>()
    val handledContactIds = mutableSetOf<String>()
    for (playlist in items) {
        val contactId = playlist.contactId
        if (contactId.isNullOrBlank()) {
            result.add(playlist)
        } else if (handledContactIds.add(contactId)) {
            val duplicates = items.filter { it.contactId == contactId }
            result.add(mergeContactPlaylists(duplicates))
        }
    }
    return result
}

private fun clearGlobalManagedContactRingtones(context: Context) {
    if (context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) !=
        PackageManager.PERMISSION_GRANTED
    ) return

    val prefs = context.getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
    val managedIds = prefs.getStringSet("managedContactIds", emptySet())?.toSet().orEmpty()
    managedIds.forEach { contactId ->
        clearContactCustomRingtone(context, contactId)
    }
    prefs.edit().remove("managedContactIds").apply()
}

private fun loadGlobalRotationEnabled(context: Context): Boolean =
    context.getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
        .getBoolean("enabled", false)

private fun loadGlobalPlaylist(context: Context): Playlist {
    val prefs = context.getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
    return try {
        val raw = prefs.getString("playlist", null) ?: return Playlist(name = "ALL Contacts")
        val item = org.json.JSONObject(raw)
        val array = item.optJSONArray("trackUris") ?: org.json.JSONArray()
        val uris = List(array.length()) { index -> array.getString(index) }
        Playlist(
            name = "ALL Contacts",
            songs = uris.size,
            trackUris = uris,
            rotationMode = item.optString("rotationMode", "SEQUENTIAL"),
            nextIndex = item.optInt("nextIndex", 0).coerceAtLeast(0),
            nextSong = item.optString("nextSong", "No song added")
        )
    } catch (_: Exception) {
        Playlist(name = "ALL Contacts")
    }
}

private fun saveGlobalRotation(context: Context, enabled: Boolean, playlist: Playlist) {
    val json = org.json.JSONObject().apply {
        put("trackUris", org.json.JSONArray(playlist.trackUris))
        put("rotationMode", playlist.rotationMode)
        put("nextIndex", playlist.nextIndex)
        put("nextSong", playlist.nextSong)
    }
    context.getSharedPreferences("ringora_global_rotation", Context.MODE_PRIVATE)
        .edit()
        .putBoolean("enabled", enabled)
        .putString("playlist", json.toString())
        .apply()
}

private fun savePlaylists(
    context: Context,
    playlists: List<Playlist>
) {
    val array = org.json.JSONArray()

    playlists.forEach { playlist ->
        val item = org.json.JSONObject().apply {
            put("name", playlist.name)
            put("trackUris", org.json.JSONArray(playlist.trackUris))
            put("rotationMode", playlist.rotationMode)
            put("nextIndex", playlist.nextIndex)
            put("nextSong", playlist.nextSong)
            playlist.contactId?.let { put("contactId", it) }
            playlist.phoneNumber?.let { put("phoneNumber", it) }
            playlist.customRingtoneUri?.let { put("customRingtoneUri", it) }
            playlist.customRingtoneTitle?.let { put("customRingtoneTitle", it) }
        }
        array.put(item)
    }

    context.getSharedPreferences(
        "ringora_playlists",
        Context.MODE_PRIVATE
    ).edit()
        .putString("playlists", array.toString())
        .apply()
}

private fun loadPlaylists(context: Context): List<Playlist> {
    return try {
        val saved = context.getSharedPreferences(
            "ringora_playlists",
            Context.MODE_PRIVATE
        ).getString("playlists", null) ?: return emptyList()

        val array = org.json.JSONArray(saved)

        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            val uris = item.getJSONArray("trackUris")

            val trackUris = List(uris.length()) { i ->
                uris.getString(i)
            }

            Playlist(
                name = item.getString("name"),
                songs = trackUris.size,
                trackUris = trackUris,
                nextSong = item.optString("nextSong", "No song added"),
                contactId = item.optString("contactId").takeIf { it.isNotBlank() },
                phoneNumber = item.optString("phoneNumber").takeIf { it.isNotBlank() },
                rotationMode = item.optString("rotationMode", "SEQUENTIAL"),
                nextIndex = item.optInt("nextIndex", 0),
                customRingtoneUri = item.optString("customRingtoneUri").takeIf { it.isNotBlank() },
                customRingtoneTitle = item.optString("customRingtoneTitle").takeIf { it.isNotBlank() }
            )
        }
    } catch (e: Exception) {
        emptyList()
    }
}


/** Clears a contact-specific ringtone. A null CUSTOM_RINGTONE makes Android use
 * the phone's default ringtone for that contact.
 */
private fun clearContactCustomRingtone(context: Context, contactId: String): Boolean {
    if (context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) !=
        PackageManager.PERMISSION_GRANTED
    ) return false

    return try {
        val contactUri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
        val values = ContentValues().apply {
            putNull(ContactsContract.Contacts.CUSTOM_RINGTONE)
        }
        context.contentResolver.update(contactUri, values, null, null) > 0
    } catch (_: Exception) {
        false
    }
}

/** Pre-registers an assigned source audio document as a ringtone before any call arrives.
 * The call-screening service then only switches the contact's ringtone URI; it does not
 * copy potentially large audio files inside Android's short call-screening time window.
 */
private fun registerTrackForRotation(context: Context, track: MusicTrack): String? {
    val prefs = context.getSharedPreferences("ringora_ringtone_map", Context.MODE_PRIVATE)
    prefs.getString(track.uri, null)?.let { cached ->
        try {
            context.contentResolver.openAssetFileDescriptor(Uri.parse(cached), "r")?.use { return cached }
        } catch (_: Exception) { }
    }
    val sourceUri = Uri.parse(track.uri)
    val mimeType = context.contentResolver.getType(sourceUri) ?: "audio/mpeg"
    val extension = when (mimeType.lowercase()) {
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/aac" -> "aac"
        "audio/flac" -> "flac"
        else -> "mp3"
    }
    val base = track.title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(60).ifBlank { "Ringora_Ringtone" }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "${base}_${System.currentTimeMillis()}.$extension")
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_RINGTONES}/Ringora")
        put(MediaStore.Audio.Media.IS_RINGTONE, 1)
        put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
        put(MediaStore.Audio.Media.IS_ALARM, 0)
        put(MediaStore.Audio.Media.IS_MUSIC, 0)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    var destinationUri: Uri? = null
    return try {
        destinationUri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        val input = context.contentResolver.openInputStream(sourceUri) ?: throw IllegalStateException("Source audio unavailable")
        val output = context.contentResolver.openOutputStream(destinationUri, "w") ?: throw IllegalStateException("Cannot write ringtone")
        input.use { src -> output.use { dst -> src.copyTo(dst) } }
        context.contentResolver.update(destinationUri, ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }, null, null)
        prefs.edit().putString(track.uri, destinationUri.toString()).apply()
        destinationUri.toString()
    } catch (e: Exception) {
        destinationUri?.let { try { context.contentResolver.delete(it, null, null) } catch (_: Exception) { } }
        null
    }
}

private data class ContactRingtoneResult(
    val success: Boolean,
    val uri: String? = null,
    val message: String
)

/** Copies an imported audio document into MediaStore's Ringtones collection,
 * then assigns that registered ringtone URI to one contact. Android 10+ scoped
 * storage is used; no broad storage permission is required.
 */
private fun copyTrackAndSetContactRingtone(
    context: Context,
    contactId: String,
    track: MusicTrack
): ContactRingtoneResult {
    if (context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return ContactRingtoneResult(false, message = "Allow contact permission before setting a ringtone.")
    }

    val sourceUri = Uri.parse(track.uri)
    val mimeType = context.contentResolver.getType(sourceUri) ?: "audio/mpeg"
    val extension = when (mimeType.lowercase()) {
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/aac" -> "aac"
        "audio/flac" -> "flac"
        else -> "mp3"
    }
    val safeBaseName = track.title
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trim()
        .take(60)
        .ifBlank { "Ringora_Ringtone" }
    val displayName = "$safeBaseName.$extension"

    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_RINGTONES}/Ringora")
        put(MediaStore.Audio.Media.IS_RINGTONE, 1)
        put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
        put(MediaStore.Audio.Media.IS_ALARM, 0)
        put(MediaStore.Audio.Media.IS_MUSIC, 0)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }

    var ringtoneUri: Uri? = null
    return try {
        ringtoneUri = context.contentResolver.insert(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            values
        ) ?: return ContactRingtoneResult(false, message = "Android could not register this audio as a ringtone.")

        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IllegalStateException("The imported audio file is no longer available.")
        val output = context.contentResolver.openOutputStream(ringtoneUri, "w")
            ?: throw IllegalStateException("Android could not write the ringtone file.")
        input.use { source -> output.use { destination -> source.copyTo(destination) } }

        val publishValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        context.contentResolver.update(ringtoneUri, publishValues, null, null)

        val contactUri = Uri.withAppendedPath(
            ContactsContract.Contacts.CONTENT_URI,
            contactId
        )
        val contactValues = ContentValues().apply {
            put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUri.toString())
        }
        val updatedRows = context.contentResolver.update(
            contactUri,
            contactValues,
            null,
            null
        )
        if (updatedRows <= 0) {
            throw IllegalStateException("The contact was not updated. Check that it still exists on this phone.")
        }

        ContactRingtoneResult(
            success = true,
            uri = ringtoneUri.toString(),
            message = "Ringtone set for ${track.title}. Verify it in the Contacts app and with a test call."
        )
    } catch (e: Exception) {
        ringtoneUri?.let { try { context.contentResolver.delete(it, null, null) } catch (_: Exception) { } }
        ContactRingtoneResult(
            success = false,
            message = e.message ?: "Could not set this contact's ringtone on this device."
        )
    }
}
