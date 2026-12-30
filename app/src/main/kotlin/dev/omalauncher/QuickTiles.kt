package dev.omalauncher

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.omalauncher.system.Routines
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.home.gestureLabel
import dev.omalauncher.voice.Orb

abstract class QuickTile(
    private val index: Int,
) : TileService() {
    private val runtime get() = (application as? App)?.runtime

    private fun action() = runtime?.style?.style?.get(Style.QUICK_TILES)?.getOrNull(index)?.takeIf { it != "-" }

    override fun onStartListening() {
        val tile = qsTile ?: return
        val action = action()
        tile.label = action?.let(::label) ?: getString(R.string.tile_unset, index + 1)
        tile.state = if (action == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.updateTile()
    }

    private fun label(action: String) =
        if (action.startsWith(SH) || action.startsWith(NOTIFY) || action.startsWith(AGENT) || action.startsWith(TASK)) action.substringAfter(':').trim() else runtime?.gestureLabel(action) ?: action

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val action = action()
        if (action != null && (action.startsWith(SH) || action.startsWith(NOTIFY) || action.startsWith(AGENT) || action.startsWith(TASK))) {
            runtime?.routines?.fire(action)
            return
        }
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(Routines.EXTRA_ACTION, action ?: SETTINGS)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, index, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        const val SH = "sh:"
        const val NOTIFY = "notify:"
        const val AGENT = "agent:"
        const val TASK = "task:"
        const val SETTINGS = "settings"
    }
}

class QuickTile1 : QuickTile(0)

class QuickTile2 : QuickTile(1)

class QuickTile3 : QuickTile(2)

class LowEnergyTile : TileService() {
    private val runtime get() = (application as? App)?.runtime

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = if (runtime?.voice?.orb(Orb.LowEnergy) == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        val r = runtime ?: return
        r.useLowEnergy(!r.voice.orb(Orb.LowEnergy))
        onStartListening()
    }
}

class ScreenTile : TileService() {
    private val runtime get() = (application as? App)?.runtime

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val r = runtime ?: return
        if (ScreenAgent.on && ScreenAgent.closeShade()) {
            r.askAboutScreen(afterMs = SHADE_MS)
            return
        }
        val intent = VoiceActivity.asking(this, null)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        const val SHADE_MS = 650L
    }
}

class SkydiveTile : TileService() {
    private val runtime get() = (application as? App)?.runtime

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = if (runtime?.skydive?.state?.let { it != Skydive.State.Off } == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val r = runtime ?: return
        if (r.skydive.state != Skydive.State.Off) {
            r.skydive.stop()
            onStartListening()
            return
        }
        val intent = Intent(this, SkydiveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
