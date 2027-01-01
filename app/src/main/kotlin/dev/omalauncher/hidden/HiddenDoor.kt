package dev.omalauncher.hidden

import android.Manifest
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.R
import dev.omalauncher.system.hasPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import javax.net.ssl.SSLException

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenDoor(
    private val context: Context,
    private val log: (String) -> Unit,
) {
    enum class Need { Pairing, WirelessDebugging, WiFi }

    class Shut(
        val need: Need,
    ) : Exception(need.name)

    private val prefs = context.getSharedPreferences("background", Context.MODE_PRIVATE)
    private val kept = File(context.noBackupFilesDir, "adb-key")
    private val key by lazy { AdbKey.kept(kept) }
    private val finder = AdbFinder(context, log)
    private val opening = Mutex()
    private var helper: HiddenHelper? = null
    private var turnedOn = false

    var paired by mutableStateOf(prefs.getBoolean(PAIRED, kept.exists()))
        private set

    var entering by mutableStateOf(false)
        private set

    var trouble by mutableStateOf<String?>(null)
        private set

    private var code: String? = null

    @MainThread
    fun entered(typed: String) {
        code = typed.filter(Char::isDigit)
    }

    @MainThread
    private fun known(yes: Boolean) {
        if (paired == yes) return
        paired = yes
        prefs.edit { putBoolean(PAIRED, yes) }
    }

    private val resolver get() = context.contentResolver

    private fun on(setting: String) = Settings.Global.getInt(resolver, setting, 0) == 1

    private fun onWiFi(): Boolean {
        val net = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return net.allNetworks.any { net.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    private val mayTurnOn get() = context.hasPermission(Manifest.permission.WRITE_SECURE_SETTINGS)

    private fun turn(on: Boolean): Boolean = runCatching { Settings.Global.putInt(resolver, WIRELESS, if (on) 1 else 0) }.getOrDefault(false)

    var holds: () -> Boolean = { false }

    @MainThread
    suspend fun open(): HiddenHelper =
        opening.withLock {
            helper?.takeIf { it.alive }?.let { return it }
            linked { HiddenHelper.started(it, context.applicationInfo.sourceDir) }.also { helper = it }
        }

    @MainThread
    suspend fun leave(
        command: String,
        hello: String,
    ) = opening.withLock { linked { it.leave(command, hello) } }

    private suspend fun <T> linked(use: (AdbLink) -> T): T {
        if (!paired) throw Shut(Need.Pairing)
        if (!on(WIRELESS)) {
            if (!onWiFi()) throw Shut(Need.WiFi)
            if (!mayTurnOn || !turn(true)) throw Shut(Need.WirelessDebugging)
            turnedOn = true
            log("turned wireless debugging on")
        }
        try {
            return throughFreshPort<AdbFinder.Found, T>(next = { refused -> portBut(refused) }, startAgain = ::debuggingAgain) { at -> through(at, use) }
                ?: throw Shut(if (on(WIRELESS)) Need.WirelessDebugging else Need.WiFi)
        } finally {
            finder.stop()
        }
    }

    private suspend fun portBut(refused: AdbFinder.Found?): AdbFinder.Found? {
        finder.stop()
        finder.start()
        return withTimeoutOrNull(if (refused == null) FIND_MS else FIND_AGAIN_MS) { finder.debugging.first { it != null && it.port != refused?.port } }
    }

    private suspend fun debuggingAgain(): Boolean {
        if (!mayTurnOn || !turn(false)) return false
        delay(SETTLES_MS)
        log("wireless debugging didn't answer: turning it off and on")
        return turn(true)
    }

    private suspend fun <T> through(
        at: AdbFinder.Found,
        use: (AdbLink) -> T,
    ): T {
        val from = SystemClock.elapsedRealtime()
        val link =
            try {
                withContext(Dispatchers.IO) { hosts(at).firstWorking { AdbLink.to(it, key) } }
            } catch (e: SSLException) {
                log("not let in: ${e.message.orEmpty().lineSequence().first()}")
                known(false)
                throw Shut(Need.Pairing)
            }
        val made =
            withContext(Dispatchers.IO) {
                link.use {
                    if (!mayTurnOn) it.run("pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}").trim().takeIf(String::isNotEmpty)?.let { no -> log("can't turn it on by itself later: ${no.take(200)}") }
                    use(it)
                }
            }
        known(true)
        log("connected in ${SystemClock.elapsedRealtime() - from} ms")
        if (turnedOn && on(USB)) {
            turn(false)
            turnedOn = false
            log("turned wireless debugging off again")
        }
        return made
    }

    @MainThread
    suspend fun wait(need: Need) =
        when (need) {
            Need.Pairing -> pair()
            Need.WirelessDebugging -> until { on(WIRELESS) }
            Need.WiFi -> until { onWiFi() }
        }

    private suspend fun until(ready: () -> Boolean) {
        while (!ready()) delay(LOOK_MS)
        delay(SETTLES_MS)
    }

    @MainThread
    suspend fun pair() {
        if (paired) return
        finder.start()
        trouble = null
        code = null
        var shown: AdbFinder.Found? = null
        var refused: Int? = null
        try {
            while (true) {
                val open = finder.debugging.value
                if (open != null && open.port != refused) {
                    if (letsIn(open)) return known(true)
                    refused = open.port
                }
                val pairing = finder.pairing.value
                if (pairing != null && pairing !== shown) {
                    shown = pairing
                    HiddenCode.ask(context, wrong = false)
                }
                val typed = code
                if (typed != null && pairing != null) {
                    code = null
                    if (exchange(pairing, typed)) {
                        HiddenCode.done(context)
                        return known(true)
                    }
                    HiddenCode.ask(context, wrong = true)
                }
                delay(LOOK_MS)
            }
        } finally {
            finder.stop()
            entering = false
            HiddenCode.away(context)
        }
    }

    private suspend fun letsIn(at: AdbFinder.Found): Boolean =
        withContext(Dispatchers.IO) { runCatching { hosts(at).firstWorking { AdbLink.to(it, key) }.close() }.isSuccess }.also { log(if (it) "already paired" else "not paired yet") }

    private suspend fun exchange(
        at: AdbFinder.Found,
        typed: String,
    ): Boolean {
        entering = true
        try {
            withContext(Dispatchers.IO) { hosts(at).firstWorking { AdbPairing(key).pair(it, typed) } }
            log("paired")
            trouble = null
            return true
        } catch (_: AdbPairing.WrongCode) {
            log("wrong code")
            trouble = context.getString(R.string.background_wrong_code)
        } catch (e: IOException) {
            log("pairing failed: $e")
            trouble = e.message
        } finally {
            entering = false
        }
        return false
    }

    private fun hosts(at: AdbFinder.Found) = listOf(InetSocketAddress(InetAddress.getByName(ShellScreen.HERE), at.port), InetSocketAddress(at.host, at.port))

    @WorkerThread
    private fun <T> List<InetSocketAddress>.firstWorking(use: (InetSocketAddress) -> T): T {
        val (own, wifi) = this
        return try {
            use(own)
        } catch (e: AdbPairing.WrongCode) {
            throw e
        } catch (e: IOException) {
            log("own address: ${e.message.orEmpty().lineSequence().first()}")
            use(wifi)
        }
    }

    @MainThread
    suspend fun close() =
        opening.withLock {
            val h = helper
            helper = null
            withContext(Dispatchers.IO) { h?.close() }
            if (turnedOn && (on(USB) || !holds())) turn(false)
            turnedOn = false
        }

    @MainThread
    suspend fun release() =
        opening.withLock {
            if (helper?.alive == true) return@withLock
            if (turnedOn) turn(false)
            turnedOn = false
        }

    @MainThread
    suspend fun wirelessOff() =
        opening.withLock {
            if (helper?.alive == true && !on(USB)) return@withLock
            if (mayTurnOn && on(WIRELESS)) turn(false)
            turnedOn = false
        }

    val turnsItself get() = mayTurnOn

    val opensByItself get() = helper?.alive == true || (paired && (on(WIRELESS) || (mayTurnOn && onWiFi())))

    companion object {
        private const val PAIRED = "paired"
        const val WIRELESS = "adb_wifi_enabled"
        const val USB = Settings.Global.ADB_ENABLED
        private const val FIND_MS = 12_000L
        private const val FIND_AGAIN_MS = 5_000L
        private const val LOOK_MS = 250L
        private const val SETTLES_MS = 1_000L
    }
}
