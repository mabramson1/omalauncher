package dev.omalauncher.speed

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.profileinstaller.ProfileInstaller
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.page.IPageHelper
import dev.omalauncher.system.declares
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream

internal class Compiler(
    private val context: Context,
    private val scope: CoroutineScope,
    private val afterUpdates: () -> Boolean,
    private val idle: () -> Boolean,
    private val restarts: suspend () -> Unit,
) {
    private val prefs = context.getSharedPreferences("speed", Context.MODE_PRIVATE)
    private val packages = context.packageManager
    private var helper by mutableStateOf<IPageHelper?>(null)

    var state by mutableStateOf<Compiled?>(null)
        private set

    var working by mutableStateOf(false)
        private set

    var trouble by mutableStateOf<String?>(null)
        private set

    private val reinstalls = context.declares(Manifest.permission.REQUEST_INSTALL_PACKAGES) && context.applicationInfo.splitSourceDirs.isNullOrEmpty()

    val byHelper: Boolean get() = helper != null

    val offered: Boolean get() = byHelper || reinstalls

    fun allowed(): Boolean = packages.canRequestPackageInstalls()

    suspend fun look() {
        state = withContext(Dispatchers.IO) { Compiled.of(runsCompiled(), filter() ?: BY_COMMAND.takeIf { prefs.getInt(BY_HELPER, 0) == BuildConfig.VERSION_CODE }) }
    }

    @WorkerThread
    private fun runsCompiled() = runCatching { File("/proc/self/maps").useLines { OatFile.runs(it, context.packageName) } }.getOrDefault(false)

    @WorkerThread
    private fun filter(): String? =
        OatFile.folders(Build.SUPPORTED_ABIS.toList()).firstNotNullOfOrNull { isa ->
            runCatching { File(context.applicationInfo.sourceDir).resolveSibling("oat/$isa/base.odex").inputStream().use { OatFile.filter(it.head(HEAD_BYTES)) } }.getOrNull()
        }

    private fun InputStream.head(most: Int): ByteArray {
        val bytes = ByteArray(most)
        var n = 0
        while (n < most) {
            val read = read(bytes, n, most - n)
            if (read < 0) break
            n += read
        }
        return bytes.copyOf(n)
    }

    suspend fun afterUpdate() {
        look()
        if (prefs.getBoolean(TELLS, false)) {
            prefs.edit { remove(TELLS) }
            if (state == Compiled.Running) Toast.makeText(context, R.string.performance_compile_done, Toast.LENGTH_LONG).show()
        }
        if (!afterUpdates()) return
        delay(SETTLES_MS * 2)
        snapshotFlow { working }.first { !it }
        look()
        if (!compilesByItself(afterUpdates(), state ?: return, BuildConfig.VERSION_CODE, prefs.getInt(TRIED, 0))) return
        if (!idle() || state == Compiled.Not && !byHelper && !(reinstalls && allowed())) return
        Toast.makeText(context, R.string.performance_compile_by_itself, Toast.LENGTH_LONG).show()
        now()
    }

    @MainThread
    fun helped(
        h: IPageHelper?,
        note: (String) -> Unit,
    ) {
        helper = h
        if (h == null || prefs.getInt(BY_HELPER, 0) == BuildConfig.VERSION_CODE) return
        scope.launch {
            delay(SETTLES_MS)
            if (working) return@launch
            working = true
            try {
                look()
                if (state == Compiled.Not) note("compiled this version's startup: ${compile(h)}")
                look()
            } finally {
                working = false
            }
        }
    }

    private suspend fun compile(h: IPageHelper): String =
        withContext(Dispatchers.IO) {
            ProfileInstaller.writeProfile(context)
            val said = runCatching { h.runFor(arrayOf("cmd", "package", "compile", "-m", "speed-profile", "-f", context.packageName), COMPILES_MS) }.getOrElse(Throwable::toString).trim()
            if (DONE in said) prefs.edit { putInt(BY_HELPER, BuildConfig.VERSION_CODE) }
            said
        }

    @MainThread
    fun allow() {
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @MainThread
    fun restart() {
        scope.launch { restarts() }
    }

    @MainThread
    fun now() {
        if (working) return
        working = true
        trouble = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { prefs.edit(commit = true) { putInt(TRIED, BuildConfig.VERSION_CODE).putBoolean(TELLS, true) } }
                val said = helper?.takeIf { state != Compiled.NextStart }?.let { compile(it) }
                look()
                when {
                    state == Compiled.NextStart || said?.contains(DONE) == true -> restarts()
                    reinstalls && allowed() -> reinstall()
                    else -> throw IOException(said?.ifBlank { null } ?: context.getString(R.string.performance_compile_allow_how))
                }
                look()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                prefs.edit { remove(TELLS) }
                trouble = e.message ?: e.toString()
            } finally {
                working = false
            }
        }
    }

    private suspend fun reinstall() {
        val answer = CompletableDeferred<String?>()
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            val asks = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                            runCatching { context.startActivity(asks.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { answer.complete(it.toString()) }
                        }

                        PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> answer.complete(null)

                        else -> answer.complete(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: context.getString(R.string.performance_compile_failed))
                    }
                }
            }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ANSWER), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            withContext(Dispatchers.IO) { commit() }
            withTimeoutOrNull(ANSWER_MS) { answer.await() }?.let { throw IOException(it) }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    @WorkerThread
    private fun commit() {
        val profile = profile() ?: throw IOException(context.getString(R.string.performance_compile_no_profile))
        val apk = File(context.applicationInfo.sourceDir)
        val installer = packages.packageInstaller
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length() + profile.size)
                setInstallReason(PackageManager.INSTALL_REASON_USER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(packages.getInstallSourceInfo(context.packageName).packageSource)
            }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.write("base.apk", apk.length(), apk.inputStream())
                val metadata = dexMetadata(profile)
                session.write("base.dm", metadata.size.toLong(), metadata.inputStream())
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, Intent(ANSWER).setPackage(context.packageName), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private fun PackageInstaller.Session.write(
        name: String,
        size: Long,
        from: InputStream,
    ) = from.use { source ->
        openWrite(name, 0, size).use { out ->
            source.copyTo(out)
            fsync(out)
        }
    }

    @WorkerThread
    private fun profile(): ByteArray? {
        ProfileInstaller.writeProfile(context)
        val user = Process.myUid() / UIDS_A_USER
        return runCatching { File("/data/misc/profiles/cur/$user/${context.packageName}/primary.prof").readBytes() }.getOrNull()?.takeIf(::isProfile)
    }

    private companion object {
        const val DONE = "Success"
        const val BY_COMMAND = "speed-profile"
        const val ANSWER = "dev.omalauncher.COMPILED"
        const val TRIED = "compile-tried"
        const val TELLS = "compile-tells"
        const val BY_HELPER = "compiled-by-helper"
        const val SETTLES_MS = 10_000L
        const val ANSWER_MS = 180_000L
        const val COMPILES_MS = 300_000L
        const val HEAD_BYTES = 64 * 1024
        const val UIDS_A_USER = 100_000
    }
}
