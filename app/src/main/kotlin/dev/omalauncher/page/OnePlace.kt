package dev.omalauncher.page

import kotlin.math.roundToInt

internal class OnePlace<T : Any> {
    private val has = HashMap<String, T>()
    private val inSight = HashMap<String, ArrayList<T>>()

    fun show(
        app: String,
        place: T,
    ): T? {
        val places = inSight.getOrPut(app) { ArrayList() }
        places.remove(place)
        places += place
        return has.put(app, place)?.takeIf { it != place }
    }

    fun hide(
        app: String,
        place: T,
    ): T? {
        val places = inSight[app] ?: return null
        places.remove(place)
        return if (has[app] == place) places.lastOrNull() else null
    }

    fun holds(
        app: String,
        place: T,
    ): Boolean = has[app] == place

    fun leaves(app: String) {
        has.remove(app)
        inSight.remove(app)
    }
}

internal fun fittingDensity(
    width: Int,
    density: Int,
    zoom: Double = 1.0,
): Int {
    val fits = minOf(density.toFloat(), width * DENSITY_OF_ONE_DP / NARROWEST_DP)
    val asked = zoom.takeIf { it.isFinite() && it > 0 } ?: 1.0
    return (fits * asked).roundToInt().coerceIn(LEAST_DENSITY, density * 2)
}

private const val DENSITY_OF_ONE_DP = 160f
private const val NARROWEST_DP = 320
private const val LEAST_DENSITY = 72
