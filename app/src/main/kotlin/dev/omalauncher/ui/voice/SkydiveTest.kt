package dev.omalauncher.ui.voice

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.omalauncher.R
import dev.omalauncher.Skydive
import dev.omalauncher.skydive.SelfTest
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import kotlinx.coroutines.delay

private class Catcher(
    context: Context,
) : View(context) {
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.accent.toArgb() }
    private val origin = IntArray(2)

    var target: Pair<Int, Int>? = null
        set(value) {
            field = value
            touched = null
            postInvalidate()
        }

    @Volatile var touched: Pair<Float, Float>? = null

    override fun onDraw(canvas: Canvas) {
        val (x, y) = target ?: return
        getLocationOnScreen(origin)
        canvas.drawCircle((x - origin[0]).toFloat(), (y - origin[1]).toFloat(), DOT_DP * resources.displayMetrics.density, dot)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (target == null) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touched = event.rawX to event.rawY
        return true
    }

    private companion object {
        const val DOT_DP = 14
    }
}

@Composable
internal fun SkydiveTest(
    skydive: Skydive,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val shown = remember { arrayOfNulls<Catcher>(1) }
    val results = remember { mutableStateListOf<SelfTest.Result>() }
    var now by remember { mutableStateOf<SelfTest.Part?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) {
        results.clear()
        val board =
            object : SelfTest.Board {
                override suspend fun show(at: Pair<Int, Int>) {
                    while (shown[0]?.isAttachedToWindow != true) delay(ATTACH_STEP_MS)
                    shown[0]?.target = at
                }

                override fun touched() = shown[0]?.touched

                override fun clear() {
                    shown[0]?.target = null
                }
            }
        try {
            skydive.selfTest().run(this, board, began = { now = it }, ended = { results += it })
            skydive.tested(results.toList())
        } finally {
            now = null
            board.clear()
        }
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Palette.background)) {
            if (now != SelfTest.Part.Taps) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText(stringResource(R.string.skydive_test_title), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
                    for (r in results) ResultRow(r)
                    now?.let { BasicText(stringResource(R.string.skydive_test_now, stringResource(name(it))), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item)) }
                    if (now == SelfTest.Part.Hearing) BasicText(stringResource(R.string.skydive_test_say), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
                    if (now == null && results.isNotEmpty()) {
                        BasicText(stringResource(if (results.all { it.verdict == SelfTest.Verdict.Good }) R.string.skydive_test_all_good else R.string.skydive_test_some), style = Mono.copy(fontSize = TextSize.Small))
                        Row(Modifier.offset(x = (-8).dp)) {
                            if (skydive.hasLog) BracketAction(stringResource(R.string.skydive_log_share), Palette.accent) { skydive.sharedLog()?.let { shareFile(context, it) } }
                            BracketAction(stringResource(R.string.check_up_again), Palette.accent) { round++ }
                            BracketAction(stringResource(R.string.check_up_close), Palette.muted, onClick = close)
                        }
                    }
                }
            } else {
                AndroidView({ Catcher(it).also { c -> shown[0] = c } }, Modifier.fillMaxSize(), onRelease = { shown[0] = null })
            }
        }
    }
}

private const val ATTACH_STEP_MS = 16L

@Composable
private fun ResultRow(r: SelfTest.Result) {
    val color =
        when (r.verdict) {
            SelfTest.Verdict.Good -> Palette.green
            SelfTest.Verdict.Slow -> Palette.named("yellow") ?: Palette.accent
            SelfTest.Verdict.Bad -> Palette.red
        }
    val mark =
        when (r.verdict) {
            SelfTest.Verdict.Good -> "✓"
            SelfTest.Verdict.Slow -> "·"
            SelfTest.Verdict.Bad -> "✗"
        }
    Column {
        BasicText("$mark ${stringResource(name(r.part))}", style = Mono.copy(color = color, fontSize = TextSize.Item))
        if (r.ms > 0) BasicText(stringResource(R.string.skydive_test_took, r.ms / 1000f), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        fix(r)?.let { BasicText(it, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small)) }
    }
}

private fun name(part: SelfTest.Part) =
    when (part) {
        SelfTest.Part.Steps -> R.string.skydive_test_steps
        SelfTest.Part.Aim -> R.string.skydive_test_aim
        SelfTest.Part.Look -> R.string.skydive_test_look
        SelfTest.Part.Read -> R.string.skydive_test_read
        SelfTest.Part.Taps -> R.string.skydive_test_taps
        SelfTest.Part.Live -> R.string.skydive_test_live
        SelfTest.Part.Hearing -> R.string.skydive_test_hearing
    }

@Composable
private fun fix(r: SelfTest.Result): String? =
    when (r.trouble) {
        SelfTest.Trouble.None -> if (r.verdict == SelfTest.Verdict.Slow) stringResource(R.string.skydive_test_fix_slow) else null
        SelfTest.Trouble.NoKey -> stringResource(R.string.skydive_no_key)
        SelfTest.Trouble.Limited -> stringResource(R.string.skydive_limited)
        SelfTest.Trouble.Refused -> stringResource(R.string.skydive_key_bad, r.detail)
        SelfTest.Trouble.Unreachable -> stringResource(R.string.skydive_key_unreachable, r.detail)
        SelfTest.Trouble.Nonsense -> stringResource(R.string.skydive_test_fix_nonsense)
        SelfTest.Trouble.NoAccess -> stringResource(R.string.skydive_no_screen)
        SelfTest.Trouble.NotLanded -> stringResource(R.string.skydive_test_fix_not_landed)
        SelfTest.Trouble.Missed -> stringResource(R.string.skydive_test_fix_missed)
        SelfTest.Trouble.NoEars -> stringResource(R.string.skydive_test_fix_no_ears)
        SelfTest.Trouble.Silence -> stringResource(R.string.skydive_test_fix_silence)
        SelfTest.Trouble.SlowLook -> stringResource(R.string.skydive_test_fix_look)
        SelfTest.Trouble.Unread -> stringResource(R.string.skydive_test_fix_unread)
        SelfTest.Trouble.Misheard -> stringResource(R.string.skydive_test_fix_misheard, r.detail)
    }
