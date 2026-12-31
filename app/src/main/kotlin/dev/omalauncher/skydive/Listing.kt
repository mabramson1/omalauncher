package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenView
import dev.omalauncher.linux.acts
import dev.omalauncher.linux.named

internal object Listing {
    fun bare(v: ScreenView?): Boolean = v == null || v.pictureOnly

    fun patchy(v: ScreenView): Boolean {
        if (v.unread) return true
        val acting = v.nodes.filter { it.acts }
        val nameless = acting.count { !it.named }
        return nameless >= MANY && nameless * 2 > acting.size
    }

    private const val MANY = 4
}
