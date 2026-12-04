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
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.heightIn


private enum class Tab(
    val title: String,
    val symbol: String
) {
    HOME("Home", "⌂"),
    CONTACTS("Contacts", "♙"),
    LIBRARY("Library", "♫"),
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

//    val playlists = remember {
//        mutableStateListOf(
//            Playlist("Mom ❤️", 4, "F1 Song"),
//            Playlist("Dad", 3, "Song A"),
//            Playlist("Friends", 5, "Song B")
//        )
//    }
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

            if (normalized.isNotEmpty()) {
                addAll(normalized)
                if (normalized.size != saved.size) savePlaylists(context, normalized)
            } else {
                addAll(
                    listOf(
                        Playlist("Mom ❤️"),
                        Playlist("Dad"),
                        Playlist("Friends")
                    )
                )
            }
        }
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
                        playlists = playlists,
                        onAdd = { showAddDialog = true },
                        onOpenContacts = {
                            selectedTab = Tab.CONTACTS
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
                        onAdd = { showAddDialog = true },
                        onPlaylistClick = { selectedPlaylist = it },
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
                            "Unassign ${playlist.name}? The playlist and its songs will remain saved. " +
                                    "Ringora will clear this contact's custom ringtone so your phone's default ringtone plays."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val index = playlists.indexOfFirst {
                                    it.contactId == playlist.contactId
                                }
                                val contactIdToClear = playlist.contactId
                                val cleared = !contactIdToClear.isNullOrBlank() &&
                                        clearContactCustomRingtone(context, contactIdToClear)
                                if (cleared && index >= 0) {
                                    playlists[index] = playlists[index].copy(
                                        contactId = null,
                                        phoneNumber = null,
                                        customRingtoneUri = null,
                                        customRingtoneTitle = null
                                    )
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

// HOME SCREEN

@Composable
private fun HomeScreen(
    playlists: List<Playlist>,
    onAdd: () -> Unit,
    onOpenContacts: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        item {
            Column {
                Text(
                    "Your Call. Your Music.",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "Make every incoming call special.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            RotationCard()
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Your Playlists",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                TextButton(onClick = onOpenContacts) {
                    Text("View all →")
                }
            }
        }

        items(playlists.take(3)) { playlist ->
            PlaylistCard(playlist)
        }

        item {
            OutlinedButton(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("+  Create New Playlist")
            }
        }

        item {
            Text(
                "Every Call. A New Tune. ♫",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

// ROTATION CARD

@Composable
private fun RotationCard() {

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("♫", fontSize = 28.sp)

                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        "READY TO CONFIGURE",
                        modifier = Modifier.padding(8.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                "Smart Ringtone Rotation",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Your music, automatically organized.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            Spacer(Modifier.height(20.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("F1", "F2", "F3", "F4").forEachIndexed { index, song ->

                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = if (index == 0)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                    ) {
                        Text(
                            song,
                            modifier = Modifier.padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = if (index == 0) Color.White
                            else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                "Next: F1 Song  •  Sequential mode",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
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
    onAdd: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onContactClick: (PhoneContact) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Text(
            "Contact Playlists",
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Choose a phone contact and assign its own music playlist.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(16.dp))

        if (!hasContactsPermission) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Connect your phone contacts", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ringora needs contact access to show names and phone numbers. " +
                                "You can still use manually created playlists without it.",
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
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(phoneContacts, key = { it.id }) { contact ->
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

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Saved Playlists", fontWeight = FontWeight.Bold)
            TextButton(onClick = onAdd) { Text("+ Add Playlist") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Index is included so duplicate playlist names/contact-null playlists
            // still receive unique LazyColumn keys.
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {

        Text(
            "Settings",
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Personalize your Ringora experience.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(25.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {

            Column(
                modifier = Modifier.padding(18.dp)
            ) {

                Text(
                    "Appearance",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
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

        Spacer(Modifier.height(14.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Incoming Call Rotation", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (screeningRoleHeld) "Call screening role is enabled."
                    else "Enable Ringora as the call-screening app (not the default Phone app).",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onEnableCallScreening,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !screeningRoleHeld
                ) {
                    Text(if (screeningRoleHeld) "Call screening enabled" else "Enable call screening")
                }
                Text(
                    "Experimental: Android/ColorOS may not apply a contact ringtone update before the current call starts ringing.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        SettingsItem("♫", "Ringtone Preferences", "Rotation preferences")

        SettingsItem("♙", "Contact Management", "Manage assigned contacts")

        SettingsItem("ⓘ", "About Ringora", "Version 1.0.0")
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
