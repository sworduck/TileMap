package dev.tilemap.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ink = Color(0xFF17324D)
private val blue = Color(0xFF174F9B)

/**
 * A touch-sized toolbar action. Set [chosen] for a tab and [accessibleName] for an icon.
 *
 * @param text Visible action label.
 * @param enabled Allow clicks when true.
 * @param primary Emphasize the main action.
 * @param accessibleName Spoken label replacing the visible text for accessibility.
 * @param chosen Tab selection flag, or null for a button.
 * @param run Action invoked on an enabled click.
 */
@Composable
fun RowScope.EditorButton(
    text: String, enabled: Boolean = true, primary: Boolean = false, accessibleName: String? = null,
    chosen: Boolean? = null, run: () -> Unit
) {
    val accent = enabled && (primary || chosen == true)
    val bg = if (accent) blue else if (enabled) Color(0xFFE0EBFA) else Color(0xFFEBEFF4)
    Box(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(bg)
            .semantics {
                if (accessibleName != null) contentDescription = accessibleName
                if (chosen != null) selected = chosen
            }
            .clickable(enabled = enabled, role = if (chosen == null) Role.Button else Role.Tab, onClick = run)
            .heightIn(min = 48.dp).padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(text, if (accessibleName == null) Modifier else Modifier.clearAndSetSemantics {},
            style = TextStyle(if (accent) Color.White else if (enabled) ink else Color(0xFF596B80),
                14.sp, FontWeight.Medium, textAlign = TextAlign.Center))
    }
}
