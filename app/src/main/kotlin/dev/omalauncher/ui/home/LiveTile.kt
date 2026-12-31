package dev.omalauncher.ui.home

import android.content.ComponentName
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.apps.AppHit
import dev.omalauncher.apps.appOf
import dev.omalauncher.apps.icons
import dev.omalauncher.apps.open
import dev.omalauncher.page.LiveApps
import dev.omalauncher.page.LiveScreen
import dev.omalauncher.page.Trim
import dev.omalauncher.page.lookMatrix
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.settings.ago
import dev.omalauncher.widgets.lang.OwlKind
import dev.omalauncher.widgets.render.LocalHomeTiles
import dev.omalauncher.widgets.render.TileApp
import kotlinx.coroutines.flow.drop

internal val AppHit.runsLive get() = this is AppHit.Android && app.profile == null

internal fun liveHit(
    runtime: Runtime,
    app: String,
): AppHit? = runtime.findApp(app)?.let(AppHit::Android) ?: appOf(runtime, app)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class EmbeddedApp(
    val runtime: Runtime,
    private val app: String,
    private val keyboardInside: Boolean,
) : TileApp {
    private var from: LiveApps? = null
    private var screen: LiveScreen? = null

    override var bounds = Rect.Zero

    var dress = LiveDress()

    var big by mutableStateOf(false)
        private set

    fun grows(yes: Boolean) {
        big = yes
        if (!keyboardInside) screen?.typesInside(yes)
    }

    fun picture(longest: Int): Bitmap? = screen?.picture(longest)

    override val canGoBack get() = true

    override val typesAt get() = screen?.let { aroundFinger(bounds, bounds.top + it.tappedAt - dress.trim.above(bounds.height.toInt()), FIELD_DP * Resources.getSystem().displayMetrics.density) } ?: bounds

    fun hit(): AppHit? = liveHit(runtime, app)

    val pkg get() = (hit() as? AppHit.Android)?.app?.component?.packageName

    fun screen(
        apps: LiveApps,
        pkg: String,
    ): LiveScreen {
        screen?.takeIf { from === apps }?.let { return it }
        from = apps
        return apps.screen(pkg, keyboardInside).also { screen = it }
    }

    override fun back() {
        screen?.back()
    }

    override fun clearFocus() {
        screen?.stopTyping()
    }

    override fun close() {
        big = false
        runtime.terminals.unfocused(this)
        screen?.let { from?.done(it) }
        screen = null
    }
}

internal data class LiveDress(
    val zoom: Double = 1.0,
    val trim: Trim = Trim(),
    val look: String? = null,
    val link: String? = null,
)

private fun Modifier.trimmed(trim: Trim): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val (width, height) = trim.whole(constraints.maxWidth, constraints.maxHeight)
        val (left, top) = trim.hidden(width, height)
        val whole = measurable.measure(Constraints.fixed(width, height))
        layout(constraints.maxWidth, constraints.maxHeight) { whole.place(-left, -top) }
    }

