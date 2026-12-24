package com.yaz.store.ui.component

import com.yaz.store.ui.glass.LocalGlass
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/**
 * A dialog of the app: Material's AlertDialog, made of glass when glass is on,
 * like every zone. The fill and the tonal elevation give way to the glass,
 * inside the dialog's shape, with no rim. Every dialog goes through here.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ZoneAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    // AlertController's third button (BUTTON_NEUTRAL, setupButtons): none by default, so a dialog that does not pass it is unchanged.
    neutralButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    properties: DialogProperties = DialogProperties(),
    // A dangerous confirmation (delete, keys, invite): its window drops touches while another app's window covers it.
    refuseObscuredTaps: Boolean = false
) {
    val glass = LocalGlass.current
    val blur = rememberCrossWindowBlur()
    // MaterialAlertDialogBuilder's background inset, a tap in it closing the dialog ([dialogBackgroundInset]).
    val backgroundInset = Modifier.dialogBackgroundInset(onDismissRequest, properties.dismissOnClickOutside)
    // Material's BasicAlertDialog gives the window, the 280..560 dp width and the pane title
    // TalkBack reads (AlertDialog.kt, BasicAlertDialog:
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AlertDialog.kt).
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        // In its own window the pane cannot see the app: the app blurs its own screen
        // behind it instead (BlurBehind), and the pane is a clear sheet of glass over that.
        modifier = backgroundInset.then(if (glass == null) modifier else modifier.dialogGlass(shape, glass, blur)),
        properties = properties
    ) {
        if (glass != null) BlurBehind(blur = blur)
        // Defense in depth against tapjacking, as Super Productivity's WebViewBlockActivity sets it on each of its dialogs
        // (dialog.window?.decorView?.filterTouchesWhenObscured = true): the dialog's window drops a touch while another app's window covers it.
        // https://raw.githubusercontent.com/super-productivity/super-productivity/master/android/app/src/main/java/com/superproductivity/superproductivity/webview/WebViewBlockActivity.kt#WebViewBlockActivity
        // not ported: onCreate's layout, insets and texts (a native screen, not a dialog), showOpenWebViewConfirmation,
        // showOpenWebViewAppInfoConfirmation, showOverrideConfirmation (its own dialogs: ours are ZoneAlertDialog), relaunchApp, present (the WebView check's own flow)
        val dialog = LocalView.current
        DisposableEffect(dialog, refuseObscuredTaps) {
            val window = dialog.rootView
            val decorView = window
            val filterTouchesWhenObscured = decorView.filterTouchesWhenObscured
            if (refuseObscuredTaps) decorView.filterTouchesWhenObscured = true
            onDispose { decorView.filterTouchesWhenObscured = filterTouchesWhenObscured }
        }
        ZoneAlertContent(
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            neutralButton = neutralButton,
            icon = icon,
            title = title,
            text = text,
            shape = shape,
            containerColor = if (glass == null) AlertDialogDefaults.containerColor else Color.Transparent,
            tonalElevation = if (glass == null) AlertDialogDefaults.TonalElevation else 0.dp,
            iconContentColor = AlertDialogDefaults.iconContentColor,
            titleContentColor = if (glass == null) AlertDialogDefaults.titleContentColor else MaterialTheme.colorScheme.onSurface,
            textContentColor = if (glass == null) AlertDialogDefaults.textContentColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// MaterialAlertDialogBuilder's background inset at the sides of a dialog on a screen 480 dp tall or more, every phone
// held upright and every tablet (values-h480dp, mtrl_alert_dialog_background_inset_start and _end).
// https://github.com/material-components/material-components-android/blob/master/lib/java/com/google/android/material/dialog/res/values-h480dp/dimens.xml#mtrl_alert_dialog_background_inset_start
// not ported: mtrl_alert_dialog_background_inset_top, mtrl_alert_dialog_background_inset_bottom (80 dp: the window already stops at the system bars and the text scrolls)
private val AlertDialogBackgroundInsetStart = 24.dp
private val AlertDialogBackgroundInsetEnd = 24.dp

/**
 * MaterialAlertDialogBuilder's background inset: the pane kept 24 dp from each side of the screen, the glass drawn
 * inside it, so a phone shows the screen less 48 dp and a tablet the 560 dp at most, centred. The inset lies inside the
 * dialog's content, which Compose's DialogLayout counts as inside (isInsideContent: the child's left to right, top to
 * bottom), so DialogWrapper.onTouchEvent would not close the dialog on a tap there: its steps are taken here for the
 * inset, a press that starts outside the pane and lifts calls [onDismissRequest] when [dismissOnClickOutside].
 * ZoneAlertDialog's, and DialogPane's when the pane is its Dialog window's whole content.
 * https://github.com/material-components/material-components-android/blob/master/lib/java/com/google/android/material/dialog/res/values-h480dp/dimens.xml#mtrl_alert_dialog_background_inset_start
 * https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/androidMain/kotlin/androidx/compose/ui/window/AndroidDialog.android.kt#DialogLayout
 * not ported: mtrl_alert_dialog_background_inset_top, mtrl_alert_dialog_background_inset_bottom (80 dp: the window already stops at the system bars and the text scrolls)
 * not ported: updateProperties, internalOnMeasure, getMaxDialogHeightExcludingInsets, internalOnLayout, setContent (the dialog's window, Compose's own)
 * not ported: onApplyWindowInsets, insetValue, onStart, onProgress, Content (the window's insets and its composition, Compose's own)
 * not ported: isInsideContent (its left and right are the inset's here, read on the press)
 */
