package com.yaz.store.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * The face of a person in a list, one size in every list of every app: Material 3's list item leading avatar,
 * ListTokens.ItemLeadingAvatarSize, 40 dp (the tokens are internal to material3, so its value here).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ListTokens.kt#ItemLeadingAvatarSize
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/feature/contacts/ContactsScreen.kt#ItemLeadingAvatarSize
 */
internal val ItemLeadingAvatarSize = 40.0.dp

/** Where a card's content starts inside it: its face, and what stands over the cards on the same line. */
internal val CARD_CONTENT_START = 12.dp

/** Where a card's content ends inside it, and its room above and below. */
internal val CARD_CONTENT_END = 10.dp

/** From the face to the words. */
internal val CARD_WORDS_START = 12.dp

/** Between the words and what stands at the card's end. */
internal val CARD_END_GAP = 6.dp

/** Every card of a grid is this tall at least, so the cards of a row stand even. */
internal val CARD_HEIGHT = 104.dp

/** The card's inside paddings; for a left hand they trade sides with the button at its end. */
@Composable
internal fun cardPadding(): PaddingValues {
    val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
    return PaddingValues(
        start = if (oneHandedMode == OneHandedMode.START) CARD_CONTENT_END else CARD_CONTENT_START,
        end = if (oneHandedMode == OneHandedMode.START) CARD_CONTENT_START else CARD_CONTENT_END,
        top = CARD_CONTENT_END,
        bottom = CARD_CONTENT_END
    )
}

/**
 * The capsule of a list, the same in every app: Dialer's Recents card (the user, 2026-12-24). A zone with Material 3's
 * extraLarge corner, a tap and a long press on the whole of it, the [face], the [words] on all the width left, a small
 * [mark] after them, and a button or a sign at its [end]: at its start, before the face, for a left hand. Its sizes are
 * its own, never a parameter. The haptics are the caller's.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/feature/recents/RecentsScreen.kt#CallLine
 * not ported: CallLine's words, menu and dialogs, callBack, CallButton (platform: Dialer's calling classes are in no other app, the kit would not compile)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListCapsule(
    modifier: Modifier = Modifier,
    /** Chosen, or open beside the list. */
    accent: Boolean = false,
    /** In a grid of several columns every card has the same least height; in one column each is as tall as it needs. */
    even: Boolean = false,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = LocalIndication.current,
    /** Null: the card itself does nothing, what stands at its [end] does. */
    onClick: (() -> Unit)?,
    face: (@Composable () -> Unit)? = null,
    mark: (@Composable () -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
    words: @Composable ColumnScope.() -> Unit
) {
    // The list card of every app: Material 3's extraLarge corner (ShapeTokens.CornerExtraLarge, 28 dp,
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ShapeTokens.kt).
    val shape = MaterialTheme.shapes.extraLarge
    ZoneSurface(
        shape = shape,
        accent = accent,
        modifier = modifier.clip(shape).then(
            if (onClick == null) Modifier
            else Modifier.combinedClickable(
                interactionSource = interactionSource,
                indication = indication,
                onClickLabel = onClickLabel,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick
            )
        )
    ) {
        // In a grid row the card is as tall as its cell (the zone hands its least height down) and its row stays
        // centred in it; elsewhere it is as tall as its content.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = if (even) CARD_HEIGHT else 0.dp).padding(cardPadding())
            ) {
                if (end != null && oneHandedMode == OneHandedMode.START) {
                    end()
                    Spacer(Modifier.width(CARD_END_GAP))
                }
                if (face != null) Box(Modifier.size(ItemLeadingAvatarSize), contentAlignment = Alignment.Center) { face() }
                Column(Modifier.weight(1f).padding(start = CARD_WORDS_START)) { words() }
                mark?.invoke()
                if (end != null && oneHandedMode == OneHandedMode.END) {
                    Spacer(Modifier.width(CARD_END_GAP))
                    end()
                }
            }
        }
    }
}
