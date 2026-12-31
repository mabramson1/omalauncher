package dev.omalauncher.theme

internal enum class Preset {
    Battery {
        override fun on(style: Style) =
            style
                .with(Style.FRAME_RATE, "60")
                .with(Style.ANIMATION_SPEED, "fast")
                .with(Style.BOX_RATE, "30")
                .with(Style.BOXES_LIVE, 1)
                .with(Style.ON_BATTERY, "less")
    },
    Balanced {
        override fun on(style: Style) = style.reset(OWN)
    },
    Max {
        override fun on(style: Style) = style.reset(OWN).with(Style.FRAME_RATE, "max").with(Style.ANIMATION_SPEED, "fast")
    },
    ;

    abstract fun on(style: Style): Style

    companion object {
        private val OWN = listOf(Style.FRAME_RATE, Style.ANIMATION_SPEED, Style.BOX_RATE, Style.BOXES_LIVE, Style.ON_BATTERY)

        fun of(style: Style): Preset? = entries.firstOrNull { it.on(style) == style }
    }
}
