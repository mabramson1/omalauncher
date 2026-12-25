package dev.omalauncher

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import dev.omalauncher.voice.HasVoiceHost

class SkydiveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = (application as? HasVoiceHost)?.voiceHost?.extras
        if (extras != null && !extras.startSkydive()) extras.skydive.error?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        finish()
    }
}
