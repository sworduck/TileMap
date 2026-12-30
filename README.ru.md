# TileMap

[English](README.md) · [Примеры для Android Studio](examples/) · [Все шесть модулей в одном Android-приложении](examples/showcase/README.md) · [Скачать справочник API 0.2.0 (ZIP)](https://github.com/sworduck/TileMap/releases/download/v0.2.0/TileMap-0.2.0-api.zip) · [Как открыть](docs/api.md) · [Сравнение библиотек](docs/comparison.md) · [Примеры по задачам](docs/examples.md)

Растровые карты для Jetpack Compose и Compose Desktop. Карта, маркеры и линии рисуются в Compose без `AndroidView`. Можно начать с `OsmMap()`, подключить другой XYZ-сервер или передать собственный загрузчик тайлов.

[Модули](#модули) · [Запуск примеров](#запуск-примеров) · [Первая карта](#первая-карта) · [Моё местоположение](#моё-местоположение) · [Список маркеров](#кликабельный-список-маркеров) · [Кластеры](#кластеры) · [Маршрут](#маршрут) · [Свой сервер](#свой-сервер-и-накладка) · [Локальные тайлы](#локальные-тайлы) · [MBTiles](docs/mbtiles.md) · [Редактор линий и полигонов](examples/geometry-editor/API.md)

<p align="center">
  <img src="docs/media/river.gif" width="31%" alt="Переход между остановками">
  <img src="docs/media/offline.png" width="31%" alt="Офлайн-карта из MBTiles">
  <img src="docs/media/editor.png" width="31%" alt="Редактирование вершин маршрута">
</p>

[River Walk](examples/showcase/README.md) показывает маршрут, офлайн-карту и редактирование на вымышленном плане. Только вкладка Live обращается к OSM.

Для восстановления правок после перезапуска запустите [geometry-editor](examples/geometry-editor/README.md) и пройдите [проверку черновика](examples/geometry-editor/recovery.md). Хранением на устройстве управляет приложение. Для собственной схемы откройте [план этажа](examples/floor-plan/README.md) с одним PNG или каталогом тайлов.

[Слои карты](examples/tile-sources/README.md) переключают OSM, снимки Esri и рельеф с сохранением центра и масштаба. [Видео, 11 секунд](https://raw.githubusercontent.com/sworduck/TileMap/main/docs/media/tile-sources.mp4).

Справочник API доступен без сборки. Распакуйте архив целиком и откройте `index.html` в браузере. Поиск и меню работают без интернета.

## Обычный Android-проект

Для приложения с Compose подходят `minSdk 24` и `compileSdk 36`. Для всех шести модулей проверены [Gradle 8.14.9 и AGP 8.13.2](docs/compatibility.md). Плагин Multiplatform приложению не нужен.

**1. Проверьте репозитории.** Для версии `0.2.0` из Maven Central достаточно `google()` и `mavenCentral()` в `dependencyResolutionManagement.repositories` корневого `settings.gradle.kts`. Для сборки из исходников доступна [локальная установка](docs/local-install.md).

**2. Добавьте зависимость** в `dependencies` файла `app/build.gradle.kts` и выполните Gradle Sync.

~~~kotlin
implementation("io.github.sworduck:tilemap-ktor:0.2.0")
~~~

`tilemap-ktor` включает ядро и разрешение `INTERNET` в Android-манифесте. Для [локальных тайлов](#локальные-тайлы) или своего HTTP-клиента достаточно `io.github.sworduck:tilemap:0.2.0`. Этот вариант не добавляет Ktor и OkHttp.

**Для KMP** поместите ту же зависимость в `kotlin.sourceSets.commonMain.dependencies` общего модуля вместо `app`. Убедитесь, что приложение подключает общий модуль. Общий код карты можно разместить в `commonMain`. Получение координат из Android остаётся в Android-части. [Какие платформы и варианты проверены](#android-в-kmp).

## Модули

Скопируйте нужные строки в `dependencies` файла `app/build.gradle.kts`. Каждый дополнительный модуль подключает ядро. Для карты OSM достаточно `tilemap-ktor`. Название модуля ведёт на Maven Central, описание — к примеру.

| Maven Central | Зависимость Gradle | Пример | Платформы |
| --- | --- | --- | --- |
| [tilemap](https://central.sonatype.com/artifact/io.github.sworduck/tilemap/0.2.0) | `implementation("io.github.sworduck:tilemap:0.2.0")` | [Свои тайлы, камера, маркеры, кластеры, линии и фигуры](docs/features.md) | Android, Desktop JVM |
| [tilemap-ktor](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-ktor/0.2.0) | `implementation("io.github.sworduck:tilemap-ktor:0.2.0")` | [OSM, тайлы по HTTPS, кэш и повтор загрузки](docs/loading.md) | Android, Desktop JVM |
| [tilemap-roads](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-roads/0.2.0) | `implementation("io.github.sworduck:tilemap-roads:0.2.0")` | [Дороги и нажатия на линии](docs/roads.md) | Android, Desktop JVM |
| [tilemap-editor](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-editor/0.2.0) | `implementation("io.github.sworduck:tilemap-editor:0.2.0")` | [Редактирование линий и полигонов с отверстиями, отмена и повтор](examples/geometry-editor/API.md) | Android, Desktop JVM |
| [tilemap-mbtiles](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-mbtiles/0.2.0) | `implementation("io.github.sworduck:tilemap-mbtiles:0.2.0")` | [Чтение растровых карт MBTiles без сети](docs/mbtiles.md) | Android |
| [tilemap-location](https://central.sonatype.com/artifact/io.github.sworduck/tilemap-location/0.2.0) | `implementation("io.github.sworduck:tilemap-location:0.2.0")` | [Геолокация при открытом приложении](docs/user-location.md) | Android |

В KMP используйте `commonMain.dependencies` для общих модулей и `androidMain.dependencies` или Android-приложение для MBTiles и геолокации.

## Первая карта

Скопируйте пример в Kotlin-файл своего приложения после строки `package`. Вызовите `MoscowMap()` из `setContent` или с экрана Compose. Для карты всего мира вызовите `WorldMap()`. Ключ не нужен.

~~~kotlin
// QuickStart.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

@Composable
fun MoscowMap() = OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 12.0)

@Composable
fun WorldMap() = OsmMap()
~~~

**Для медленного соединения** можно добавить индикатор, масштаб и повтор временных ошибок. [Готовый экран](examples/quick-start/src/main/kotlin/example/MainActivity.kt) также сообщает об отсутствии данных. Чтобы проверить карту **без интернета**, после синхронизации Gradle откройте [River Walk](examples/showcase/README.md) на вкладке Route.

~~~kotlin
// StatusMap.kt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.tilemap.GeoPoint
import dev.tilemap.MapLoadIndicator
import dev.tilemap.MapZoomButtons
import dev.tilemap.OsmMap
import dev.tilemap.TileErrorBanner
import dev.tilemap.rememberTileMapState

@Composable
fun StatusMap() {
    val camera = rememberTileMapState(GeoPoint(55.7512, 37.6184), 12.0)
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        OsmMap(state = camera)
        MapZoomButtons(camera, Modifier.align(Alignment.CenterEnd))
        if (camera.loadState.failed > 0) TileErrorBanner(camera)
        else MapLoadIndicator(camera.loadState)
    }
}
~~~

На Android `OsmMap` задаёт User-Agent по имени пакета приложения, включает дисковый кэш и показывает подпись © OpenStreetMap contributors. Оставьте подпись видимой. Стандартный сервер рассчитан на интерактивное использование по [правилам OSM](https://operations.osmfoundation.org/policies/tiles/). Для массовой выгрузки и офлайн-режима выберите другой источник.

## Камера и ошибки слоёв

Для обзора мира вызовите `rememberTileMapState()` и передайте результат в `OsmMap(state = state)`. У географической карты с заданной начальной позицией остаётся `rememberTileMapState(center, zoom)`. Для произвольного источника, в том числе плана здания, используйте `rememberTileMapState(tileSource)`. Начальный масштаб подбирается после измерения карты. Новый ID системы координат создаёт другое состояние. Для разных пользователей оборачивайте весь экран в `key(accountId)`.

В примере ниже используются только ядро и Compose. Каждый баннер повторяет загрузку своего слоя. Обе карты тайлов должны иметь совместимую сетку.

~~~kotlin
// LayerStatus.kt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tilemap.TileErrorBanner
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.rememberTileMapState
import dev.tilemap.rememberTileOverlayState
import dev.tilemap.tileOverlay

@Composable
fun <P : Any> LayerStatus(base: TileSource<P>, extra: TileSource<P>?) {
    val map = rememberTileMapState(base)
    val layer = rememberTileOverlayState()
    Box(Modifier.fillMaxSize()) {
        TileMap(base, state = map) {
            if (extra != null) tileOverlay("details", extra, state = layer)
        }
        Column {
            TileErrorBanner(map)
            TileErrorBanner(layer)
        }
    }
}
~~~

У карты и накладки одинаковые команды. `tryRetryFailedTiles { it.retryable }` повторяет только подходящие ошибки. `tryReloadTiles()` запрашивает повторную загрузку всего слоя с учётом кэшей. Вызывайте их в UI-потоке. Возвращаемое значение сообщает, принята ли команда. Результат загрузки смотрите в `loadState`. Если нужен свой интерфейс, читайте `tileError` и `loadState` напрямую.

## Моё местоположение

В ядре есть `userLocation(fix)`. Передайте `UserLocation` от своего источника или `null`, чтобы убрать точку. Круг точности и стрелка направления появляются, когда есть соответствующие данные. Камера сама не перемещается.

На Android можно подключить `implementation("io.github.sworduck:tilemap-location:0.2.0")` и получать координаты через системный источник. Приложение само объявляет и запрашивает разрешение по действию пользователя.

```kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.*
import dev.tilemap.location.rememberAndroidLocation

@Composable
fun PositionMap(enabled: Boolean) {
    val reading = rememberAndroidLocation(enabled)
    OsmMap { userLocation(reading.location, contentDescription = "Моё местоположение") }
}
```

[Подключение, кнопка центрирования, слежение и собственный вид точки](docs/user-location.md) · [Готовый экран с запросом доступа](examples/user-location/src/main/kotlin/example/MainActivity.kt)

## Кликабельный список маркеров

`markers` принимает ваши модели и возвращает выбранный объект в `onClick`. Здесь нажатие показывает название места. Вместо записи в `selected` можно вызвать обработчик вашего экрана.

~~~kotlin
// PlacesMap.kt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

data class PlacePin(val id: Long, val name: String, val point: GeoPoint)

@Composable
fun PlacesMap(places: List<PlacePin>) {
    val selected = remember { mutableStateOf<Long?>(null) }
    Box {
        OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 12.0) {
            markers(
                items = places,
                key = { "place:" + it.id },
                position = { it.point },
                contentDescription = { it.name },
                onClick = { selected.value = it.id }
            )
        }
        places.firstOrNull { it.id == selected.value }?.let {
            BasicText(it.name, Modifier.background(Color.White).padding(12.dp))
        }
    }
}
~~~

Для пробы передайте `listOf(PlacePin(1L, "Парк", GeoPoint(55.7512, 37.6184)))`. При обновлении передавайте новый список со стабильными ID. Для второй коллекции используйте другой префикс, например `"shop:" + it.id`. Кликабельной метке нужна понятная подпись для озвучивания.

## Перенос маркера

Удерживайте значок, затем перетащите его. Если сразу сдвинуть палец, поедет карта. Пример использует только `io.github.sworduck:tilemap:0.2.0`, его можно поместить в обычное Android-приложение или `commonMain`. Для `OsmMap` содержимое блока карты такое же.

~~~kotlin
// MovePinMap.kt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.draggableMarker
import dev.tilemap.rememberTileMapState

@Composable
fun MovePinMap(source: TileSource<GeoPoint>, initial: GeoPoint) {
    val point = remember(initial) { mutableStateOf(initial) }
    val state = rememberTileMapState(center = initial, zoom = 15.0)
    TileMap(tileSource = source, state = state) {
        draggableMarker(
            id = "stop",
            position = point.value,
            contentDescription = "Место встречи",
            onDragEnd = { point.value = it }
        )
    }
}
~~~

Карта сама рисует временную позицию. Меняйте `position` в `onDragEnd`. Если нужно обновлять линию во время движения, храните координату из `onDrag` отдельно и очищайте её при завершении и в `onDragCancel`. Для ручки редактирования задайте `dragStart = MarkerDragStart.AfterSlop`. Для режима просмотра используйте `dragEnabled = false`. [Привязка к сетке, доступность и отмена](docs/draggable-markers.md).

## Выбор точки прицелом

Пользователь двигает карту под неподвижным прицелом и подтверждает выбор. В `OsmMap` достаточно добавить `locationPicker(confirmLabel = "Выбрать") { point -> onSelect(point) }` в блок карты. Для своего источника нужен только модуль `tilemap`.

~~~kotlin
// PickLocationMap.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.locationPicker
import dev.tilemap.rememberTileMapState

@Composable
fun PickLocationMap(source: TileSource<GeoPoint>, onSelect: (GeoPoint) -> Unit) {
    val state = rememberTileMapState(GeoPoint(55.7512, 37.6184), zoom = 15.0)
    TileMap(tileSource = source, state = state) {
        locationPicker(confirmLabel = "Выбрать") { point -> onSelect(point) }
    }
}
~~~

По умолчанию выбирается центр видимой области с учётом `contentPadding`. Подтверждение доступно после остановки камеры, если под прицелом есть координата карты. Для предпросмотра адреса используйте `onPositionIdle`. [Свой значок, кнопки и проверка границ](docs/location-picker.md).

## Кластеры

Используйте одно состояние для подготовки групп и карты. Передайте обработчик выбора в `rememberMarkerClusters` **до карты**, а внутри вызовите `clusteredMarkers`. Этот пример можно скопировать отдельно.

~~~kotlin
// StopsMap.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap
import dev.tilemap.clusteredMarkers
import dev.tilemap.rememberMarkerClusters
import dev.tilemap.rememberTileMapState

data class Stop(val id: Long, val name: String, val point: GeoPoint)

@Composable
fun StopsMap(stops: List<Stop>, onSelect: (Stop) -> Unit) {
    val state = rememberTileMapState(GeoPoint(55.7512, 37.6184), 12.0)
    val groups = rememberMarkerClusters(
        state = state,
        items = stops,
        key = { "stop:" + it.id },
        position = { it.point },
        contentDescription = { it.name },
        onItemClick = onSelect
    )
    OsmMap(state = state) {
        clusteredMarkers(
            groups,
            clusterDescription = { "Остановок в группе — ${it.items.size}" }
        )
    }
}
~~~

По умолчанию группировка начинается с двух точек в радиусе 48 dp. Нажатие приближает группу. Для совпадающих точек или на максимальном уровне источника появляется список выбора. `onSelect` получает и одиночную остановку, и выбранную строку списка.

- Чтобы изменить радиус или порог, передайте `options` типа `dev.tilemap.ClusterOptions` в `rememberMarkerClusters`.
- Для своих значков задайте `itemContent` и `clusterContent` в `clusteredMarkers`. Для нескольких наборов групп укажите разные `prefix`.
- Для наблюдения без изменения поведения передайте `interaction = ClusterInteraction(onTap = { group -> println(group.items.size) })`. Импортируйте `dev.tilemap.ClusterInteraction`. [Свой диалог, выбор и смена данных](docs/features.md#выбор-совпадающих-маркеров).
- Собственный `onClusterClick` в `rememberMarkerClusters` **заменяет** приближение и список выбора. Для стандартного поведения не передавайте этот аргумент.

## Видимость по масштабу

Оберните любые объекты карты в `visibleAtZoom`. Например, до уровня 14 можно показать одну точку района, затем заменить её остановками. Нижняя граница включена, верхняя исключена. Учитывается дробный масштаб камеры.

~~~kotlin
// ZoomMap.kt
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.visibleAtZoom

@Composable
fun ZoomMap(source: TileSource<GeoPoint>, district: GeoPoint, stops: Map<String, GeoPoint>) {
    TileMap(source) {
        visibleAtZoom(maxZoom = 14.0) { marker("district", district) }
        visibleAtZoom(minZoom = 14.0) {
            for ((id, point) in stops) marker("stop/$id", point)
        }
    }
}
~~~

Если подготовка слоя выполняется до `TileMap`, используйте `val show by rememberZoomVisibility(state, minZoom = 14.0)` и вызывайте подготовку внутри `if (show)`. Для одного списка собственных дорог модуль `tilemap-roads` принимает `rememberRoads(state, roads, Road::id, Road::path, visibleAt = { ZoomRange(it.minZoom) })`. Картинка растровой подложки при этом остаётся целой.

[Диапазоны, кластеры и примеры для Android и KMP](docs/zoom-visibility.md) · [Пример дорог](consumer-tests/ZoomRoads.kt)

## Маршрут

Передайте готовый путь из двух или более точек. Пример вписывает его в экран и возвращает координату нажатия. Маршрут строит ваше приложение или сервис маршрутизации.

~~~kotlin
// RouteMap.kt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap
import dev.tilemap.polyline
import dev.tilemap.rememberTileMapState
import dev.tilemap.routeBounds

@Composable
fun RouteMap(points: List<GeoPoint>, onRouteClick: (GeoPoint) -> Unit) {
    val state = rememberTileMapState(points.firstOrNull() ?: GeoPoint(0.0, 0.0), 12.0)
    val space = state.currentSpace
    LaunchedEffect(space, points) {
        if (space != null && points.size >= 2) {
            space.routeBounds(points)?.let { state.fitBounds(it, padding = 16.dp) }
        }
    }
    OsmMap(state = state) {
        polyline("route", points, width = 5.dp, onClick = onRouteClick)
    }
}
~~~

`currentSpace` появляется после измерения карты. Эффект привязан к пространству и маршруту, поэтому ручной сдвиг не возвращает камеру назад. Оставьте место для отступов с обеих сторон. `routeBounds` возвращает `MapBounds<GeoPoint>` или `null` для пустого списка. Путь через ±180° нужно разделить у края карты, общее вписывание через этот шов не поддерживается.

Для линии без нажатий достаточно `polyline("route", points)`. Если компилятор не видит `onClick`, проверьте `import dev.tilemap.polyline`. Для тысяч линий есть отдельный [модуль дорог](docs/roads.md).

## Где объявлять UI и обработчики

`OsmMap { … }` и `TileMap { … }` принимают описание сцены `MapScope<P>`. Внутри перечисляют объекты карты. Вызовы `remember…` и `LaunchedEffect` размещайте в composable экрана перед картой. Чтобы подпись двигалась вместе с точкой, поместите её в `marker { … }`. Для неподвижной карточки оберните карту в `Box` и добавьте карточку после карты.

| Объект | Куда передать обработчик | Как подключить |
|---|---|---|
| Одна метка | `marker(onClick = …)` получает `() -> Unit` | Метод `MapScope` |
| Список | `markers(onClick = …)` получает `(T) -> Unit` | Метод `MapScope` |
| Точка в группе | `rememberMarkerClusters(onItemClick = …)` получает `(T) -> Unit` | Импортировать `dev.tilemap.rememberMarkerClusters` и `dev.tilemap.clusteredMarkers` |
| Наблюдение за группой | `ClusterInteraction(onTap = …)` получает `(MarkerCluster<P, T>) -> Unit` | Параметр `interaction` у `rememberMarkerClusters` |
| Замена действия группы | `rememberMarkerClusters(onClusterClick = …)` получает `(MarkerCluster<P, T>) -> Unit` | Тот же вызов подготовки |
| [Круг или полигон](docs/features.md#круги-и-полигоны) | `circle` и `polygon` принимают `onClick: (P) -> Unit` и `contentDescription` | Импортировать `dev.tilemap.circle` и `dev.tilemap.polygon` |
| Линия | `polyline(onClick = …)` получает `(P) -> Unit` | `import dev.tilemap.polyline` |
| Рисование и правка | `LineEditorMap(source, points, onDone = ::accept)` или `PolygonEditorMap(source, outer, holes, onDone = ::acceptParcel)` | [`tilemap-editor`](examples/geometry-editor/API.md) и `import dev.tilemap.editor.*` |
| Участок дороги | `roads(onClick = …)` получает `(T, P) -> Unit` | `tilemap-roads` и `import dev.tilemap.roads.roads` |
| Фон карты | `onMapClick` и `onMapLongClick` получают `(P) -> Unit` | Параметры самой карты |

`T` — модель приложения, `P` — тип позиции. ID объектов уникальны в пределах одной карты. Для своего оформления используйте `TileMapTheme`, `TileMapStyle` или собственный composable в слоте значка. [Пример выбора места с панелью](examples/place-picker/README.md).

## Координаты и состояние

| Значение | Единицы и начало отсчёта |
|---|---|
| `GeoPoint(latitude, longitude)` | Градусы, сначала широта. Для OSM и других источников Web Mercator |
| `PixelPoint(x, y)` | Пиксели изображения при максимальном разрешении от левого верхнего угла плана `PixelSpace` |
| `UnitPoint(x, y)` | Доли всей карты от 0 до 1 по каждой оси, Y растёт вниз |
| `state.pointToScreen` и `state.screenToPoint` | Локальные физические пиксели контейнера карты, включая область отступов |
| `anchor = Offset(0.5f, 1f)` | Доли размера значка, здесь середина нижнего края |
| `contentPadding`, `padding`, `width`, `hitTolerance`, радиус кластера | `dp` |

Камера определяет центр и масштаб. Создайте отдельный `rememberTileMapState` для каждой видимой карты. Начальные аргументы читаются при создании состояния. Для последующего перемещения вызовите `moveTo` или `animateTo` из корутины. `isReady` означает готовность к командам. `onViewportIdle` получает `MapViewport<P>` при первой остановке и затем после изменений, по умолчанию через 300 мс стабильности. Для запроса объектов берите `viewport.bounds`. За загрузкой изображений следите отдельно через `loadState`.

## Общие настройки и подписи

Для нескольких экранов можно один раз задать настройки в `TileMapTheme`. Пример для Android с `tilemap-ktor`.

~~~kotlin
// ThemedMap.kt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.tilemap.MapStrings
import dev.tilemap.OsmMap
import dev.tilemap.TileGestureMode
import dev.tilemap.TileLoading
import dev.tilemap.TileMapSettings
import dev.tilemap.TileMapTheme

@Composable
fun ThemedMap() {
    val labels = remember {
        object : MapStrings() {
            override val zoomIn = "Приблизить"
            override val zoomOut = "Отдалить"
            override fun marker(number: Int) = "Метка $number"
        }
    }
    TileMapTheme(
        settings = TileMapSettings(
            loading = TileLoading(parallelism = 2),
            gestureMode = TileGestureMode.TwoFinger
        ),
        strings = labels
    ) {
        OsmMap()
    }
}
~~~

Явный аргумент карты имеет приоритет. Например, `OsmMap(gestureMode = TileGestureMode.Standard)` сохраняет общую очередь загрузки и возвращает обычные жесты. Чтобы изменить одно поле для группы экранов, используйте `TileMapDefaults.settings.copy(…)`. Для собственных заглушек используйте `placeholders`, чтобы отключить унаследованные, передайте `placeholders = null`.

Стандартные строки на английском. Переопределяйте нужные подписи и сообщения в `MapStrings`. При смене языка передавайте новый объект. Встроенные элементы также читают `LocalMapStrings`. Тексты редактора настраиваются через `LocalEditorStrings`. Укажите название места в `contentDescription`, если оно известно. Для кликабельных маркеров, кругов и полигонов без подписи карта подставит тип и номер. Эти подписи доступны сервисам Android, включая TalkBack.


## Приоритет параметров

| Что передано | Что произойдёт |
|---|---|
| `OsmMap()` | Вид всего мира. При одном `center` масштаб равен 12, при одном `zoom` центр равен (0, 0) |
| `OsmMap(state = …, center = …, zoom = …)` | Центр и масштаб берутся из `state`, включая восстановленную позицию |
| `OsmMap(tileSource = …)` | Источник сам задаёт тайлы, сетку, версию и сеть. `url`, `userAgent`, `diskCache`, `zoomRange`, `tileSize`, `revision` и `http` из вызова карты игнорируются. `loading` по-прежнему управляет очередью карты |
| Другой `url` или `tileSource` в `OsmMap` | Стандартная подпись OSM остаётся. Укажите `attribution` для своего провайдера или используйте `TileMap` и выведите подпись самостоятельно |
| `diskCache = null` | У встроенного источника `OsmMap` и `rememberOsmTileSource` включён автоматический кэш 64 МиБ. У `TileMap(url = …)` дисковый кэш выключен |
| `TileMap(url = …)` | Один HTTPS-шаблон XYZ, уровни 0..18, размер 256 px. Для другой сетки или заголовков подготовьте `rememberUrlTileSource` |
| `behavior` и `zoomRange` | Первое ограничивает отображение и жесты, второе задаёт уровни тайлов у источника |

## Свой сервер и накладка

Передайте два HTTPS-шаблона с `{z}`, `{x}` и `{y}`, обработчик видимой области и composable с подписями поставщиков. Пример показывает, где создавать источник накладки и как вызвать `animateTo` при нажатии на фон.

~~~kotlin
// LayersMap.kt
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import dev.tilemap.GeoPoint
import dev.tilemap.MapViewport
import dev.tilemap.TileMap
import dev.tilemap.rememberTileMapState
import dev.tilemap.rememberUrlTileSource
import dev.tilemap.tileOverlay
import kotlinx.coroutines.launch

@Composable
fun LayersMap(
    baseUrl: String,
    zonesUrl: String,
    onIdle: (MapViewport<GeoPoint>) -> Unit,
    credits: @Composable () -> Unit
) {
    val base = rememberUrlTileSource(baseUrl, zoomRange = 10..18)
    val zones = rememberUrlTileSource(zonesUrl, zoomRange = 12..17)
    val state = rememberTileMapState(GeoPoint(55.7512, 37.6184), 14.0)
    val scope = rememberCoroutineScope()
    Box {
        TileMap(
            tileSource = base,
            state = state,
            onViewportIdle = onIdle,
            onMapClick = { point -> scope.launch { state.animateTo(point) } }
        ) {
            tileOverlay("zones", zones, opacity = 0.6f)
        }
        credits()
    }
}
~~~

Основа задаёт масштаб. Накладка видна на своих уровнях. При смене пользователя или прав оберните весь экран в `key(accessEpoch)`, включая состояние и карточки. Не помещайте секреты в URL дискового кэша. [Независимые слои и ошибки](docs/features.md#независимые-растровые-слои).

## Локальные тайлы

Для обоих вариантов достаточно `tilemap`. В общем коде функция загрузки получает относительный путь и возвращает байты картинки. `null` означает штатное отсутствие тайла, исключение — ошибку загрузки.

~~~kotlin
// CityTiles.kt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.tilemap.TileMap
import dev.tilemap.xyzTileSource

@Composable
fun CityTiles(read: suspend (String) -> ByteArray?) {
    val source = remember(read) {
        xyzTileSource("city", zoomRange = 0..2) { tile ->
            read("${tile.z}/${tile.x}/${tile.y}.png")
        }
    }
    TileMap(tileSource = source)
}
~~~

В Android поместите файлы 256 px в `app/src/main/assets/city/z/x/y.png` для уровней 0..2. Вызовите `CityMap()`. В KMP оставьте этот файл в Android-приложении, а `CityTiles.kt` положите в `commonMain`. Используйте один пакет или импортируйте `CityTiles` из общего модуля.

~~~kotlin
// CityMap.kt
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun CityMap() {
    val assets = LocalContext.current.assets
    CityTiles { path -> assets.open("city/$path").use { it.readBytes() } }
}
~~~

## MBTiles на Android

Для офлайн-карты из файла подключите `implementation("io.github.sworduck:tilemap-mbtiles:0.2.0")`. Вызов `rememberMbTiles(file)` открывает архив в фоне и освобождает его при уходе с экрана. Полученный источник подходит для подложки и `tileOverlay`. Поддерживаются PNG, JPEG и WebP. В KMP передайте источник из Android в общий экран. [Пример с обработкой ошибок и настройки](docs/mbtiles.md).

## Android в KMP

| Проект | Куда добавить зависимость | Куда положить экран |
|---|---|---|
| Обычный Android | `app/build.gradle.kts` → `dependencies` | `app/src/main/kotlin` |
| KMP с Android и JVM | `shared/build.gradle.kts` → `kotlin.sourceSets.commonMain.dependencies` | `shared/src/commonMain/kotlin`. Android-ресурсы и `LocalContext` остаются на стороне Android |

Для версии из Maven Central Gradle сам выбирает нужный вариант. Копировать каталог `repository` с вариантами `-android` и `-desktop` нужно только для [локальной сборки](docs/local-install.md). Проверены Android и JVM Desktop на Windows x64. Поддержка iOS и браузеров не заявлена. Если приложение уже использует OkHttp, проверьте выбранную Gradle версию в releaseRuntimeClasspath. При строгой фиксации 4.x можно передать свой загрузчик в `xyzTileSource` и подключить только ядро.

## Сетевые ошибки

Для кнопки повтора проверяйте `state.loadState.failed > 0`. `state.retryFailedTiles()` повторяет видимые ошибки, `state.reloadTiles()` обновляет весь слой. У `TileOverlayState` такие же методы. `state.dismissTileError()` скрывает последнее сообщение. События `onTileError` могут объединяться. [Фильтр по адресу или типу ошибки](docs/features.md#выборочный-повтор) · [Интерфейс в Compose](android-only/README.md#ошибки-в-compose).

## Дальше

- [Настройки карты и групп](docs/features.md) · [Жесты, загрузка от центра, параллельность и кэш](docs/loading.md) · [Отклик на нажатия](docs/features.md#нажатия-и-предварительная-подсветка)
- [Виртуализация](docs/virtualization.md) · [Группировка дорог, кэш сдвига и упрощение линий](docs/roads.md)
- [Координаты, хранение и переход с addMarker и addPath](docs/integration.md) · [Примеры по функциям](GUIDE.md) · [Desktop из Maven](desktop-only/README.md)
- [Совместимость и ограничения](docs/compatibility.md) · [Проверка импорта в Studio](consumer-tests/studio/README.md)

## Skill для ИИ-агентов

[Skill TileMap](skills/tilemap/SKILL.md) помогает выбрать модули, подключить карту и найти сигнатуры Kotlin без сети. Скопируйте [каталог tilemap](skills/tilemap) целиком в папку навыков агента. Для Codex подойдёт `$CODEX_HOME/skills/tilemap` или `~/.codex/skills/tilemap`. Откройте новую сессию и попробуйте такой запрос.

> $tilemap Добавь в мой Android-проект на Compose карту OSM с кластеризацией. При нажатии показывай название выбранного места. Сохрани текущие настройки Gradle и проверь Release.

[Инструкция подключения](skills/tilemap/references/setup.md) различает сборку из исходников и релизный кандидат.

## Запуск примеров

Используйте [архив ветки main](https://github.com/sworduck/TileMap/archive/refs/heads/main.zip). Для этой версии доступен и [архив тега 0.2.0](https://github.com/sworduck/TileMap/archive/refs/tags/v0.2.0.zip).

1. Склонируйте репозиторий или скачайте его на GitHub через **Code → Download ZIP** и распакуйте.
2. В Android Studio выберите **File → Open** и откройте [папку examples](examples/). Для Gradle выберите JDK 21 и установите Android SDK Platform 36.
3. После синхронизации выберите **quick-start** для первой карты OSM, **showcase** для River Walk или любой из [двенадцати примеров](examples/README.md). Нажмите **Run** на устройстве или эмуляторе с API 24 и выше.

Это обычный Android-проект на Gradle 8 и AGP 8. При первой синхронизации Gradle скачает TileMap 0.2.0 из Maven Central. Папку `examples/` можно скопировать целиком. Локальные карты уже внутри.

[Отдельный проект KMP](examples/kmp/) · [Примеры по задачам](docs/examples.md) · [Desktop JVM](desktop-only/README.md)

## Сборка

Для разработки самой библиотеки нужны JDK 21 и [компоненты SDK из CI](.github/workflows/verify.yml). Локальная публикация, проверка API и тестовые проекты описаны в [руководстве для участников](CONTRIBUTING.md). [Ограничения](docs/compatibility.md).

[MIT](LICENSE) · [Сторонний код под Apache-2.0](NOTICE) · [Для участников](CONTRIBUTING.md) · [Встроенный MapComposeMP](ENGINE.md) · [Компоненты](android-only/notices/README.md) · [Зависимости](docs/dependencies.csv)
