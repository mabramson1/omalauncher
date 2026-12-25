package dev.omalauncher

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import dev.omalauncher.system.hasPermission
import dev.omalauncher.ui.voice.HiddenTestScreen

class HiddenTestActivity : LauncherActivity() {
    private val asking = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { begin() }

    override fun create(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return finish()
        val test = runtime.hiddenTest ?: return finish()
        setInstantContent { HiddenTestScreen(test, start = ::start, close = ::finish) }
    }

    private fun begin() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runtime.hiddenTest?.start()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun start() {
        val wanted =
            buildList {
                add(Manifest.permission.POST_NOTIFICATIONS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }.filterNot { hasPermission(it) }
        if (wanted.isEmpty()) begin() else asking.launch(wanted.toTypedArray())
    }
}
