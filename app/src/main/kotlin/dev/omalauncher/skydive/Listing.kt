package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.acts
import dev.omalauncher.linux.named
import kotlin.math.abs

internal object Listing {
    fun bare(v: ScreenView?): Boolean = v == null || v.pictureOnly

    fun stays(
        before: ScreenView?,
        now: ScreenView?,
    ): Boolean {
        if (before == null || now == null || before.nodes.size != now.nodes.size) return false
        val near = now.height * SPRING
        return before.nodes.zip(now.nodes).all { (a, b) -> a.said == b.said && abs(a.bounds[1] - b.bounds[1]) < near && abs(a.bounds[0] - b.bounds[0]) < near }
    }

    fun sharesMost(
        before: ScreenView?,
        now: ScreenView?,
    ): Boolean {
        if (before == null || now == null || before.app.pkg != now.app.pkg) return false
        val then = before.nodes.flatMap { it.said }.toSet()
        val still = now.nodes.flatMap { it.said }.toSet()
        return then.count { it in still } * 2 >= then.size
    }

    fun words(v: ScreenView?): Int? = v?.takeUnless(::bare)?.nodes?.flatMap { it.said }?.filter { it.any(Char::isLetterOrDigit) }?.hashCode()

    fun patchy(v: ScreenView): Boolean {
        if (v.unread) return true
        val acting = v.nodes.filter { it.acts }
        val nameless = acting.count { !it.named }
        return nameless >= MANY && nameless * 2 > acting.size
    }

    private const val MANY = 4
    private const val SPRING = 0.04f
}