@Composable
fun Modifier.dialogBackgroundInset(onDismissRequest: () -> Unit, dismissOnClickOutside: Boolean = true): Modifier {
    val layoutDirection = LocalLayoutDirection.current
    return this
        .pointerInput(onDismissRequest, dismissOnClickOutside, layoutDirection) {
            if (!dismissOnClickOutside) return@pointerInput
            val insetStart = AlertDialogBackgroundInsetStart.roundToPx()
            val insetEnd = AlertDialogBackgroundInsetEnd.roundToPx()
            awaitEachGesture {
                val event = awaitFirstDown(requireUnconsumed = false)
                val left = if (layoutDirection == LayoutDirection.Ltr) insetStart else insetEnd
                val right = size.width - (if (layoutDirection == LayoutDirection.Ltr) insetEnd else insetStart)
                val isPressOutside = event.position.x.roundToInt() !in left..right
                if (isPressOutside && waitForUpOrCancellation() != null) onDismissRequest()
            }
        }
        .padding(start = AlertDialogBackgroundInsetStart, end = AlertDialogBackgroundInsetEnd)
}

// Material 3's AlertDialog width, BasicAlertDialog's sizeIn: 280 dp at least, 560 dp at most.
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AlertDialog.kt#DialogMaxWidth
internal val DialogMinWidth = 280.dp
internal val DialogMaxWidth = 560.dp

/**
 * Material 3's AlertDialogContent (AlertDialog.kt of
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AlertDialog.kt):
 * the same 24 dp padding, 16 dp under the icon and the title, 24 dp under the text, the same
 * styles (headlineSmall, bodyMedium, labelLarge) and content colours; the text slot keeps
 * weight(1f, fill = false) so a long list scrolls. Changed, as iOS's alerts (the user,
 * 2026-10-28, "text must be centered"): icon, title and text centred, and the buttons sharing
 * the whole width equally (a confirm alone takes it all), where Material packs them at the end;
 * stacked when the labels do not fit side by side ([ZoneDialogButtons]).
 */