@Composable
internal fun LiveAppNode(
    tile: TileApp,
    kind: OwlKind,
    dress: LiveDress,
    hidden: () -> Boolean,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || LocalOffscreen.current) return
    if (tile is WatchTile) return WatchBox(tile, hidden, modifier)
    if (tile !is EmbeddedApp) return
    val leaves = LocalLeaves.current
    Column(if (kind == OwlKind.Face) modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else modifier) {
        SideEffect { tile.dress = dress }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tile.big) LastLook(tile.runtime, tile.hit(), tile.pkg, dress.trim) else LiveBox(tile, dress, hidden, leaves)
        }
        if (kind != OwlKind.Widget) LeaveStrip(if (leaves == null) Modifier else leaves.strip.held(twice = { leaves.grows(tile) }) { leaves.adjusts(tile) })
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LiveBox(
    tile: EmbeddedApp,
    dress: LiveDress,
    hidden: () -> Boolean,
    leaves: Leaves?,
) {
    val runtime = tile.runtime
    val hit = tile.hit()
    val component = (hit as? AppHit.Android)?.app?.component?.takeIf { hit.runsLive }
    val apps = runtime.liveApps()
    val screen = if (apps != null && apps.ready && component != null) tile.screen(apps, component.packageName).takeIf { it.refused != component } else null
    val tiles = LocalHomeTiles.current
    val active = tiles == null || tiles.browser === tile
    if (apps != null && screen != null && component != null) {
        var inSight by remember { mutableStateOf(false) }
        LaunchedEffect(hidden) { snapshotFlow { !hidden() }.collect { inSight = it } }
        val trim = dress.trim
        val look = lookMatrix(dress.look, Palette.background.toArgb(), Palette.foreground.toArgb(), LauncherStyle.style[Style.BOX_TINT])
        SideEffect {
            screen.zoomed(dress.zoom)
            screen.startsOn(dress.link)
        }
        LaunchedEffect(inSight, tile) { if (!inSight && tiles?.browser === tile) tiles.deactivate() }
        val counted = tiles != null && inSight && apps.atHome
        DisposableEffect(apps, screen, counted) {
            if (counted) apps.boxSeen(screen)
            onDispose { if (counted) apps.boxGone(screen) }
        }
        LaunchedEffect(apps, screen, active) { if (tiles != null && active) apps.boxTouched(screen) }
        KeepsLive(apps, screen, component, inSight && !(tiles != null && screen in apps.asleep)) {
            tiles?.deactivate()
            if (tiles == null) leaves?.now?.invoke() else screen.show(component)
        }
        BackHandler(enabled = tiles == null && inSight) { screen.back() }
        key(screen) {
            AndroidView(
                factory = { LiveView(it, screen) },
                update = {
                    it.inert = !active
                    it.paint(look)
                },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { tile.bounds = it.boundsInWindow().translate(0f, tiles?.lift ?: 0f) }
                        .trimmed(trim),
            )
        }
        DisposableEffect(tiles, tile) { onDispose { if (tiles != null && tiles.browser === tile) tiles.deactivate() } }
        if (tiles != null && !active) {
            Box(
                Modifier.fillMaxSize().pointerInput(tile, screen, trim) {
                    detectTapGestures {
                        if (screen in apps.asleep) return@detectTapGestures apps.boxTouched(screen)
                        tiles.focused(tile)
                        val (width, height) = trim.whole(size.width, size.height)
                        val (left, top) = trim.hidden(width, height)
                        screen.tap(it.x + left, it.y + top)
                    }
                },
            )
        }
    }
    if (screen != null && tiles != null && apps != null && screen in apps.asleep) {
        return LastLook(runtime, hit, component?.packageName, dress.trim, stringResource(R.string.live_asleep), Modifier.clickable { apps.boxTouched(screen) })
    }
    if (screen != null && !screen.covered) return
    val note =
        when {
            screen != null -> null
            hit == null -> R.string.live_app_missing
            component == null -> R.string.live_app_cant
            apps == null || !apps.wanted -> R.string.live_app_off
            apps.connecting -> R.string.live_page_starting
            else -> R.string.live_app_waiting
        }
    val tapped = if (note == null) Modifier else Modifier.clickable { if (apps == null || !apps.wanted) runtime.widgets.launcherAction?.invoke(LIVE_APPS) else hit?.open(runtime) }
    LastLook(runtime, hit, component?.packageName, dress.trim, note?.let { stringResource(it) }, tapped)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun KeepsLive(
    apps: LiveApps,
    screen: LiveScreen,
    app: ComponentName,
    inSight: Boolean,
    onLeft: () -> Unit,
) {
    val shows = inSight && apps.atHome
    val left by rememberUpdatedState(onLeft)
    LaunchedEffect(screen, app, shows) { if (shows) screen.show(app) else screen.hide() }
    LaunchedEffect(screen) { snapshotFlow { screen.left }.drop(1).collect { left() } }
    DisposableEffect(screen) { onDispose { screen.hide() } }
}

@Composable
internal fun LiveKeyboard(runtime: Runtime) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val activity = LocalActivity.current
    val typing = runtime.liveApps()?.typing == true
    DisposableEffect(activity, typing) {
        if (typing) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
    }
}

@Composable
internal fun LastLook(
    runtime: Runtime,
    app: AppHit?,
    pkg: String?,
    trim: Trim = Trim(),
    note: String? = null,
    modifier: Modifier = Modifier,
) {
    var look by remember(pkg) { mutableStateOf(pkg?.let(runtime.liveLooks::recent)) }
    LaunchedEffect(pkg) { if (pkg != null) look = runtime.liveLooks.of(pkg) }
    val seen = look ?: return AppCover(runtime, app, note, modifier)
    Box(modifier.fillMaxSize().background(Palette.background), contentAlignment = Alignment.BottomCenter) {
        Image(
            remember(seen) { seen.picture.asImageBitmap() },
            app?.label,
            Modifier.fillMaxSize().trimmed(trim),
            alignment = Alignment.TopStart,
            contentScale = ContentScale.FillWidth,
        )
        if (note != null) {
            BasicText(
                stringResource(R.string.live_look_at, ago(seen.at), note),
                Modifier.fillMaxWidth().background(Palette.background.copy(alpha = 0.85f)).padding(horizontal = 8.dp, vertical = 4.dp),
                style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small, textAlign = TextAlign.Center),
                maxLines = 2,
            )
        }
    }
}

@Composable
internal fun AppCover(
    runtime: Runtime,
    app: AppHit?,
    note: String? = null,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier.fillMaxSize().background(Palette.background), contentAlignment = Alignment.Center) {
    val icon = minOf(88.dp, minOf(maxWidth, maxHeight) * 0.4f)
    Column(
        Modifier.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        app?.icons(runtime)?.first?.let { Image(it, null, Modifier.size(icon)) }
        app?.let { BasicText(it.label, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item, textAlign = TextAlign.Center), maxLines = 1) }
        note?.let { BasicText(it, style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small, textAlign = TextAlign.Center), maxLines = 3) }
    }
}

private const val FIELD_DP = 120f

internal const val LIVE_APPS = "live-apps"
