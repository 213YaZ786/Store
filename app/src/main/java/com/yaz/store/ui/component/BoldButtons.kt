package com.yaz.store.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.CircleShape
import com.yaz.store.ui.glass.glassZone
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.GlassLook
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The kit's buttons: with glass on, a pane of glass in Material's own shape and
 * size, no glass edge (Suite U19, 2026-12-03), an unfilled one with Material's
 * outlined border; with glass off, Material's own button, its own border or
 * none. Each gives the kit's tick on a click.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */

/** The space between buttons side by side; iOS alerts keep their buttons well apart. */
val ButtonGap: Dp = 12.dp

/**
 * Material's 48 dp touch target kept around a glass control, and the control itself drawn at
 * Material's own size, so the glass, the clip and the press ripple share one shape. A Material
 * button reserves the 48 dp outside its shape (Surface.kt: minimumInteractiveComponentSize before
 * surface(shape) and the ripple): a glassZone on the button's modifier was drawn on the 48 dp and
 * the ripple stopped 4 dp short of it. Here the reservation is made by the outer box, through
 * androidx's own Modifier.minimumInteractiveComponentSize, which centres its content, and turned
 * off inside with LocalMinimumInteractiveComponentSize = Dp.Unspecified, which it ignores
 * (androidx/androidx compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/InteractiveComponentSize.kt).
 * [propagateMinConstraints] passes a caller's fillMaxWidth or weight on to the control.
 */
@Composable
fun GlassTarget(modifier: Modifier, control: @Composable () -> Unit) {
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center, propagateMinConstraints = true) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content = control)
    }
}

/**
 * [filled] keeps a tonal fill, for the one main action of a place.
 * [shape] is Material's own `shape` parameter of OutlinedButton
 * (androidx/androidx compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Button.kt),
 * carried through our glass: a button inside a card takes ShapeDefaults.Large.
 */
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Button.kt#outlinedButtonBorder
// The only border a button may have: OutlinedButton's own ButtonDefaults.outlinedButtonBorder(enabled), on an unfilled
// one, glass on or off.
@Composable
fun BoldButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    shape: Shape = ButtonDefaults.outlinedShape,
    // OutlinedButton's own `border` parameter: Material's outline on an unfilled button, none on a filled one; a coloured glass
    // button that is a filled kind (Store's red Update) passes null.
    border: BorderStroke? = if (filled) null else ButtonDefaults.outlinedButtonBorder(enabled),
    // With glass off, a filled button given [colors] is Material's filled Button in them (Store's Update: error and onError),
    // else Material's FilledTonalButton.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Button.kt#Button
    colors: ButtonColors? = null,
    content: @Composable RowScope.() -> Unit
) {
    val haptics = rememberHaptics()
    val click = {
        haptics.tick()
        onClick()
    }
    // In glass, a pane of glass with its label in the accent and no edge;
    // the main action of a place keeps a wash of the accent inside.
    val glass = LocalGlass.current
    if (glass != null) {
        // Quiet: an unfilled button takes Material's tonal role (FilledTonalButtonTokens.ContainerColor = SecondaryContainer,
        // its label OnSecondaryContainer) at the accent tint's alphas, so it stands apart from the card's tone it sits on;
        // a filled one keeps the floating tint under its accent wash, as before. The tint rides on a copy of the look,
        // as a coloured pane does (Coloured glass, Modules' notes).
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/FilledTonalButtonTokens.kt#ContainerColor
        val tonal = glass.quiet && !filled
        val containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (glass.dark) 0.30f else 0.42f)
        val pane = if (!glass.quiet) glass else remember(glass, containerColor, tonal) {
            GlassLook(glass.dark, glass.ground, glass.halos, zoneTint = if (tonal) containerColor else glass.floatTint, floatTint = glass.floatTint, accentTint = glass.accentTint, quiet = true, liquidZones = false)
        }
        // A filled one by night: Material's container pair, primaryContainer under onPrimaryContainer, as by day (the night's
        // primary wash at 0.45 left every role of the scheme under 4.5:1 for its label: onSurface 3.97:1 on a zone; the pair
        // gives 9.7:1 on Material's baseline dark scheme). The wash keeps the accent tint's own alpha.
        // The night's wash on the ground's side whatever the wallpaper (groundSide), each label by its ratio against the
        // washes really under it (readableOver, point 169); Material's baseline keeps its pair.
        val scheme = MaterialTheme.colorScheme
        val wash = if (glass.dark) groundSide(scheme.primaryContainer, scheme.onPrimaryContainer, true).copy(alpha = 0.45f) else glass.accentTint.copy(alpha = 0.45f)
        val label = when {
            filled -> readableOver(washedGround(glass.ground, pane.zoneTint, wash), scheme.onPrimaryContainer, scheme.onSurface, LABEL_CONTRAST)
            tonal -> readableOver(washedGround(glass.ground, containerColor), scheme.onSecondaryContainer, scheme.onSurface, LABEL_CONTRAST)
            else -> readableOver(washedGround(glass.ground, pane.zoneTint), scheme.primary, scheme.onSurface, LABEL_CONTRAST)
        }
        GlassTarget(modifier) {
            OutlinedButton(
                onClick = click,
                modifier = Modifier
                    .glassZone(shape, pane, lens = 1f)
                    .then(if (filled && enabled) Modifier.background(wash, shape) else Modifier),
                enabled = enabled,
                shape = shape,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = label
                ),
                // An unfilled button is Material's outlined kind: its own 1 dp outline, so it reads as a button on a zone
                // (1.02:1 against the zone without it); a filled one has none, as FilledTonalButton.
                border = border,
                content = content
            )
        }
        return
    }
    if (filled && colors != null) {
        Button(onClick = click, modifier = modifier, enabled = enabled, shape = shape, colors = colors, content = content)
        return
    }
    if (filled) {
        FilledTonalButton(onClick = click, modifier = modifier, enabled = enabled, shape = shape, content = content)
        return
    }
    OutlinedButton(
        onClick = click,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        border = border,
        content = content
    )
}