@Composable
private fun ZoneAlertContent(
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)?,
    neutralButton: (@Composable () -> Unit)?,
    icon: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    text: (@Composable () -> Unit)?,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    iconContentColor: Color,
    titleContentColor: Color,
    textContentColor: Color
) {
    val centred = TextAlign.Center
    Surface(shape = shape, color = containerColor, tonalElevation = tonalElevation) {
        Column(Modifier.padding(24.dp)) {
            icon?.let { slot ->
                CompositionLocalProvider(LocalContentColor provides iconContentColor) {
                    Box(Modifier.padding(bottom = 16.dp).align(Alignment.CenterHorizontally)) { slot() }
                }
            }
            title?.let { slot ->
                CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                    ProvideTextStyle(LocalTextStyle.current.merge(MaterialTheme.typography.headlineSmall).copy(textAlign = centred)) {
                        Box(Modifier.padding(bottom = 16.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) { slot() }
                    }
                }
            }
            text?.let { slot ->
                CompositionLocalProvider(LocalContentColor provides textContentColor) {
                    ProvideTextStyle(LocalTextStyle.current.merge(MaterialTheme.typography.bodyMedium).copy(textAlign = centred)) {
                        Box(
                            Modifier.weight(weight = 1f, fill = false).padding(bottom = 24.dp).fillMaxWidth(),
                            contentAlignment = Alignment.TopCenter
                        ) { slot() }
                    }
                }
            }
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                ProvideTextStyle(LocalTextStyle.current.merge(MaterialTheme.typography.labelLarge)) {
                    ZoneDialogButtons {
                        dismissButton?.let { slot -> Box(propagateMinConstraints = true) { slot() } }
                        // AlertController.setupButtons shows positive, neutral and negative as three buttons of the
                        // same bar, each only when it is given; the neutral one sits between the other two.
                        neutralButton?.let { slot -> Box(propagateMinConstraints = true) { slot() } }
                        Box(propagateMinConstraints = true) { confirmButton() }
                    }
                }
            }
        }
    }
}

/**
 * The buttons of a dialog, as Material 3's AlertDialogFlowRow places them (AlertDialog.kt of
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AlertDialog.kt,
 * Apache-2.0: buttons laid in a row, wrapped to new lines when they do not fit): side by side,
 * sharing the width equally, when each label fits on one line in its share; else stacked, each on
 * the whole width, the confirm button (the last child) first, as Material stacks long labels and
 * iOS's alerts do. The fit is the button's own one line width (maxIntrinsicWidth), so it follows
 * the language, the font scale and the width of the window; words are never cut.
 * Children are the dismiss button, the neutral one when there is one, then the confirm button (stacked: confirm, neutral, dismiss); a confirm alone takes the whole width.
 * Left-handed ([LocalLeftHanded]), the row is laid the other way round (confirm, neutral, dismiss), the confirm button
 * on the thumb's side, as FlorisBoard's ImeUi lays its panel before or after the keyboard by OneHandedMode; stacked,
 * the order is the same for both hands.
 * https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
 * not ported: ImeUi's keyboard, IME window and OneHandedPanel's sizes (only its rule: an element laid before or after
 * the others of its row by OneHandedMode START or END)
 */
@Composable
private fun ZoneDialogButtons(content: @Composable () -> Unit) {
    val gap = ButtonGap
    val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val width = constraints.maxWidth
        val count = measurables.size
        val share = if (count > 1) (width - gapPx * (count - 1)) / count else width
        // Whether every label fits on one line in its share of the row.
        val sideBySide = count <= 1 || measurables.all { it.maxIntrinsicWidth(Constraints.Infinity) <= share }
        val cell = if (sideBySide) share else width
        if (sideBySide) {
            // Equal height in the row, so two glass buttons read as a pair: the tallest height is asked
            // first (maxIntrinsicHeight is a query, not a measure), then each button is measured once, as
            // Compose requires (https://developer.android.com/develop/ui/compose/layouts/intrinsic-measurements:
            // measuring a child twice throws).
            val rowHeight = measurables.maxOfOrNull { it.maxIntrinsicHeight(cell) } ?: 0
            val even = measurables.map { it.measure(Constraints(cell, cell, rowHeight, maxOf(rowHeight, constraints.maxHeight))) }
            val height = even.maxOfOrNull { it.height } ?: 0
            val row = if (oneHandedMode == OneHandedMode.START) even.asReversed() else even
            layout(width, height) {
                row.forEachIndexed { index, placeable -> placeable.placeRelative(index * (cell + gapPx), 0) }
            }
        } else {
            // Confirm first, the dismiss button under it.
            val placeables = measurables.map { it.measure(Constraints(minWidth = cell, maxWidth = cell)) }
            val order = placeables.asReversed()
            val height = order.sumOf { it.height } + gapPx * (order.size - 1)
            layout(width, height) {
                var y = 0
                order.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + gapPx
                }
            }
        }
    }
}

