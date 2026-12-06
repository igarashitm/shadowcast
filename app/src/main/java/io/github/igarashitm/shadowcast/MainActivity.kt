package io.github.igarashitm.shadowcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.igarashitm.shadowcast.ui.GeminiHandoff
import io.github.igarashitm.shadowcast.ui.ShadowcastApp
import io.github.igarashitm.shadowcast.ui.theme.ShadowcastTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ShadowcastTheme {
                ShadowcastApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        GeminiHandoff.onResume(this)
    }
}