/**
 * A quiet action beside a louder one, Skip or Back next to Next: a text
 * button, and in glass a small pane of glass like every other button, so no
 * control floats bare over the ambient light. [shape] is Material's own
 * `shape` parameter of TextButton (androidx/androidx, material3 Button.kt).
 */
@Composable
fun QuietButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    content: @Composable RowScope.() -> Unit
) {
    val haptics = rememberHaptics()
    val click = {
        haptics.tick()
        onClick()
    }
    val glass = LocalGlass.current
    if (glass != null) {
        // Quiet: the floating tint, as before the card's tone came to the zones (a text button has no container of its own).
        val pane = if (!glass.quiet) glass else remember(glass) {
            GlassLook(glass.dark, glass.ground, glass.halos, zoneTint = glass.floatTint, floatTint = glass.floatTint, accentTint = glass.accentTint, quiet = true, liquidZones = false)
        }
        GlassTarget(modifier) {
            TextButton(
                onClick = click,
                modifier = Modifier.glassZone(shape, pane, lens = 1f),
                enabled = enabled,
                shape = shape,
                contentPadding = ButtonDefaults.ContentPadding,
                content = content
            )
        }
        return
    }
    TextButton(
        onClick = click,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        contentPadding = ButtonDefaults.TextButtonContentPadding,
        content = content
    )
}

/**
 * A round icon action: in glass a small pane of glass with its icon in the accent; with glass off
 * Material's FilledTonalIconButton, no border. [edge] other than the accent marks a failing state:
 * the icon takes that colour and the button keeps Material's tonal fill, glass or not, so it is still noticed.
 */
@Composable
fun BoldIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    edge: Color = MaterialTheme.colorScheme.primary,
    content: @Composable () -> Unit
) {
    val haptics = rememberHaptics()
    val click = {
        haptics.tick()
        onClick()
    }
    val glass = LocalGlass.current
    val failing = edge != MaterialTheme.colorScheme.primary
    if (glass != null && !failing) {
        // Quiet: Material's tonal role at the accent tint's alphas, as BoldButton's unfilled one.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/FilledTonalButtonTokens.kt#ContainerColor
        val containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (glass.dark) 0.30f else 0.42f)
        val pane = if (!glass.quiet) glass else remember(glass, containerColor) {
            GlassLook(glass.dark, glass.ground, glass.halos, zoneTint = containerColor, floatTint = glass.floatTint, accentTint = glass.accentTint, quiet = true, liquidZones = false)
        }
        GlassTarget(modifier) {
            IconButton(
                onClick = click,
                modifier = Modifier.glassZone(CircleShape, pane, lens = 1f),
                enabled = enabled,
                // The sign by its ratio against the tint really under it (readableOver, point 169).
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = if (glass.quiet) {
                        readableOver(washedGround(glass.ground, containerColor), MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.onSurface, SIGN_CONTRAST)
                    } else {
                        readableOver(washedGround(glass.ground, glass.zoneTint), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface, SIGN_CONTRAST)
                    }
                ),
                content = content
            )
        }
        return
    }
    FilledTonalIconButton(
        onClick = click,
        modifier = modifier,
        enabled = enabled,
        colors = if (failing) colors.copy(contentColor = edge) else colors,
        content = content
    )
}
