# Перенос маркеров

Расширение `dev.tilemap.draggableMarker` входит в `io.github.sworduck:tilemap` и работает в `TileMap` и `OsmMap`. Для приложения с Jetpack Compose достаточно обычного Android-модуля. Для KMP тот же экран можно объявить в `commonMain`. К жестам не привязаны сеть, тип тайлов или GPS. [Пример с GeoPoint](../README.ru.md#перенос-маркера) также собирается в обоих тестовых приложениях.

## Минимальный вариант

Храните подтверждённую позицию в приложении. Библиотека перемещает значок под пальцем и передаёт результат при отпускании. Если оставить `position` прежней, значок вернётся на исходное место. При сохранении через сервер сначала обновите локальное состояние, а сетевую операцию запустите отдельно.

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.draggableMarker
import dev.tilemap.rememberTileMapState

@Composable
fun MeetingPlace(
    source: TileSource<GeoPoint>,
    point: GeoPoint,
    onMove: (GeoPoint) -> Unit,
    onPickFromForm: () -> Unit
) {
    val camera = rememberTileMapState(center = point, zoom = 15.0)
    TileMap(tileSource = source, state = camera) {
        draggableMarker(
            id = "meeting",
            position = point,
            contentDescription = "Место встречи",
            onDragEnd = onMove,
            onClick = onPickFromForm
        )
    }
}
~~~

Короткое нажатие вызывает `onClick`. Этот же обработчик доступен с клавиатуры и через действие TalkBack. Предложите в нём альтернативный способ задать координаты, например диалог ввода или прицел по центру. Без `onClick` значок всё равно можно перетащить, а короткое нажатие по нему не выбирает объект под ним.

## Что получает жест

| Действие | Результат |
|---|---|
| Удержание на маркере с `MarkerDragStart.LongPress` | По истечении системного тайм-аута вызывается `onDragStart`. Это режим по умолчанию. |
| Быстрое движение до удержания | Обычная навигация карты или прокрутка родителя. |
| `MarkerDragStart.AfterSlop` | При превышении порога движения начинается перенос. Учитывается весь путь от нажатия, включая движение до порога. Удобно для выбранной вершины. |
| Активный перенос | Меняется только предварительная позиция. Смещение пальца от якоря сохраняется. `onDrag` получает изменившиеся допустимые позиции. |
| Отпускание в пределах карты | `onDragEnd` получает последнюю допустимую позицию. Учитывается также смещение на самом отпускании. |
| Вышли за границу | Предварительная позиция остаётся на последнем допустимом месте. Можно вернуться в карту. При отпускании снаружи выполняется отмена. |
| Второй палец | До захвата доступно масштабирование. После захвата перенос отменяется, для нового жеста нужно отпустить пальцы. |
| Выключили перенос, изменили исходную позицию, передвинули камеру, закрыли экран, удалили маркер или система отменила касание | После начала вызывается один `onDragCancel`. Подтверждение не вызывается. |
| `dragEnabled = false` | Значок ведёт себя как обычный `marker`. Если есть `onClick`, он остаётся доступен. |

Среди интерактивных значков приоритет определяется `zIndex` и порядком размещения. По умолчанию якорь находится у нижнего края по центру. Для круглой ручки подходит `Offset(.5f, .5f)`. Удержание не добавляет произвольного смещения по вертикали. При автоматическом слежении за GPS на время правки можно вызвать `MapFollowState.pause()`. Перенос объекта не считается навигацией камеры.

## Привязка к сетке и предварительный контур

Пример для локального плана с `PixelSpace`. Сетка привязана к координатам исходного изображения, поэтому шаг сохраняется при масштабировании. Значок можно двигать и на карте с отключёнными зумом и панорамированием.

~~~kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.math.round

@Composable
fun PlanEndpoint(source: TileSource<PixelPoint>, from: PixelPoint, initial: PixelPoint) {
    var end by remember(initial) { mutableStateOf(initial) }
    var draft by remember(initial) { mutableStateOf<PixelPoint?>(null) }
    val grid = source.space.grid
    TileMap(tileSource = source) {
        polyline("link", listOf(from, draft ?: end))
        draggableMarker(
            id = "endpoint",
            position = end,
            contentDescription = "Конец отрезка",
            anchor = Offset(.5f, .5f),
            dragStart = MarkerDragStart.AfterSlop,
            constrainPosition = { p ->
                PixelPoint(
                    (round(p.x / 10) * 10).coerceIn(0.0, grid.widthPx.toDouble()),
                    (round(p.y / 10) * 10).coerceIn(0.0, grid.heightPx.toDouble())
                )
            },
            onDrag = { draft = it },
            onDragEnd = { end = it; draft = null },
            onDragCancel = { draft = null }
        ) {
            Box(Modifier.size(36.dp).background(Color.Red))
        }
    }
}
~~~

`constrainPosition` работает синхронно в UI-потоке. Верните точку в допустимых границах источника или `null`, чтобы оставить последнее разрешённое значение. При отпускании на отклонённом кандидате внутри карты будет передано последнее разрешённое значение. Для запрета сохранения приложение может проигнорировать результат. Не передавайте `draft` в `position` перетаскиваемого маркера, поскольку смена подтверждённой координаты отменяет активную операцию.

## Коллекции

Для списка используйте стабильные ID. Если двигается только выбранный элемент, его можно вывести отдельным `draggableMarker` и исключить из списка обычных или кластеризованных маркеров на время редактирования. После подтверждения обновите список по ID один раз. Пересчитывать кластеры на каждом движении пальца не требуется.

[Стенд проверки Android и KMP](../consumer-tests/drag/README.md) · Исследование жестов
