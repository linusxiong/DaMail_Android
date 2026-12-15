package app.damail.android.core.ui.theme

import androidx.annotation.StringRes
import app.damail.android.core.ui.R

/** A Monet seed offered in Appearance. [argb] 0 is "default": the system wallpaper colors. */
data class KeyColor(val argb: Int, @param:StringRes val name: Int)

/**
 * Preset seeds, a subset of KernelSU's palette (Material 500 tones). The first entry is the default
 * (wallpaper colors); the stored setting is the plain ARGB int, so the list can change freely.
 */
val KeyColors: List<KeyColor> =
    listOf(
        KeyColor(0, R.string.common_color_default),
        KeyColor(0xFFF44336.toInt(), R.string.common_color_red),
        KeyColor(0xFFE91E63.toInt(), R.string.common_color_pink),
        KeyColor(0xFF9C27B0.toInt(), R.string.common_color_purple),
        KeyColor(0xFF3F51B5.toInt(), R.string.common_color_indigo),
        KeyColor(0xFF2196F3.toInt(), R.string.common_color_blue),
        KeyColor(0xFF009688.toInt(), R.string.common_color_teal),
        KeyColor(0xFF4CAF50.toInt(), R.string.common_color_green),
        KeyColor(0xFFFFC107.toInt(), R.string.common_color_amber),
        KeyColor(0xFFFF9800.toInt(), R.string.common_color_orange),
        KeyColor(0xFF795548.toInt(), R.string.common_color_brown),
        KeyColor(0xFFFF9CA8.toInt(), R.string.common_color_sakura),
    )
