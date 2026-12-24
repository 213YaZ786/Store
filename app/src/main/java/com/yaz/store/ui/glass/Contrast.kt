package com.yaz.store.ui.glass

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * The tone that reaches a contrast ratio against another tone, hue and chroma left to the caller: Material's own rule.
 * Material Color Utilities (Apache-2.0, Copyright 2025 Google LLC), names, steps and constants kept.
 * https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#darker
 * https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#lighter
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
internal object Contrast {
    const val RATIO_45 = 4.5

    // Ensures the resulting ratio rounds to the same tenth.
    private const val CONTRAST_RATIO_EPSILON = 0.04

    // The result is darkened or lightened by this much, so the ratio holds once the colour is in the display's gamut.
    private const val LUMINANCE_GAMUT_MAP_TOLERANCE = 0.4

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#ratioOfYs
    fun ratioOfYs(y1: Double, y2: Double): Double {
        val lighter = max(y1, y2)
        val darker = if (lighter == y2) y1 else y2
        return (lighter + 5.0) / (darker + 5.0)
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#ratioOfTones
    fun ratioOfTones(t1: Double, t2: Double): Double {
        return ratioOfYs(yFromLstar(t1), yFromLstar(t2))
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#lighter
    fun lighter(tone: Double, ratio: Double): Double? {
        if (tone < 0.0 || tone > 100.0) {
            return null
        }
        // Invert the contrast ratio equation to determine lighter Y given a ratio and darker Y.
        val darkY = yFromLstar(tone)
        val lightY = ratio * (darkY + 5.0) - 5.0
        if (lightY < 0.0 || lightY > 100.0) {
            return null
        }
        val realContrast = ratioOfYs(lightY, darkY)
        val delta = abs(realContrast - ratio)
        if (realContrast < ratio && delta > CONTRAST_RATIO_EPSILON) {
            return null
        }

        val returnValue = lstarFromY(lightY) + LUMINANCE_GAMUT_MAP_TOLERANCE
        return if (returnValue < 0.0 || returnValue > 100.0) {
            null
        } else {
            returnValue
        }
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/contrast/Contrast.kt#darker
    fun darker(tone: Double, ratio: Double): Double? {
        if (tone < 0.0 || tone > 100.0) {
            return null
        }
        // Invert the contrast ratio equation to determine darker Y given a ratio and lighter Y.
        val lightY = yFromLstar(tone)
        val darkY = (lightY + 5.0) / ratio - 5.0
        if (darkY < 0.0 || darkY > 100.0) {
            return null
        }
        val realContrast = ratioOfYs(lightY, darkY)
        val delta = abs(realContrast - ratio)
        if (realContrast < ratio && delta > CONTRAST_RATIO_EPSILON) {
            return null
        }

        val returnValue = lstarFromY(darkY) - LUMINANCE_GAMUT_MAP_TOLERANCE
        return if (returnValue < 0.0 || returnValue > 100.0) {
            null
        } else {
            returnValue
        }
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/utils/ColorUtils.kt#yFromLstar
    private fun yFromLstar(lstar: Double): Double {
        return 100.0 * labInvf((lstar + 16.0) / 116.0)
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/utils/ColorUtils.kt#lstarFromY
    private fun lstarFromY(y: Double): Double {
        return labF(y / 100.0) * 116.0 - 16.0
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/utils/ColorUtils.kt#labF
    private fun labF(t: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        return if (t > e) {
            t.pow(1.0 / 3.0)
        } else {
            (kappa * t + 16) / 116
        }
    }

    // https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/kotlin/utils/ColorUtils.kt#labInvf
    private fun labInvf(ft: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        val ft3 = ft * ft * ft
        return if (ft3 > e) {
            ft3
        } else {
            (116 * ft - 16) / kappa
        }
    }
}
