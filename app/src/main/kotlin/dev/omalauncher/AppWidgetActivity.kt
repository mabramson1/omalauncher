package dev.omalauncher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import dev.omalauncher.widgets.AppWidgets
import dev.omalauncher.widgets.needsConfiguring

class AppWidgetActivity : ComponentActivity() {
    private val appWidgets get() = (application as App).runtime.widgets.appWidgets
    private val id get() = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    private val page get() = intent.getIntExtra(PAGE, 1)
    private val reconfiguring get() = intent.getBooleanExtra(RECONFIGURE, false)
    private var settled = false

    private val bind =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) configure() else cancel()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App || id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        if (savedInstanceState != null) return
        if (reconfiguring) {
            settled = true
            return runCatching { appWidgets.configure(this, id, CONFIGURE) }.getOrElse { finish() }
        }
        if (appWidgets.info(id) != null) return configure()
        val provider = IntentCompat.getParcelableExtra(intent, AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, ComponentName::class.java) ?: return cancel()
        val user = IntentCompat.getParcelableExtra(intent, AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, UserHandle::class.java)
        val ask =
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
                .apply { if (user != null) putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, user) }
        runCatching { bind.launch(ask) }.onFailure { cancel() }
    }

    private fun configure() {
        val info = appWidgets.info(id) ?: return cancel()
        if (!needsConfiguring(info)) return done()
        runCatching { appWidgets.configure(this, id, CONFIGURE) }.onFailure { done() }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != CONFIGURE) return
        when {
            reconfiguring -> finish()
            resultCode == RESULT_OK -> done()
            else -> cancel()
        }
    }

    private fun done() {
        settled = true
        appWidgets.add(id, page)
        finish()
    }

    private fun cancel() {
        settled = true
        appWidgets.discard(id)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !settled && application is App && id != AppWidgetManager.INVALID_APPWIDGET_ID) appWidgets.discard(id)
    }

    companion object {
        private const val PAGE = "page"
        private const val RECONFIGURE = "reconfigure"
        private const val CONFIGURE = 1

        fun reconfigure(
            context: Context,
            id: Int,
        ) {
            val start =
                Intent(context, AppWidgetActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(RECONFIGURE, true)
            runCatching { context.startActivity(start) }
        }

        fun add(
            context: Context,
            appWidgets: AppWidgets,
            info: AppWidgetProviderInfo,
            page: Int,
        ) {
            val id = appWidgets.allocate()
            if (appWidgets.bind(id, info) && !needsConfiguring(info)) return appWidgets.add(id, page)
            val start =
                Intent(context, AppWidgetActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
                    .putExtra(PAGE, page)
            runCatching { context.startActivity(start) }.onFailure { appWidgets.discard(id) }
        }
    }
}