/**
 * Whether a dialog's blur is drawn: since Android 12 the app blurs its own screen behind every dialog ([BlurBehind]),
 * whatever Android's cross-window blur says (off with battery saver, on GrapheneOS, in the JVM pictures), so a dialog
 * counts on it from API 31; below, never.
 */
@Composable
fun rememberCrossWindowBlur(): Boolean = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S

/**
 * Whether Android blurs across windows right now, as AOSP's window-blur recipe has an app do
 * (https://source.android.com/docs/core/display/window-blurs): read
 * WindowManager.isCrossWindowBlurEnabled at start, follow
 * WindowManager.addCrossWindowBlurEnabledListener while shown, remove it on dispose. Blur is off
 * with battery saver, a developer override or on a device that cannot (GrapheneOS included);
 * below Android 12 it is always off. Only for a window that blurs what lies outside the app (Launcher's edge tab over
 * the wallpaper); a dialog over the app's own screen uses [BlurBehind] and [rememberCrossWindowBlur].
 */
@Composable
fun rememberSystemWindowBlur(): Boolean {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return false
    return TrackCrossWindowBlur()
}

@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.S)
@Composable
private fun TrackCrossWindowBlur(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = androidx.compose.runtime.remember(context) { context.getSystemService(android.view.WindowManager::class.java) }
    var on by androidx.compose.runtime.remember(manager) { androidx.compose.runtime.mutableStateOf(manager.isCrossWindowBlurEnabled) }
    androidx.compose.runtime.DisposableEffect(manager) {
        val listener = java.util.function.Consumer<Boolean> { on = it }
        manager.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        on = manager.isCrossWindowBlurEnabled
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    return on
}

/**
 * The screen behind a dialog blurred under a lighter dim, so the pane over it reads as glass. Since Android 12 the app
 * blurs its own screen: the window of the activity that shows the dialog (its decorView) takes a RenderEffect blur of
 * [radiusDp] times [strength] while the dialog is there; dialogs stacked over it share it, the largest radius asked
 * drawn, cleared when the last one goes ([BlurBehindHolder]). One blur, the app's own, on
 * every phone: Android's cross-window blur (FLAG_BLUR_BEHIND) is off with battery saver and on GrapheneOS, and never
 * drawn in the JVM pictures. Below Android 12 nothing blurs: the dim is stronger, 0.4 by day and 0.6 by night, and the
 * pane opaque ([dialogGlass]), AOSP's recipe for a window whose blur is unavailable (dim raised, background alpha 255,
 * https://source.android.com/docs/core/display/window-blurs).
 * Blur and dim from Kyant0/AndroidLiquidGlass's dialog (Apache-2.0): blur 16 dp by day, 8 by night; dimColor's alpha
 * 0.23 by day, 0.56 by night, isLightTheme from the app's own glass.
 * https://raw.githubusercontent.com/Kyant0/AndroidLiquidGlass/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/destinations/DialogContent.kt#DialogContent
 * not ported: DialogContent (its panel, lens, text and buttons: the dialog's own pane is [dialogGlass])
 * A dialog opened over another blurs the one under it too: a window's background blur blurs everything behind it, other
 * windows included (https://source.android.com/docs/core/display/window-blurs). So each dialog's window root is kept on
 * the decorView's holder in show order, and takes the radius of every dialog shown after it, while that one is there.
 * The dim follows [strength] as GlobalActionsDialogLite.startAnimation sets it each frame
 * (window.setDimAmount(mInitialWindowDimAmount * alpha)).
 * The activity is found as androidx's LocalActivity finds it, the dialog's Context unwrapped ([findOwner]).
 */
@Composable
fun BlurBehind(
    radiusDp: Int? = null,
    blur: Boolean = rememberCrossWindowBlur(),
    strength: () -> Float = { 1f },
    noWindowAnimation: Boolean = false
) {
    val isLightTheme = LocalGlass.current?.dark != true
    val radius = radiusDp ?: if (isLightTheme) 16 else 8
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The activity's window only when the dialog is another window: a pane drawn in the screen itself (a draft picture)
    // never blurs itself.
    val decorView = findOwner<android.app.Activity>(androidx.compose.ui.platform.LocalContext.current)?.window?.decorView
        ?.takeIf { it !== view.rootView }
    val dimAmountWithBlur = if (blur) (if (isLightTheme) 0.23f else 0.56f) else (if (isLightTheme) 0.4f else 0.6f)
    val blurPixels = if (blur) with(density) { radius.dp.toPx() } else 0f
    fun alphaOf(progress: Float) = progress.coerceIn(0f, 1f)
    // This dialog's own key in the decorView's holder: dialogs stacked over the activity share its one blur.
    val owner = androidx.compose.runtime.remember { Any() }
    androidx.compose.runtime.DisposableEffect(view, decorView, blur) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        if (window != null) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            if (noWindowAnimation) window.setWindowAnimations(0)
            window.setDimAmount(dimAmountWithBlur * alphaOf(strength()))
        }
        if (decorView != null) {
            decorView.blurBehindHolder.addListener(view.rootView)
            decorView.addPoolingContainerListener(view.rootView, owner, blurPixels * alphaOf(strength()))
        }
        onDispose { decorView?.removePoolingContainerListener(view.rootView, owner) }
    }
    androidx.compose.runtime.LaunchedEffect(view, decorView, blur) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.snapshotFlow { alphaOf(strength()) }.collect { alpha ->
            window?.setDimAmount(dimAmountWithBlur * alpha)
            decorView?.addPoolingContainerListener(view.rootView, owner, blurPixels * alpha)
        }
    }
}

