# Как настроить TileMap под экран

Обычному Android-приложению нужны Jetpack Compose и [модуль tilemap](../README.md). Для URL и дискового HTTP-кэша добавьте tilemap-ktor. Код примеров использует `import dev.tilemap.*`. Модуль приложения может оставаться обычным Android-модулем. Исходники движка, MapComposeMP и плагин Multiplatform ему подключать не требуется.

## OSM

Для стандартных тайлов достаточно `OsmMap()` из модуля `tilemap-ktor`. Первый экран показывает мир. Один `center` задаёт начальную позицию с уровнем 12, один `zoom` отсчитывается от (0, 0). Если есть `state`, начальную позицию задаёт он. Чтобы двигать уже открытую карту, вызовите `state.moveTo` или `state.animateTo` после готовности карты.

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.*

data class Place(val id: String, val name: String, val point: GeoPoint)

@Composable
fun Places(places: List<Place>, select: (Place) -> Unit) {
    val state = rememberTileMapState(GeoPoint(55.7550, 37.6230), 15.0)
    val groups = rememberMarkerClusters(
        state = state, items = places, key = { it.id }, position = { it.point },
        contentDescription = { it.name }, onItemClick = select
    )
    OsmMap(state = state) {
        clusteredMarkers(groups, clusterDescription = { "Мест в группе — ${it.items.size}" })
    }
}
~~~

Нажатие на группу приближает её. Для совпадающих точек или при предельном масштабе открывается список. Для одиночной метки вызывается `select`. Выбор можно хранить на экране в `rememberSaveable` по идентификатору. Пример своей иконки — `clusteredMarkers(groups) { place -> MyPin(place) }`.

