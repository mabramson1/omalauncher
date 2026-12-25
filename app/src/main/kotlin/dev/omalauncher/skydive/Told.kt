package dev.omalauncher.skydive

import android.content.Context
import dev.omalauncher.R

internal fun Context.told(c: Concern): String =
    when {
        c.text != null && c.to != null -> getString(R.string.skydive_about_text_to, c.verb, c.text, c.to)
        c.text != null -> getString(R.string.skydive_about_text, c.verb, c.text)
        c.total != null -> getString(R.string.skydive_about_total, c.verb, c.total)
        c.asks != null -> getString(R.string.skydive_about_asks, c.verb, c.asks)
        c.verb == "Call" -> getString(R.string.skydive_about_call, c.verb, c.to)
        else -> getString(R.string.skydive_about_to, c.verb, c.to)
    }

internal fun untyped(step: String): String = if (step.startsWith("type ") || step.startsWith("fill ") || " 'type " in step || " 'fill " in step) step.substringBefore(' ') + " " + lettersOf(step) else step

private val PLACE_NAMED = Regex("(tap|hold) \\d+ \\d+ \"(.+)\"")

internal fun plainly(step: String): String = step.replace(PLACE_NAMED, "$1 $2")

internal fun lettersOf(text: String) = "(${text.length} letters)"
