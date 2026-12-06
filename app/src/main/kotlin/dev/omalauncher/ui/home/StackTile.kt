package dev.omalauncher.ui.home

import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.widgets.AppWidgetItem
import dev.omalauncher.widgets.HomeItem
import dev.omalauncher.widgets.StackItem
import dev.omalauncher.widgets.Stacks
import dev.omalauncher.widgets.WidgetItem

@Composable
internal fun StackTile(
    item: StackItem,
    modifier: Modifier,
    onShow: (Int) -> Unit,
    member: @Composable (HomeItem, Modifier) -> Unit,
) {
    val next = stringResource(R.string.home_stack_next)
    Box(modifier) {
        AnimatedContent(
            targetState = item.top,
            transitionSpec = { (fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.96f)) togetherWith fadeOut(tween(180)) },
            contentKey = { it.key },
            label = "stack",
        ) { top -> member(top, Modifier.fillMaxSize()) }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .clip(CircleShape)
                .clickable { onShow((item.shown + 1) % item.members.size) }
                .semantics { contentDescription = next }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item.members.indices.forEach { i ->
                val on = i == item.shown
                Box(
                    Modifier
                        .size(if (on) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(if (on) Palette.accent else Palette.muted.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

@Composable
internal fun StackChooser(
    runtime: Runtime,
    item: HomeItem,
    onDismiss: () -> Unit,
    onPick: (HomeItem) -> Unit,
) {
    val engine = runtime.widgets
    val others = engine.itemsOn(item.page).filter { it.key != item.key && Stacks.stackable(it) }
    val pm = LocalContext.current.packageManager
    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.home_stack_with), style = Mono.copy(fontSize = TextSize.Title))
        if (others.isEmpty()) BasicText(stringResource(R.string.home_stack_none), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(others, key = { it.key }) { other ->
                Column(Modifier.fillMaxWidth().clickable { onPick(other) }.padding(vertical = 10.dp)) {
                    BasicText(stackLabel(runtime, other, pm), style = Mono.copy(fontSize = TextSize.Item), maxLines = 1)
                }
            }
        }
    }
}

private fun stackLabel(
    runtime: Runtime,
    item: HomeItem,
    pm: PackageManager,
): String =
    when (item) {
        is WidgetItem -> item.spec.name
        is AppWidgetItem -> runtime.widgets.appWidgets.info(item.id)?.loadLabel(pm) ?: item.provider.packageName
        is StackItem -> item.members.joinToString(" · ") { stackLabel(runtime, it, pm) }
        else -> item.key
    }
