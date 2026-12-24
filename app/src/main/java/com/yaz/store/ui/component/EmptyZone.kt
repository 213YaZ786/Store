package com.yaz.store.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.store.ui.glass.LocalGlass

/**
 * What a screen shows when it has nothing yet, in the middle of the space it
 * is given: an optional icon, a title, one sentence and an optional action.
 *
 * Centred both ways. Text left at the top of an empty screen read as a
 * screen that had not finished loading. Drawn straight on the page, with no
 * zone around it: only what is tapped sits on a zone (the user, 2026-10-30),
 * and here only the action's button is. The caller decides the height:
 * fillMaxSize in a plain layout, fillParentMaxHeight inside a lazy list,
 * where fillMaxSize has no bound.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@Composable
fun EmptyZone(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconShape: Shape? = SunnyShape,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(modifier.fillMaxWidth().padding(horizontal = PageGutter), contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 520.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // The bare icon and the title stand on the ground: the tint read on every halo, as SettingsTiles' titles take it.
                // https://raw.githubusercontent.com/213YaZ786/Contacts/main/app/src/main/java/com/yaz/contacts/ui/glass/Glass.kt#glassLookOf
                val headingTint = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary
                icon?.let {
                    // [iconShape]: the icon on a container of that shape (Sunny unless said otherwise, null for
                    // the bare icon), as Material 3 Expressive's shapes (androidx compose/material3 MaterialShapes.kt) hold an icon.
                    if (iconShape != null) Box(
                        Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, iconShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
                    } else Icon(it, contentDescription = null, tint = headingTint, modifier = Modifier.size(40.dp))
                }
                // Every title in the accent (the user, 2026-10-31), as SettingsTiles' SettingsSectionTitle.
                Text(title, style = MaterialTheme.typography.headlineSmall, color = headingTint, textAlign = TextAlign.Center)
                // An empty [message] draws nothing: no blank line and no gap under the title, which stays centred on
                // the column's Alignment.CenterHorizontally (a title alone, the user, 2026-12-02).
                // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Alignment.kt#CenterHorizontally
                if (message.isNotBlank()) Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (actionLabel != null && onAction != null) {
                    BoldButton(onClick = onAction, modifier = Modifier.padding(top = 6.dp)) { Text(actionLabel) }
                }
            }
        }
    }
}
