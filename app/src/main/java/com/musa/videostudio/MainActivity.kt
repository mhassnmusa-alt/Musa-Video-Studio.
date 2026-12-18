package com.musa.videostudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF9AAEFF),
                    secondary = Color(0xFF8DD9D0),
                    background = Color(0xFF080D19),
                    surface = Color(0xFF151D2E)
                )
            ) {
                AllVideoStudioApp()
            }
        }
    }
}