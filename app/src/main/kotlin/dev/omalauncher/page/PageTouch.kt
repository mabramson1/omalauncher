package dev.omalauncher.page

import kotlin.math.abs

internal class PageTouch(
    private val slop: Float,
) {
    enum class Goes { App, TakenFromApp, Page }

    var anywhere = false

    private var goes = Goes.App
    private var settled = false
    private var fromX = 0f
    private var fromY = 0f

    fun down(
        x: Float,
        y: Float,
    ): Goes {
        fromX = x
        fromY = y
        goes = Goes.App
        settled = !anywhere
        return goes
    }

    fun anotherFinger() {
        settled = true
    }

    fun move(
        x: Float,
        y: Float,
    ): Goes {
        if (settled) return goes
        val dx = x - fromX
        val dy = y - fromY
        if (abs(dx) <= slop && abs(dy) <= slop) return goes
        settled = true
        if (-dx <= 2 * abs(dy)) return goes
        goes = Goes.Page
        return Goes.TakenFromApp
    }
}
