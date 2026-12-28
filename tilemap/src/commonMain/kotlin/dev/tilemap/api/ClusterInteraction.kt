package dev.tilemap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * Optional behavior for [rememberMarkerClusters]. Changing callbacks preserves an open chooser.
 *
 * @param P Map coordinate type.
 * @param T Application model represented by a marker.
 * @property onTap Observes a group tap once, before the default action or a custom
 *     `onClusterClick`. Omit `onClusterClick` to keep automatic zoom and item selection.
 * @property dataKey Stable identity of the dataset or access scope. A change immediately forgets
 *     groups and selection, even if the next dataset reuses IDs. Keep this key stable across
 *     ordinary list refreshes. Use a composition key around the whole screen for account changes.
 * @property chooser Optional replacement for the entire [DefaultClusterChooser]. This composable
 *     runs where [rememberMarkerClusters] is called. Use a dialog or sheet for modal presentation.
 */
class ClusterInteraction<P : Any, T : Any>(
    val onTap: ((MarkerCluster<P, T>) -> Unit)? = null,
    val dataKey: Any? = null,
    val chooser: (@Composable (ClusterChoice<P, T>) -> Unit)? = null
)

/**
 * Current contents and actions of an open group. Use actions on the UI thread. Closing,
 * replacing or invalidating this chooser makes its previous actions harmless.
 *
 * @property group Current models, updated by stable ID while membership and positions match.
 * @property key Stable item key, suitable for a lazy list.
 * @property contentDescription Current localized item label.
 * @property onSelect Selects a member by ID and delivers its latest model to `onItemClick`.
 *     Null for a read-only list. A selection during regrouping waits for validation.
 * @property onDismiss Closes only this chooser, without selecting an item.
 */
class ClusterChoice<P : Any, T : Any> internal constructor(
    val group: MarkerCluster<P, T>,
    val key: (T) -> String,
    val contentDescription: (T) -> String,
    val onSelect: ((T) -> Unit)?,
    val onDismiss: () -> Unit
)

/**
 * Built-in dialog for coincident markers and groups at maximum zoom.
 *
 * @param P Map coordinate type.
 * @param T Model represented by a row.
 * @param choice Current group and its selection and dismissal callbacks.
 */
@Composable
fun <P : Any, T : Any> DefaultClusterChooser(choice: ClusterChoice<P, T>) {
    Dialog(onDismissRequest = choice.onDismiss) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 420.dp)
                .background(Color.White, RoundedCornerShape(16.dp))
                .semantics { dismiss { choice.onDismiss(); true } }
                .padding(12.dp)
        ) {
            itemsIndexed(choice.group.items, key = { _, item -> choice.key(item) }) { index, item ->
                val strings = LocalMapStrings.current
                val select = choice.onSelect
                val row = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                BasicText(
                    choice.contentDescription(item).ifBlank {
                        strings.marker(index + 1).ifBlank { defaultMapStrings.marker(index + 1) }
                    },
                    (if (select == null) row else row.clickable { select(item) }).padding(16.dp),
                    style = TextStyle(color = Color.Black, fontSize = 16.sp)
                )
            }
        }
    }
}
