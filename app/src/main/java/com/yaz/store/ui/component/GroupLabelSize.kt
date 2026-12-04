package com.yaz.store.ui.component

import android.icu.text.BreakIterator
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.floor

/**
 * The floor of every text the person reads, every autosize ladder included: Material 3's BodyMediumSize, 14 sp
 * (a single long word shrinks last, never under it).
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/TypeScaleTokens.kt#BodyMediumSize
 */
val ReadableMinSize: TextUnit = 14.sp

/**
 * One text size for all the labels of a group (tiles, buttons of one row or one menu), computed once:
 * the largest size from the style's down to [min], in [step]s, at which the longest part of every label
 * fits [textWidth]; every label of the group is then drawn at that size, wrapping between its parts, so
 * two tiles side by side never read in two sizes (Material's type scale and Apple's Dynamic Type give a
 * group one size). The ladder is Compose's TextAutoSize.StepBased, which takes the largest size of
 * minFontSize..maxFontSize by stepSize at which one text fits
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/TextAutoSize.kt#AutoSizeStepBased),
 * here asked of the whole group at once; the fit is measured with TextMeasurer
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/TextMeasurer.kt#measure).
 * The parts are what lies between the places a line may break ([lineBreakParts]), so a hyphenated name is measured
 * as its halves, the hyphen ending the first, as the text's own layout will break it.
 * A single label that is not in a group keeps TextAutoSize.
 * not ported: measure (TextMeasurer's own, called as it is)
 * The floor is [ReadableMinSize]: no text the person reads under Material 3's BodyMediumSize.
 */
@Composable
fun rememberGroupLabelSize(
    labels: List<String>,
    style: TextStyle,
    textWidth: Dp,
    min: TextUnit = ReadableMinSize,
    step: TextUnit = 0.5.sp
): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, textWidth, min, step, density) {
        groupLabelSize(measurer, density, labels, style, textWidth, min, step)
    }
}

/** [rememberGroupLabelSize] without Compose state, for a caller that already holds a measurer. */
fun groupLabelSize(
    measurer: TextMeasurer,
    density: Density,
    labels: List<String>,
    style: TextStyle,
    textWidth: Dp,
    min: TextUnit = ReadableMinSize,
    step: TextUnit = 0.5.sp
): TextUnit {
    val max = style.fontSize
    if (!max.isSp || !min.isSp || !step.isSp || max.value <= min.value || step.value <= 0f) return max
    if (textWidth.value.isNaN() || textWidth.value.isInfinite() || textWidth.value <= 0f) return max
    val words = labels.flatMap { lineBreakParts(it) }.distinct()
    if (words.isEmpty()) return max
    val limit = with(density) { textWidth.toPx() }
    var size = max.value
    while (size > min.value) {
        val sized = style.copy(fontSize = size.sp)
        if (words.all { measurer.measure(it, sized, softWrap = false, maxLines = 1).size.width <= limit }) return size.sp
        size -= step.value
    }
    return min
}

/**
 * The parts of [source] between the places a line may break, each without the spaces that end it: ICU's line break
 * iterator, the rules Android's own text layout breaks lines by (Unicode's UAX #14, ICU's line.txt: a break after a
 * space, after a hyphen before a letter (LB 21, `x HY`, the break falling after it), none inside a word nor between a
 * hyphen and a number (LB 25)). Walked as ICU's printEachForward walks a BreakIterator, collecting instead of printing.
 * https://github.com/unicode-org/icu/blob/main/icu4j/main/core/src/main/java/com/ibm/icu/text/BreakIterator.java#L120-L131
 * https://github.com/unicode-org/icu/blob/main/icu4c/source/data/brkitr/rules/line.txt#L329-L343
 * not ported: printEachForward (kept as its loop here: the sample prints each part, this collects them)
 */
fun lineBreakParts(source: String): List<String> {
    val boundary = BreakIterator.getLineInstance()
    boundary.setText(source)
    val parts = mutableListOf<String>()
    var start = boundary.first()
    var end = boundary.next()
    while (end != BreakIterator.DONE) {
        val part = source.substring(start, end).trim()
        if (part.isNotEmpty()) parts += part
        start = end
        end = boundary.next()
    }
    return parts
}

/**
 * A text that wraps on as many lines as it needs and is never cut nor ellipsised: as long as one of its parts
 * ([lineBreakParts]) is wider than the line, it shrinks, last, down to [minFontSize] (never under [ReadableMinSize]
 * by default) and only then breaks inside that part. Ported from TextAutoSize.StepBased's AutoSizeStepBased, the same
 * search of the largest size by [stepSize], its overflow being a part wider than the line rather than the text
 * overflowing its box (a text that may wrap freely never overflows its width). Each part is measured on one line with
 * [measurer] in the text's own [style], as groupLabelSize measures its words: the scope's performLayout lays out the
 * node's own whole text whatever text it is handed (MultiParagraphLayoutCache's TextAutoSizeLayoutScopeImpl), so it
 * cannot measure a part.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/TextAutoSize.kt#AutoSizeStepBased
 * not ported: didOverflowBounds, didOverflowByEllipsize (a text that wraps freely is never ellipsised, and its only
 * overflow is a part wider than the line, see didOverflow)
 */
