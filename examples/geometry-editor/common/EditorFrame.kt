package example

import dev.tilemap.editor.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch

private val ink = Color(0xFF17324D)
private val blue = Color(0xFF174F9B)
private val alert = Color(0xFFAC2339)
private val spacing = Arrangement.spacedBy(6.dp)

@Composable
private fun Question(title: String, dismiss: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = spacing) {
            BasicText(title, Modifier.semantics { heading() }, style = TextStyle(ink,19.sp,FontWeight.Bold))
            actions()
            Row { EditorButton("Продолжить", run = dismiss) }
        }
    }
}

/**
 * Example toolbar for both screens. The [map] slot gets a bounded modifier. Applications
 * may replace this whole frame and use the same [session] and [editing] actions directly.
 * [backHandler] connects the host's Back dispatcher. [onSwitch] opens the other example
 * from viewing mode. [onReload] opens the repository version after explicit confirmation.
 * [ringActions] adds optional controls alongside the ring selector.
 * [pointText] describes the target without relying on the map. [ringName] labels paths.
 */
@Composable
fun <P : Any, A> EditorFrame(
    title: String,
    session: EditorSession<P, A>,
    editing: PathEditorState<P, A>,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    onSwitch: () -> Unit,
    onReload: () -> Unit,
    pointText: (P) -> String,
    ringName: (Int) -> String = { "Трек" },
    feedback: String? = null,
    ringActions: @Composable RowScope.() -> Unit = {},
    map: @Composable (Modifier) -> Unit
) {
    val editor = session.editor
    // A new owner restores an already dirty document. The durable status below follows writes.
    val openedDraft = remember(session, editor.baseRevision) { editor.isDirty }
    require(editing.editor === editor)
    val scope = rememberCoroutineScope()
    val selecting = editing.isPicking
    val conflict = editor.conflictingRevision != null
    val reviewing = editor.isReadOnly
    val saving = editor.pendingSave != null
    val active = editing.canAct
    val path = editing.path
    val index = path.vertices.indexOfFirst { it.id == editing.selectedId }
    var reset by remember(editor) { mutableStateOf(false) }
    var reload by remember(editor) { mutableStateOf(false) }
    val failure = session.saveError ?: session.backupError ?: feedback ?: editor.errorMessage.takeUnless { editing.inProgress }
    val locked = session.confirmingExit || reset || reload
    val intercept = !conflict && (!reviewing || session.backupPending && session.backupError == null)
    backHandler(intercept) { session.back(editing) }
    val shortcuts = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || locked) return@onPreviewKeyEvent false
        when {
            event.key == Key.Escape && intercept -> session.back(editing)
            event.isCtrlPressed && active && event.key == Key.S -> session.save()
            event.isCtrlPressed && active && event.key == Key.Z -> {
                if (event.isShiftPressed) editing.redo() else editing.undo()
                true
            }
            event.isAltPressed && (active || selecting) -> {
                val delta = when (event.key) {
                    Key.DirectionLeft -> Offset(-1f,0f)
                    Key.DirectionRight -> Offset(1f,0f)
                    Key.DirectionUp -> Offset(0f,-1f)
                    Key.DirectionDown -> Offset(0f,1f)
                    else -> return@onPreviewKeyEvent false
                }
                if (selecting) scope.launch { editing.shiftTarget(delta) }
                else editing.selectAdjacent(delta.x + delta.y > 0)
                true
            }
            else -> false
        }
    }
    if (session.confirmingExit && !conflict) {
        Question("Сохранить изменения?", session::keepEditing) {
            Row { EditorButton("Сохранить", editor.canSave, primary = true) {
                session.keepEditing()
                session.save()
            } }
            Row { EditorButton("Без сохранения") { session.discardAndClose() } }
        }
    } else if (reset) {
        Question("Отменить все правки?", { reset = false }) {
            Row { EditorButton("Сбросить правки") { reset = false; editing.discard() } }
        }
    } else if (reload) {
        Question("Загрузить новую версию и удалить локальные правки?", { reload = false }) {
            Row { EditorButton("Загрузить версию") { reload = false; onReload() } }
        }
    }

    val heading: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(if (selecting) "Точное положение" else title,
                Modifier.weight(1f).semantics { heading() }, style = TextStyle(ink,20.sp,FontWeight.Bold))
            BasicText(when {
                conflict -> "Конфликт"
                saving -> "Запись…"
                session.backupError != null -> "Ошибка записи"
                session.backupPending -> "Запись…"
                reviewing -> "Просмотр"
                editor.isDirty -> "Черновик"
                else -> "Версия ${editor.baseRevision}"
            }, style = TextStyle(blue,13.sp,FontWeight.Medium))
        }
        if (editor.geometry.isPolygon && !reviewing && !conflict && !selecting) {
            Row(horizontalArrangement = spacing) {
                editor.geometry.paths.forEachIndexed { i, ring ->
                    EditorButton(ringName(i), active, chosen = i == editing.pathIndex) { editing.selectPath(ring.id) }
                }
                ringActions()
            }
        }
        val note = when {
            conflict -> "Есть новая версия. Местные правки сохранены в памяти."
            saving -> "Сохраняем изменения…"
            failure != null -> failure
            reviewing -> "Можно двигать и масштабировать карту."
            selecting -> "Положение точки · " + pointText(editing.camera.center)
            editing.isDragging -> "Отпустите точку, чтобы применить правку."
            index >= 0 -> "Выбрана вершина ${index + 1} из ${path.vertices.size} · " + pointText(path.points[index])
            else -> "Потяните вершину или выберите её кнопками под картой."
        }
        BasicText(note, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = TextStyle(if (failure != null || conflict) alert else ink,14.sp), minLines = 2)
        if (!conflict && !selecting && !saving && failure == null && !session.backupPending) {
            val storage = when {
                reviewing -> "На диске · версия " + editor.baseRevision
                openedDraft && editor.isDirty -> "Черновик восстановлен · изменения на диске"
                editor.isDirty -> "Черновик на диске · можно перезапустить приложение"
                else -> null
            }
            if (storage != null) BasicText(storage, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = TextStyle(blue, 13.sp))
        }
    }
    val controls: @Composable () -> Unit = {
        BasicText("Вершин ${path.vertices.size}    Шагов ${editor.undoCount}    " +
            ringName(editing.pathIndex), style = TextStyle(ink,14.sp))
        when {
            conflict -> Row { EditorButton("Открыть новую версию") { reload = true } }
            reviewing -> Row(horizontalArrangement = spacing) {
                EditorButton("Редактировать", primary = true) { editor.setReadOnly(false) }
                EditorButton(if (editor.geometry.isPolygon) "К треку" else "К участку", !session.backupPending, run = onSwitch)
            }
            selecting -> {
                Row(horizontalArrangement = spacing) {
                    fun move(delta: Offset) { scope.launch { editing.shiftTarget(delta) } }
                    EditorButton("←", accessibleName = "Сдвинуть влево") { move(Offset(-12f,0f)) }
                    EditorButton("↑", accessibleName = "Сдвинуть вверх") { move(Offset(0f,-12f)) }
                    EditorButton("↓", accessibleName = "Сдвинуть вниз") { move(Offset(0f,12f)) }
                    EditorButton("→", accessibleName = "Сдвинуть вправо") { move(Offset(12f,0f)) }
                }
                Row(horizontalArrangement = spacing) {
                    val camera = editing.camera
                    val levels = camera.currentSpace?.grid?.zoomRange
                    EditorButton("Отдалить", camera.isReady && levels != null && camera.zoom > levels.first) {
                        scope.launch { camera.zoomOut() }
                    }
                    EditorButton("Приблизить", camera.isReady && levels != null && camera.zoom < levels.last) {
                        scope.launch { camera.zoomIn() }
                    }
                }
            }
            else -> {
                Row(horizontalArrangement = spacing) {
                    EditorButton("Предыдущая", active, accessibleName = "Предыдущая вершина") { editing.selectAdjacent(false) }
                    EditorButton("Следующая", active, accessibleName = "Следующая вершина") { editing.selectAdjacent(true) }
                    EditorButton("Прицел", active && index >= 0) { editing.pickSelected() }
                }
                Row(horizontalArrangement = spacing) {
                    EditorButton("Вставить", active && index >= 0) { editing.insertNextToSelected() }
                    EditorButton("Удалить", editing.canRemove) { editing.removeSelected() }
                    EditorButton("Сброс", active && (editor.isDirty || editing.canUndo || editing.canRedo)) { reset = true }
                }
                Row(horizontalArrangement = spacing) {
                    EditorButton("Назад", editing.canUndo) { editing.undo() }
                    EditorButton("Повтор", editing.canRedo) { editing.redo() }
                    EditorButton("Закрыть", active) { session.back(editing) }
                }
                Row {
                    EditorButton(if (session.saveError != null) "Повторить сохранение" else "Сохранить",
                        active && editor.canSave, primary = true) { session.save() }
                }
            }
        }
        if (session.backupError != null && !conflict) Row {
            EditorButton("Повторить запись черновика") { session.retryBackup() }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFFF7F9FD))
        .safeDrawingPadding().padding(12.dp).then(shortcuts)) {
        val clip = Modifier.clip(RoundedCornerShape(16.dp))
        if (maxWidth > maxHeight) {
            Row(horizontalArrangement = spacing) {
                map(Modifier.weight(1f).fillMaxHeight().then(clip))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                    heading()
                    controls()
                }
            }
        } else {
            val limit = maxHeight
            Column(verticalArrangement = spacing) {
                Column(Modifier.heightIn(max = limit * .25f).verticalScroll(rememberScrollState()),
                    verticalArrangement = spacing) { heading() }
                map(Modifier.weight(1f).fillMaxWidth().then(clip))
                Column(Modifier.heightIn(max = limit * .45f).verticalScroll(rememberScrollState()),
                    verticalArrangement = spacing) { controls() }
            }
        }
    }
}
