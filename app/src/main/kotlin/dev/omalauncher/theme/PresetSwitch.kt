package dev.omalauncher.theme

import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.system.PowerSaver
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal class PresetSwitch(
    private val scope: CoroutineScope,
    private val battery: () -> Flow<Value>?,
) {
    fun start() {
        scope.launch {
            snapshotFlow { LauncherStyle.style[Style.AUTO_PRESET] }.collectLatest { on ->
                val news = if (on) battery() else null
                if (news == null) {
                    LauncherStyle.auto = null
                    return@collectLatest
                }
                combine(news, snapshotFlow { LauncherStyle.style to PowerSaver.plugged }) { value, (style, plugged) -> Preset.now(style, plugged, percent(value)) }.collect { LauncherStyle.auto = it }
            }
        }
    }

    companion object {
        fun percent(battery: Value): Int? = ((battery as? Obj)?.fields?.get("level") as? Num)?.v?.toInt()
    }
}
