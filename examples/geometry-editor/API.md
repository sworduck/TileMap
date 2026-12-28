# Редактор TileMap · два способа подключения

Подключите одну зависимость `dev.tilemap:tilemap-editor:0.1.0-SNAPSHOT`. Она включает оба уровня API и транзитивно подключает ядро. Приложения с одной только картой не получают редактор. Модули Ktor, дорог и MBTiles подключаются отдельно по необходимости.

| Задача | Где начать |
|---|---|
| Получить список точек или участок с готовыми отверстиями | Simple, `LineEditorMap` или `PolygonEditorMap` |
| Изменить ручки, подложку, цвет или режим заливки в форме | Параметр `layer` у той же функции |
| Оставить собственный TileMap, кнопки, события карты и другие слои | `rememberLineEditorState` или `rememberPolygonEditorState` и слой внутри карты |
| Сохранить ID, высоту, ревизию и черновик в ViewModel, пережить перезапуск | Advanced, `GeometryEditor` + `EditorSession` + `rememberLineEditing` или `rememberPolygonEditing` |

## Подключение к своему проекту

Для версии `0.1.0-SNAPSHOT` нужен локальный Maven-репозиторий. Скопируйте папку `repository` из архива подходящего примера рядом с корневым `settings.gradle.kts`. Для KMP с Desktop возьмите репозиторий из KMP-примера или полного архива. Используйте ядро и редактор из одного снимка.

В существующий блок `dependencyResolutionManagement.repositories` добавьте локальный источник. Сохраните `google()` и `mavenCentral()`.

```kotlin
exclusiveContent {
    forRepository { maven { url = uri(rootDir.resolve("repository")) } }
    filter { includeGroup("dev.tilemap") }
}
```

### Обычный Android без KMP

В модуле приложения с включённым Compose в `app/build.gradle.kts` добавьте зависимость. Android Studio и Gradle выберут Android AAR. Плагины KMP и отдельный исходный модуль в вашем проекте не нужны.

```kotlin
dependencies {
    implementation("dev.tilemap:tilemap-editor:0.1.0-SNAPSHOT")
}
```

### Проект KMP

