package dev.omalauncher.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.speed.Compiled
import dev.omalauncher.speed.Compiler
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.landsOn

@Composable
internal fun CompiledCard(compiler: Compiler) {
    val needsAllowing = needsAllowing(compiler)
    LaunchedEffect(compiler) { compiler.look() }
    val state = compiler.state ?: return
    if (state == Compiled.Not && !compiler.offered) return
    val title = stringResource(R.string.performance_compile_title)
    Column(Modifier.fillMaxWidth().landsOn(title).card(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(title, style = Mono.copy(fontSize = TextSize.Item))
        val small = Mono.copy(fontSize = TextSize.Small)
        when {
            compiler.working -> BasicText(stringResource(R.string.performance_compile_working), style = small.copy(color = Palette.accent))

            state == Compiled.Running -> BasicText(stringResource(R.string.performance_compile_running), style = small.copy(color = Palette.green))

            state == Compiled.NextStart -> {
                BasicText(stringResource(R.string.performance_compile_next), style = small)
                BracketAction(stringResource(R.string.performance_compile_restart), Palette.accent, Modifier.offset(x = (-8).dp)) { compiler.restart() }
            }

            else -> {
                BasicText(stringResource(R.string.performance_compile_not), style = small.copy(color = Palette.red))
                BasicText(stringResource(if (compiler.byHelper) R.string.performance_compile_how_helper else R.string.performance_compile_how), style = small.copy(color = Palette.muted))
                if (needsAllowing) {
                    BasicText(stringResource(R.string.performance_compile_allow_how), style = small)
                    BracketAction(stringResource(R.string.performance_compile_allow), Palette.accent, Modifier.offset(x = (-8).dp)) { compiler.allow() }
                } else {
                    BracketAction(stringResource(R.string.performance_compile_now), Palette.accent, Modifier.offset(x = (-8).dp)) { compiler.now() }
                }
            }
        }
        compiler.trouble?.let { BasicText(it, style = small.copy(color = Palette.red)) }
    }
}

@Composable
internal fun CompileUpdates(
    compiler: Compiler,
    style: StyleStore,
) {
    if (!compiler.offered) return
    Flag(R.string.performance_compile_updates, R.string.style_on, R.string.style_off, style, Style.COMPILE_UPDATES)
    About(R.string.performance_compile_updates_hint)
    if (style.style[Style.COMPILE_UPDATES] && needsAllowing(compiler)) {
        About(R.string.performance_compile_allow_how)
        BracketAction(stringResource(R.string.performance_compile_allow), Palette.accent, Modifier.offset(x = (-8).dp)) { compiler.allow() }
    }
}

@Composable
private fun needsAllowing(compiler: Compiler): Boolean {
    var allowed by remember { mutableStateOf(compiler.allowed()) }
    LifecycleResumeEffect(compiler) {
        allowed = compiler.allowed()
        onPauseOrDispose {}
    }
    return !allowed && !compiler.byHelper
}
