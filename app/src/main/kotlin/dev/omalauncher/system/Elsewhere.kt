package dev.omalauncher.system

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import androidx.annotation.WorkerThread
import dev.omalauncher.linux.LinuxApp

internal interface Elsewhere {
    val id: Int

    val width: Int

    val height: Int

    val alive: Boolean

    @WorkerThread
    fun picture(edge: Int): Bitmap?

    suspend fun start(
        intent: Intent,
        pkg: String?,
    ): String?

    @WorkerThread
    fun press(
        code: Int,
        meta: Int = 0,
    ): Boolean

    @WorkerThread
    fun write(text: String): Boolean

    @WorkerThread
    fun touch(fingers: List<List<Float>>): Boolean
}

internal object NobodyThere : ScreenAccess.Ours {
    override suspend fun aside() = Unit

    override fun hide(hidden: Boolean) = false

    override fun letThrough(area: RectF) = false

    override fun touchable() = Unit

    override fun touched() = false

    override fun asking() = false

    override fun linuxApps() = emptyList<LinuxApp>()

    override fun launch(app: LinuxApp) = Unit

    override suspend fun flash(area: Rect) = Unit
}
