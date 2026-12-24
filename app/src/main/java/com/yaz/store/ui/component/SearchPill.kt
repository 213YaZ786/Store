package com.yaz.store.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.yaz.store.ui.icon.AppIcons

/**
 * A pill of glass to type a name or a number in; the cross clears it. Opened from a
 * search icon, it takes the keyboard at once and its cross, once empty, folds it away
 * ([autoFocus], [onClose]), as Material 3's search opened from an app bar icon does
 * (https://m3.material.io/components/search/guidelines); the focus taken by Compose's
 * FocusRequester recipe (https://developer.android.com/develop/ui/compose/touch-input/focus/change-focus-behavior).
 */
@Composable
fun SearchPill(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
    autoFocus: Boolean = false,
    onClose: (() -> Unit)? = null
) {
    val haptics = rememberHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val pane: @Composable (@Composable () -> Unit) -> Unit = { inner ->
        if (floating) FloatingPane(shape = CircleShape, modifier = modifier) { inner() } else ZoneSurface(shape = CircleShape, modifier = modifier) { inner() }
    }
    // Left-handed ([LocalLeftHanded]), the cross is laid before the field, on the thumb's side, and the search glyph
    // after it, as FlorisBoard's ImeUi lays its panel before or after the keyboard by OneHandedMode.
    // https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
    // not ported: ImeUi's keyboard, IME window and OneHandedPanel's sizes (only its rule: an element laid before or
    // after the others of its row by OneHandedMode START or END)
    val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
    val glyph: @Composable RowScope.() -> Unit = {
        Icon(AppIcons.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
    }
    val cross: @Composable RowScope.() -> Unit = {
        // The cross on the theme's scheme: its size on fastSpatialSpec, its opacity on fastEffectsSpec.
        // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
        // not ported: expressive (platform: the app's theme supplies it)
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            visible = value.isNotEmpty() || onClose != null,
            enter = scaleIn(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
            exit = scaleOut(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec())
        ) {
            IconButton(onClick = {
                haptics.tick()
                if (value.isNotEmpty()) onChange("") else onClose?.invoke()
            }) {
                Icon(AppIcons.Close, contentDescription = if (value.isNotEmpty()) "Clear" else "Close search", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (value.isEmpty() && onClose == null) Spacer(Modifier.size(48.dp))
    }
    // The field fills the pill, as Material's SearchBarDefaults.InputField: one BasicTextField as wide as the bar, focusRequester
    // on it, named "Search" for TalkBack (Strings.SearchBarSearch), the search glyph as its leadingIcon and the cross as its
    // trailingIcon inside its own decoration, so a tap anywhere on the pill (glyph, margins, either end, above and below the
    // text) lands on the field, focuses it and shows the keyboard.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SearchBar.kt#InputField
    // not ported: state (platform: our callers hold a String, the value overload's BasicTextField kept), onExpandedChange and
    // expanded (platform: the caller holds whether its search is open), enabled, readOnly, prefix, suffix, inputTransformation,
    // outputTransformation, scrollState, shape, colors and the container (platform: the glass pane draws the pill), sizeIn's
    // SearchBarMinWidth and SearchBarMaxWidth (platform: the caller's row sets the width), the clearFocus delay (point 94)
    val searchSemantics = "Search"
    val leadingIcon: @Composable RowScope.() -> Unit = { if (oneHandedMode == OneHandedMode.START) cross() else glyph() }
    val trailingIcon: @Composable RowScope.() -> Unit = { if (oneHandedMode == OneHandedMode.START) glyph() else cross() }
    pane {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            // The Search key: the matches already follow the typing, so it only puts the keyboard away, as
            // Google Messages' search does (Compose's KeyboardActions + LocalSoftwareKeyboardController,
            // https://developer.android.com/develop/ui/compose/text/user-input#keyboard-actions).
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { contentDescription = searchSemantics },
            decorationBox = { innerTextField ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(
                        start = if (oneHandedMode == OneHandedMode.START) 4.dp else 18.dp,
                        end = if (oneHandedMode == OneHandedMode.START) 18.dp else 4.dp
                    )
                ) {
                    leadingIcon()
                    if (oneHandedMode == OneHandedMode.END) Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                        // The placeholder stays on one line as the field does (singleLine), cut at the largest font.
                        if (value.isEmpty() && hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        innerTextField()
                    }
                    if (oneHandedMode == OneHandedMode.START) Spacer(Modifier.width(12.dp))
                    trailingIcon()
                }
            }
        )
    }
}
