package com.yaz.store.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * These margins and [other] added side by side.
 *
 * The screens draw under the status bar and the navigation bar, the whole
 * height of the window. A list therefore takes the bars' room, and a top
 * bar's, as content padding rather than as a margin around itself: at rest
 * the first row sits clear of them, and once scrolled the rows pass beneath
 * them instead of stopping at a band of background.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@Composable
fun PaddingValues.plus(other: PaddingValues): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction) + other.calculateStartPadding(direction),
        top = calculateTopPadding() + other.calculateTopPadding(),
        end = calculateEndPadding(direction) + other.calculateEndPadding(direction),
        bottom = calculateBottomPadding() + other.calculateBottomPadding()
    )
}

/** The status bar's height: where the first row of a full screen list starts. */
@Composable
fun statusBarTop(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/** The navigation bar's height: what the last row of a full screen list clears. */
@Composable
fun navigationBarBottom(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/**
 * The side gutter of every page: the top capsules (FloatingTopBar, FloatingTop, FeedBanner, ScreenBanner), the empty
 * states and every row under them start this far from the edge, so one line runs down a whole screen.
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/Insets.kt
 */
val PageGutter: Dp = 16.dp
