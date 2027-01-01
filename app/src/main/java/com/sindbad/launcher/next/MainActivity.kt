package com.sindbad.launcher.next

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sindbad.launcher.next.ui.SindbadApp
import com.sindbad.launcher.next.ui.theme.SindbadTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SindbadTheme {
                SindbadApp()
            }
        }
    }
}
