# Выбор координаты неподвижным прицелом

Объявите `locationPicker` один раз внутри `TileMap` или `OsmMap`. Карта движется под прицелом. Встроенный прицел пропускает касания на карту, кнопку подтверждения и сам прицел можно заменить по отдельности.

Расширение входит в `io.github.sworduck:tilemap`. Подходят обычный проект Android на Jetpack Compose и `commonMain` в KMP. Для `OsmMap` подключите `tilemap-ktor`, который уже включает ядро. Геолокация устройства и разрешение на неё не требуются.

## Выбор на OpenStreetMap

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap
import dev.tilemap.locationPicker

@Composable
fun ChooseAddress(onSelect: (GeoPoint) -> Unit, close: () -> Unit) {
    OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 15.0) {
        locationPicker(
            confirmLabel = "Выбрать",
            cancelLabel = "Отмена",
            onCancel = close
        ) { point ->
            onSelect(point)
            close()
        }
    }
}
~~~

`onConfirm` вызывается только по явному подтверждению. Он получает точку под прицелом в момент нажатия. Приложение решает, сохранить ли её, закрыть экран или оставить выбор активным. Если убрать `onCancel`, кнопка отмены скрывается. Повторное подтверждение возможно, пока выбор отображается и разрешён. Если сохранение асинхронное, передайте `enabled = !saving` и защитите обработчик от повторных запросов.

## Где находится прицел

По умолчанию `target = Offset(.5f, .5f)` означает середину части карты за вычетом `contentPadding`. Если нижняя панель занимает 200 dp, задайте `contentPadding = PaddingValues(bottom = 200.dp)` у карты. Прицел сместится вверх на 100 dp. Не нужно отдельно добавлять отступ к значку. Положение пересчитывается при изменении размеров, отступов и направления интерфейса.

- `target` задаёт точку относительно видимой части карты. Начало отсчёта в её физическом левом верхнем углу даже в RTL. Обе компоненты от 0 до 1.
- `anchor` указывает точное место внутри значка, которое обозначает координату. Для перекрестия это центр, для булавки — `Offset(.5f, 1f)`. Значок может выходить на поля, координата определяется якорем.
- На небольшом плане за границами изображения `position` равна `null`. Библиотека не подставляет ближайший край. Загрузка растровых тайлов и валидность координаты независимы.

## Собственный значок и кнопка на плане

Здесь координата имеет тип `PixelPoint` в пикселях исходного плана. Обработчик предпросмотра может обновлять адрес, номер комнаты или другую подпись. Условие `isAllowed` должно выполняться быстро. В примере нельзя выбрать точку в первых десяти пикселях по краям сверху и слева.

~~~kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tilemap.DefaultMapMarker
import dev.tilemap.PixelPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.locationPicker

@Composable
fun ChooseRoom(
    source: TileSource<PixelPoint>,
    onPreview: (PixelPoint?) -> Unit,
    onSelect: (PixelPoint) -> Unit
) {
    TileMap(tileSource = source, contentPadding = PaddingValues(bottom = 80.dp)) {
        locationPicker(
            target = Offset(.5f, .4f),
            anchor = Offset(.5f, 1f),
            isAllowed = { it.x >= 10.0 && it.y >= 10.0 },
            onPositionIdle = onPreview,
            reticle = { picker ->
                DefaultMapMarker(color = if (picker.isValid) Color.Blue else Color.Gray)
            },
            controls = { picker ->
                BasicText(
                    text = if (picker.canConfirm) "Выбрать" else "Выбор недоступен",
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .background(Color.White)
                        .clickable(enabled = picker.canConfirm, role = Role.Button) {
                            picker.confirm()
                        }
                        .padding(18.dp)
                )
            },
            onConfirm = onSelect
        )
    }
}
~~~

## Состояние и события

| Параметр или свойство | Назначение |
|---|---|
| `picker.position` | Текущая координата, в том числе во время движения. Временно отсутствует до готовности карты, при изменении размеров и над пустыми полями. |
| `picker.isValid` | Под прицелом есть координата и `isAllowed` её разрешает. |
| `picker.isSettled` | Камера стабильна в течение `TileMapBehavior.idleMillis`. По умолчанию 300 мс. |
| `picker.canConfirm` | Учитывает допустимость точки, `enabled` и ожидание остановки. |
| `picker.confirm()` | Повторно проверяет условия. Возвращает `true` после передачи результата и `false`, если выбор недоступен или уже удалён. Вызывать на UI-потоке. |
| `requireSettled` | По умолчанию `true`. Установите `false` для подтверждения текущей точки во время движения. |
| `onPositionIdle` | Предпросмотр после первой остановки и последующих изменений. Включает `null` над пустым полем и координаты, отклонённые `isAllowed`. Не выполняйте сетевую работу в UI-потоке. |
| `controls` | Собственная панель в `BoxScope` внутри отступов карты. Заменяет обе кнопки, включая отмену. Можно передать `{}`, чтобы скрыть их. |

Для своего оформления перекрестия подойдёт `reticle = { MapReticle(color = Color.Red) }`. Избегайте `clickable` и `pointerInput` на значке, если его касания должны двигать карту. У собственной кнопки должны быть понятная подпись и доступное действие для клавиатуры и TalkBack. Если приложение автоматически следует за GPS, приостановите слежение на время ручного выбора.

Если нужно поправить отдельный объект пальцем при неизменном положении карты, используйте [перетаскивание маркера](draggable-markers.md).
