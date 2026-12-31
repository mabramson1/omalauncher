package dev.omalauncher

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.ui.KeyIndicated
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.ui.voice.ShownTask

class ShownActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val skydive = (application as? App)?.runtime?.skydive ?: return finish()
        val shown = skydive.shown ?: return finish()
        setContent {
            KeyIndicated {
                LauncherDirection {
                    ShownTask(
                        shown,
                        onDrop = {
                            skydive.shown = null
                            finish()
                        },
                    ) { name, steps ->
                        if (skydive.routes?.teach(name, steps) != true) return@ShownTask
                        skydive.shown = null
                        Toast.makeText(this, getString(R.string.skydive_shown_kept, name.trim()), Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            }
        }
    }
}