- `rememberOsmTileSource()` создаёт только источник. При использовании с `TileMap` разместите `OsmAttribution()` поверх карты. `OsmMap` добавляет эту подпись сам. Слот `attribution` позволяет заменить её своей кликабельной подписью.
- `OsmMap(tileSource = source)` использует переданный источник. Настройки встроенного HTTP-загрузчика тогда не применяются. При смене провайдера укажите соответствующие ему подписи и условия. Если подложки имеют совместимые координаты Web Mercator, передайте один `state`, чтобы сохранить положение. Уровень ограничивается доступным диапазоном.
- Для стандартного сервера используются уровни 0..19 и 256 px. На Android автоматический User-Agent содержит имя пакета. На Desktop укажите `userAgent` явно, если приложение запускается через общий лаунчер. В Compose Preview загрузка стандартных тайлов отключена.
- По умолчанию используется общий дисковый HTTP-кэш 64 МиБ с пространством имён `osm`. Он учитывает HTTP-заголовки, включая сроки хранения. Для своего каталога передайте `diskCache = TileDiskCache(...)`. Для приватных запросов используйте `rememberUrlTileSource` с заголовками без дискового кэша. Не помещайте секреты в URL.
- [Политика сервера OpenStreetMap](https://operations.osmfoundation.org/policies/tiles/) разрешает обычный интерактивный просмотр. Сохраняйте видимую атрибуцию и не используйте публичный сервер для предварительной загрузки регионов.

## Независимые растровые слои

Внутри `TileMap` или `OsmMap` добавьте `tileOverlay("zones", zones, opacity = 0.6f)`. Подойдёт любой `TileSource` с той же системой координат и границами тайлов. Для улиц, пробок и зон подготовьте тайлы с прозрачным фоном. Линии и Compose-маркеры останутся выше растров. Для выбора отдельной улицы нужны её координаты и кликабельная `polyline`.

~~~kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tilemap.*

@Composable
fun ZoneMap(base: TileSource<GeoPoint>, zones: TileSource<GeoPoint>, showZones: Boolean) {
    val layer = rememberTileOverlayState()
    Box {
        TileMap(tileSource = base) {
            tileOverlay("zones", zones, opacity = 0.6f, visible = showZones, state = layer)
        }
        if (showZones && layer.loadState.failed > 0) {
            BasicText("Повторить загрузку зон", Modifier.clickable { layer.retryFailedTiles() }.padding(16.dp))
        }
    }
}
~~~

- `TileMapState.loadState`, `tileError`, `retryFailedTiles()` и `reloadTiles()` относятся к основе. Для каждого верхнего слоя есть собственное необязательное состояние и `onTileError`. Отсутствующий тайл увеличивает `missing`. Сбой увеличивает `failed`. По умолчанию в обоих случаях видна нижняя карта. Передать свои картинки можно через `placeholders`.
- Стабильный `id` уникален среди объектов карты. Больший `zIndex` поднимает растр над другими растрами. При равенстве выше последний. Прозрачность и порядок можно менять без перезагрузки. При `opacity = 0f` загрузка продолжается. Для отмены укажите `visible = false` или уберите вызов.
- Основа задаёт масштаб. На XYZ допустимы разные диапазоны и размеры изображений, например 256 и 512 пикселей. За пределами диапазона слоя запросов к нему нет. Для планов помещений нужны совпадающие границы тайлов на одном уровне и общий идентификатор пространства.
- Лимит `TileLoading.parallelism` общий. При значении 1 верхние слои ждут завершения текущей загрузки основы. При повторе основы уже начатый запрос видимой накладки завершается первым. При большем лимите как минимум одно место остаётся для основы. Если все места заняты основой, накладки ждут освобождения. Менять камеру для повтора не нужно.
- Верхний слой хранит только текущие видимые изображения. Для повторного использования при возврате подключите кэш источника. При изменении данных меняйте `revision`. Разделяйте кэши разных наборов, самостоятельно показывайте атрибуцию каждого поставщика. `OsmMap` по умолчанию выводит атрибуцию OSM.

## Выборочный повтор

У сетевых источников из `tilemap-ktor` по умолчанию есть одна дополнительная попытка при временной ошибке. Если HTTP/1-соединение перестало отвечать после простоя и оборвалось до получения заголовков, библиотека освобождает остальные простаивающие соединения этого клиента. Следующая разрешённая попытка может открыть новое соединение. Дисковый кэш сохраняется. HTTP 429 автоматически не повторяется.

Сохранённый тайл может потребовать проверки у сервера уже при следующем запуске. Например, при `Age: 900` и `Cache-Control: max-age=600` ответ уже устарел. Без сети карта в этом случае может отобразиться частично. Для гарантированного доступа без сети используйте локальный источник, например `tilemap-mbtiles`.

### Как помочь пользователю вернуться к карте

| Что видно в состоянии | Что показать |
| --- | --- |
| `failed > 0`, временная ошибка сети или таймаут | Предложите проверить соединение и повторить загрузку. `TileErrorBanner(state)` уже выбирает только видимые временные ошибки и повреждённые изображения. |
| HTTP 429 | Предложите повторить позже. Учитывается пауза `Retry-After`. Не запускайте цикл повторов при изменении состояния. |
| HTTP 401 или 403, постоянная ошибка подключения | Предложите проверить доступ или сменить источник. Не предлагайте отключить проверку TLS. |
| `pending == 0`, `missing > 0`, `failed == 0` | При HTTP 204 и 404 источник сообщает об отсутствии данных. Предложите отдалить карту, сменить источник или перейти в известную область. |
| Есть и ошибки, и пропуски | Сначала предложите повтор для ошибок. После восстановления пересчитайте подсказку по текущим видимым тайлам. |

Для полностью пустой области проверьте `visible > 0 && missing == visible`. Изображение предыдущего масштаба ещё может быть видно. Состояние `Incomplete` означает завершение загрузки с пропусками или ошибками. Бесконечный индикатор здесь будет вводить в заблуждение. `tileError` хранит последнее сообщение слоя и не определяет наличие интернета.

Разместите подсказку поверх карты, чтобы её появление не меняло размер видимой области. См. [пример с OSM](../examples/quick-start/src/main/kotlin/example/MainActivity.kt) и [отдельные действия для слоёв](../examples/tile-sources/src/main/kotlin/dev/tilemap/sources/Controls.kt).

При `TileHttpOptions(maxRetries = 0)` ошибка первого запроса останется видна в состоянии. Этот режим подходит, если за все повторы отвечает приложение. Для обычного просмотра можно оставить настройки по умолчанию.

Привяжите кнопку к `state.loadState.failed > 0`. При нажатии выберите один из вариантов. Вызов выполняется в UI-потоке. Для основы дождитесь `state.isReady`. У отключённой накладки вызов ничего не делает.

~~~kotlin
state.retryFailedTiles()                          // Все видимые ошибки основы
state.retryFailedTiles { it.retryable }           // Только временные по оценке источника
state.retryFailedTiles { it.tile == address }     // Один абсолютный TileId
layer.retryFailedTiles { it.kind == TileErrorKind.INVALID_IMAGE } // Только эта накладка
~~~

Когда пользователь может уйти с карты до завершения обработки нажатия, вызовите `state.tryRetryFailedTiles { it.retryable }` или `layer.tryRetryFailedTiles { it.retryable }` на UI-потоке. До готовности возвращается `false`. Значение `true` означает, что команда принята, даже если ни один адрес не подошёл. Результат отслеживайте по `loadState`.

Карта берёт ошибки из видимых ячеек текущего слоя. Вызов даёт одну попытку для каждой выбранной ячейки. При повторной ошибке пользователь может повторить действие. Готовые картинки остаются на месте. Ячейки без данных (`null`) и запросы в работе пропускаются. `reloadTiles()` по-прежнему обновляет весь слой с учётом политики кэша.

`tileError` хранит последнее сообщение. Его можно скрыть через `dismissTileError()` без потери возможности повтора. События `onTileError` могут объединяться и приходить раньше обновления кадра. Не запускайте повтор из каждого такого события, иначе постоянная ошибка может создать цикл.

После отказа декодера `TileMemoryCache` удалит только ту запись, которая вернула повреждённые байты. Поздний отказ не затронет новую запись того же ключа. При `CacheOnly` повтор после удаления даст `missing`, если запись никто не пополнил. Сеть при этом не вызывается. Прямой вызов `source.load(id)` не декодирует изображение. Внешний `TileCache` и дисковый HTTP-кэш управляют своими записями самостоятельно.

### Ошибки своего источника

При работе с собственным хранилищем можно отделить отсутствие данных от временной и постоянной ошибки. В примере `getImage` возвращает байты или `null`, а `TemporarilyUnavailable` — конкретное исключение вашего хранилища.

~~~kotlin
val source = tileSourceFromResult("floor", space, revision) { tile ->
    try {
        val bytes = getImage(tile)
        if (bytes == null) TileLoadResult.Missing else TileLoadResult.Image(bytes)
    } catch (e: TemporarilyUnavailable) {
        TileLoadResult.Failure(TileErrorKind.PROVIDER, retryable = true)
    }
}
~~~

Для прежнего `TileSource` можно выбросить `TileLoadException(failure)`. При прямом вызове `source.load` явная ошибка также приходит как исключение. Отмена корутины должна распространяться дальше. В UI передаются только категория, HTTP-статус и рекомендация по повтору.

Чтобы собственный кэш мог удалить испорченную запись, в `get` или `put` зарегистрируйте `onTileDecodeFailure(bytes) { removeIfCurrent(key, generation) }`. Реализуйте удаление с проверкой версии под той же блокировкой, что и запись. Передайте именно тот массив, который вернётся декодеру. Вне запроса карты регистрация ничего не делает.

### Действия с доступными подписями

Внутри `TileMap` с географическими координатами можно передать обработчик и описание вместе. `MapAction` отдаёт позицию маркера или координату нажатия на фигуру. При активации фигуры через сервис доступности используется точка, представляющая фигуру. `MapItemAction` передаёт исходную модель.

~~~kotlin
marker("office", center, action = MapAction("Офис") { point -> showOffice(point) })
circle("delivery", center, 850.0, action = MapAction("Зона доставки") { showTerms() },
    appearance = ShapeStyle(zIndex = 1f))
markers(places, key = { "place/${it.id}" }, position = { it.point },
    action = MapItemAction({ it.name }) { selected = it })
~~~

Задавайте уникальные ID для всех объектов карты. Для `onClick` укажите понятную подпись через `contentDescription`. При пропуске или пустой строке карта назовёт объект по типу и номеру. ID в эту подпись не попадает.

## 1. Состояние и фон отдельного тайла

Для минимального экрана достаточно `TileMap(source)`. Чтобы наблюдать за картой, передайте состояние. Разместите управление рядом с картой в одном Box.

~~~kotlin
@Composable
fun CityMap(source: TileSource<GeoPoint>, start: GeoPoint, tile: Painter) {
    val state = rememberTileMapState(start, 14.0)
    Box(Modifier.fillMaxSize()) {
        TileMap(source, state = state, placeholders = TilePlaceholders(tile))
        TileMapControls(state, scale = { MapScaleBar(state) })
    }
}
~~~

В Android можно передать `painterResource(R.drawable.tile_wait)`. Один Painter используется для всех трёх случаев. Для разных картинок передайте `TilePlaceholders(loading = wait, missing = empty, error = broken)`. Явное null оставит соответствующее место прозрачным. Без настроек сохраняется фон карты. Картинка рисуется под тайлами и не заслоняет полезные фрагменты предыдущего масштаба. В кэш она не попадает.

| Что требуется узнать | Свойство |
|---|---|
| Можно ли двигать камеру | state.isReady |
| Перестало ли меняться окно | state.isViewportSettled |
| Есть ли видимые изображения | state.loadState.hasImage |
| Сколько позиций ожидают ответа | state.loadState.pending |
| Все ли картинки текущего уровня готовы | state.loadState.phase == TileLoadPhase.Complete |
| Какая последняя ошибка | state.tileError |

`state.loadState` наблюдается из Compose и через `snapshotFlow { state.loadState }`. При частых обновлениях читайте его в дочернем composable индикатора. Снимок отражает последний опубликованный список тайлов для отображения. Он не гарантирует, что экран уже обновился или закончилась анимация прозрачности.

- Preparing означает, что видимое окно ещё не определено. Loading означает ожидание первой полезной картинки. Partial означает наличие изображения и оставшихся запросов.
- В Complete готовы все текущие позиции. В Incomplete ожидание закончилось с пропусками или ошибками. Доля progress учитывает все завершённые позиции. Значение 1 возможно в обоих случаях.
- visible = loaded + missing + failed + pending. Отдельный fallback считает позиции без готового тайла текущего уровня, хотя бы частично перекрытые временной картинкой. Прибавлять его к visible нельзя.
- null от источника означает штатный пропуск. Пустые байты и отказ декодера дают INVALID_IMAGE. При замене источника или reloadTiles() поздние результаты предыдущего слоя отбрасываются. Для журналирования используйте onTileError.

## 2. Кластеризация

При изменении статуса или координат передайте новый снимок списка с теми же ключами. Пока пересчитываются группы, предыдущие значки остаются на карте. По нажатию обработчик получает актуальную модель по ID. Если точку удалили, старое нажатие игнорируется. Пустой список сразу очищает группы. Пока участники открытой группы и их позиции совпадают, [список выбора](#выбор-совпадающих-маркеров) сохраняется и обновляет названия. Для независимых контекстов доступа используйте отдельную область `key(accessEpoch)`.

[Попробовать выбор места, обновление статуса и переключение этажа](../examples/place-picker/README.md) · Результаты проверки

~~~kotlin
data class Place(val id: String, val name: String, val point: GeoPoint)

@Composable
fun PlacesMap(source: TileSource<GeoPoint>, start: GeoPoint,
              places: List<Place>, select: (Place) -> Unit) {
    val state = rememberTileMapState(start, 12.0)
    val groups = rememberMarkerClusters(
        state, places, Place::id, Place::point,
        contentDescription = Place::name, onItemClick = select
    )
    TileMap(source, state = state) {
        clusteredMarkers(groups, clusterDescription = { "Мест в группе — ${it.items.size}" })
    }
}
~~~

Обычные markers по умолчанию рисуют все точки по отдельности. Для clusteredMarkers по умолчанию действует `ClusterOptions(radius = 48.dp, minSize = 2, disableAtZoom = null, enabled = true)`. Передайте options в rememberMarkerClusters. Например, disableAtZoom = 16 показывает точки по отдельности начиная с уровня 16. Плотность пикселей устройства учитывается. Эти правила работают для любого источника тайлов, в том числе локального.

Используйте неизменяемый список или SnapshotStateList и уникальные стабильные ключи. Проекция и группировка выполняются на Dispatchers.Default. Функции key и position и собственная проекция должны допускать вызов из фонового потока. Точки сортируются по ключу, затем каждой подбирается ближайшая исходная точка группы в пределах радиуса на целом уровне масштаба. Обычный сдвиг карты группы не меняет. На другом уровне или при изменении параметров расчёт запускается заново.

Нажатие старается вместить границы группы в доступное окно с учётом отступов. Если места для увеличения мало, карта приближает центр на один уровень. При совпадающих координатах или предельном масштабе открывается список. Свой onClusterClick заменяет оба действия. Значки меняются через clusterContent и itemContent. Для нескольких наборов на карте задайте каждому свой prefix.

Для больших наборов автоматически включается [виртуализация меток](virtualization.md). Для крупной иконки настройте запас за экраном. Состояние, которое должно пережить выход метки из окна, храните по ключу на уровне экрана.

## Выбор совпадающих маркеров

Обычному экрану достаточно `onItemClick` у `rememberMarkerClusters`. Если переименовать постороннюю точку, открытый список останется на экране. При переименовании участника обновится его строка. Выбор передаёт текущий объект по ID.

| Задача | Что передать |
|---|---|
| Записать событие и сохранить стандартное приближение или выбор | `interaction = ClusterInteraction(onTap = { group -> println(group.items.size) })` |
| Заменить только диалог | `interaction = ClusterInteraction(chooser = { choice -> MyChooser(choice) })` |
| Полностью взять нажатие на группу под свой контроль | `onClusterClick`. Если есть `onTap`, он сработает перед ним |
| Отобразить список без выбора | Не задавать `onItemClick`. Тогда `choice.onSelect` равен `null` |
| Сбросить группы и выбор при смене набора с теми же ID | Изменить `ClusterInteraction.dataKey`. Этот ключ должен быть стабильным при обычных обновлениях |

`chooser` вызывается в месте подготовки групп. Здесь можно открыть свой диалог или панель. Ниже — пример с явными импортами, который работает с одним модулем `tilemap`. Чтобы оставить штатное окно, уберите параметр `chooser` или вызовите `DefaultClusterChooser(choice)`.

~~~kotlin
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.tilemap.ClusterChoice
import dev.tilemap.ClusterInteraction
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileMapState
import dev.tilemap.TileSource
import dev.tilemap.clusteredMarkers
import dev.tilemap.rememberMarkerClusters

data class Station(val id: String, val title: String, val point: GeoPoint)

@Composable
fun StationMap(
    source: TileSource<GeoPoint>,
    state: TileMapState<GeoPoint>,
    stations: List<Station>,
    dataset: String,
    onGroupTap: (Int) -> Unit,
    onPick: (Station) -> Unit
) {
    val groups = rememberMarkerClusters(
        state, stations, Station::id, Station::point,
        interaction = ClusterInteraction(
            onTap = { onGroupTap(it.items.size) },
            dataKey = dataset,
            chooser = { StationChooser(it) }
        ),
        contentDescription = Station::title,
        onItemClick = onPick
    )
    TileMap(source, state = state) {
        clusteredMarkers(groups, clusterDescription = { "Станций в группе — ${it.items.size}" })
    }
}

@Composable
fun StationChooser(choice: ClusterChoice<GeoPoint, Station>) {
    Dialog(onDismissRequest = choice.onDismiss) {
        LazyColumn(Modifier.background(Color.White)) {
            items(choice.group.items, key = choice.key) { station ->
                val select = choice.onSelect
                val row = Modifier.fillMaxWidth()
                BasicText(
                    "Станция " + choice.contentDescription(station),
                    (if (select == null) row else row.clickable { select(station) }).padding(16.dp)
                )
            }
        }
    }
}
~~~

Передавайте `choice.onSelect` выбор строки. Он сам закроет окно и вызовет `onItemClick`. Для отмены вызовите `choice.onDismiss`. Действия старого окна не закроют новое. Во время фонового пересчёта первое нажатие дожидается проверки актуального состава и координат. Изменение состава группы, перенос её участника, очистка данных или смена пространства закрывают окно. Изменение масштаба сохраняет выбор, если та же группа осталась вместе.

Для смены аккаунта или прав оборачивайте **весь экран**, включая состояние карты, в `key(accessEpoch)`. `dataKey` управляет только группами этого вызова. Не используйте в качестве него версию каждого обновления или секреты.

## Круги и полигоны

Внутри `TileMap { … }` или `OsmMap { … }` можно написать `circle("nearby", center, radiusMeters = 250.0)` и `polygon("parcel", points)`. Импортируйте `dev.tilemap.circle` и `dev.tilemap.polygon`. Оба вызова входят в ядро `tilemap`. Модуль дорог для них не нужен.

| На какой карте | Как задать круг | Единицы |
|---|---|---|
| Географическая, `WebMercatorSpace` | `circle("zone", GeoPoint(55.75, 37.62), radiusMeters = 250.0)` | Метры на сфере |
| План, `PixelSpace` | `circle("hall", PixelPoint(500.0, 300.0), radiusPx = 80.0)` | Пиксели изображения при полном разрешении |

Масштаб меняет размер фигуры на экране. Толщина контура и допуск при нажатии задаются в dp и сохраняют экранный размер. `polygon` работает и с собственными реализациями `MapSpace<P>`.

При перемещении карты без изменения масштаба библиотека повторно использует контуры видимых полигонов. Для этого достаточно обычного вызова `polygon`. Нажатия проверяются по исходным координатам. Во время движения сглаживание границ может отличаться, особенно на старых устройствах. Когда `isViewportSettled` становится `true`, контуры строятся заново для точного положения камеры. Ограничения кэша и замеры.

### Зона доставки с исключёнными дворами

Здесь первым рисуется район с вырезами, а поверх него круг. У каждого обработчика есть координата нажатия. Передайте в `onPick` обновление вашего состояния. Оба обработчика вызываются только после подтверждения одиночного нажатия при стандартных настройках.

~~~kotlin
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileMapState
import dev.tilemap.TileSource
import dev.tilemap.circle
import dev.tilemap.polygon

@Composable
fun DeliveryMap(
    source: TileSource<GeoPoint>,
    state: TileMapState<GeoPoint>,
    store: GeoPoint,
    boundary: List<GeoPoint>,
    courtyards: List<List<GeoPoint>> = emptyList(),
    onPick: (String, GeoPoint) -> Unit
) {
    TileMap(source, state = state) {
        polygon(
            id = "district",
            points = boundary,
            holes = courtyards,
            fillColor = Color(0x33448AFF),
            strokeColor = Color(0xFF2456B3),
            strokeWidth = 2.dp,
            contentDescription = "Район доставки"
        ) { point -> onPick("district", point) }

        circle(
            id = "nearby",
            center = store,
            radiusMeters = 250.0,
            fillColor = Color(0x4432B574),
            strokeColor = Color(0xFF137546),
            strokeWidth = 2.dp,
            zIndex = 1f,
            contentDescription = "В пределах 250 метров от магазина"
        ) { point -> onPick("nearby", point) }
    }
}
~~~

### Настройка поведения

- Для пассивной фигуры опустите `onClick`. Тап пройдёт к следующему объекту. Кликабельная фигура без `contentDescription` получит запасную подпись из `LocalMapStrings`. Для пользователя полезнее конкретное название места. Клавиатура и сервисы доступности активируют фигуру по видимой точке внутри неё или на границе.
- По умолчанию работает вся фигура, включая прозрачную заливку. Для узкой границы задайте `hitArea = ShapeHitArea.Stroke, hitTolerance = 8.dp` с импортом `dev.tilemap.ShapeHitArea`. Вырез пропускает нажатия, кроме собственного контура и допуска. `Color.Transparent` убирает цвет заливки, `strokeWidth = 0.dp` отключает контур.
- Порядок от переднего плана к заднему — маркеры, линии и дороги, фигуры, растровые слои. Касание получает первый подходящий интерактивный объект, затем `onMapClick`. Среди фигур выше больший `zIndex`, при равенстве выше последняя объявленная фигура. У всех объектов карты должны быть уникальные ID.
- Для подсветки используйте `state.pendingShapeId`. В режиме `TileTapMode.ImmediateOnLines` ускоряются только линии, а `TileTapMode.Immediate` отключает ожидание двойного нажатия для всей карты. Перемещение фигуры, удаление или перекрытие другим интерактивным объектом отменяет ожидающий выбор. Изменение цвета сохраняет его.
- Вершины передавайте в порядке обхода. Замыкание автоматическое. До трёх разных вершин внешний контур скрыт. Для обновления передайте новый список или используйте `SnapshotStateList`. Вырезы задавайте простыми непересекающимися кольцами строго внутри внешнего контура. Заливка использует правило чётности. Самопересечения и вложенность программа не исправляет.

Граница географического круга строится на сфере радиусом 6 378 137 м. Количество сегментов меняется с масштабом от 32 до 4096. Это визуализация для карты. Для точных геодезических расчётов передавайте рассчитанный контур через `polygon`. Центр должен находиться в диапазоне Web Mercator (примерно ±85,05113°), круг не должен достигать полюса. Край мира обрезает круг. Многоугольник со стороной через антимеридиан нужно предварительно разделить по ±180°. Стороны прямые в проекции карты.



## Нажатия и предварительная подсветка

Параметр `behavior` одинаков для `TileMap` и `OsmMap`. Для обычных кликабельных линий хватает ядра. Дополнительный модуль нужен только для коллекций [дорог](roads.md). Укажите режим на конкретной карте или передайте `behavior` через `TileMapTheme`.

~~~kotlin
TileMap(
    tileSource = source,
    state = state,
    behavior = TileMapBehavior(tapMode = TileTapMode.ImmediateOnLines),
    onMapClick = { selected = null }
) {
    polyline("route", path) { selected = "route" }
}
~~~

| Режим | Нажатие на кликабельную линию | Нажатие на фон | Масштабирование двойным тапом |
|---|---|---|---|
| `Confirmed` по умолчанию | После подтверждения | После подтверждения | Везде |
| `ImmediateOnLines` | При отпускании пальца | После подтверждения | Если первое касание на фоне |
| `Immediate` | При отпускании пальца | При отпускании пальца | Выключено |

При `zoomEnabled = false` ожидание отсутствует во всех режимах. При `Immediate` два быстрых нажатия могут вызвать два действия. Этот режим также отключает масштабирование перемещением пальца после двойного тапа. Щипок, колесо мыши и перемещение карты управляются независимо. Маркеры сохраняют приоритет и сразу вызывают свой обработчик. Пассивная линия не перехватывает нажатие.

### Своя подсветка

При ожидании подтверждения появляется кольцо в точке отпускания пальца. `state.pendingTap` доступно в Compose и `snapshotFlow`. У предварительного нажатия есть координата `position` и ID линии `lineId` (для фона равен `null`). Пока ожидается подтверждение, приложение может менять цвет объекта. Навигацию, открытие карточки и запись данных оставляйте в обработчике клика.

~~~kotlin
val preview = state.pendingTap?.lineId
TileMap(
    tileSource = source,
    state = state,
    behavior = TileMapBehavior(showTapFeedback = false)
) {
    polyline("route", path, color = if (preview == "route") Color.Red else Color.Blue) {
        openRoute(it)
    }
}
~~~

`showTapFeedback = false` скрывает кольцо, состояние остаётся доступным. В мгновенных режимах нажатия без ожидания пропускают предварительное состояние. Второе касание для масштабирования, уход с экрана, смена камеры, источника или цели отменяют неподтверждённый выбор. При удалении линии клик не переходит на лежащую под ней линию или фон. Смена обработчика у той же геометрии допустима. После подтверждения вызывается актуальный обработчик.

## 3. Карточка в списке

~~~kotlin
LazyColumn {
    item {
        TileMap(source, modifier = Modifier.fillMaxWidth().height(240.dp),
            gestureMode = TileGestureMode.TwoFinger)
    }
}
~~~

В Standard карту можно двигать одним пальцем. В TwoFinger обычный однопальцевый сдвиг остаётся у списка. Два пальца управляют картой, нажатия на метки доступны. Вариант с явной активацией подходит для небольших карточек.

~~~kotlin
val activation = rememberMapActivation("Включить карту")
Box(Modifier.height(240.dp)) {
    TileMap(source, gestureMode = activation)
    if (activation.active) {
        Button(onClick = { activation.active = false }) { Text("Вернуться к списку") }
    }
}
~~~

Здесь Button и Text — компоненты приложения. Первое нажатие активирует карту, последующие обрабатываются как обычно.

## 4. Где хранится кэш

Для локальных и сетевых источников доступны интерфейс TileCache и [ограниченный кэш в памяти](loading.md). Для HTTP можно подключить TileDiskCache в tilemap-ktor. По умолчанию запись на диск выключена. Для двух карт передавайте один и тот же экземпляр источника, полученный через shareLoads. Состояние камеры у каждой карты собственное.

~~~kotlin
@Composable
fun publicSource(url: String, userAgent: String): TileSource<GeoPoint> {
    val folder = LocalContext.current.cacheDir.absolutePath
    val disk = remember(folder) { TileDiskCache(folder, "city", maxBytes = 64L * 1024 * 1024) }
    val source = rememberUrlTileSource(url, diskCache = disk, userAgent = userAgent)
    val scope = rememberCoroutineScope()
    return remember(source, scope) { source.shareLoads(scope) }
}
~~~

- В примере LocalContext берётся из Android. На Desktop передайте каталог кэша приложения. Используйте приватный каталог и один процесс. Для одной пары namespace и revision задавайте одинаковый лимит. Разным наборам данных выделяйте отдельные имена.
- OkHttp сохраняет URL целиком, включая строку запроса, а также метаданные ответа. Этот вариант предназначен только для открытых ресурсов без ключей и персональных данных. Для закрытых наборов приложение само выбирает хранилище и момент очистки при смене аккаунта.
- Размер по умолчанию составляет 64 МиБ на пару namespace и revision. Сроки задаются правилами HTTP. Возможна проверка через ETag и 304. Не полагайтесь на HTTP-кэш как на гарантированное офлайн-хранилище. Ограничение размера относится к конкретному каталогу, устаревшие ревизии очищайте через `disk.clear(revision)` после остановки записи. По умолчанию revision равна "1".
- Повторная загрузка карты не очищает HTTP-кэш. Приложение отвечает за соблюдение политики своего поставщика. В tesmcomposemap сохранены отдельные ограничения и семидневное хранение для стандартных тайлов OSM. Не подключайте поверх этой схемы второй недифференцированный кэш.
- shareLoads объединяет одновременные чтения одного адреса. При отмене одного подписчика остальные продолжают получать результат. После ухода последнего подписчика передача отменяется. Объединение само по себе не сохраняет результаты. Для смены пользователя или прав создайте новый экземпляр источника и новый scope.

## 5. Управление, линии и слежение

~~~kotlin
@Composable
fun RouteMap(source: TileSource<GeoPoint>, route: List<GeoPoint>,
             start: GeoPoint, position: GeoPoint?, select: (GeoPoint) -> Unit) {
    val state = rememberTileMapState(start, 13.0)
    val follow = rememberMapFollowState()
    MapFollowEffect(state, position, follow)
    Box(Modifier.fillMaxSize()) {
        TileMap(source, state = state, onMapLongClick = select) {
            polyline("route", route, hitTolerance = 12.dp, onClick = select)
        }
        TileMapControls(
            state,
            zoom = { MapZoomButtons(state, zoomInLabel = "Приблизить", zoomOutLabel = "Отдалить") },
            center = { MapFollowButton(follow, label = "Возобновить слежение") },
            scale = { MapScaleBar(state) },
            status = { MapLoadIndicator(state.loadState) }
        )
    }
}
~~~

Для постоянной кнопки возврата используйте MapCenterButton. Для атрибуции провайдера заполните слот attribution через MapAttribution с нужным текстом и ссылкой. Для ошибки можно вывести TileErrorBanner и заменить onRetry. Штатная кнопка повтора охватывает видимые ошибки с `retryable = true` и повреждённые изображения (`INVALID_IMAGE`). Пустой слот скрывает элемент. Все компоненты можно размещать самостоятельно, библиотека не требует Material. Масштаб в метрах приблизительный, вычисляется для широты центра Web Mercator. Для PixelSpace он скрыт.

Кликабельная метка имеет приоритет над линией. Среди интерактивных линий учитываются zIndex и расстояние до сегмента с допуском от внешнего края штриха. Обработчик получает координату нажатия. Если ничего не выбрано, вызывается onMapClick. Для обычного отображения вызовите polyline без onClick.

Приложение решает, как получать позицию и отбрасывать устаревшие измерения. null прекращает перемещения до прихода координаты. Новое значение заменяет предыдущую цель. Ручной жест ставит слежение на паузу, программное перемещение само по себе его не отключает. Доступны follow.pause(), follow.resume(), animated = false и pauseOnGesture = false. Состояние включения в rememberMapFollowState сохраняется при пересоздании экрана. Для собственных реакций на ручное управление есть onGestureStart.

### Размер штатных элементов

Для изменения размера используйте Modifier. Обычные вызовы без него, цвет из TileMapTheme и возможность целиком заменить значок остаются доступными.

~~~kotlin
Box(Modifier.fillMaxSize()) {
    TileMap(source, state = state) {
        marker("start", point) {
            DefaultMapMarker(modifier = Modifier.size(24.dp, 30.dp))
        }
    }
    MapCenterButton(
        state, point,
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp),
        label = "К началу маршрута"
    )
}
~~~

У булавки опорная точка по умолчанию в середине нижней границы. Для крупных значков настройте [запас видимости](virtualization.md). Для переноса кнопки на другой край карты достаточно поменять align.
