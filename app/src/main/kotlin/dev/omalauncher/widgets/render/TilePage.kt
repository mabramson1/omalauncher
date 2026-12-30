package dev.omalauncher.widgets.render

import androidx.compose.ui.geometry.Rect

interface TilePage {
    val bounds: Rect
    val canGoBack: Boolean

    fun back()

    fun clearFocus()
}

interface TileApp : TilePage {
    val typesAt: Rect get() = bounds

    fun close()
}