class AutoSizeLineBreakParts(
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val minFontSize: TextUnit,
    private val maxFontSize: TextUnit,
    private val stepSize: TextUnit = 0.5.sp,
) : TextAutoSize {

    override fun TextAutoSizeLayoutScope.getFontSize(
        constraints: Constraints,
        text: AnnotatedString,
    ): TextUnit {
        val parts = lineBreakParts(text.text)
        val stepSize = stepSize.toPx()
        val smallest = minFontSize.toPx()
        val largest = maxFontSize.toPx()
        if (largest <= smallest || stepSize <= 0f) return maxFontSize
        var min = smallest
        var max = largest

        var current = (min + max) / 2

        while ((max - min) >= stepSize) {
            if (didOverflow(constraints, parts, current.toSp())) {
                max = current
            } else {
                min = current
            }
            current = (min + max) / 2
        }
        // used size minus minFontSize must be divisible by stepSize
        current = (floor((min - smallest) / stepSize) * stepSize + smallest)

        // We have found a size that fits, but we can still try one step up
        if ((current + stepSize) <= largest) {
            if (!didOverflow(constraints, parts, (current + stepSize).toSp())) {
                current += stepSize
            }
        }

        return current.toSp()
    }

    // A part measured on one line, with no width limit, wider than the line the text is given. The scope is the
    // layout's Density, so the part is measured at the text's own density and font scale.
    private fun TextAutoSizeLayoutScope.didOverflow(constraints: Constraints, parts: List<String>, fontSize: TextUnit): Boolean {
        if (!constraints.hasBoundedWidth) return false
        val sized = style.copy(fontSize = fontSize)
        return parts.any { measurer.measure(it, sized, softWrap = false, maxLines = 1, density = this).size.width > constraints.maxWidth }
    }

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other == null) return false
        if (other !is AutoSizeLineBreakParts) return false

        if (other.measurer != measurer) return false
        if (other.style != style) return false
        if (other.minFontSize != minFontSize) return false
        if (other.maxFontSize != maxFontSize) return false
        if (other.stepSize != stepSize) return false

        return true
    }

    override fun hashCode(): Int {
        var result = measurer.hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + minFontSize.hashCode()
        result = 31 * result + maxFontSize.hashCode()
        result = 31 * result + stepSize.hashCode()
        return result
    }
}

/**
 * A name or a title drawn whole: BasicText with [AutoSizeLineBreakParts] from the style's size down to
 * [ReadableMinSize], no maxLines and no overflow, so it takes the lines it needs. The colour falls back to
 * LocalContentColor as Material's Text does; the line height is kept as a ratio of the size (em), so a shrunk word
 * keeps the spacing of its own size rather than that of the larger one. BasicText's own parameters, as in
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/BasicText.kt#BasicText
 * not ported: BasicText (called as it is)
 *
 * The layout is given the choice of breaking after a hyphen, the place [lineBreakParts] measures: Android's line
 * breaker never breaks after a hard hyphen by itself ("Do not break on hard or soft hyphens. These are handled by
 * automatic hyphenation", Minikin's WordBreaker), so the text asks for hyphenation (Hyphens.Auto). With the simple,
 * greedy strategy (LineBreak.Simple) a word is first moved whole to the next line and only a word wider than a whole
 * line is broken at its hyphen, or hyphenated, so names are not split where they fit.
 * https://android.googlesource.com/platform/frameworks/minikin/+/refs/heads/main/libs/minikin/WordBreaker.cpp#L160-L172
 * https://android.googlesource.com/platform/frameworks/minikin/+/refs/heads/main/libs/minikin/GreedyLineBreaker.cpp#L414-L432
 */
@Composable
fun WholeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
) {
    val maxFontSize = style.fontSize
    val lineHeight = if (style.lineHeight.isSp && maxFontSize.isSp && maxFontSize.value > 0f) (style.lineHeight.value / maxFontSize.value).em else style.lineHeight
    val drawn = style.copy(
        color = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } },
        textAlign = if (textAlign != TextAlign.Unspecified) textAlign else style.textAlign,
        lineHeight = lineHeight,
        lineBreak = LineBreak.Simple,
        hyphens = Hyphens.Auto
    )
    val measurer = rememberTextMeasurer()
    val autoSize = remember(measurer, drawn) {
        if (maxFontSize.isSp && maxFontSize.value > ReadableMinSize.value) AutoSizeLineBreakParts(measurer, drawn, ReadableMinSize, maxFontSize) else null
    }
    BasicText(
        text,
        modifier = modifier,
        style = drawn,
        autoSize = autoSize
    )
}
