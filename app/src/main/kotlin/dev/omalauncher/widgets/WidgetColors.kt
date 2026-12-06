package dev.omalauncher.widgets

import kotlin.math.abs

object WidgetColors {
    val SHADES = listOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)

    fun tone(shade: Int) =
        when (shade) {
            10 -> 0.99f
            50 -> 0.95f
            else -> 1f - shade / 1000f
        }

    /** Android 12+'s dynamic color names, system_accent1_500 and the rest, made from the theme's accent and background. */
    fun system(
        accent: Int,
        background: Int,
    ): Map<String, Int> {
        val (ah, asat, _) = hsl(accent)
        val (bh, bsat, _) = hsl(background)
        val families =
            mapOf(
                "accent1" to (ah to asat.coerceAtLeast(0.35f)),
                "accent2" to (ah to (asat * 0.4f).coerceAtLeast(0.12f)),
                "accent3" to ((ah + 60f) % 360f to asat.coerceAtLeast(0.3f)),
                "neutral1" to (bh to bsat.coerceAtMost(0.08f)),
                "neutral2" to (bh to (bsat * 1.5f).coerceIn(0.06f, 0.16f)),
            )
        val out = LinkedHashMap<String, Int>()
        for ((family, hs) in families) for (shade in SHADES) out["system_${family}_$shade"] = argb(hs.first, hs.second, tone(shade))
        return out
    }

    fun hsl(argb: Int): Triple<Float, Float, Float> {
        val r = (argb shr 16 and 0xff) / 255f
        val g = (argb shr 8 and 0xff) / 255f
        val b = (argb and 0xff) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2f
        if (max == min) return Triple(0f, 0f, l)
        val d = max - min
        val s = d / (1f - abs(2f * l - 1f))
        val h =
            when (max) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
        return Triple((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    fun argb(
        h: Float,
        s: Float,
        l: Float,
    ): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) =
            when ((h / 60f).toInt()) {
                0 -> Triple(c, x, 0f)
                1 -> Triple(x, c, 0f)
                2 -> Triple(0f, c, x)
                3 -> Triple(0f, x, c)
                4 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
        fun channel(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xff shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
