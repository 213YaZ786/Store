package com.yaz.store.ui.component

import androidx.compose.ui.graphics.Color
import com.yaz.store.ui.glass.ElevationTokens
import com.yaz.store.ui.glass.glassFloating
import com.yaz.store.ui.glass.LocalGlassBackdrop
import com.yaz.store.ui.glass.LocalGlass
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Back to the top of the list.
 *
 * On a stream that is hundreds of posts long that is a lot of thumb, and this
 * is the way back in one tap. It sits at the bottom right above the folder
 * switch, both above the dock, where a thumb already is.
 *
 * It fades and scales rather than appearing, because something that pops into
 * a corner while you read pulls the eye away from the text. Its alpha, scale
 * and pivot are Material's Modifier.animateFloatingActionButton:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#animateFloatingActionButton
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@Composable
fun ScrollUpButton(
    visible: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    label: String = "Back to the top",
    alignment: Alignment = Alignment.BottomEnd
) {
    // Modifier.animateFloatingActionButton's values: alpha on the Fast Effects spec, scale on the Fast Spatial spec,
    // from and to ShowHideTargetScale, scaled toward the alignment (FabVisibleNode's pivotOffset).
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#animateFloatingActionButton
    // not ported: FabVisibleModifier, FabVisibleNode (point 39: AnimatedVisibility removes the hidden button)
    val motionScheme = MaterialTheme.motionScheme
    val fastEffectsSpec = motionScheme.fastEffectsSpec<Float>()
    val fastSpatialSpec = motionScheme.fastSpatialSpec<Float>()
    val layoutDirection = LocalLayoutDirection.current
    val pivot = alignment.align(IntSize(1, 1), IntSize(PIVOT_UNITS, PIVOT_UNITS), layoutDirection).let {
        TransformOrigin(it.x / PIVOT_UNITS.toFloat(), it.y / PIVOT_UNITS.toFloat())
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(fastEffectsSpec) + scaleIn(fastSpatialSpec, initialScale = SHOW_HIDE_TARGET_SCALE, transformOrigin = pivot),
        exit = fadeOut(fastEffectsSpec) + scaleOut(fastSpatialSpec, targetScale = SHOW_HIDE_TARGET_SCALE, transformOrigin = pivot),
        modifier = modifier
    ) {
        FloatingRoundButton(icon = icon, label = label, onClick = onClick, text = text)
    }
}

// FloatingActionButtonDefaults.ShowHideTargetScale (internal there):
// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#animateFloatingActionButton
private const val SHOW_HIDE_TARGET_SCALE = 0.2f

// The alignment is asked in a square of this many units, its answer read as a fraction of the node.
private const val PIVOT_UNITS = 1000

/**
 * The round floating control both bottom buttons are cut from, so the folder
 * switch and the way back to the top read as one stack rather than as two
 * unrelated things that happen to sit near each other.
 */
@Composable
fun FloatingRoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null
) {
    val view = LocalView.current
    // In glass, it bends what scrolls under it, the icon in the accent, no edge; otherwise
    // Material's filled container, no border. Its shadow is a FAB's resting one, Level3, both ways.
    val look = LocalGlass.current
    val backdrop = LocalGlassBackdrop.current
    val glass = look != null && backdrop != null
    Surface(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
        shape = CircleShape,
        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.secondaryContainer,
        // In glass, by its ratio against the floating tint over the ground, a label's when it carries words (point 169).
        contentColor = if (glass) {
            readableOver(
                washedGround(look!!.ground, look.floatTint), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface,
                if (text == null) SIGN_CONTRAST else LABEL_CONTRAST
            )
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        shadowElevation = if (glass) ElevationTokens.Level0 else ElevationTokens.Level3,
        modifier = if (glass) modifier.glassFloating(backdrop!!, CircleShape, look!!, shadowElevation = ElevationTokens.Level3) else modifier
    ) {
        if (text == null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
            }
        } else {
            // ExtendedFloatingActionButton's Row: the icon, ExtendedFabEndIconPadding, the text.
            // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#ExtendedFloatingActionButton
            Row(
                modifier = Modifier
                    .sizeIn(minHeight = 48.dp)
                    .padding(start = ExtendedFabStartIconPadding, end = ExtendedFabTextPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
                Row(Modifier.clearAndSetSemantics {}) {
                    Spacer(Modifier.width(ExtendedFabEndIconPadding))
                    Text(text, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private val ExtendedFabStartIconPadding = 16.dp
private val ExtendedFabEndIconPadding = 12.dp
private val ExtendedFabTextPadding = 20.dp
