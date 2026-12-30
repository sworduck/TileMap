# TileMap для своего проекта

Сборка `0.1.0-SNAPSHOT` с готовой картой OpenStreetMap, поддержкой HTTP/1.0 и восстановлением HTTP/1.1 после простоя. У сетевых источников по умолчанию разрешён один повтор временной ошибки. При `TileHttpOptions(maxRetries = 0)` повтором управляет приложение. В архиве есть Android AAR, модули для общего кода и JVM, Maven-метаданные и исходники с английским KDoc. Внешние зависимости при первом запуске скачает Gradle.

Для обычного приложения с Compose достаточно Android-проекта с Kotlin, minSdk 24 и compileSdk 36. Плагин Kotlin Multiplatform не требуется. Проверены JDK 21, Gradle 8.14.9, AGP 8.13.2, плагины Kotlin и Compose 2.4.21 и язык Kotlin 2.3. Для языка 2.4 сверяйте [совместимость R8](https://developer.android.com/studio/build/kotlin-d8-r8-versions).

## 1. Подключение

Скопируйте папку `repository` рядом с корневым `settings.gradle.kts`. В существующий блок `dependencyResolutionManagement.repositories` этого файла добавьте запись, сохранив `google()` и `mavenCentral()`.

~~~kotlin
exclusiveContent {
    forRepository { maven { url = uri("repository") } }
    filter { includeGroup("dev.tilemap") }
}
~~~

В обычном Compose-проекте добавьте в `dependencies` файла `app/build.gradle.kts` одну строку.

~~~kotlin
implementation("dev.tilemap:tilemap-ktor:0.1.0-SNAPSHOT")
~~~

Для локальных данных и собственного HTTP-клиента достаточно `implementation("dev.tilemap:tilemap:0.1.0-SNAPSHOT")`. Этот вариант не добавляет Ktor и OkHttp. Сетевой модуль уже включает ядро и разрешение INTERNET.

В KMP ту же зависимость укажите в общем модуле в `kotlin.sourceSets.commonMain.dependencies`. Проверены Android и JVM. Минимальная версия Android — API 24. Библиотеки собраны с compileSdk 36. Приложение с minSdk 26 подходит без отдельной версии. При compileSdk 36 или 36.1 проверьте требования остальных зависимостей. В тесте использованы AndroidX Core 1.18.0 и Compose Foundation 1.11.4. Core 1.20.0 требует compileSdk 37. Плагин Multiplatform для обычного Android-приложения не нужен.

Нажмите Sync Project with Gradle Files. Если вы уже подключали предыдущий SNAPSHOT с теми же координатами, обновите папку `repository` и при необходимости выполните `.\gradlew.bat --refresh-dependencies :app:assembleDebug`.

### Моё местоположение

Если координаты уже приходят в приложение, достаточно `userLocation(fix)` из ядра. Для получения координат на Android добавьте `implementation("dev.tilemap:tilemap-location:0.1.0-SNAPSHOT")` в Android-приложение или `androidMain`. Разрешения геолокации объявляет и запрашивает само приложение. [Инструкция и пример с обработкой отказа](user-location.md).

### Офлайн-карты MBTiles на Android

Для локального растрового архива в обычном Compose-проекте достаточно одной зависимости в `app/build.gradle.kts`.

~~~kotlin
implementation("dev.tilemap:tilemap-mbtiles:0.1.0-SNAPSHOT")
~~~

Ядро подключается транзитивно. Скопируйте [OfflineMap.kt](../consumer-tests/mbtiles/OfflineMap.kt) в Android-модуль и замените `package example` на свой пакет. Передайте существующий локальный `File`, содержимое загрузки и обработчик ошибки. Исходный файл остаётся доступен на чтение весь срок работы карты. Для документа `content://` заранее импортируйте его в каталог приложения.

В KMP зависимость на адаптер объявляется в Android-приложении или `androidMain`. В `commonMain` достаточно `dev.tilemap:tilemap:0.1.0-SNAPSHOT`. Передайте готовый `TileSource<GeoPoint>` в общий экран. [Порядок строк, ограничения и смена файла](mbtiles.md).

### Видимость объектов

В `ZoomMap.kt` два блока `visibleAtZoom` заменяют объекты на уровне 14. Для дорог в `ZoomRoads.kt` передайте каждой улице свой минимальный масштаб. При использовании `rememberZoomVisibility` можно пропустить и подготовку невидимых данных до вызова `TileMap`. Верхняя граница диапазона исключена.

### Необязательный модуль дорог

Для создания и правки линий и полигонов подключите `implementation("dev.tilemap:tilemap-editor:0.1.0-SNAPSHOT")` в Android или в `commonMain.dependencies` проекта KMP. Импортируйте `dev.tilemap.editor.*`. Ядро подключится транзитивно. Простой экран и ручное управление моделью входят в один [опциональный модуль](../examples/geometry-editor/API.md). В архиве есть `SimpleScreen.kt` и `CustomTrack.kt`. Для простого экрана скопируйте `editor-city` в `app/src/main/assets/editor-city` и вызовите `SimpleScreen(openParcel = false) { path -> assets.open("editor-city/$path").use { it.readBytes() } }` в Android Activity с Compose.

Для коллекций линий с отбором по области экрана, общим Canvas и пространственным поиском при нажатии подключите `implementation("dev.tilemap:tilemap-roads:0.1.0-SNAPSHOT")`. Модуль подтянет ядро и работает без сетевого клиента. Если нужен `OsmMap`, оставьте и `tilemap-ktor`. Обычные линии `polyline` доступны в ядре без этих модулей. В `RoadScreen.kt` показаны 5 000 участков на локальной карте. Для сравнения есть переключатели кэша сдвига, группировки и упрощения фиолетового трека. Для длинных линий без обработчика нажатия можно передать в `rememberRoads` параметр `simplification = RoadSimplification()` из `dev.tilemap.roads`. В таком режиме полная геометрия возвращается после остановки камеры. Для плотной сети можно добавить в `rememberRoads` параметр `panCache = RoadPanCache()` из `dev.tilemap.roads`. По умолчанию кэш включается от 5 000 отобранных дорог и ограничивает буфер изображения 16 МиБ на слой. В локальном примере выберите «Меню» → «Весь город», затем «Меню» → «Настройки» → «Кэш сдвига». Режим «авто 8–48 dp» использует `RoadPanCache(minRoads = 2_000, minPadding = 8.dp)`. Он уменьшает запас до допустимого размера при нехватке места. Проверяйте его сдвигом при постоянном масштабе. Параметр `grouping = RoadGrouping()` дополнительно включает группировку при масштабировании и во время подготовки изображения. По умолчанию участки рисуются отдельно. Обновляйте локальные артефакты ядра и модуля дорог из одного архива. Вызовите `MapScreen { path -> assets.open("city/$path").use { it.readBytes() } }` из Android Activity после копирования папки `city` в `app/src/main/assets`.

## 2. OpenStreetMap без ключа

Для сетевого модуля введите `import dev.tilemap.OsmMap` и вызовите `OsmMap()` внутри `setContent`. Можно скопировать `QuickStart.kt` и выбрать `WorldMap()` или `MoscowMap()`. В архиве есть отдельные файлы для каждого сценария. Поместите нужные файлы в исходники Android-приложения или в `shared/src/commonMain/kotlin` для KMP. По умолчанию они используют пакет `example.readme`.

| Файл | Что вызвать |
|---|---|
| `QuickStart.kt` | `MoscowMap()` или `WorldMap()` |
| `PlacesMap.kt` | `PlacesMap(places)` принимает список `PlacePin` и показывает название выбранного места |
| `MovePinMap.kt` | `MovePinMap(source, initial)` показывает перенос маркера. Для своего источника достаточно модуля `tilemap`. Подробности и привязка к сетке в [draggable-markers.md](draggable-markers.md). |
| `PickLocationMap.kt` | `PickLocationMap(source, onSelect)` выбирает координату с помощью [неподвижного прицела](location-picker.md). |
| `StopsMap.kt` | `StopsMap(stops, onSelect)` группирует список `Stop` и возвращает выбранный объект |
| `StationMap.kt` | `StationMap` наблюдает нажатия на группу, сохраняет приближение и заменяет окно выбора совпадающих точек |
| `DeliveryMap.kt` | `DeliveryMap` показывает кликабельную зону в метрах и полигон с вырезами на географической карте |
| `RouteMap.kt` | `RouteMap(points, onRouteClick)` вписывает путь из `GeoPoint` и передаёт координату нажатия |
| `LayersMap.kt` | `LayersMap(baseUrl, zonesUrl, onIdle, credits)` показывает две растровые подложки с подписями поставщиков |

В `Places.kt` оставлен пример группировки для модели `Place`, в `RoadMap.kt` — набор кликабельных линий.

Атрибуция, User-Agent и дисковый HTTP-кэш уже подключены. Для ручной настройки используйте `OsmMap(state = state, tileSource = source)`. При замене провайдера настройте и слот `attribution`. Соблюдайте [правила OSM](https://operations.osmfoundation.org/policies/tiles/).

### Камера и ошибки слоёв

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

### Общие настройки и подписи

Для нескольких экранов можно один раз задать настройки в `TileMapTheme`. Пример для Android с `tilemap-ktor`, импортами `dev.tilemap.*` и `androidx.compose.runtime.remember` внутри функции `@Composable`.

```kotlin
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
```

Явный аргумент карты имеет приоритет. Например, `OsmMap(gestureMode = TileGestureMode.Standard)` сохраняет общую очередь загрузки и возвращает обычные жесты. Чтобы изменить одно поле для группы экранов, используйте `TileMapDefaults.settings.copy(…)`. Для собственных заглушек используйте `placeholders`, чтобы отключить унаследованные, передайте `placeholders = null`.

Стандартные строки на английском. Переопределяйте нужные подписи и сообщения в `MapStrings`. При смене языка передавайте новый объект. Встроенные элементы также читают `LocalMapStrings`. Тексты редактора настраиваются через `LocalEditorStrings`. Укажите название места в `contentDescription`, если оно известно. Для кликабельных маркеров, кругов и полигонов без подписи карта подставит тип и номер. Эти подписи доступны сервисам Android, включая TalkBack.

## 3. Локальная карта без сервера

В обычном Android-проекте скопируйте папку `city` в `app/src/main/assets/`. Положите `CityMap.kt` и `CityTiles.kt` рядом с вашей Activity и укажите в обоих файлах пакет вашего приложения. Вызовите `CityMap()` из `setContent`. Пример использует локальную сетку XYZ из 21 изображения.

Для KMP положите `CityTiles.kt` в `shared/src/commonMain/kotlin`, а `CityMap.kt` с доступом к Android assets оставьте в `app/src/main/kotlin`. Обёртка передаёт в общий экран функцию чтения байтов по пути.

## 4. Свои сетевые тайлы

Внутри composable вызовите `TileMap(url = template)` из пакета `dev.tilemap`. Используйте разрешённый HTTPS-шаблон XYZ с `{z}`, `{x}` и `{y}` для тайлов 256 px. Для другого диапазона уровней и заголовков есть `rememberUrlTileSource`. В сетевой сборке с прямой зависимостью приложения на OkHttp 4.12.0 Gradle выбрал okhttp-android 5.3.2 во время выполнения.

В локальной сборке `tilemap-ktor` используется Ktor 3.5.4. В обычном проекте с `compileSdk = 36` достаточно подключить сетевой модуль. Собственный клиент приложения остаётся независимым. Если в проекте закреплена строго определённая версия OkHttp, проверьте итоговый граф через `./gradlew :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency okhttp`. Обновление до Ktor 3.6.3 подтягивает `okhttp-android` 5.5.1 с минимальным compileSdk 37. Для ветки с поддержкой SDK 36 это обновление отложено.
