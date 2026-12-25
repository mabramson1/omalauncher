package dev.omalauncher.skydive

import dev.omalauncher.linux.ScreenNode
import dev.omalauncher.linux.ScreenView

internal object Listing {
    fun bare(v: ScreenView?): Boolean = v == null || (v.nodes.none { acts(it) && named(it) } && v.nodes.count(::named) <= FEW)

    fun patchy(v: ScreenView): Boolean {
        if (v.unread) return true
        val acting = v.nodes.filter(::acts)
        val nameless = acting.count { !named(it) }
        return nameless >= MANY && nameless * 2 > acting.size
    }

    private fun acts(n: ScreenNode) = n.click || n.edit || n.checked != null

    private fun named(n: ScreenNode) = n.edit || n.said.isNotEmpty()

    private const val FEW = 2
    private const val MANY = 4
}