/**
 * The [T] a Context belongs to, its ContextWrapper chain unwrapped, as androidx's LocalActivity finds the Activity of
 * LocalContext (some apps resolve an activity-compose older than LocalActivity, Keyboard through navigation-compose).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/activity/activity-compose/src/main/java/androidx/activity/compose/ActivityComposeUtils.kt#findOwner
 */
private inline fun <reified T> findOwner(context: android.content.Context): T? {
    var innerContext = context
    while (innerContext is android.content.ContextWrapper) {
        if (innerContext is T) {
            return innerContext
        }
        innerContext = innerContext.baseContext
    }
    return null
}

/**
 * The blur asked of one activity's window by the dialogs stacked over it, kept on its decorView's tag as androidx's
 * PoolingContainer keeps a view's listeners (PoolingContainerListenerHolder, made by the first getTag that finds none):
 * each [BlurBehind] puts its current radius under a key of its own and takes it out when it leaves. The view is
 * blurred by the largest radius still asked, and its blur is cleared only once none is left, so an inner dialog that
 * closes never takes the outer one's blur with it. The activity's holder also keeps the dialog windows shown, in order.
 * Its listeners are the dialog windows, in the order shown, and onRelease walks those shown before one of them.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#PoolingContainerListenerHolder
 */
internal class BlurBehindHolder {
    private val radii = LinkedHashMap<Any, Float>()
    private val listeners = ArrayList<android.view.View>()

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#PoolingContainerListenerHolder
    fun addListener(listener: android.view.View) {
        listeners.add(listener)
    }

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#PoolingContainerListenerHolder
    fun removeListener(listener: android.view.View) {
        listeners.remove(listener)
    }

