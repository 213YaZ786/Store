package com.yaz.store.ui.glass

import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import com.yaz.store.ui.component.calculateContrast

/**
 * A text colour kept in its hue, its lightness moved until it reads on its background: Android's own, as its
 * notifications colour their words (Apache-2.0, Copyright (C) 2014 The Android Open Source Project), names and steps kept.
 * The contrast is the kit's calculateContrast (androidx's), for ColorUtilsFromCompat's copy of the same.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
internal object ContrastColorUtil {
    /**
     * Finds a suitable color such that there's enough contrast: [other] is assumed to be lighter than [color], which is
     * potentially darkened. [findFg]: [color] is a foreground, otherwise a background.
     * https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/main/core/java/com/android/internal/util/ContrastColorUtil.java#findContrastColor
     */
    fun findContrastColor(color: Int, other: Int, findFg: Boolean, minRatio: Double): Int {
        var fg = if (findFg) color else other
        var bg = if (findFg) other else color
        if (calculateContrast(Color(fg), Color(bg)) >= minRatio) {
            return color
        }

        val lab = DoubleArray(3)
        ColorUtils.colorToLAB(if (findFg) fg else bg, lab)

        var low = 0.0
        var high = lab[0]
        val a = lab[1]
        val b = lab[2]
        var i = 0
        while (i < 15 && high - low > 0.00001) {
            val l = (low + high) / 2
            if (findFg) {
                fg = ColorUtils.LABToColor(l, a, b)
            } else {
                bg = ColorUtils.LABToColor(l, a, b)
            }
            if (calculateContrast(Color(fg), Color(bg)) > minRatio) {
                low = l
            } else {
                high = l
            }
            i++
        }
        return ColorUtils.LABToColor(low, a, b)
    }

    /**
     * Finds a suitable color such that there's enough contrast: [other] is assumed to be darker than [color], which is
     * potentially lightened, up to white. [findFg]: [color] is a foreground, otherwise a background.
     * https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/main/core/java/com/android/internal/util/ContrastColorUtil.java#findContrastColorAgainstDark
     */
    fun findContrastColorAgainstDark(color: Int, other: Int, findFg: Boolean, minRatio: Double): Int {
        var fg = if (findFg) color else other
        var bg = if (findFg) other else color
        if (calculateContrast(Color(fg), Color(bg)) >= minRatio) {
            return color
        }

        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(if (findFg) fg else bg, hsl)

        var low = hsl[2]
        var high = 1f
        var i = 0
        while (i < 15 && high - low > 0.00001) {
            val l = (low + high) / 2
            hsl[2] = l
            if (findFg) {
                fg = ColorUtils.HSLToColor(hsl)
            } else {
                bg = ColorUtils.HSLToColor(hsl)
            }
            if (calculateContrast(Color(fg), Color(bg)) > minRatio) {
                high = l
            } else {
                low = l
            }
            i++
        }
        hsl[2] = high
        return ColorUtils.HSLToColor(hsl)
    }

    /**
     * Finds a text color with sufficient contrast over [bg] that has the same hue as [color].
     * https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/main/core/java/com/android/internal/util/ContrastColorUtil.java#ensureTextContrast
     */
    fun ensureTextContrast(color: Int, bg: Int, isBgDarker: Boolean): Int {
        return ensureContrast(color, bg, isBgDarker, 4.5)
    }

    /**
     * Finds a color with sufficient contrast over [bg]; [isBgDarker]: [bg] is darker than [color].
     * https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/main/core/java/com/android/internal/util/ContrastColorUtil.java#ensureContrast
     */
    fun ensureContrast(color: Int, bg: Int, isBgDarker: Boolean, minRatio: Double): Int {
        return if (isBgDarker) findContrastColorAgainstDark(color, bg, true, minRatio)
        else findContrastColor(color, bg, true, minRatio)
    }
}
