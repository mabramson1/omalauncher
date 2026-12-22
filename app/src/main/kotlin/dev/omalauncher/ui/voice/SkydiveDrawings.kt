package dev.omalauncher.ui.voice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.omalauncher.skydive.Mark
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SkydiveDrawings(marks: List<Mark>) {
    val view = LocalView.current
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        val at = IntArray(2).also(view::getLocationOnScreen)
        translate(-at[0].toFloat(), -at[1].toFloat()) { for (m in marks) mark(m, measurer) }
    }
}

private fun DrawScope.mark(
    m: Mark,
    measurer: TextMeasurer,
) {
    val (left, top, right, bottom) = m.area.map { it.toFloat() }
    val gap = 6.dp.toPx()
    val area = Rect(left - gap, top - gap, right + gap, bottom + gap)
    val pen = Stroke(PEN.dp.toPx(), cap = StrokeCap.Round)
    var below = area.bottom
    when (m.shape) {
        Mark.Shape.Circle -> drawOval(Palette.accent, area.topLeft, area.size, style = pen)
        Mark.Shape.Box -> drawRoundRect(Palette.accent, area.topLeft, area.size, CornerRadius(12.dp.toPx()), style = pen)
        Mark.Shape.Underline -> drawLine(Palette.accent, Offset(left, bottom + gap / 2), Offset(right, bottom + gap / 2), pen.width, StrokeCap.Round)
        Mark.Shape.Text -> below = top
        Mark.Shape.Number -> return number(m, measurer)
        Mark.Shape.Arrow -> {
            val end = m.to?.let { Offset((it[0] + it[2]) / 2f, (it[1] + it[3]) / 2f) } ?: area.center
            val start = if (m.to != null) area.center else Offset(end.x, end.y + ARROW.dp.toPx() * if (end.y > size.height / 2) -1 else 1)
            arrow(start, end, pen.width)
            below = maxOf(start.y, if (m.to == null) start.y else end.y)
        }
    }
    val label = m.label ?: return
    val text = measurer.measure(label, Mono.copy(color = Palette.background, fontSize = TextSize.Small), overflow = TextOverflow.Ellipsis, maxLines = 3, constraints = Constraints(maxWidth = (size.width * 0.7f).toInt()))
    val pad = 6.dp.toPx()
    val box = Size(text.size.width + pad * 2, text.size.height + pad)
    val x = (area.center.x - box.width / 2).coerceIn(pad, (size.width - box.width - pad).coerceAtLeast(pad))
    val y = if (below + gap + box.height < size.height - pad) below + gap else (area.top - gap - box.height).coerceAtLeast(pad)
    drawRoundRect(Palette.accent, Offset(x, y), box, CornerRadius(8.dp.toPx()))
    drawText(text, topLeft = Offset(x + pad, y + pad / 2))
}

private fun DrawScope.number(
    m: Mark,
    measurer: TextMeasurer,
) {
    val (left, top, _, bottom) = m.area.map { it.toFloat() }
    val text = measurer.measure(m.label.orEmpty(), Mono.copy(color = Palette.background, fontSize = TextSize.Small))
    val pad = 3.dp.toPx()
    val box = Size(text.size.width + pad * 2, text.size.height.toFloat())
    val x = left.coerceIn(0f, (size.width - box.width).coerceAtLeast(0f))
    val y = (if (bottom - top > box.height * 2) top else (top + bottom - box.height) / 2).coerceAtLeast(0f)
    drawRoundRect(Palette.accent, Offset(x, y), box, CornerRadius(4.dp.toPx()), alpha = CHIP)
    drawText(text, topLeft = Offset(x + pad, y))
}

private fun DrawScope.arrow(
    start: Offset,
    end: Offset,
    width: Float,
) {
    drawLine(Palette.accent, start, end, width, StrokeCap.Round)
    val angle = atan2(end.y - start.y, end.x - start.x)
    val head = HEAD.dp.toPx()
    for (side in listOf(-1, 1)) {
        val a = angle + Math.PI.toFloat() + side * 0.5f
        drawLine(Palette.accent, end, Offset(end.x + head * cos(a), end.y + head * sin(a)), width, StrokeCap.Round)
    }
}

private const val PEN = 4
private const val CHIP = 0.9f
private const val HEAD = 16
private const val ARROW = 90