    /** [onRelease] on each dialog window shown before [listener], the newest first. */
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#PoolingContainerListenerHolder
    fun onRelease(listener: android.view.View, onRelease: (android.view.View) -> Unit) {
        for (i in listeners.indexOf(listener) - 1 downTo 0) {
            onRelease(listeners[i])
        }
    }

    fun addRadius(owner: Any, radius: Float) {
        radii[owner] = radius
    }

    fun removeRadius(owner: Any) {
        radii.remove(owner)
    }

    /** The largest radius asked, 0 when none is. */
    fun radius(): Float = radii.values.maxOrNull() ?: 0f

    fun isEmpty(): Boolean = radii.isEmpty()
}

// The tag's key must be one of the app's own resource ids (View.setTag(int, Object): "The specified key should be an id
// declared in the resources of the application", the framework's are refused): the status icon every app of the kits
// has, as PoolingContainer keys its holder by its own R.id.
// https://developer.android.com/reference/android/view/View#setTag
private val BlurBehindHolderTag: Int = com.yaz.store.R.drawable.ic_stat_store

/**
 * The holder on this view's tag, made and set on first use, PoolingContainer's own getter.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#poolingContainerListenerHolder
 */
private val android.view.View.blurBehindHolder: BlurBehindHolder
    get() {
        var holder = getTag(BlurBehindHolderTag) as BlurBehindHolder?
        if (holder == null) {
            holder = BlurBehindHolder()
            setTag(BlurBehindHolderTag, holder)
        }
        return holder
    }

/** [owner]'s radius put on [view]'s holder, then the view blurred by the largest one asked. */
private fun addBlurRadius(view: android.view.View, owner: Any, radius: Float) {
    val holder = view.blurBehindHolder
    holder.addRadius(owner, radius)
    blurView(view, holder.radius())
}

/** [owner]'s radius taken out: the largest one left blurs [view]; none left, the blur and the holder go. */
private fun removeBlurRadius(view: android.view.View, owner: Any) {
    val holder = view.blurBehindHolder
    holder.removeRadius(owner)
    blurView(view, holder.radius())
    if (holder.isEmpty()) view.setTag(BlurBehindHolderTag, null)
}

// [owner]'s radius put on all that lies behind the dialog window [listener]: each dialog window under it, then this
// view, the activity's decorView, which keeps the listener.
// https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#addPoolingContainerListener
private fun android.view.View.addPoolingContainerListener(listener: android.view.View, owner: Any, radius: Float) {
    this.blurBehindHolder.onRelease(listener) { child -> addBlurRadius(child, owner, radius) }
    addBlurRadius(this, owner, radius)
}

// The same taken back, and the dialog window [listener] taken off the list.
// https://raw.githubusercontent.com/androidx/androidx/androidx-main/customview/customview-poolingcontainer/src/main/java/androidx/customview/poolingcontainer/PoolingContainer.kt#removePoolingContainerListener
private fun android.view.View.removePoolingContainerListener(listener: android.view.View, owner: Any) {
    this.blurBehindHolder.onRelease(listener) { child -> removeBlurRadius(child, owner) }
    this.blurBehindHolder.removeListener(listener)
    removeBlurRadius(this, owner)
}

/**
 * Blurs a whole [view] by [radius] pixels on both axes, or clears its blur at 0: View.setRenderEffect (API 31,
 * "Passing null clears the previously configured RenderEffect") with RenderEffect.createBlurEffect, the edges clamped,
 * as Compose's Modifier.blur sets a layer's renderEffect: horizontalBlurPixels and verticalBlurPixels, null when either is 0
 * ("Only non-zero blur radii are valid BlurEffect parameters"), TileMode.Clamp for BlurredEdgeTreatment.Rectangle.
 * https://developer.android.com/reference/android/view/View#setRenderEffect
 * https://developer.android.com/reference/android/graphics/RenderEffect#createBlurEffect
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/draw/Blur.kt#blur
 * not ported: blur (Modifier.blur's steps are blurView's; its other overloads, BlurRadiusSpec, the layer's shape and clip:
 * a window is a rectangle, never clipped)
 */
