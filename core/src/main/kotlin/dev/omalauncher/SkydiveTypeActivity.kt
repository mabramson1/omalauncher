package dev.omalauncher

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.ui.KeyIndicated
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.ui.voice.SkydiveTyping
import dev.omalauncher.voice.HasVoiceHost

class SkydiveTypeActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val skydive = (application as? HasVoiceHost)?.voiceHost?.extras?.skydive ?: return finish()
        setContent {
            KeyIndicated {
                LauncherDirection {
                    SkydiveTyping(onDismiss = ::finish) { text ->
                        skydive.tell(text)
                        finish()
                    }
                }
            }
        }
    }
}