В общем модуле используйте ту же координату. Если вы передаёте публичные типы редактора из общего модуля в приложение, замените `implementation` на `api`.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("dev.tilemap:tilemap-editor:0.1.0-SNAPSHOT")
        }
    }
}
```

### Переход с прототипа

Уберите ссылку на старый локальный `editor-simple` или `editor-advanced` и замените импорты `example.editor.*` на `dev.tilemap.editor.*`. Оставьте собственные экраны, модели и адаптеры хранилища. Если вы изменяли исходники прототипа, сохраните свои правки перед заменой. Между Simple и Advanced теперь можно переходить в одном экране без изменений Gradle.

Для фрагментов ниже импортируйте `androidx.compose.runtime.Composable`, `dev.tilemap.*` и `dev.tilemap.editor.*`. Проверенные конфигурации примеров используют Gradle 8.14.5, AGP 8.13.2, Kotlin 2.3.10, JDK 21, compileSdk 36 и minSdk 24.

## Simple

Нужен ограниченный контейнер для карты. Пример с локальным планом принимает готовый источник и обработчик.

```kotlin
@Composable
fun Track(source: TileSource<PixelPoint>, points: List<PixelPoint>, accept: (List<PixelPoint>) -> Unit) {
    LineEditorMap(source, points, onDone = accept)
}
```

Для новой линии достаточно `LineEditorMap(source) { points -> accept(points) }`. Для нового участка достаточно передать источник и обработчик двух списков. Для существующего участка можно подключить динамическую заливку.

```kotlin
PolygonEditorMap(
    source, outer, holes,
    layer = { polygonEditor(it, fillPreview = PolygonFillPreview.Dynamic) }
) { updatedOuter, updatedHoles ->
    acceptParcel(updatedOuter, updatedHoles)
}
```

- Пустой ввод открывает рисование. Нажатие на карту добавляет точку. До Review работают Undo и Redo для точек. Review требует две точки для линии и три для контура, проверяет геометрию и открывает редактирование. В режиме редактирования начинается отдельная история. Чтобы начать заново, выйдите через Cancel и откройте новый эскиз.
- Готовый объект сразу доступен для правки. Для линии соседние точки должны отличаться. Контуры принимают одну необязательную замыкающую копию. На выходе каждое кольцо открыто. Доступны уже существующие отверстия. Создание дополнительных отверстий и разделение участка в эту версию не входят.
- `onDone` передаёт принятые координаты при каждом нажатии Done, в том числе без правок. Приложение само решает, закрыть ли форму, показать итог или сохранить его. Добавьте `onCancel`, чтобы получить кнопку выхода без выдачи результата. Недопустимый импорт показывает ошибку. Для исправленных данных смените `sessionKey`.
- По умолчанию ключ сессии равен ID источника. При переключении объекта на той же карте задайте `sessionKey = objectId`. После явной перезагрузки используйте новый ключ. Новый список при рекомпозиции не затирает правки. Смена системы координат открывает новую сессию. При стабильном ключе смена размера тайла или диапазона масштаба Web Mercator сохраняет черновик.
- Автоматическая камера показывает план для рисования или границы импортированной фигуры. Если передать собственный `camera`, первоначальное положение и масштаб задаёт приложение. За условия использования сетевой подложки, включая атрибуцию, отвечает приложение.
- Simple хранит рабочую копию в композиции. На повороте, системном возврате и после уничтожения процесса она может быть потеряна. Для жизненного цикла, обработки Back и подтверждения выхода см. Advanced.

## Подложка, координаты и перевод

При переключении двух подложек одного документа используйте один ключ внутри одного места в композиции. Например, для одной и той же линии выполните следующий вызов.

~~~kotlin
LineEditorMap(
    source = selectedBase,
    initialPoints = points,
    sessionKey = accountId to documentId,
    onDone = accept
)
~~~

При стабильном ключе Web Mercator сохраняет правки, выделение и историю между разными пирамидами тайлов. Для `PixelSpace` нужны одинаковые ID и размеры исходного изображения, для пользовательских проекций — одинаковые `space.id` и `space.grid`. Смена ID источника, его ревизии или сетки прекращает активный жест и старый прицел. Смените ключ при явной перезагрузке, смене прав доступа или открытии другой версии документа. Если карта исчезает на время Loading, создайте `rememberLineEditor(key, points, space)` выше этой ветки и подключайте модель через `rememberLineEditing` на готовой карте. Для полигона так же вынесите `rememberPolygonEditor(key, outer, holes, space = documentSpace)` и подключайте его через `rememberPolygonEditing`. Для переживания пересоздания Activity храните модель в состоянии экрана.

Готовые экраны и состояния с источником проверяют координаты по его проекции. Для собственной модели используйте `GeometryEditor(initial, lineSpace = space)`. Вызов без пространства проверяет только структуру линии. При переходе через антимеридиан заранее разделите линию на части. Для проверки пользовательских ограничений остаётся `validate`.

Для замены стандартных английских подписей обоих уровней API предоставьте `LocalEditorStrings` из пакета `dev.tilemap.editor`. Подписи элементов и сообщения приложения задаются отдельно.

~~~kotlin
val labels = remember {
    object : EditorStrings() {
        override val done = "Готово"
        override val cancel = "Отмена"
        override fun vertex(number: Int) = "Вершина $number"
        override fun hole(number: Int) = "Отверстие $number"
    }
}
CompositionLocalProvider(LocalEditorStrings provides labels) {
    LineEditorMap(source, points, onDone = accept)
}
~~~

Остальные строки сохранят английские значения. Для смены языка передайте новую реализацию с тем же ключом документа. Номера в подписях начинаются с единицы.

## Своя карта и элементы управления

```kotlin
@Composable
fun Parcel(
    source: TileSource<PixelPoint>,
    camera: TileMapState<PixelPoint>,
    id: String,
    shell: List<PixelPoint>,
    holes: List<List<PixelPoint>>,
    accept: (EditGeometry<PixelPoint, Unit>) -> Unit
) {
    val state = rememberPolygonEditorState(id, source, camera, shell, holes)
    Column(Modifier.fillMaxSize()) {
        TileMap(source, Modifier.weight(1f), camera) { polygonEditor(state) }
        EditorToolbar(state) { accept(state.editor.geometry) }
    }
}
```

Для этого фрагмента нужны также `androidx.compose.runtime.Composable`, `androidx.compose.foundation.layout.*` и `androidx.compose.ui.Modifier`. Входные данные проверьте до открытия через `validatePolygon(source.space, shell, holes)`. Для готового трека используйте `rememberLineEditorState` и `lineEditor`. Панель можно полностью заменить. Кнопку отмены связывайте с `state.canUndo` и `state.undo()`, удаление с `state.canRemove` и `state.removeSelected()`. Отменить текущее движение можно через `state.cancel()`, сбросить весь черновик через `state.discard()`. Смена выделения может дать `EditResult.Applied`, даже если данные не изменились.

## Advanced

В демонстрационном приложении Advanced есть экран трека, экран участка, Android ViewModel, локальная запись и дополнительный пример `CustomTrack.kt` с атрибутами GPX, своими кнопками и видом точки. При подключении внешней БД следуйте этим шагам.

1. Соберите `VertexPath` из устойчивых ID и неизменяемых атрибутов. Загрузите `GeometryEditor` в модель экрана. Для полигона обязательно передайте `polygonSpace = source.space`. Для кликов, перетаскивания и прицела используйте один и тот же экземпляр камеры.
2. Привяжите модель к карте через `rememberLineEditing` или `rememberPolygonEditing`. Укажите `createVertex` для новых ID и метаданных. У существующих вершин ID и атрибуты сохраняются автоматически. `onResult` сообщает исход действия. Для отклонений проверяйте `errorMessage`, `polygonIssue` и `previewIssue`.
3. Вызовите `editor.sourceChanged(newRevision)` при изменении источника данных. При конфликте покажите явный выбор загрузки новой версии. Для асинхронных правил используйте `pendingCheck` и `resolve` в модели, созданной с `deferValidation = true`.
4. Для сохранения проверяйте `state.canSave`, затем вызывайте `session.save()`. В обработчике записи сравнивайте версию атомарно с записью. Возвращайте `WriteResult.Stored` только после успеха, `Conflict` при изменении версии и `Failed` при ошибке. Если приложение уже управляет транзакциями, используйте напрямую `beginSave`, `saved`, `saveConflict` и `saveFailed`.
5. Хранилище из примера предназначено для локального запуска с `Unit`. Для метаданных напишите собственное кодирование, включая данные вершин и историю. Не сохраняйте камеру, жесты и UI в ViewModel вместе с геометрией.

## Общие настройки ручек

Используйте `dev.tilemap.editor.EditorHandleSettings` и `LocalEditorHandleSettings` над созданием состояния. Линия и полигон наследуют одни настройки. Изменение их значений сохраняет документ и его историю. Параметры конкретного слоя имеют приоритет.

```kotlin
val handles = EditorHandleSettings(maxVertexHandles = 24, showMidpoints = false)
CompositionLocalProvider(LocalEditorHandleSettings provides handles) {
    LineEditorMap(source, points, sessionKey = documentId, onDone = onSave)
}
```

По умолчанию доступны до 64 ручек вершин, вставка на рёбрах от 96 dp и адаптивное расстояние 48 dp. Значение `minHandleSpacing = 0.dp` возвращает последовательное окно вершин. На отдельных слоях доступны прежние четыре аргумента.
