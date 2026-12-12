package dev.omalauncher.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.edit
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.ui.home.Happening
import dev.omalauncher.ui.home.Heard
import dev.omalauncher.ui.home.HomeRule
import dev.omalauncher.ui.home.HomeSchedule
import dev.omalauncher.ui.home.Situation
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.runtime.MediaListener
import dev.omalauncher.widgets.runtime.PhoneLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDateTime

class Routines(
    private val context: Context,
    private val style: StyleStore,
    private val location: PhoneLocation,
    private val scope: CoroutineScope,
    private val calendar: () -> Flow<Value>,
    private val notificationUpdates: () -> Flow<Value>?,
    private val shell: suspend (String) -> Unit,
    private val agent: (String) -> Unit,
) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("routines", Context.MODE_PRIVATE)
    private var job: Job? = null
    private var watcher: Job? = null

    var hidden by mutableStateOf(emptySet<String>())
        private set

    var active by mutableStateOf(emptyList<HomeRule>())
        private set

    var foreground = false

    val dndAllowed get() = MediaListener.connected != null

    private var events = emptyList<Happening>()
    private var charging = false
    private var bluetooth = emptyList<String>()
    private var started = prefs.getStringSet(STARTED, emptySet()).orEmpty()
    private val heard = HashSet<String>()
    private var listening = false

    @MainThread
    fun start() {
        if (job != null) return
        job =
            scope.launch {
                while (true) {
                    tick()
                    delay(TICK_MS)
                }
            }
        watcher =
            scope.launch {
                snapshotFlow { HomeSchedule.parse(style.style[Style.HOME_SCHEDULE]).rules }.distinctUntilChanged().collectLatest { rules -> watch(rules) }
            }
    }

    private suspend fun watch(rules: List<HomeRule>) =
        coroutineScope {
            if (rules.any { it.during != null }) {
                launch {
                    calendar().collect { v ->
                        events = happenings(v)
                        tick()
                    }
                }
            }
            if (rules.any { it.charging }) {
                launch {
                    chargingUpdates().collect {
                        charging = it
                        tick()
                    }
                }
            }
            if (rules.any { it.bluetooth != null }) {
                launch {
                    bluetoothUpdates().collect {
                        bluetooth = it
                        tick()
                    }
                }
            }
            if (rules.any { it.notified != null }) {
                launch {
                    listening = false
                    notificationUpdates()?.collect { v -> hear(rules, v) }
                }
            }
        }

    private fun situation(rules: List<HomeRule>) =
        Situation(LocalDateTime.now(), if (rules.any { it.needsLocation }) location.lastPlace() else null, events, charging, bluetooth)

    @MainThread
    fun tick() {
        val lines = style.style[Style.HOME_SCHEDULE]
        val rules = HomeSchedule.parse(lines).rules
        val now = situation(rules)
        val matching = rules.filter { it.matches(now) }
        active = matching
        hidden = matching.flatMapTo(HashSet()) { it.hide }
        quiet(matching.any { it.dnd })
        val on = matching.mapTo(HashSet()) { it.toString() }
        for (rule in matching) if (rule.toString() !in started) rule.then?.let(::fire)
        if (style.style[Style.ROUTINE_CUES] && cueWorthy(matching, on)) cue(on.size >= started.size)
        if (on != started) {
            started = on
            prefs.edit { putStringSet(STARTED, on) }
        }
    }

    private fun cueWorthy(
        matching: List<HomeRule>,
        on: Set<String>,
    ): Boolean {
        val changed = (on - started) + (started - on)
        if (changed.isEmpty()) return false
        val rules = HomeSchedule.parse(style.style[Style.HOME_SCHEDULE]).rules.associateBy { it.toString() }
        return changed.any { key -> (rules[key] ?: matching.firstOrNull { it.toString() == key })?.let { it.dnd || it.page != null || it.hide.isNotEmpty() } ?: true }
    }

    private fun cue(starting: Boolean) {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        if (!vibrator.hasVibrator()) return
        val effect = if (starting) VibrationEffect.createWaveform(longArrayOf(0, 40, 90, 40), -1) else VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)
        runCatching { vibrator.vibrate(effect) }
    }

    private fun hear(
        rules: List<HomeRule>,
        value: Value,
    ) {
        val items = ((value as? Obj)?.fields?.get("items") as? Lst)?.items.orEmpty().filterIsInstance<Obj>()
        val fresh = ArrayList<Heard>()
        for (o in items) {
            val f = o.fields
            val id = "${(f["key"] as? Str)?.v}@${(f["time"] as? Num)?.v}"
            if (heard.add(id) && listening) fresh += Heard((f["app"] as? Str)?.v.orEmpty(), (f["package"] as? Str)?.v.orEmpty(), (f["title"] as? Str)?.v.orEmpty(), (f["text"] as? Str)?.v.orEmpty())
        }
        if (heard.size > MAX_HEARD) heard.clear()
        listening = true
        if (fresh.isEmpty()) return
        val now = situation(rules)
        for (n in fresh) for (rule in rules) if (rule.hears(n, now)) rule.then?.let(::fire)
    }

    fun fire(action: String) {
        val a = action.trim()
        Log.i(TAG, "routine: $a")
        when {
            a.startsWith(NOTIFY) -> context.postNotification(CHANNEL, context.getString(R.string.routines_channel), a.removePrefix(NOTIFY).trim(), null)
            a.startsWith(AGENT) -> agent(a.removePrefix(AGENT).trim())
            a.startsWith(SH) -> scope.launch { runCatching { shell(a.removePrefix(SH).trim()) }.onFailure { Log.w(TAG, "routine sh failed", it) } }
            else -> {
                val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_ACTION, a)
                if (foreground || isHome()) {
                    runCatching { context.startActivity(intent) }.onFailure { offer(intent, a) }
                } else {
                    offer(intent, a)
                }
            }
        }
    }

    private fun offer(
        intent: Intent,
        action: String,
    ) {
        val tap = PendingIntent.getActivity(context, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        context.postNotification(CHANNEL, context.getString(R.string.routines_channel), context.getString(R.string.routines_tap_to, action), null, tap)
    }

    private fun isHome() = context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true

    private fun quiet(wanted: Boolean) {
        val listener = MediaListener.connected ?: return
        val ours = prefs.getBoolean(DND_OURS, false)
        val filter = notifications.currentInterruptionFilter
        runCatching {
            when {
                wanted && filter == NotificationManager.INTERRUPTION_FILTER_ALL -> {
                    listener.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
                    prefs.edit { putBoolean(DND_OURS, true) }
                }
                !wanted && ours -> {
                    if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) listener.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_ALL)
                    prefs.edit { putBoolean(DND_OURS, false) }
                }
            }
        }.onFailure { Log.w(TAG, "couldn't change Do Not Disturb", it) }
    }

    private fun chargingUpdates(): Flow<Boolean> =
        callbackFlow {
            fun now() = (context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            trySend(now())
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                }
            val receiver = context.registerNotExported(filter) { i -> trySend(i.action == Intent.ACTION_POWER_CONNECTED) }
            awaitClose { context.unregisterReceiver(receiver) }
        }.distinctUntilChanged()

    @SuppressLint("MissingPermission")
    private fun bluetoothUpdates(): Flow<List<String>> =
        callbackFlow {
            val allowed = Build.VERSION.SDK_INT < 31 || context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (!allowed || adapter == null) {
                trySend(emptyList())
                awaitClose {}
                return@callbackFlow
            }
            val profiles = HashMap<Int, BluetoothProfile>()

            fun names() = synchronized(profiles) { profiles.values.flatMap { p -> runCatching { p.connectedDevices }.getOrDefault(emptyList()) } }.mapNotNull { runCatching { it.name }.getOrNull() }.distinct()
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        c: Context,
                        i: Intent,
                    ) {
                        launch {
                            delay(BLUETOOTH_SETTLE_MS)
                            trySend(names())
                        }
                    }
                }
            val filter =
                IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED) else context.registerReceiver(receiver, filter)
            val listener =
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(
                        profile: Int,
                        proxy: BluetoothProfile,
                    ) {
                        synchronized(profiles) { profiles[profile] = proxy }
                        trySend(names())
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        synchronized(profiles) { profiles.remove(profile) }
                    }
                }
            for (p in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) runCatching { adapter.getProfileProxy(context, listener, p) }
            awaitClose {
                context.unregisterReceiver(receiver)
                synchronized(profiles) { for ((p, proxy) in profiles) runCatching { adapter.closeProfileProxy(p, proxy) } }
            }
        }.map { it.sorted() }.distinctUntilChanged()

    companion object {
        const val EXTRA_ACTION = "dev.omalauncher.ROUTINE_ACTION"
        private const val TAG = "routines"
        private const val TICK_MS = 60_000L
        private const val BLUETOOTH_SETTLE_MS = 1_500L
        private const val MAX_HEARD = 2_000
        private const val DND_OURS = "dnd_ours"
        private const val STARTED = "started"
        private const val CHANNEL = "routines"
        private const val NOTIFY = "notify:"
        private const val SH = "sh:"
        private const val AGENT = "agent:"

        fun happenings(value: Value): List<Happening> =
            ((value as? Obj)?.fields?.get("events") as? Lst)?.items.orEmpty().filterIsInstance<Obj>().mapNotNull { o ->
                val f = o.fields
                val start = (f["start"] as? Num)?.v?.toLong() ?: return@mapNotNull null
                val end = (f["end"] as? Num)?.v?.toLong() ?: return@mapNotNull null
                Happening((f["title"] as? Str)?.v.orEmpty(), (f["calendar"] as? Str)?.v.orEmpty(), start, end)
            }
    }
}
