package com.pushcounter.pushupcounter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.pushcounter.pushupcounter.ui.WorkoutScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PushCounterTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF050A14)
                ) {
                    WorkoutScreen()
                }
            }
        }
    }
}

@Composable
private fun PushCounterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF00E5FF),
            surface = Color(0xFF111827),
            background = Color(0xFF050A14)
        ),
        content = content
    )
}
