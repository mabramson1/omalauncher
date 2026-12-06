package dev.omalauncher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.dp
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.ui.KeyIndicated
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.ui.home.PinShortcutDialog
import dev.omalauncher.ui.home.appWidgetPreview

/** Android leaves asking before AppWidgetManager.requestPinAppWidget to the default home app, as it does for shortcuts. */
class PinWidgetActivity : ComponentActivity() {
    private val appWidgets get() = (application as App).runtime.widgets.appWidgets
    private var request: LauncherApps.PinItemRequest? = null
    private var pending = AppWidgetManager.INVALID_APPWIDGET_ID

    private val bind =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) place(pending) else appWidgets.discard(pending)
            finish()
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App) return finish()
        pending = savedInstanceState?.getInt(PENDING, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val pin =
            getSystemService(LauncherApps::class.java)
                .getPinItemRequest(intent)
                ?.takeIf { it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET && it.isValid }
        val info = pin?.getAppWidgetProviderInfo(this)
        if (pin == null || info == null) return finish()
        request = pin
        if (pending != AppWidgetManager.INVALID_APPWIDGET_ID) return
        val app = runCatching { packageManager.getApplicationLabel(getSystemService(LauncherApps::class.java).getApplicationInfo(info.provider.packageName, 0, info.profile)).toString() }.getOrNull()
        setContent {
            KeyIndicated {
                LauncherDirection {
                    PinShortcutDialog(
                        label = info.loadLabel(packageManager),
                        from = app,
                        loadIcon = { appWidgetPreview(this, info) },
                        onAdd = { add(info) },
                        onDismiss = ::finish,
                        iconSize = 96.dp,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(PENDING, pending)
    }

    private fun add(info: AppWidgetProviderInfo) {
        val id = appWidgets.allocate()
        if (appWidgets.bind(id, info)) {
            place(id)
            return finish()
        }
        pending = id
        val ask =
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        runCatching { bind.launch(ask) }.onFailure {
            appWidgets.discard(id)
            finish()
        }
    }

    private fun place(id: Int) {
        val accepted = runCatching { request?.isValid == true && request?.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) == true }.getOrDefault(false)
        if (accepted) appWidgets.add(id, (application as App).runtime.widgets.activePage) else appWidgets.discard(id)
    }

    private companion object {
        const val PENDING = "pending"
    }
}