private fun blurView(view: android.view.View, radius: Float) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return
    val horizontalBlurPixels = radius
    val verticalBlurPixels = radius
    view.setRenderEffect(
        // Only non-zero blur radii are valid BlurEffect parameters
        if (horizontalBlurPixels > 0f && verticalBlurPixels > 0f) {
            android.graphics.RenderEffect.createBlurEffect(horizontalBlurPixels, verticalBlurPixels, android.graphics.Shader.TileMode.CLAMP)
        } else {
            null
        }
    )
}

/**
 * A dialog's pane. Over the blurred screen ([blur] on): a tint of alpha 0.72 by day, 0.62 by night
 * (was 0.6 and 0.4, still too clear over a busy list), no rim; tint from Kyant0/AndroidLiquidGlass's
 * DialogContent.kt containerColor. Blur off (below Android 12): the pane fully opaque in the theme's surfaceContainerHigh
 * (the recipe's background alpha 255, source.android.com/docs/core/display/window-blurs), so text never
 * sits on a sharp busy screen.
 */
@Composable
fun Modifier.dialogGlass(shape: Shape, look: com.yaz.store.ui.glass.GlassLook, blur: Boolean = true): Modifier {
    val solid = MaterialTheme.colorScheme.surfaceContainerHigh
    return this.drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        val fill = when {
            !blur -> solid
            // The scheme's surfaceContainerHigh, as Material 3's AlertDialog, so the tint follows Material You.
            look.dark -> solid.copy(alpha = 0.62f)
            else -> solid.copy(alpha = 0.72f)
        }
        // The tint alone, inside the shape: no rim (Suite U19, 2026-12-03). No shadow either: Material's
        // AlertDialog has a tonal elevation and no shadow at rest, and its tone is this surfaceContainerHigh.
        drawOutline(outline, fill)
    }
}

/**
 * The pane of a dialog of its own (a sheet of choices in a Dialog): the
 * same glass over the blurred screen as [ZoneAlertDialog], opaque below Android 12 where nothing blurs.
 * Without [onDismissRequest] it wraps its content and its caller sizes it (a pane inside BasicAlertDialog, a draft
 * drawn in the screen), so it takes no side inset of its own. Given [onDismissRequest], the pane is its Dialog
 * window's whole content (LinkSheet) and is framed as [ZoneAlertDialog]'s: 24 dp from each side, a tap there closing
 * it ([dialogBackgroundInset]), 280 to 560 dp wide (BasicAlertDialog's sizeIn), centred by the window's DialogLayout.
 */
@Composable
fun DialogPane(
    shape: Shape = androidx.compose.material3.ShapeDefaults.ExtraLarge,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val look = LocalGlass.current
    val blur = rememberCrossWindowBlur()
    if (look != null) BlurBehind(blur = blur)
    val frame = if (onDismissRequest == null) Modifier
    else Modifier.dialogBackgroundInset(onDismissRequest).sizeIn(minWidth = DialogMinWidth, maxWidth = DialogMaxWidth)
    androidx.compose.foundation.layout.Box(
        frame.then(
            if (look != null) Modifier.dialogGlass(shape, look, blur)
            else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
        )
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
    }
}

// not ported: onCreateDialog (the dialog itself is ZoneAlertDialog, the callers keep their buttons and titles)
// not ported: OnEditorActionListener, onEditorAction (the same Done key is Compose's onKeyboardAction, in DialogNameField)
// not ported: OutlinedTextFieldWithInitialValueAndSelection, SimpleOutlinedTextFieldSample (samples: their state and
// field are rememberDialogNameState and DialogNameField, the Column and Text around them are the caller's dialog)

