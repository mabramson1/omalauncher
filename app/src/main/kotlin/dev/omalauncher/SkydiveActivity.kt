package dev.omalauncher

import android.app.Activity
import android.os.Bundle
import android.widget.Toast

class SkydiveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = (application as? App)?.runtime
        if (runtime != null && !runtime.startSkydive()) runtime.skydive.error?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        finish()
    }
}
