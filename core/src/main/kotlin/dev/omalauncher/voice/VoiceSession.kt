package dev.omalauncher.voice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Uri
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.linux.AGENTS
import dev.omalauncher.linux.Agent
import dev.omalauncher.linux.AgentStore
import dev.omalauncher.linux.JobState
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.ScreenTasks
import dev.omalauncher.skydive.AskFirst
import dev.omalauncher.linux.killTree
import dev.omalauncher.linux.GuestImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.Reference
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors

@MainThread
class VoiceSession(
    private val context: Context,
    private val proot: Proot,
    private val agents: AgentStore,
    private val speaker: Speaker,
    private val setup: VoiceSetup,
    private val screenUsedSince: (Long) -> Boolean = { false },
    private val isScreenShot: (String) -> Boolean = { false },
    private val trail: () -> List<List<String>> = { emptyList() },
    private val fastPath: (String) -> String? = { null },
    private val skydive: (String?) -> Boolean = { false },
    private val quickly: (String) -> Boolean = { false },
    private val soon: (String) -> Unit = {},
    private val stopScreen: () -> Unit = {},
    private val goOn: () -> Unit = {},
    private val quick: suspend (Quick) -> Quick.Done? = { null },
    private val canSkydive: () -> Boolean = { false },
    private val liveApps: () -> List<String>? = { null },
    private val tasks: Tasks? = null,
) {
    class Tasks(
        val knows: (String) -> Boolean,
        val keep: (String, List<List<String>>) -> Boolean,
    )

    enum class Phase { Off, Starting, Idle, Thinking, Working, Approval }

    /**
     * A line of the conversation: [who] is "you", "agent", "note", "image" (one the agent read: [text] is a file in
     * [dir], a bar, then its guest path) or "you-image" (one the user attached: [text] is its file, a bar, its guest path).
     */
    data class Entry(
        val who: String,
        val text: String,
    ) {
        val byUser get() = who == "you" || who == "you-image"
    }

    data class Approval(
        val id: String,
        val act: Act,
        val label: String,
        val said: String,
        val detail: String,
        val key: String?,
        val choices: List<String>? = null,
        val yesNo: Boolean = false,
    )

    data class About(
        val note: String,
        val prompt: String,
    )

    sealed interface Attachment {
        data class Picture(
            val file: File,
            val guestPath: String,
            val video: Long = 0,
        ) : Attachment

        data class Pasted(
            val text: String,
        ) : Attachment
    }

    val voiceAgents: List<Agent> get() = agents.installed.filter { it.bin in VOICE_LINKS }

    val linked: List<Agent> get() = AGENTS.filter { it.bin in VOICE_LINKS }

    fun talksTo(agent: Agent?) = agent != null && agent.bin in VOICE_LINKS

    var installing by mutableStateOf<Agent?>(null)
        private set

    val installState: JobState get() = installing?.let { agents.states[it.bin] } ?: JobState.Idle

    private val scope = MainScope()

    fun install(to: Agent) {
        installing = to
        if (agents.states[to.bin] is JobState.Working) return
        scope.launch {
            if (!agents.install(to) || installing != to) return@launch
            installing = null
            if (agent == null) {
                wanted = to
                if (screens > 0) wake()
            } else if (screens > 0) {
                switchTo(to)
            } else {
                prefer(to)
            }
        }
    }

    fun opensFor(agent: Agent?) = talksTo(agent) && Speech.available(context)

    val canTalk get() = voiceAgents.isNotEmpty() && Speech.available(context)

    private var wanted: Agent? = null

    fun prefer(to: Agent) {
        if (!talksTo(to) || busy) return
        if (agent == null) {
            wanted = to
        } else if (to.bin != agent?.bin) {
            stopAgent()
            load(to)
            saveSettings()
            if (screens > 0) start()
        }
    }

    var agent by mutableStateOf<Agent?>(null)
        private set
    var phase by mutableStateOf(Phase.Off)
        private set
    val transcript = mutableStateListOf<Entry>()

    val attached = mutableStateListOf<Attachment>()

    var attaching by mutableIntStateOf(0)
        private set

    /** Not in /tmp, which is emptied as the launcher starts. */
    private val pictures = GuestImages(context, File(proot.home, ".cache/omalauncher/voice-images"), proot::guestPath, prefix = "picture")

    /** Content a keyboard sends can only be read while the object it came with lives: [keep] is held until it's copied. */
    fun attachPicture(
        uri: Uri,
        mime: String? = null,
        keep: Any? = null,
        then: (Attachment.Picture) -> Unit = {},
    ) {
        attaching++
        scope.launch {
            val file =
                withContext(Dispatchers.IO) {
                    pictures.dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(MAX_PICTURES - 1)?.forEach { it.delete() }
                    pictures.save(uri, mime).also { Reference.reachabilityFence(keep) }?.also(::shrink)
                }
            attaching--
            val guest = file?.let(pictures::guestPath)
            if (file == null || guest == null) {
                file?.delete()
                notice = str(R.string.voice_attach_failed)
                return@launch
            }
            val picture = Attachment.Picture(file, guest)
            attached += picture
            then(picture)
        }
    }

    fun attachText(text: String) {
        if (text.isNotBlank()) attached += Attachment.Pasted(text.trim())
    }

    fun detach(a: Attachment) {
        attached.remove(a)
        if (a is Attachment.Picture) files.execute { a.file.delete() }
    }

    var reply by mutableStateOf("")
        private set

    val steps = mutableStateListOf<String>()

    val approvals = mutableStateListOf<Approval>()

    var notice by mutableStateOf<String?>(null)

    val needsLogin get() = notice?.let(::needsLogin) == true

    fun loggingIn() {
        stopAgent()
        notice = null
        aboutSent?.let { about = it }
    }

    var since by mutableLongStateOf(0L)
        private set

    var turns by mutableIntStateOf(0)
        private set
    val busy get() = turns > 0

    val messageWaits get() = turns > 1 && link?.foldsPrompts == false

    val allowsAllUnlessTold get() = setup.allowsAll

    var approveAll by mutableStateOf(setup.allowsAll)
        private set

    var typing by mutableStateOf(false)
        private set

    var unseen by mutableStateOf<String?>(null)
        private set

    fun seen() {
        unseen = null
    }

    private fun tell(text: String?) {
        if (typing && screens == 0) unseen = text
    }

    private var toldTyping = false

    var canResume by mutableStateOf(false)
        private set

    private var anew = false

    private var about: About? = null

    private var aboutNoted = false

    private var aboutSent: About? = null

    private var sent = 0

    private var link: AgentLink? = null
    private var process: Process? = null

    private var session: String? = null
    private val always = HashSet<String>()
    private var buffer = ""
    private var afterTool = false

    private var keptEarly = false

    private var hushed = false

    private var held: ArrayList<String>? = null

    private var lastEvent = 0L
    private var doneAt = 0L

    private var asked = 0L
    private var heardBack = false

    private var silentNotice: String? = null
    private var restarts = 0
    private var screens = 0
    private val complaints = ArrayDeque<String>()
    private val main = Handler(Looper.getMainLooper())

    /** A write to a full pipe blocks. */
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "voice-write").apply { isDaemon = true } }

    private val files = Executors.newSingleThreadExecutor { Thread(it, "voice-files").apply { isDaemon = true } }

    val dir get() = File(context.filesDir, "voice")

    val feed = VideoFeed()

    val history by lazy { TaskHistory(File(dir, "history.json")) }

    private var running: Pair<String, Long>? = null

    private var hinted = false

    private var checkIns: Job? = null

    private var watching: Job? = null

    private var watchTurn = false

    /** Not in /tmp, which is emptied as the launcher starts. */
    private fun trace(
        way: Char,
        line: String,
    ) = files.execute {
        runCatching {
            val log = File(proot.home, ".cache/omalauncher/voice-agent.log").apply { parentFile?.mkdirs() }
            if (log.length() > 1_000_000) log.writeText(log.readText().takeLast(500_000))
            log.appendText("${System.currentTimeMillis() % 100_000_000} $way ${line.take(4000)}\n")
        }
    }
    private val settingsFile get() = File(dir, "settings.json")

    /**
     * Compose: the first to ask for the session can be the drawer's snapshotFlow, whose snapshot is read-only, and a
     * write there throws: the states below start with these settings instead of being written in init.
     */
    private val saved = readJson(settingsFile)

    // Saved in three letters ("deu") before Speaker named the engine's languages in two.
    var language by mutableStateOf(saved?.optString("language")?.ifEmpty { null }?.let(AppLanguage::short))
        private set

    var voice by mutableStateOf(saved?.optString("voice")?.ifEmpty { null })
        private set

    var rate by mutableFloatStateOf(savedRate(saved))
        private set

    var sendAfter by mutableLongStateOf(savedSendAfter(saved))
        private set

    val quietHandsFree: Long get() = sendAfter.takeIf { it != 0L && it != DEFAULT_SEND_AFTER } ?: HANDS_FREE_QUIET_MS

    var homeBubble by mutableStateOf(saved?.optBoolean("homeBubble", true) ?: true)
        private set

    private val orbs = Orb.entries.associateWith { mutableStateOf(saved?.optBoolean(it.key, it.default) ?: it.default) }

    fun orb(o: Orb): Boolean = orbs.getValue(o).value

    internal var wakePhrase by mutableStateOf(WakeWordModel.phrase(saved?.optString("wakePhrase"), saved?.optString("wakeWords")))
        private set

    internal fun useWakePhrase(p: WakeWordModel.Phrase) {
        wakePhrase = p
        SpokenStop.answersTo(p.said.takeIf { p.own })
        saveSettings()
    }

    init {
        SpokenStop.answersTo(wakePhrase.said.takeIf { wakePhrase.own })
    }

    var readsMessages by mutableStateOf(saved?.optBoolean("readsMessages") == true)
        private set

    var readsFrom by mutableStateOf(saved?.optJSONArray("readsFrom")?.let { a -> (0 until a.length()).map(a::optString).toSet() } ?: emptySet<String>())
        private set

    fun useReadsMessages(on: Boolean) {
        readsMessages = on
        saveSettings()
    }

    fun useReadsFrom(people: Set<String>) {
        readsFrom = people
        saveSettings()
    }

    var headphones by mutableStateOf(saved?.optJSONObject("headphones")?.let { o -> o.keys().asSequence().associateWith { o.optBoolean(it) } } ?: emptyMap<String, Boolean>())
        private set

    fun useHeadphones(
        name: String,
        on: Boolean,
    ) {
        headphones = headphones + (name to on)
        saveSettings()
    }

    var apart by mutableStateOf(false)

    internal var whileLocked by mutableStateOf(saved?.optBoolean("whileLocked") == true)
        private set

    internal fun useWhileLocked(on: Boolean) {
        whileLocked = on
        saveSettings()
    }

    internal var onlyMe by mutableStateOf(saved?.optBoolean("onlyMe") == true)
        private set

    internal fun useOnlyMe(on: Boolean) {
        onlyMe = on
        saveSettings()
    }

    val talkHere get() = orb(Orb.Here)

    internal var woken by mutableStateOf<Lead?>(null)

    var geminiVoice by mutableStateOf(saved?.optString("geminiVoice")?.takeIf { it in GeminiVoice.VOICES } ?: GeminiVoice.VOICES.first())
        private set

    fun useGeminiVoice(name: String) {
        geminiVoice = name
        tellSpeaker()
        saveSettings()
    }

    var geminiReads by mutableStateOf(saved?.optBoolean("geminiReads") == true)
        private set

    fun useGeminiReads(on: Boolean) {
        geminiReads = on
        tellSpeaker()
        saveSettings()
    }

    private fun tellSpeaker() = speaker.use(language, voice, rate, geminiVoice.takeIf { geminiReads })

    internal val log = OmaLog(SystemClock::elapsedRealtime) { LocalTime.now().truncatedTo(ChronoUnit.SECONDS).toString() }

    init {
        tellSpeaker()
        speaker.sounded = log::sounded
        speaker.tell = log::note
    }

    fun useVoice(
        language: String?,
        voice: String?,
        rate: Float,
    ) {
        this.language = language
        this.voice = voice
        this.rate = rate
        tellSpeaker()
        saveSettings()
    }

    fun useSendAfter(ms: Long) {
        sendAfter = ms
        saveSettings()
    }

    fun end() {
        seen()
        stopAgent()
    }

    fun showHomeBubble(on: Boolean) {
        homeBubble = on
        saveSettings()
    }

    fun useOrb(
        o: Orb,
        on: Boolean,
    ) {
        orbs.getValue(o).value = on
        saveSettings()
        if (o == Orb.Fast && link?.fast != on && !busy && process != null) stopAgent()
        if (o == Orb.Watch || o == Orb.Video) watch()
    }

    fun askWhenAttached(text: String) {
        if (settledOffer(text)) return
        val q = quickOf(text) ?: return askAgent(text)
        hushed = false
        held = null
        scope.launch {
            val did =
                runCatching { quick(q) }.getOrElse {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "the phone couldn't do it", it)
                    null
                }
            if (did == null) askAgent(text) else phoneDid(SpokenStop.unnamed(text).trim(), did)
        }
    }

    internal fun quickOf(text: String): Quick? {
        if (!orb(Orb.Quick) || approvals.isNotEmpty() || !onlyGlanced(attached, looked)) return null
        val said = SpokenStop.unnamed(text)
        if (SpokenStop.matches(said) || SpokenStop.hushes(said)) return null
        val q = Quick.read(said, LocalTime.now()) ?: return null
        val talking = System.currentTimeMillis() - doneAt < TALKING_MS
        return q.takeUnless {
            (busy && (it.onScreen || (it is Quick.Media && !it.named))) ||
                (screens > 0 && (it is Quick.Scroll || it == Quick.Go("back"))) ||
                (it is Quick.Agenda && it.vague && (busy || talking))
        }
    }

    private val phoneDid = ArrayDeque<String>()

    private fun phoneDid(
        said: String,
        did: Quick.Done,
    ) {
        seen()
        notice = null
        log.asked(said, typing)
        transcript += Entry("you", said)
        transcript += if (did.aloud == null) Entry("note", "✓ ${did.note}") else Entry("agent", did.aloud)
        saveTranscript()
        did.aloud?.let { say(it) }
        log.ended("done on the phone")
        phoneDid += did.note.take(NOTE_KEPT)
        while (phoneDid.size > MOST_DID) phoneDid.removeFirst()
        dropGlances()
    }

    private fun dropGlances() {
        for (a in attached.toList()) if (glanced(a, looked)) detach(a)
        looked = null
    }

    private class Offer(
        val id: String,
        val yes: () -> Unit,
        val no: () -> Unit,
        val late: () -> Unit,
    )

    private var offer: Offer? = null

    private fun offer(
        label: String,
        late: () -> Unit = {},
        no: () -> Unit = {},
        yes: () -> Unit,
    ) {
        val o = Offer("$OFFER${SystemClock.uptimeMillis()}", yes, no, late)
        offer = o
        approvals += Approval(o.id, Act(Act.Verb.Tool), label, label, "", null, listOf(str(R.string.voice_yes), str(R.string.voice_no)))
        settle()
        say(label)
        scope.launch {
            delay(OFFER_MS)
            if (offer !== o) return@launch
            withdrawOffer()
            o.late()
        }
    }

    private fun withdrawOffer() {
        val o = offer ?: return
        offer = null
        approvals.removeAll { it.id == o.id }
        settle()
    }

    private fun settledOffer(text: String): Boolean {
        val o = offer ?: return false
        val said = SpokenStop.unnamed(text).trim()
        val no = YesNo.NO.containsMatchIn(said)
        val yes = !no && YesNo.YES.containsMatchIn(said)
        withdrawOffer()
        hushed = false
        held = null
        if (yes) o.yes() else if (no) o.no()
        return yes || no
    }

    private val declined by lazy { runCatching { JSONArray(File(dir, "offers.json").readText()).let { a -> (0 until a.length()).map(a::optString) } }.getOrDefault(emptyList()).toMutableList() }

    private fun offerToKeep() {
        val t = tasks ?: return
        if (!orb(Orb.Learn) || approvals.isNotEmpty() || typing) return
        val run = history.runs.firstOrNull()?.takeIf { it.outcome == TaskHistory.Outcome.Done } ?: return
        val name = ScreenTasks.named(run.asked).takeIf(ScreenTasks::valid) ?: return
        val times = history.times(run.asked)
        if (times < TIMES_TO_OFFER || !AskFirst.mayRepeat(run.trail) || t.knows(run.asked) || declined.any { TaskHistory.alike(it, run.asked) }) return
        offer(
            str(R.string.voice_offer_keep, run.asked.trim().trimEnd('.', '!', '?'), times),
            no = {
                declined += run.asked
                writeFile(File(dir, "offers.json"), JSONArray(declined.takeLast(MOST_DECLINED)).toString())
            },
        ) {
            if (!t.keep(name, run.trail)) return@offer
            transcript += Entry("note", str(R.string.voice_offer_kept, name))
            saveTranscript()
            say(str(R.string.voice_offer_kept_say))
        }
    }

    private fun askAgent(text: String) {
        val said = SpokenStop.unnamed(text).trim()
        if (goesLive(said) && wentLive(said)) return
        if (orb(Orb.Handoff) && orb(Orb.Skydive) && !busy && !typing && approvals.isEmpty() && LIVE.containsMatchIn(said) && !wantsSkydive(said) && canSkydive()) {
            hushed = false
            held = null
            return offer(str(R.string.voice_offer_skydive), late = { send(text) }, no = { send(text) }) {
                transcript += Entry("you", said)
                transcript += Entry("note", str(R.string.skydive_note))
                saveTranscript()
                dropGlances()
                skydive(said)
            }
        }
        send(text)
    }

    fun takeOver(left: Skydive.HandOver) {
        if (agent == null || (left.dropped && (busy || !online()))) return
        val said = requestIn(left.asked) ?: left.asked
        val quick = listOf(Entry("you", said), Entry("note", str(R.string.skydive_quick_note)))
        if (transcript.takeLast(quick.size) == quick) repeat(quick.size) { transcript.removeAt(transcript.lastIndex) }
        val note = if (left.dropped) R.string.skydive_handed_over else R.string.skydive_passed_on
        log.note("takes over from skydive")
        transcript += Entry("note", str(note))
        if (left.dropped) say(spoken(note))
        learnsFrom(left)
        ask(said, auto = false)
    }

    fun learnsWhatWasDone(left: Skydive.HandOver) {
        phoneDid += "did \"${left.asked.lineSequence().first().take(NOTE_KEPT)}\" with these steps on the screen: ${left.did.joinToString(", ").take(NOTE_KEPT)}"
        while (phoneDid.size > MOST_DID) phoneDid.removeFirst()
    }

    fun learnsFrom(left: Skydive.HandOver) {
        phoneDid +=
            listOfNotNull(
                if (left.dropped) "began the next request with another assistant, Skydive, that lost its connection partway" else "talked with another assistant, Skydive, which passes the next request on to you",
                left.did.takeIf { it.isNotEmpty() }?.let { "it had done: ${it.joinToString(", ").take(NOTE_KEPT)}. Look at the screen first and don't do any of it again" },
                left.talk.takeIf { it.isNotEmpty() }?.let { "the end of that talk, for context:\n${it.takeLast(TALK_KEPT)}\n" },
            ).joinToString("; ")
    }

    private fun goesLive(said: String): Boolean {
        if (busy || typing || !orb(Orb.Skydive) || approvals.isNotEmpty() || !onlyGlanced(attached, looked) || !canSkydive()) return false
        val apps = liveApps() ?: return false
        if (wantsSkydive(said) || tasks?.knows?.invoke(said) == true) return false
        if (System.currentTimeMillis() - lastEvent < FOLLOWS_MS && Route.followsUp(said)) return false
        return Route.onScreen(said, apps)
    }

    fun pausedAt(heard: String) {
        val said = SpokenStop.unnamed(heard).trim()
        if (said.isNotEmpty() && quickOf(heard) == null && goesLive(said)) soon(said)
    }

    private fun wentLive(said: String): Boolean {
        val quick = quickly(said)
        if (!quick && !skydive(said)) return false
        hushed = false
        held = null
        log.note(if (quick) "goes to the fast hands" else "goes to skydive")
        transcript += Entry("you", said)
        transcript += Entry("note", str(if (quick) R.string.skydive_quick_note else R.string.skydive_note))
        saveTranscript()
        dropGlances()
        return true
    }

    private fun send(text: String) {
        attachVideo()
        whenAttached { ask(text, auto = false) }
    }

    private fun whenAttached(then: () -> Unit) {
        if (attaching == 0) return then()
        scope.launch {
            snapshotFlow { attaching }.first { it == 0 }
            then()
        }
    }

    fun videoOn(on: Boolean) {
        feed.live = on && orb(Orb.Video)
        if (!feed.live) feed.clear()
        watch()
    }

    private fun attachVideo() {
        if (!feed.live) return
        val frames = feed.recent()
        if (frames.isEmpty()) return
        val ages = frames.map(feed::ageOf)
        val span = ages.first()
        attaching++
        scope.launch {
            val file = withContext(Dispatchers.IO) { VideoSheet.write(frames, ages, File(pictures.dir, "video-${System.currentTimeMillis()}.jpg"))?.also(::shrink) }
            attaching--
            val guest = file?.let(pictures::guestPath) ?: return@launch
            attached += Attachment.Picture(file, guest, video = span.coerceAtLeast(1))
        }
    }

    @WorkerThread
    private fun shrink(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        if (side <= 0 || (side <= INLINE_SIDE && file.length() <= INLINE_BYTES)) return
        var sample = 1
        while (side / (sample * 2) >= INLINE_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        val scale = minOf(1f, INLINE_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
        val sized = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true) else decoded
        runCatching { file.outputStream().use { sized.compress(Bitmap.CompressFormat.JPEG, INLINE_QUALITY, it) } }
        if (sized !== decoded) sized.recycle()
        decoded.recycle()
    }

    private fun inlined(p: Attachment.Picture): LinkImage? {
        val bytes = runCatching { p.file.readBytes() }.getOrNull()?.takeIf { it.size in 1..INLINE_MAX } ?: return null
        val mime =
            when {
                bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
                bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
                bytes.size > 12 && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
                else -> return null
            }
        return LinkImage(mime, Base64.encodeToString(bytes, Base64.NO_WRAP), p.guestPath)
    }

    private fun watch() {
        watching?.cancel()
        watching = null
        if (!feed.live || !orb(Orb.Watch)) return
        watching =
            scope.launch {
                while (true) {
                    delay(WATCH_MS)
                    if (turns > 0 || approvals.isNotEmpty() || speaker.speaking || Speech.listeningAnywhere || agent == null || process?.isAlive != true) continue
                    watchTurn = true
                    attachVideo()
                    whenAttached { if (turns == 0) ask(WATCH, auto = true) else watchTurn = false }
                }
            }
    }

    private var looked: Attachment.Picture? = null

    fun lookAt(
        a: About,
        picture: Uri?,
    ) {
        looked?.takeIf { it in attached }?.let(::detach)
        looked = null
        val old = about
        if (old != null && aboutNoted && transcript.lastOrNull() == Entry("note", old.note)) transcript.removeAt(transcript.lastIndex)
        about = a
        aboutNoted = false
        noteAbout()
        picture?.let { attachPicture(it, if (it.path.orEmpty().endsWith(".jpg")) "image/jpeg" else "image/png") { p -> looked = p } }
    }

    private val brief get() = orb(Orb.Here) && orb(Orb.Brief) && screens == 0 && !typing

    @MainThread
    fun wakeHere(): Boolean {
        wake()
        scheduleIdleStop()
        return agent != null
    }

    private fun transcriptFile(bin: String) = File(dir, "transcript-$bin.json")

    private fun sessionFile(bin: String) = File(dir, "session-$bin.json")

    private fun previousTranscriptFile(bin: String) = File(dir, "previous-transcript-$bin.json")

    private fun previousSessionFile(bin: String) = File(dir, "previous-session-$bin.json")

    fun opened() {
        screens++
        seen()
        main.removeCallbacks(idleStop)
        wake()
    }

    fun wake() {
        agent?.let { a ->
            if (voiceAgents.none { it.bin == a.bin }) {
                stopAgent()
                agent = null
                transcript.clear()
                notice = null
            }
        }
        if (agent == null) {
            val settings = readJson(settingsFile)
            approveAll = allowsAll(settings, setup.allowsAll)
            typing = settings?.optBoolean("typing") == true
            val pick = wanted?.takeIf { it in voiceAgents } ?: voiceAgents.firstOrNull { it.bin == settings?.optString("agent") } ?: voiceAgents.firstOrNull { it.bin == agents.default?.bin } ?: voiceAgents.firstOrNull()
            wanted = null
            pick?.let { load(it, anyAge = anew) }
        }
        if (anew && agent != null) {
            anew = false
            if (!busy && approvals.isEmpty()) putAside()
        }
        noteAbout()
        if (agent != null && process?.isAlive != true) start()
    }

    fun closed() {
        screens = (screens - 1).coerceAtLeast(0)
        scheduleIdleStop()
    }

    private var autoTurns = 0

    private var turnFrom = 0L

    private val keepingOn get() = orb(Orb.KeepGoing) && autoTurns < MAX_AUTO_TURNS && screenUsedSince(turnFrom)

    fun ask(text: String) = askWhenAttached(text)

    private fun ask(
        text: String,
        auto: Boolean,
    ) {
        val said = if (auto) text.trim() else SpokenStop.unnamed(text).trim()
        if (said.isEmpty() && (attached.isEmpty() || approvals.isNotEmpty())) return heardNothing()
        if (agent == null) return
        if (!auto && onlyGlanced(attached, looked)) {
            if (SpokenStop.hushes(said)) return hush()
            if (SpokenStop.firm(said) || (approvals.isEmpty() && SpokenStop.matches(said))) return stopTold(said)
        }
        if (stopping) {
            if (!auto) afterStop = listOfNotNull(afterStop, said).joinToString(" ")
            return
        }
        stoppedAt = 0
        hushed = false
        held = null
        if (!auto) log.asked(said, typing)
        if (!auto) autoTurns = 0
        if (!auto && approvals.isEmpty() && turns == 0 && orb(Orb.Skydive) && wantsSkydive(said) && skydive(requestIn(said))) {
            transcript += Entry("you", said)
            transcript += Entry("note", str(R.string.skydive_note))
            saveTranscript()
            return
        }
        val task = if (!auto && approvals.isEmpty() && onlyGlanced(attached, looked) && turns == 0 && orb(Orb.FastPath)) fastPath(said) else null
        if (task != null) {
            dropGlances()
            transcript += Entry("you", said)
            transcript += Entry("note", str(R.string.voice_note_fast_path, task))
            saveTranscript()
            say(spoken(R.string.voice_say_fast_path, task))
            return
        }
        turnFrom = SystemClock.uptimeMillis()
        seen()
        notice = null
        val kept = reply.isNotBlank()
        keepReply()
        approvals.firstOrNull()?.let { a ->
            if (kept) keptEarly = true
            transcript += Entry("you", said)
            saveTranscript()
            when {
                a.choices != null -> reply(a.id, said)
                YesNo.ALWAYS.containsMatchIn(said) -> answer(a.id, true, always = a.key != null)
                YesNo.YES.containsMatchIn(said) -> answer(a.id, true)
                YesNo.NO.matches(said) -> answer(a.id, false)
                else -> answer(a.id, false, instead = said)
            }
            return
        }
        if (!auto && turns == 0) running = (said to System.currentTimeMillis()).takeIf { orb(Orb.History) && said.isNotEmpty() }
        if (process?.isAlive != true) start()
        if (process == null) return
        val fresh = turns == 0
        keptEarly = !fresh && (keptEarly || kept)
        if (fresh) {
            steps.clear()
            since = System.currentTimeMillis()
        }
        turns++
        val parts = attached.toList()
        attached.clear()
        val glance = looked
        looked = null
        for (a in parts) {
            if (a === glance) continue
            transcript +=
                when (a) {
                    is Attachment.Picture -> Entry("you-image", a.file.path + "|" + a.guestPath)
                    is Attachment.Pasted -> Entry("you", a.text)
                }
        }
        if (said.isNotEmpty() && !watchTurn) transcript += Entry("you", said)
        saveTranscript()
        saveSession()
        phase = Phase.Thinking
        lastEvent = System.currentTimeMillis()
        if (fresh) {
            asked = lastEvent
            heardBack = false
        }
        val inline = link?.sees == true
        val message = withAttachments(said, parts, inline)
        val text = about?.let { "${it.prompt}\n\n$message" } ?: message
        about?.let { aboutSent = it }
        about = null
        if (orb(Orb.AutoModel)) link?.retune(!auto && quick(said))
        val images = if (inline) parts.filterIsInstance<Attachment.Picture>().mapNotNull(::inlined) else emptyList()
        goOn()
        link?.prompt(withNote(text), images)
        checkIn()
    }

    private fun quick(said: String) = said.split(Regex("\\s+")).size <= QUICK_WORDS && !TASKY.containsMatchIn(said)

    private fun checkIn() {
        checkIns?.cancel()
        if (!orb(Orb.CheckIn) || typing || watchTurn) return
        checkIns =
            scope.launch {
                var quiet = SystemClock.uptimeMillis()
                while (turns > 0) {
                    delay(CHECK_STEP_MS)
                    val now = SystemClock.uptimeMillis()
                    if (speaker.speaking || phase == Phase.Approval) quiet = now
                    if (now - quiet >= CHECK_IN_MS && phase == Phase.Working) {
                        say(if (steps.isEmpty()) spoken(R.string.voice_say_check_in) else spoken(R.string.voice_say_check_in_steps, steps.size))
                        quiet = now
                    }
                }
            }
    }

    private fun finishRun(outcome: TaskHistory.Outcome) {
        val (said, from) = running ?: return
        running = null
        history.add(TaskHistory.Run(said, name, from, System.currentTimeMillis() - from, steps.size, outcome, if (screenUsedSince(turnFrom)) trail() else emptyList()))
    }

    private fun hints(): String? =
        listOfNotNull(
            AUTO_NOTES.takeIf { orb(Orb.AutoNotes) },
            UNDO.takeIf { orb(Orb.Undo) },
            SOLVER.takeIf { orb(Orb.Solver) },
        ).takeIf { it.isNotEmpty() }?.joinToString(" ")

    private fun noteAbout() {
        val a = about ?: return
        if (agent == null || aboutNoted) return
        aboutNoted = true
        transcript += Entry("note", a.note)
        saveTranscript()
    }

    private fun withNote(said: String): String {
        sent++
        val note =
            when {
                typing != toldTyping -> if (typing) TYPING_NOTE else TALKING_NOTE
                !typing && link?.instructed == false && sent % REMIND_EVERY == 0 -> VOICE_REMINDER
                else -> null
            }
        toldTyping = typing
        val hint = if (hinted) null else hints().also { hinted = true }
        val did = phoneDid.toList().also { phoneDid.clear() }.takeIf { it.isNotEmpty() }?.let { "Since your last message the phone itself did or said this at the user's word, without you: ${it.joinToString("; ")}." }
        val all = listOfNotNull(note, hint, did).joinToString(" ").ifEmpty { null }
        return if (all == null) said else "($all)\n\n$said"
    }

    fun hush() {
        held = null
        hushed = true
        speaker.stop()
    }

    fun listenFirst() {
        if (!hushed) held = ArrayList(speaker.unsaid())
        hushed = true
        speaker.stop()
    }

    fun heardNothing() {
        log.note("heard nothing")
        val left = held ?: return
        held = null
        hushed = false
        if (!typing) left.forEach(speaker::speak)
    }

    fun type(on: Boolean) {
        if (on == typing) return
        typing = on
        if (on) speaker.stop()
        saveSettings()
    }

    private var stopping = false

    private var stoppedAt = 0L

    private var afterStop: String? = null

    private val force = Runnable { if (stopping) startAgain() }

    private fun stopTold(said: String) {
        dropGlances()
        transcript += Entry("you", said)
        transcript += Entry("note", str(R.string.voice_note_stopped))
        saveTranscript()
        stop()
    }

    fun stop() {
        withdrawOffer()
        autoTurns = MAX_AUTO_TURNS
        log.note("stop")
        log.ended("stopped")
        stopScreen()
        finishRun(TaskHistory.Outcome.Stopped)
        val open = turns
        if (open > 0) link?.cancel()
        for (a in approvals.toList()) if (a.choices != null) reply(a.id, null) else answer(a.id, false)
        turns = 0
        buffer = ""
        endReply()
        held = null
        speaker.stop()
        checkIns?.cancel()
        afterStop = null
        phase = if (process?.isAlive == true) Phase.Idle else Phase.Off
        if (open > 0 && process?.isAlive == true) {
            stoppedAt = SystemClock.uptimeMillis()
            stopping = true
            main.removeCallbacks(force)
            main.postDelayed(force, STOP_MS)
        }
        scheduleIdleStop()
    }

    private fun startAgain() {
        val next = afterStop
        stoppedAt = 0
        stopAgent()
        start()
        scheduleIdleStop()
        if (next != null) ask(next, auto = false)
    }

    private fun afterStopping(list: List<LinkEvent>): List<LinkEvent> {
        if (!stopping) {
            val stray = turns == 0 && stoppedAt > 0 && SystemClock.uptimeMillis() - stoppedAt < STRAY_MS && list.any { it is LinkEvent.Step || it is LinkEvent.Ask || it is LinkEvent.Text || it == LinkEvent.Working }
            if (!stray) return list
            stoppedAt = 0
            startAgain()
            return emptyList()
        }
        for ((i, e) in list.withIndex()) {
            when (e) {
                is LinkEvent.Session -> {
                    session = e.id
                    saveSession()
                }
                is LinkEvent.Ask -> link?.answer(e.id, false, false, null)
                is LinkEvent.Question -> link?.answerQuestion(e.id, null)
                is LinkEvent.Failed -> {
                    stopping = false
                    return list.drop(i)
                }
                is LinkEvent.Done -> {
                    stopping = false
                    main.removeCallbacks(force)
                    doneAt = System.currentTimeMillis()
                    saveSession()
                    afterStop?.let { next -> main.post { ask(next, auto = false) } }
                    afterStop = null
                    return list.drop(i + 1)
                }
                else -> Unit
            }
        }
        return emptyList()
    }

    fun answer(
        id: String,
        allow: Boolean,
        always: Boolean = false,
        instead: String? = null,
    ) {
        val a = approvals.firstOrNull { it.id == id } ?: return
        approvals.remove(a)
        seen()
        if (always && a.key != null) this.always += a.key
        val what = if (a.act.verb == Act.Verb.Run) a.act.what else a.label
        transcript += Entry("note", (if (allow) "✓ " else "✗ ") + what + if (always) " · " + str(R.string.voice_always) else "")
        saveTranscript()
        val took = link?.answer(id, allow, always, instead) ?: true
        // ACP can't take what to do instead with the refusal.
        if (!took && instead != null) sendNext(instead)
        for (other in approvals.toList()) if (other.choices == null && (approveAll || Steps.covered(other.key, this.always))) answer(other.id, true)
        settle()
        approvals.firstOrNull()?.let(::announce)
    }

    private fun sendNext(said: String) {
        turns++
        lastEvent = System.currentTimeMillis()
        link?.prompt(withNote(said))
    }

    fun reply(
        id: String,
        answer: String?,
    ) {
        val a = approvals.firstOrNull { it.id == id } ?: return
        offer?.takeIf { it.id == id }?.let { o ->
            withdrawOffer()
            return if (answer != null && YesNo.YES.containsMatchIn(answer)) o.yes() else o.no()
        }
        approvals.remove(a)
        seen()
        if (answer == null) {
            transcript += Entry("note", "✗ " + str(R.string.voice_skipped))
            saveTranscript()
        }
        val words =
            when {
                !a.yesNo -> answer
                answer == str(R.string.voice_allow) -> "yes"
                answer == str(R.string.voice_deny) -> "no"
                else -> answer
            }
        val next = link?.let { it.answerQuestion(id, words) ?: emptyList<LinkEvent>().also { if (answer != null) sendNext(answer) } }.orEmpty()
        settle()
        approvals.firstOrNull()?.let(::announce)
        events(next)
    }

    fun approveEverything(on: Boolean) {
        approveAll = on
        saveSettings()
        transcript += Entry("note", if (on) str(R.string.voice_note_allow_all, name) else str(R.string.voice_note_ask_again))
        saveTranscript()
        if (on) for (a in approvals.toList()) if (a.choices == null) answer(a.id, true)
    }

    /** mise won't delete a running agent. */
    fun release(bin: String): Boolean {
        if (agent?.bin != bin || process == null) return false
        stopAgent()
        return true
    }

    fun switchTo(to: Agent) {
        installing = null
        if (to.bin == agent?.bin || busy) return
        stopAgent()
        load(to)
        saveSettings()
        noteAbout()
        start()
    }

    fun openedAnew(about: About? = null) {
        val old = this.about
        if (old != null && aboutNoted && transcript.lastOrNull() == Entry("note", old.note)) {
            transcript.removeAt(transcript.lastIndex)
            saveTranscript()
        }
        this.about = about
        aboutSent = null
        aboutNoted = false
        anew = true
        if (screens > 0) wake()
    }

    fun startOver() {
        if (agent == null || busy) return
        putAside()
        noteAbout()
        if (process?.isAlive != true) start()
    }

    fun resume() {
        val a = agent ?: return
        if (busy || !canResume) return
        runCatching { files.submit {}.get() }
        val last = readJson(previousSessionFile(a.bin))?.optString("id")?.ifEmpty { null }
        val lines = readLines(previousTranscriptFile(a.bin))
        if (last == null) {
            canResume = false
            return
        }
        val keep = session?.takeIf { said() }
        about = null
        aboutSent = null
        stopAgent()
        if (keep != null) {
            keepPrevious(a, keep, transcript.toList())
        } else {
            files.execute {
                previousSessionFile(a.bin).delete()
                previousTranscriptFile(a.bin).delete()
            }
            canResume = false
        }
        transcript.clear()
        transcript += lines
        session = last
        notice = null
        saveTranscript()
        saveSession()
        start()
    }

    private fun said() = said(transcript)

    private fun putAside() {
        val a = agent ?: return
        if (!said()) return
        val id = session
        stopAgent()
        if (id != null) keepPrevious(a, id, transcript.toList())
        transcript.clear()
        aboutNoted = false
        saveTranscript()
        files.execute { sessionFile(a.bin).delete() }
        session = null
        notice = null
    }

    private fun keepPrevious(
        a: Agent,
        id: String,
        lines: List<Entry>,
    ) {
        writeLines(previousTranscriptFile(a.bin), lines)
        writeFile(previousSessionFile(a.bin), json("id" to id, "at" to System.currentTimeMillis()).toString())
        canResume = true
    }

    private fun load(
        to: Agent,
        anyAge: Boolean = false,
    ) {
        agent = to
        aboutNoted = false
        always.clear()
        notice = null
        transcript.clear()
        canResume = previousSessionFile(to.bin).isFile
        val last = readJson(sessionFile(to.bin))
        val fresh = last != null && (anyAge || System.currentTimeMillis() - last.optLong("at") < RESUME_MS)
        session = if (fresh) last.optString("id").ifEmpty { null } else null
        if (fresh) {
            transcript += readLines(transcriptFile(to.bin))
            if (last.optBoolean("busy")) transcript += Entry("note", str(R.string.voice_note_task_stopped))
        }
    }

    private fun start() {
        val a = agent ?: return
        var to: Process? = null
        val l = VOICE_LINKS.getValue(a.bin)({ line -> to?.let { p -> writer.execute { write(p, line) } } }, setup)
        l.fast = orb(Orb.Fast)
        link = l
        toldTyping = false
        hinted = false
        sent = 0
        complaints.clear()
        phase = Phase.Starting
        val p =
            runCatching { proot.process(l.command(session)).redirectErrorStream(false).start() }.getOrElse {
                phase = Phase.Off
                notice = str(R.string.voice_cant_start, a.name, it.message.orEmpty())
                return
            }
        process = p
        to = p
        val opening = l.open(session)
        trace('$', "start ${a.bin}" + (session?.let { " resuming $it" } ?: ""))
        // Stopping the agent closes its pipes under these readers: that ends them, it isn't an error.
        Thread({
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    trace('<', line)
                    val ev = AgentLink.parse(line) ?: return@forEachLine
                    main.post {
                        if (process === p) {
                            runCatching { events(read(l, ev)) }.onFailure { Log.w(TAG, "couldn't handle the agent's line", it) }
                        }
                    }
                }
            }
            runCatching { p.waitFor() }
            main.post { exited(p) }
        }, "voice-read").apply { isDaemon = true }.start()
        Thread({
            runCatching {
                p.errorStream.bufferedReader().forEachLine { line ->
                    trace('!', line)
                    main.post { if (process === p) complain(line) }
                }
            }
        }, "voice-err").apply { isDaemon = true }.start()
        events(opening)
        startWatch()
    }

    private fun read(
        l: AgentLink,
        ev: JSONObject,
    ): List<LinkEvent> =
        runCatching { l.read(ev) }.getOrElse {
            Log.w(TAG, "couldn't read the agent's line", it)
            emptyList()
        }

    private fun write(
        p: Process,
        line: String,
    ) {
        trace('>', line)
        runCatching {
            p.outputStream.write((line + "\n").toByteArray())
            p.outputStream.flush()
        }.onFailure { Log.w(TAG, "couldn't write to the agent", it) }
    }

    private fun stopAgent() {
        val p = process ?: return
        process = null
        stopping = false
        afterStop = null
        main.removeCallbacks(force)
        if (turns > 0) saveSession(busy = true)
        held = null
        speaker.stop()
        dropWork()
        phase = Phase.Off
        files.execute { killTree(p) }
    }

    private fun dropWork() {
        if (approvals.isNotEmpty()) seen()
        offer = null
        approvals.clear()
        turns = 0
        endReply()
    }

    private val idleStop = Runnable { if (screens == 0 && !busy && approvals.isEmpty()) stopAgent() }

    private fun scheduleIdleStop() {
        main.removeCallbacks(idleStop)
        if (screens == 0) main.postDelayed(idleStop, IDLE_STOP_MS)
    }

    private fun exited(p: Process) {
        if (process !== p) return
        if (stopping) return startAgain()
        process = null
        val code = runCatching { p.exitValue() }.getOrDefault(-1)
        val said = complaints.joinToString(" ").lowercase()
        // The agent's output can quote the conversation: release logs get only its length.
        Log.i(TAG, "${agent?.bin} exited $code" + if (BuildConfig.DEBUG) ": ${said.takeLast(300)}" else ", ${said.length} chars of output")
        val wasBusy = busy
        dropWork()
        if (session != null && Regex("no conversation|not found|invalid session").containsMatchIn(said)) {
            agent?.let { sessionFile(it.bin).delete() }
            session = null
            transcript += Entry("note", str(R.string.voice_note_cant_continue))
            saveTranscript()
            return start()
        }
        if (restarts < 3 && screens > 0) {
            restarts++
            start()
            if (wasBusy) notice = str(R.string.voice_restarted, name)
        } else {
            phase = Phase.Off
            if (wasBusy || screens > 0) notice = str(R.string.voice_stopped, name, complaints.lastOrNull().orEmpty().take(200))
            if (wasBusy) {
                tell(notice)
                say(spoken(R.string.voice_say_failed))
            }
        }
    }

    private fun complain(line: String) {
        complaints.addLast(line)
        while (complaints.size > 20) complaints.removeFirst()
    }

    private fun events(all: List<LinkEvent>) {
        val list = afterStopping(all)
        if (list.isEmpty()) return
        lastEvent = System.currentTimeMillis()
        if (notice != null && notice == silentNotice) notice = null
        silentNotice = null
        for (e in list) {
            when (e) {
                is LinkEvent.Session -> {
                    session = e.id
                    saveSession()
                }
                LinkEvent.Ready -> if (phase == Phase.Starting) phase = Phase.Idle
                LinkEvent.ResumeFailed -> {
                    transcript += Entry("note", str(R.string.voice_note_cant_continue))
                    saveTranscript()
                }
                is LinkEvent.Text -> {
                    heardBack = true
                    log.wrote()
                    var d = e.text
                    if (afterTool && reply.isNotEmpty() && !reply.last().isWhitespace()) d = " " + d.trimStart()
                    afterTool = false
                    buffer += d
                    reply += d
                    handOver(final = false)
                    if (phase != Phase.Approval) phase = Phase.Working
                }
                LinkEvent.Thinking -> {
                    heardBack = true
                    log.sign()
                }
                LinkEvent.Working -> {
                    heardBack = true
                    log.sign()
                    handOver(final = true)
                    afterTool = true
                    if (phase != Phase.Approval) phase = Phase.Working
                }
                is LinkEvent.Step -> {
                    log.note("step: ${e.act.verb.name}")
                    steps += (if (e.sub) "  " else "") + shown(e.act)
                    while (steps.size > 50) steps.removeAt(0)
                    for (path in e.images) if (!isScreenShot(path)) keepImage(path)
                }
                is LinkEvent.Ask -> {
                    heardBack = true
                    log.note("asks for a yes")
                    val a = Approval(e.id, e.act, shown(e.act), said(e.act), e.detail.take(400), e.key)
                    if (approveAll || Steps.covered(e.key, always)) {
                        link?.answer(e.id, true, false, null)
                    } else {
                        approvals += a
                        if (approvals.size == 1) {
                            phase = Phase.Approval
                            announce(a)
                        }
                    }
                }
                is LinkEvent.Question -> {
                    heardBack = true
                    endReply()
                    keptEarly = true
                    transcript += Entry("agent", e.question)
                    saveTranscript()
                    val choices = if (e.yesNo) listOf(str(R.string.voice_allow), str(R.string.voice_deny)) else e.choices
                    approvals += Approval(e.id, Act(Act.Verb.Tool), e.question, e.question, "", null, choices, e.yesNo)
                    if (approvals.size == 1) {
                        phase = Phase.Approval
                        announce(approvals.first())
                    }
                }
                is LinkEvent.Withdrawn -> {
                    val first = approvals.firstOrNull()
                    if (approvals.removeAll { it.id == e.id }) {
                        settle()
                        approvals.firstOrNull()?.takeIf { it != first }?.let(::announce)
                    }
                }
                is LinkEvent.Done -> {
                    if (e.stopped && busy) {
                        saveSession()
                        continue
                    }
                    // Claude ends a failed --resume with an error result.
                    val prompted = turns > 0
                    turns = (turns - 1).coerceAtLeast(0)
                    doneAt = System.currentTimeMillis()
                    restarts = 0
                    val watched = watchTurn
                    watchTurn = false
                    if (watched) {
                        val seen = reply.trim()
                        reply = ""
                        buffer = ""
                        if (!QUIET.containsMatchIn(seen) && seen.isNotEmpty()) {
                            transcript += Entry("agent", seen)
                            say(seen)
                        }
                    }
                    val had = reply.isNotBlank() || keptEarly || transcript.lastOrNull()?.who == "image" || watched
                    val said = reply
                    keptEarly = false
                    endReply()
                    saveSession()
                    if (prompted && e.error != null) {
                        say(spoken(R.string.voice_say_failed))
                        notice = failure(e.error, said).take(200).ifEmpty { str(R.string.voice_failed) }
                    } else if (prompted && !had && !e.cancelled) {
                        notice = str(R.string.voice_nothing_to_say, name)
                    }
                    if (turns == 0) {
                        log.ended(if (e.error != null) "failed: ${e.error}" else if (e.cancelled) "cancelled" else "done")
                        settle()
                        tell(notice ?: answerTo(transcript))
                        val goingOn = e.error == null && !e.cancelled && approvals.isEmpty() && keepingOn
                        if (!goingOn) finishRun(if (e.error != null) TaskHistory.Outcome.Failed else if (e.cancelled) TaskHistory.Outcome.Stopped else TaskHistory.Outcome.Done)
                        if (goingOn) {
                            autoTurns++
                            scope.launch {
                                delay(KEEP_GOING_MS)
                                if (turns == 0 && phase == Phase.Idle && autoTurns > 0) ask(KEEP_GOING, auto = true)
                            }
                        } else if (brief && prompted) {
                            unseen = notice ?: answerTo(transcript)
                            if (e.error == null && !e.cancelled) say(spoken(R.string.voice_say_done))
                        }
                        if (!goingOn && prompted && e.error == null && !e.cancelled) offerToKeep()
                        scheduleIdleStop()
                    }
                }
                LinkEvent.Folded -> turns = (turns - 1).coerceAtLeast(0)
                is LinkEvent.Retrying -> notice = str(R.string.voice_retrying, e.error)
                is LinkEvent.Failed -> {
                    val wasBusy = busy
                    log.ended("failed: ${e.message}")
                    stopAgent()
                    notice = "$name: " + e.message.ifEmpty { str(R.string.voice_failed) }
                    tell(notice)
                    if (wasBusy) say(spoken(R.string.voice_say_failed))
                    return
                }
            }
        }
    }

    private fun settle() {
        phase = if (approvals.isNotEmpty()) Phase.Approval else if (busy) Phase.Working else Phase.Idle
    }

    private fun announce(a: Approval) {
        tell(if (a.choices == null) str(R.string.voice_wants, name, said(a.act)) else a.label)
        if (a.choices == null) return say(spoken(R.string.voice_say_wants, name, said(a.act, aloud = true)))
        say(a.label)
        if (a.choices.isNotEmpty()) say(spoken(R.string.voice_say_choices, a.choices.joinToString(", ")))
    }

    private val name get() = agent?.name ?: str(R.string.voice_the_agent)

    private fun str(
        id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    private fun spoken(
        id: Int,
        vararg args: Any,
    ) = AppLanguage.stringIn(context, speaker.locale, id, *args) ?: str(id, *args)

    fun shown(act: Act): String = if (act.verb == Act.Verb.Tool) act.what.ifEmpty { str(R.string.voice_step_tool) } else str(STEP.getValue(act.verb), act.what)

    private fun said(
        act: Act,
        aloud: Boolean = false,
    ): String {
        val id = if (act.verb == Act.Verb.Tool && act.what.isEmpty()) R.string.voice_do_tool_unknown else DOES.getValue(act.verb)
        return if (aloud) spoken(id, act.what) else str(id, act.what)
    }

    private fun handOver(final: Boolean) {
        while (true) {
            val m = SENTENCE.find(buffer) ?: break
            if (m.range.last + 1 == buffer.length && !final && !buffer.endsWith("\n")) break
            say(buffer.substring(0, m.range.last + 1), reply = true)
            buffer = buffer.substring(m.range.last + 1)
        }
        if (final && buffer.isNotBlank()) say(buffer, reply = true)
        if (final) buffer = ""
    }

    private fun say(
        text: String,
        reply: Boolean = false,
    ) {
        if (typing || (reply && brief) || (reply && watchTurn)) return
        val clean = spokenText(text)
        if (clean.isEmpty()) return
        if (hushed) {
            held?.add(clean)
            return
        }
        speaker.speak(clean)
    }

    private fun endReply() {
        handOver(final = true)
        keepReply()
        afterTool = false
    }

    private fun keepReply() {
        if (reply.isNotBlank()) {
            transcript += Entry("agent", reply.trim())
            saveTranscript()
        }
        reply = ""
    }

    /** The next owl-check overwrites it. */
    private fun keepImage(guestPath: String) {
        val source = proot.guestFile(guestPath)?.takeIf { it.isFile } ?: return
        endReply()
        val images = File(dir, "images").apply { mkdirs() }
        images.listFiles()?.sortedBy { it.name }?.dropLast(29)?.forEach { it.delete() }
        val copy = File(images, "${System.nanoTime()}.${source.extension.lowercase()}")
        runCatching { source.copyTo(copy) }.onFailure { return }
        transcript.lastOrNull()?.takeIf { it.who == "image" && it.text.substringAfterLast('|') == guestPath }?.let {
            File(it.text.substringBefore('|')).delete()
            transcript.removeAt(transcript.lastIndex)
        }
        transcript += Entry("image", copy.path + "|" + guestPath)
        saveTranscript()
    }

    private val watch =
        object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                // Claude can fold a prompt sent mid-task into that task, with no answer of its own.
                if (link?.foldsPrompts == true && turns > 0 && doneAt > 0 && lastEvent <= doneAt && now - doneAt > 4000) {
                    turns = 0
                    doneAt = 0
                    settle()
                }
                // Nothing at all since the prompt: OpenCode out of its free quota leaves a prompt hanging without a word.
                if (turns > 0 && !heardBack && now - asked > SILENT_MS && notice == null) silent(R.string.voice_no_answer)
                if (turns > 0 && now - lastEvent > QUIET_MS && notice == null) silent(R.string.voice_quiet)
                if (process != null) main.postDelayed(this, 1000)
            }

            /** Agents just wait when the phone is offline. */
            private fun silent(why: Int) {
                silentNotice = str(if (online()) why else R.string.voice_offline, name)
                notice = silentNotice
            }
        }

    private fun online(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startWatch() {
        main.removeCallbacks(watch)
        main.postDelayed(watch, 1000)
    }

    private fun saveTranscript() {
        val a = agent ?: return
        writeLines(transcriptFile(a.bin), transcript)
    }

    private fun saveSession(busy: Boolean = this.busy) {
        val a = agent ?: return
        val id = session ?: return
        writeFile(sessionFile(a.bin), json("id" to id, "at" to System.currentTimeMillis(), "busy" to busy).toString())
    }

    private fun saveSettings() =
        writeFile(
            settingsFile,
            json("agent" to agent?.bin, "approveAll" to approveAll, "asksFirst" to !approveAll, "typing" to typing, "language" to language, "voice" to voice, "rate" to rate.toDouble(), "speed" to rate.toDouble(), "sendAfter" to sendAfter, "sendWhenQuiet" to sendAfter, "homeBubble" to homeBubble, "geminiVoice" to geminiVoice, "geminiReads" to geminiReads, "onlyMe" to onlyMe, *orbs.map { (o, v) -> o.key to v.value }.toTypedArray(), "wakePhrase" to wakePhrase.name, "wakeWords" to wakePhrase.said, "whileLocked" to whileLocked, "readsMessages" to readsMessages, "readsFrom" to JSONArray(readsFrom.toList()), "headphones" to JSONObject(headphones)).toString(),
        )

    private fun writeFile(
        file: File,
        text: String,
    ) = files.execute {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
        }
    }

    private fun readJson(file: File) = runCatching { JSONObject(file.readText()) }.getOrNull()

    private fun writeLines(
        file: File,
        lines: List<Entry>,
    ) = writeFile(file, JSONArray(lines.takeLast(200).map { json("who" to it.who, "text" to it.text) }).toString())

    private fun readLines(file: File) =
        runCatching { JSONArray(file.readText()).objects().map { Entry(it.optString("who"), it.optString("text")) } }.getOrNull().orEmpty()

    companion object {
        private const val TAG = "voice"
        private const val MAX_AUTO_TURNS = 40
        private const val KEEP_GOING_MS = 600L
        private const val WATCH_MS = 8_000L
        private const val CHECK_IN_MS = 20_000L
        private const val CHECK_STEP_MS = 1_000L
        private const val QUICK_WORDS = 14
        private val TASKY = Regex("\\b(play|game|win|open|book|order|send|text|message|call|set ?up|install|fix|find|search|go to|finish|complete|write|make|buy|schedule|turn|screen|app|then|and then)\\b", RegexOption.IGNORE_CASE)
        private val QUIET = Regex("^\\W*(nothing|quiet)\\W*$", RegexOption.IGNORE_CASE)
        private const val WATCH =
            "(Watching: the picture is what the camera or screen showed in the last seconds, oldest first, each frame labelled with its time. " +
                "Speak up only if something there needs the user's attention now or answers what they asked you to watch for, in one short sentence. " +
                "Otherwise reply with just the word: nothing)"
        private const val AUTO_NOTES =
            "When you finish something on the screen and learned what would make the next time quicker in that app (where a button is, an intro or ad to skip, a setting like game speed), " +
                "keep it in one line with `omalauncher screen note <text>` while the app is in front; skip it when there's nothing new."
        private const val OFFER = "offer:"
        private const val OFFER_MS = 45_000L
        private const val TIMES_TO_OFFER = 3
        private const val MOST_DECLINED = 60
        private const val GO_LIVE = "^\\W*(?:(?:hey|ok|okay|oma|please|can you|could you|let['’]?s|now)\\W+)*(?:(?:go|start|talk|open|use) (?:gemini )?live|gemini live|live with gemini)"
        private val SKYDIVE = Regex("(?:\\bsky ?dive|$GO_LIVE)\\b", RegexOption.IGNORE_CASE)
        private val LIVE_WORDS = Regex("$GO_LIVE\\b(?:\\s*(?:,|and|to))?", RegexOption.IGNORE_CASE)
        private val WITH_SKYDIVE = Regex("(?:\\s*,?\\s*\\b(?:with|using|in|on|through)\\s+(?:the\\s+)?sky ?dive(?:\\s+mode)?)|(?:\\b(?:please\\s+)?(?:(?:start|open|turn on|use|launch|switch to|go to|hand (?:it|this|that) to|ask)\\s+)?(?:the\\s+)?sky ?dive(?:\\s+mode)?\\s*(?:,|:|\\band\\b|\\bto\\b|\\bfor\\b)?\\s*)", RegexOption.IGNORE_CASE)
        private val LIVE =
            Regex(
                "\\b(?:(?:walk|talk|guide|take) me through|show me (?:how|where) to|help me (?:fill|navigate|use|set up|get through|play)|play (?:\\S+ ){1,3}(?:for|with) me|let['’]s play|do (?:this|it) with me|" +
                    "(?:watch|look at) (?:this|my screen|the screen) (?:and|while)|(?:swipe|scroll) through (?:my|the|this|these)|keep (?:playing|swiping|tapping))\\b",
                RegexOption.IGNORE_CASE,
            )

        internal fun live(said: String) = LIVE.containsMatchIn(said)

        internal fun wantsSkydive(said: String) = SKYDIVE.containsMatchIn(said)

        internal fun requestIn(said: String): String? = said.replace(LIVE_WORDS, " ").replace(WITH_SKYDIVE, " ").trim().trim(',', '.', ' ').takeIf { it.split(Regex("\\s+")).size >= 2 }
        private const val UNDO = "When the user says undo, reverse your last screen action with `omalauncher screen undo`, once per action to undo."
        private const val SOLVER =
            "In Balatro, don't work out hands in your head: read the hand, jokers and hand levels off the screen and run `omalauncher game balatro` (see --help), " +
                "which scores every play and discard and says the best."

        private const val KEEP_GOING =
            "Keep going with the next moves on the screen, without asking me. When it's finished, or you need me to decide something, " +
                "say so in a sentence and don't touch the screen in that turn."

        /**
         * An agent's error that it isn't signed in: Claude's "Not logged in", Grok's "Authentication required", Hermes's
         * "not connected to any AI provider yet".
         */
        private val LOGIN = Regex("log ?in|sign ?in|authenticat|api key|credential|not connected to any (ai )?provider", RegexOption.IGNORE_CASE)

        /**
         * Hermes answers "⚠️ Hermes is not connected to any AI provider yet. Run `hermes model`…" and then fails with
         * just "admitted_turn_failed".
         */
        internal fun failure(
            error: String,
            said: String,
        ): String {
            if (LOGIN.containsMatchIn(error)) return error
            val line = said.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return error
            val sentence = line.split(SENTENCE_END, limit = 2).first()
            return if (LOGIN.containsMatchIn(sentence)) sentence else error
        }

        private val SENTENCE_END = Regex("(?<=[.!?])\\s+")

        internal fun needsLogin(notice: String) = LOGIN.containsMatchIn(notice)

        private val STEP =
            mapOf(
                Act.Verb.Run to R.string.voice_step_run,
                Act.Verb.Read to R.string.voice_step_read,
                Act.Verb.Write to R.string.voice_step_write,
                Act.Verb.Edit to R.string.voice_step_edit,
                Act.Verb.Delete to R.string.voice_step_delete,
                Act.Verb.Search to R.string.voice_step_search,
                Act.Verb.SearchWeb to R.string.voice_step_web,
                Act.Verb.Subtask to R.string.voice_step_subtask,
                Act.Verb.Plan to R.string.voice_step_plan,
            )
        private val DOES =
            mapOf(
                Act.Verb.Run to R.string.voice_do_run,
                Act.Verb.Read to R.string.voice_do_read,
                Act.Verb.Write to R.string.voice_do_write,
                Act.Verb.Edit to R.string.voice_do_edit,
                Act.Verb.Delete to R.string.voice_do_delete,
                Act.Verb.Search to R.string.voice_do_search,
                Act.Verb.SearchWeb to R.string.voice_do_web,
                Act.Verb.Subtask to R.string.voice_do_subtask,
                Act.Verb.Plan to R.string.voice_do_plan,
                Act.Verb.Tool to R.string.voice_do_tool,
            )

        internal fun withAttachments(
            said: String,
            parts: List<Attachment>,
            inline: Boolean = false,
        ): String {
            if (parts.isEmpty()) return said
            val lines = mutableListOf<String>()
            for (a in parts) {
                when (a) {
                    is Attachment.Picture ->
                        lines +=
                            when {
                                a.video > 0 && inline -> "[Attached: what the camera or screen showed over the last ${(a.video + 999) / 1000} seconds, as one picture of frames, oldest first, each labelled with its time (also at ${a.guestPath}).]"
                                a.video > 0 -> "[What the camera or screen showed over the last ${(a.video + 999) / 1000} seconds, as one picture of frames, oldest first, each labelled with its time: ${a.guestPath} — look at it.]"
                                inline -> "[The user attached a picture, here with the message (also at ${a.guestPath}).]"
                                else -> "[The user attached a picture: ${a.guestPath} — look at it.]"
                            }
                    is Attachment.Pasted -> {
                        // Longer than any run of backticks in it, so a code block inside doesn't end the fence.
                        val fence = "`".repeat(maxOf(3, (Regex("`+").findAll(a.text).maxOfOrNull { it.value.length } ?: 0) + 1))
                        lines += "[The user pasted this:]\n$fence\n${a.text}\n$fence"
                    }
                }
            }
            if (said.isNotEmpty()) lines += said
            return lines.joinToString("\n\n")
        }

        internal fun said(lines: List<Entry>) = lines.any { it.byUser }

        private const val MAX_PICTURES = 30
        private const val INLINE_SIDE = 1568
        private const val INLINE_BYTES = 1_500_000L
        private const val INLINE_MAX = 4_000_000
        private const val INLINE_QUALITY = 85

        private const val TALKING_MS = 2 * 60_000L
        private const val MOST_DID = 5
        private const val TALK_KEPT = 1_200
        private const val FOLLOWS_MS = 90_000L
        private const val NOTE_KEPT = 200

        internal fun glanced(
            a: Attachment,
            looked: Attachment?,
        ): Boolean = a === looked || (a is Attachment.Picture && a.video > 0)

        internal fun onlyGlanced(
            attached: List<Attachment>,
            looked: Attachment?,
        ): Boolean = attached.all { glanced(it, looked) }

        const val DEFAULT_RATE = 1f

        private const val OLD_DEFAULT_RATE = 1.25f

        internal fun savedRate(saved: JSONObject?): Float {
            val chosen = saved?.optDouble("speed")?.toFloat() ?: return DEFAULT_RATE
            val rate = if (chosen.isNaN()) saved.optDouble("rate").toFloat().takeIf { it != OLD_DEFAULT_RATE } ?: DEFAULT_RATE else chosen
            return rate.takeIf { it in 0.5f..2f } ?: DEFAULT_RATE
        }

        private const val STOP_MS = 2_500L
        private const val STRAY_MS = 20_000L

        val SEND_AFTER = listOf(0L, 1_000L, 2_000L, 4_000L)

        const val DEFAULT_SEND_AFTER = 2_000L

        private const val HANDS_FREE_QUIET_MS = 1_500L

        internal fun savedSendAfter(saved: JSONObject?): Long {
            val old = saved?.optLong("sendAfter")?.takeIf { it > 0 } ?: DEFAULT_SEND_AFTER
            val chosen = if (saved?.has("sendWhenQuiet") == true) saved.optLong("sendWhenQuiet") else old
            return chosen.takeIf { it in SEND_AFTER } ?: DEFAULT_SEND_AFTER
        }

        const val IDLE_STOP_MS = 10 * 60_000L
        const val RESUME_MS = 12 * 3_600_000L
        const val QUIET_MS = 120_000L
        const val SILENT_MS = 45_000L
        private const val REMIND_EVERY = 5
        private const val VOICE_REMINDER = "Still a voice conversation: keep it short."
        private const val TYPING_NOTE =
            "The user switched to typing: they type their messages and read your replies on screen, nothing is read " +
                "aloud now. You may say a little more, but keep it plain text without markdown."
        private const val TALKING_NOTE = "The user is talking again: your replies are read aloud. Keep them short and spoken, as before."
        private val SENTENCE = Regex("[.!?:;](\\s|$)|\\n")

        fun spokenText(s: String): String =
            s
                .replace(Regex("```.*?```", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
                .replace(Regex("https?://\\S+"), "a link")
                .replace(Regex("[*_#`>|~]"), "")
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
    }
}

internal fun allowsAll(
    settings: JSONObject?,
    unlessTold: Boolean,
): Boolean =
    when {
        settings?.has("asksFirst") == true -> !settings.optBoolean("asksFirst")
        unlessTold -> true
        else -> settings?.optBoolean("approveAll") == true
    }

internal fun answerTo(transcript: List<VoiceSession.Entry>): String? = transcript.takeLastWhile { !it.byUser }.lastOrNull { it.who == "agent" }?.text
