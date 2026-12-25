package dev.omalauncher

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import dev.omalauncher.system.hasPermission
import dev.omalauncher.ui.voice.BackgroundScreen

class BackgroundActivity : LauncherActivity() {
    private val asking = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun create(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return finish()
        val background = runtime.background ?: return finish()
        val wanted =
            buildList {
                add(Manifest.permission.POST_NOTIFICATIONS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }.filterNot { hasPermission(it) }
        if (wanted.isNotEmpty() && savedInstanceState == null) asking.launch(wanted.toTypedArray())
        setInstantContent { BackgroundScreen(background, close = ::finish) }
    }
}
