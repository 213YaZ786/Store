@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.yaz.store.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerRounding
import androidx.compose.foundation.shape.MorphPolygonShape
import androidx.compose.foundation.shape.PolygonShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * A guide's Start: Material 3 Expressive's Cookie9Sided, the size of a medium FAB, that morphs to the circle while pressed,
 * sinks and turns a quarter at each tap, and gives its centre in the window for StartReveal.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */

/**
 * FabMediumTokens: ContainerHeight and ContainerWidth 80 dp, IconSize 28 dp.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/FabMediumTokens.kt#FabMediumTokens
 * not ported: ContainerShape (CornerLargeIncreased: the cookie takes its place), ContainerWidth (the same 80 dp as the height)
 */
private val FabMediumContainerSize: Dp = 80.dp
private val FabMediumIconSize: Dp = 28.dp

/**
 * arrow_forward, Material Symbols Rounded 24px: viewport 960, mirrored in right-to-left (autoMirror).
 * https://github.com/google/material-design-icons/blob/master/symbols/android/arrow_forward/materialsymbolsrounded/arrow_forward_24px.xml
 * not ported: the tint attribute (the icon takes the colour of its use).
 */
private val ArrowForward: ImageVector by lazy {
    ImageVector.Builder(
        name = "ArrowForward",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f,
        autoMirror = true
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(
                "M647,520L200,520Q183,520 171.5,508.5Q160,497 160,480Q160,463 171.5,451.5Q183,440 200,440L647,440" +
                    "L451,244Q439,232 439.5,216Q440,200 452,188Q464,177 480,176.5Q496,176 508,188L772,452" +
                    "Q778,458 780.5,465Q783,472 783,480Q783,488 780.5,495Q778,502 772,508L508,772" +
                    "Q497,783 480.5,783Q464,783 452,772Q440,760 440,743.5Q440,727 452,715L647,520Z"
            ).toNodes(),
            fill = SolidColor(Color.Black)
        )
    }.build()
}

/**
 * Start: an 80 dp cookie in primary with the arrow in onPrimary. Pressed, it morphs to the circle and sinks to 0.86; a tap
 * turns it a quarter, the arrow turning back against it, gives a haptic, then calls [onClick] with the cookie's centre in the
 * window. The morph is the library's own MorphPolygonShape (Compose foundation 1.13): its start and end are PolygonShapes,
 * its progress a lambda read each time the outline is resolved, the shape remembered once as MorphPolygonShapeSample does,
 * so a frame never recomposes; the scale and the turn are read in graphicsLayer. Springs from MaterialTheme.motionScheme:
 * the press on its fast spatial spring, the morph on the default one, the turn on the slow one.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/shape/MorphPolygonShape.kt#MorphPolygonShape
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/samples/src/main/java/androidx/compose/foundation/samples/PolygonShapeSamples.kt#MorphPolygonShapeSample
 * The cookie is MaterialShapes' cookie9 as a PolygonShape: RoundedPolygon.star(numVerticesPerRadius = 9, innerRadius = .8f,
 * rounding = cornerRound50) turned -90 degrees, here PolygonShape.star(9, 0.8f, CornerRounding.fraction(0.5f)) turned the same;
 * the circle is PolygonShape.circle().
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MaterialShapes.kt#Cookie9Sided
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/shape/PolygonShape.kt#star
 * not ported: MorphPolygonShapeImpl and Morph.asComposePath (the library's own, called through MorphPolygonShape), the
 * sample's toggled `selected` (the morph follows the press, so the button rests as a cookie).
 */
@Composable
fun StartCookie(
    description: String,
    onClick: (origin: Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    // The cookie's centre in the window, kept up to date as the guide scrolls, passed up at the tap for the reveal.
    var centre by remember { mutableStateOf(Offset.Unspecified) }
    val motion = MaterialTheme.motionScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val progress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = motion.defaultSpatialSpec(),
        label = "startMorph"
    )
    val shape = remember {
        MorphPolygonShape(
            start = PolygonShape.star(
                numPoints = 9,
                innerRadiusRatio = 0.8f,
                outerRounding = CornerRounding.fraction(0.5f),
            ).apply { transform { rotate(-90f) } },
            end = PolygonShape.circle(),
            progress = { progress },
        )
    }
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = motion.fastSpatialSpec(),
        label = "startScale"
    )
    var turns by remember { mutableIntStateOf(0) }
    val rotation = animateFloatAsState(
        targetValue = turns * 90f,
        animationSpec = motion.slowSpatialSpec(),
        label = "startRotation"
    )
    val containerColor = MaterialTheme.colorScheme.primary
    val contentColor = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = modifier
            .size(FabMediumContainerSize)
            .onGloballyPositioned { centre = it.boundsInRoot().center }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = rotation.value
            }
            .clip(shape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                role = Role.Button,
                onClickLabel = description
            ) {
                turns++
                haptics.toggle(true)
                onClick(centre)
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = rememberVectorPainter(ArrowForward),
            contentDescription = description,
            colorFilter = ColorFilter.tint(contentColor),
            modifier = Modifier.size(FabMediumIconSize).graphicsLayer { rotationZ = -rotation.value }
        )
    }
}
