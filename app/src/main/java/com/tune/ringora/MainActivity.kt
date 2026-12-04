package com.tune.ringora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tune.ringora.ui.RingoraApp
import com.tune.ringora.ui.RingoraEntry
import com.tune.ringora.ui.theme.RingoraTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            RingoraTheme {
                RingoraEntry();
            }
        }
    }
}

