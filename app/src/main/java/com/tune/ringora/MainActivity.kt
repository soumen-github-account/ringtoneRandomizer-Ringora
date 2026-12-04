//
//package com.tune.ringora
//
//import android.os.Bundle
//import androidx.activity.ComponentActivity
//import androidx.activity.compose.setContent
//import androidx.compose.foundation.background
//import androidx.compose.foundation.layout.*
//import androidx.compose.foundation.rememberScrollState
//import androidx.compose.foundation.shape.RoundedCornerShape
//import androidx.compose.foundation.verticalScroll
//import androidx.compose.material3.*
//import androidx.compose.runtime.*
//import androidx.compose.ui.Alignment
//import androidx.compose.ui.Modifier
//import androidx.compose.ui.text.font.FontWeight
//import androidx.compose.ui.unit.dp
//import androidx.compose.ui.unit.sp
//
//class MainActivity : ComponentActivity() {
//
//    override fun onCreate(savedInstanceState: Bundle?) {
//        super.onCreate(savedInstanceState)
//
//        setContent {
//            MaterialTheme {
//                RingoraApp()
//            }
//        }
//    }
//}
//
//@OptIn(ExperimentalMaterial3Api::class)
//@Composable
//fun RingoraApp() {
//
//    val contacts = remember {
//        mutableStateListOf(
//            "Mom ❤️",
//            "Dad",
//            "Friends"
//        )
//    }
//
//    var showDialog by remember {
//        mutableStateOf(false)
//    }
//
//    var newContact by remember {
//        mutableStateOf("")
//    }
//
//    Scaffold(
//        topBar = {
//            TopAppBar(
//                title = {
//                    Text(
//                        text = "🎵 Ringora",
//                        fontWeight = FontWeight.Bold
//                    )
//                }
//            )
//        }
//    ) { padding ->
//
//        Column(
//            modifier = Modifier
//                .fillMaxSize()
//                .padding(padding)
//                .background(
//                    MaterialTheme.colorScheme.background
//                )
//                .verticalScroll(rememberScrollState())
//                .padding(20.dp)
//        ) {
//
//            // Welcome section
//            Text(
//                text = "Your Call. Your Music.",
//                fontSize = 25.sp,
//                fontWeight = FontWeight.Bold
//            )
//
//            Spacer(modifier = Modifier.height(6.dp))
//
//            Text(
//                text = "Make every incoming call sound different.",
//                color = MaterialTheme.colorScheme.onSurfaceVariant
//            )
//
//            Spacer(modifier = Modifier.height(25.dp))
//
//            // Rotation card
//            Card(
//                modifier = Modifier.fillMaxWidth(),
//                shape = RoundedCornerShape(18.dp),
//                colors = CardDefaults.cardColors(
//                    containerColor =
//                        MaterialTheme.colorScheme.primaryContainer
//                )
//            ) {
//
//                Column(
//                    modifier = Modifier.padding(20.dp)
//                ) {
//
//                    Text(
//                        text = "🎧 Ringtone Rotation",
//                        fontSize = 19.sp,
//                        fontWeight = FontWeight.Bold
//                    )
//
//                    Spacer(modifier = Modifier.height(10.dp))
//
//                    Text(
//                        text = "Fixed Sequence + Random Shuffle",
//                        fontSize = 14.sp
//                    )
//
//                    Spacer(modifier = Modifier.height(15.dp))
//
//                    HorizontalDivider()
//
//                    Spacer(modifier = Modifier.height(12.dp))
//
//                    Text(
//                        text = "Next Song",
//                        fontWeight = FontWeight.Medium
//                    )
//
//                    Text(
//                        text = "🎵 F1 Song",
//                        fontSize = 20.sp,
//                        fontWeight = FontWeight.Bold
//                    )
//                }
//            }
//
//            Spacer(modifier = Modifier.height(28.dp))
//
//            // Playlist heading
//            Row(
//                modifier = Modifier.fillMaxWidth(),
//                horizontalArrangement = Arrangement.SpaceBetween,
//                verticalAlignment = Alignment.CenterVertically
//            ) {
//
//                Text(
//                    text = "My Playlists",
//                    fontSize = 21.sp,
//                    fontWeight = FontWeight.Bold
//                )
//
//                Text(
//                    text = "${contacts.size} Contacts",
//                    color = MaterialTheme.colorScheme.primary
//                )
//            }
//
//            Spacer(modifier = Modifier.height(15.dp))
//
//            // Contact playlist cards
//            contacts.forEachIndexed { index, contact ->
//
//                Card(
//                    modifier = Modifier
//                        .fillMaxWidth()
//                        .padding(bottom = 12.dp),
//                    shape = RoundedCornerShape(16.dp)
//                ) {
//
//                    Row(
//                        modifier = Modifier
//                            .fillMaxWidth()
//                            .padding(18.dp),
//                        verticalAlignment = Alignment.CenterVertically
//                    ) {
//
//                        Text(
//                            text = "🎵",
//                            fontSize = 27.sp
//                        )
//
//                        Spacer(modifier = Modifier.width(14.dp))
//
//                        Column(
//                            modifier = Modifier.weight(1f)
//                        ) {
//
//                            Text(
//                                text = contact,
//                                fontWeight = FontWeight.Bold,
//                                fontSize = 17.sp
//                            )
//
//                            Text(
//                                text = "Manage ringtone playlist",
//                                fontSize = 12.sp,
//                                color = MaterialTheme.colorScheme.onSurfaceVariant
//                            )
//                        }
//
//                        Text(
//                            text = "›",
//                            fontSize = 28.sp,
//                            color = MaterialTheme.colorScheme.primary
//                        )
//                    }
//                }
//            }
//
//            Spacer(modifier = Modifier.height(10.dp))
//
//            // Add playlist button
//            Button(
//                onClick = {
//                    newContact = ""
//                    showDialog = true
//                },
//                modifier = Modifier
//                    .fillMaxWidth()
//                    .height(55.dp),
//                shape = RoundedCornerShape(14.dp)
//            ) {
//
//                Text(
//                    text = "+ Add Playlist",
//                    fontSize = 16.sp
//                )
//            }
//
//            Spacer(modifier = Modifier.height(25.dp))
//
//            // Footer
//            Text(
//                text = "RINGORA",
//                modifier = Modifier.fillMaxWidth(),
//                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
//                fontWeight = FontWeight.Bold,
//                color = MaterialTheme.colorScheme.primary
//            )
//
//            Text(
//                text = "Smart Ringtone Experience",
//                modifier = Modifier.fillMaxWidth(),
//                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
//                fontSize = 12.sp,
//                color = MaterialTheme.colorScheme.onSurfaceVariant
//            )
//        }
//    }
//
//    // Add playlist dialog
//    if (showDialog) {
//
//        AlertDialog(
//            onDismissRequest = {
//                showDialog = false
//            },
//
//            title = {
//                Text("Add New Playlist")
//            },
//
//            text = {
//                OutlinedTextField(
//                    value = newContact,
//                    onValueChange = {
//                        newContact = it
//                    },
//                    label = {
//                        Text("Contact name")
//                    },
//                    singleLine = true
//                )
//            },
//
//            confirmButton = {
//                TextButton(
//                    onClick = {
//                        if (newContact.isNotBlank()) {
//                            contacts.add(newContact.trim())
//                            showDialog = false
//                        }
//                    }
//                ) {
//                    Text("Add")
//                }
//            },
//
//            dismissButton = {
//                TextButton(
//                    onClick = {
//                        showDialog = false
//                    }
//                ) {
//                    Text("Cancel")
//                }
//            }
//        )
//    }
//}



package com.tune.ringora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tune.ringora.ui.RingoraApp
import com.tune.ringora.ui.theme.RingoraTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            RingoraTheme {
                RingoraApp()
            }
        }
    }
}