/**
 * The state of a [DialogNameField]: [initial] text, selected whole when [selectAll].
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/TextFieldSamples.kt#OutlinedTextFieldWithInitialValueAndSelection
 */
@Composable
fun rememberDialogNameState(initial: String = "", selectAll: Boolean = false): TextFieldState =
    rememberTextFieldState(initial, if (selectAll) TextRange(0, initial.length) else TextRange(initial.length))

/**
 * A name field for a dialog: an outlined field the dialog's width, text and cursor at the start
 * (the dialog's centred text slot does not reach it), its [label] rising onto the outline, focused
 * with the keyboard open when the dialog opens, Done calls [onDone], 255 characters at most, first
 * letter capital. Ported from Android Files' New folder dialog (LineageOS DocumentsUI,
 * https://github.com/LineageOS/android_packages_apps_DocumentsUI/blob/lineage-24.0/src/com/android/documentsui/CreateDirectoryFragment.java#onCreateDialog
 * and https://github.com/LineageOS/android_packages_apps_DocumentsUI/blob/lineage-24.0/res/layout/dialog_file_name.xml#input_wrapper)
 * and Material's
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/TextFieldSamples.kt#SimpleOutlinedTextFieldSample
 */
@Composable
fun DialogNameField(
    state: TextFieldState,
    label: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    // The field's keyboard (androidx KeyboardOptions: type, capitalization, IME action); a name's by default.
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // CreateDirectoryFragment's mEditText.requestFocus(): in a dialog window the first frame must pass first.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        requester.requestFocus()
        keyboard?.show()
    }
    // The floating label is Material's primary, unmeasured on the dialog's translucent pane (4.34 for 4.5 on the muted
    // words dialog). Its colour is taken by its ratio (ZoneSurface's readableOver) against the worst the pane can lie
    // on: the strongest content of the screen (onSurface) under BlurBehind's dim, then dialogGlass's tint.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/OutlinedTextField.kt#OutlinedTextField
    val glass = LocalGlass.current
    val scheme = MaterialTheme.colorScheme
    val pane = scheme.surfaceContainerHigh
    val ground = if (glass == null || !rememberCrossWindowBlur()) pane else washedGround(
        scheme.onSurface,
        Color.Black.copy(alpha = if (glass.dark) 0.56f else 0.23f),
        pane.copy(alpha = if (glass.dark) 0.62f else 0.72f)
    )
    val labelColor = readableOver(ground, scheme.primary, scheme.onPrimaryContainer, LABEL_CONTRAST, third = scheme.onSurface)
    OutlinedTextField(
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedLabelColor = labelColor),
        state = state,
        lineLimits = TextFieldLineLimits.SingleLine,
        // Material's OutlinedTextField gives its label slot the animated label style through LocalTextStyle and
        // lets the Text wrap, so at a 200 % font a long label broke on two lines across the outline's cutout.
        // In the slot's own Text the label keeps one line: it shrinks first, never under ReadableMinSize, and
        // only then ends with an ellipsis. The floor also lifts the floating label to 14 sp.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/OutlinedTextField.kt#OutlinedTextField
        // not ported: the rest of OutlinedTextField (the field itself is Material's, called as it is)
        label = {
            val labelStyle = LocalTextStyle.current
            val labelSize = if (labelStyle.fontSize.isSpecified && labelStyle.fontSize > ReadableMinSize) labelStyle.fontSize else ReadableMinSize
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = ReadableMinSize, maxFontSize = labelSize, stepSize = 0.5.sp)
            )
        },
        textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Start),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = { onDone() },
        // maxLength's own behaviour (an edit past 255 refused) under its Compose 1.13 name.
        inputTransformation = InputTransformation.maxLengthReject(255),
        modifier = modifier.fillMaxWidth().focusRequester(requester)
    )
}

