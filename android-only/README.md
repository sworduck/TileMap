# TileMap XYZ · пример для Android Studio

В готовом архиве Android Studio зависимости TileMap уже находятся в `repository`. При клонировании исходного репозитория сначала выполните в его корне `.\gradlew.bat "-Dmaven.repo.local=$pwd/android-only/repository" :tilemap:publishToMavenLocal :tilemap-ktor:publishToMavenLocal :tilemap-roads:publishToMavenLocal :tilemap-mbtiles:publishToMavenLocal`. После успешной сборки из исходников выполните в корне `python -B tools/pin_local.py` для сверки локальных артефактов в примерах. В готовом архиве этот шаг уже выполнен.

Откройте каталог с этим README через **File → Open**, дождитесь синхронизации Gradle и выберите **network** для сетевой карты или **app** для локальной. Это отдельный проект Android с Jetpack Compose. Плагины Kotlin Multiplatform и Compose Multiplatform приложению не нужны.

Пример использует JDK 21, Gradle 9.9.4, Android Gradle Plugin 9.2.1 со встроенным Kotlin, Compose Compiler 2.4.21 и Android SDK 37. Минимальная версия Android — API 24. Задайте Gradle JDK 21 в настройках Android Studio и установите SDK Platform 37. Для первой синхронизации нужен доступ к Google Maven и Maven Central.

## Испытания на телефоне

[Порядок запуска, нагрузочные режимы и матрица](device/README.md) включают отдельные проверки обоих приложений из Maven. Для локальной серии достаточно одного выбранного устройства. Обращения к стенду HTTPS включаются отдельно.

## Проверка релизной сборки

Оба приложения используют R8 и сокращение ресурсов в release. Команда `.\gradlew.bat verifyRelease` собирает их, проверяет графы зависимостей и файлы `mapping.txt`. Результат находится в `app/build/outputs/apk/release` и `network/build/outputs/apk/release`. Подпись для публикации настраивает владелец приложения. Для запуска из Android Studio выберите debug. В [notices](notices/README.md) есть список зависимостей и тексты лицензий.

## Маркеры

Слой маркеров включён в обычный Android-артефакт по умолчанию. Для существующих вызовов `marker` и `markers` достаточно обновить локальную публикацию. Версия зависимости осталась `0.1.0-SNAPSHOT`. Если Gradle сохранил предыдущую сборку, обновите зависимости через `.\gradlew.bat --refresh-dependencies :app:assembleDebug`.

Для проверки откройте **app → Метки**. Указывайте стабильные ключи. Передавайте `contentDescription` для доступных меток и `onClick` для действий. Декоративные точки могут обходиться без обоих параметров. Для больших каталогов пример [ViewportSearch.kt](app/src/main/kotlin/dev/tilemap/demo/ViewportSearch.kt) отбирает данные по области карты. Содержимое каждой переданной метки остаётся в композиции даже за экраном.

## Сервер тайлов в модуле network

Запустите **network**. При старте карта читает только файлы. Введите HTTPS-шаблон своего поставщика вида `https://tiles.example.org/{z}/{x}/{y}.png` и нажмите **Открыть**. Адрес приведён для иллюстрации. Публичный сервер не подключён. Этот экран ожидает XYZ 0…18 с тайлами PNG или JPEG 256 × 256. Для проверки восстановления после ошибки нажмите **Повторить**. Кнопка **Локально** отключает сетевой источник и очищает поле.

[Код приложения](network/src/main/kotlin/dev/tilemap/networkexample/MainActivity.kt) использует `TileMap(url = url)`. В своём composable можно передать состояние, маркеры и маршруты так же, как для файлов. Перед вызовом проверяйте ввод пользователя через `isValidTileUrlTemplate`. Функция проверяет формат. Доступность и условия использования сервера проверяет приложение.

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.*

@Composable
fun OnlineMap(template: String, authorization: suspend () -> String) {
    val source = rememberUrlTileSource(
        template,
        zoomRange = 10..19,
        http = TileHttpOptions(maxRetries = 1),
        headers = { mapOf("Authorization" to authorization()) }
    )
    TileMap(tileSource = source)
}
~~~

Не вводите секреты в поле URL. Для закрытого сервера передавайте их через `headers`, как в примере. При смене пользователя или прав пересоздайте всю ветку в `key(accessEpoch)`, обновите revision и разделите кэши. Перед использованием сервиса добавьте требуемую поставщиком атрибуцию. Постоянного дискового кэша здесь нет.

## Тема, трек и круг точности

Откройте **app → Маршрут → Трек** и нажмите **Старт**. Карта останется на месте при поступлении точек. Кнопка **Показать маршрут** подберёт масштаб над панелью, **Стиль** заменит цвет, ширину пути и форму метки. Кнопки в строке можно прокручивать. **Сброс** очищает трек. [TrackDemo.kt](app/src/main/kotlin/dev/tilemap/demo/TrackDemo.kt) использует обычный Compose Canvas и локальные тестовые данные. Разрешения геолокации и интернета не нужны.

Для настройки всей ветки экранов поместите их в `TileMapTheme(style = TileMapDefaults.style.copy(lineWidth = 6.dp)) { … }`. Для одной линии достаточно `polyline("route", points, width = 6.dp)`. Стандартная ширина теперь 4 dp.

## Маршруты и фильтры в модуле app

Нажмите **Маршрут**, выберите **Кафе**, коснитесь метки или названия в списке и нажмите **Показать маршрут**. Каталог и демонстрационные пути хранятся локально. Выбор **Парки** уберёт кафе и его путь. **Склад 1** и **Склад 2** используют свои тайлы и общее положение карты. Коснитесь свободного места на плане, чтобы увидеть координаты в пикселях.

[RouteExplorer.kt](app/src/main/kotlin/dev/tilemap/demo/RouteExplorer.kt) показывает оба типа координат. В [ViewportSearch.kt](app/src/main/kotlin/dev/tilemap/demo/ViewportSearch.kt) можно заменить локальную выборку запросом в свой репозиторий. Для показа уже готового пути достаточно следующего кода с импортами из `dev.tilemap`.

~~~kotlin
TileMap(tileSource = source, state = state) {
    polyline("route", points)
}
~~~

Передавайте новый список при изменении пути. Две точки и более образуют линию. Для явного перехода посчитайте `val area = source.space.routeBounds(points)`. В корутине обработчика кнопки при `state.isReady` вызовите `area?.let { state.fitBounds(it) }`. Пустой путь даёт null.

## Что получится

На старте [MapExample](app/src/main/kotlin/dev/tilemap/androidexample/MapExample.kt) показывает интерактивную карту. Перетащите её, измените масштаб двумя пальцами и переключитесь на сетку B. При смене палитры положение сохраняется. Нажмите **Сбой загрузки**, затем **Повторить**. Повтор создаёт новое поколение слоя без движения карты. Изображения для уровней 0…2 загружаются из assets.

Кнопки **−** и **+** меняют масштаб. **Обзор** помещает всю карту над нижней панелью. Нажмите на карту и выберите **Центр**, чтобы перейти к точке. Кнопка **Жесты** отключает ручную прокрутку и масштабирование. Выбор точки и команды камеры остаются доступны.

Нажмите **Метки**. Появятся стандартный синий указатель и два пользовательских значка с буквами. Выберите значок, чтобы увидеть название и счётчик. Нажмите **A B C** для перехода к набору **C B D**. У точки B сменятся координаты и название, у C обновится подпись. Следующее нажатие на **C B D** уберёт метки. Отключите **Жесты** для проверки статического режима.

~~~kotlin
TileMap(tileSource = source) {
    marker(
        id = "gate",
        position = GeoPoint(55.0, -88.0),
        contentDescription = "Вход",
        onClick = { /* Открыть карточку */ }
    )
}
~~~

Для этого примера импортируйте также `dev.tilemap.GeoPoint`. В [коде приложения](app/src/main/kotlin/dev/tilemap/androidexample/MapExample.kt) есть список меток с собственным Compose-содержимым. Передавайте действие через onClick самой метки. У иконки должен быть один обработчик.

Кнопка **Все тайлы** открывает отдельный экран со всеми 16 PNG на z = 2. Нажмите на ячейку, чтобы увидеть адрес и координаты центра. Системная кнопка «Назад» возвращает на карту с сохранёнными положением и палитрой.

Минимальный вариант для Activity с теми же assets использует только два импорта библиотеки.

~~~kotlin
import dev.tilemap.TileMap
import dev.tilemap.xyzTileSource

// Внутри onCreate после super.onCreate
val source = xyzTileSource(id = "local", zoomRange = 0..2) { tile ->
    assets.open("${tile.z}/${tile.x}/${tile.y}.png").use { it.readBytes() }
}
setContent { TileMap(tileSource = source) }
~~~

Для переключения пользователей оборачивайте весь экран со всеми данными в `key(accessEpoch)`. Замена одной палитры допускает временное отображение предыдущих тайлов.

## Как подключить в свой проект

В готовом архиве каталог `repository` содержит локальную Maven-публикацию. Скопируйте его в корень своего Android-проекта. В существующем блоке `dependencyResolutionManagement.repositories` файла `settings.gradle.kts` добавьте репозиторий. Сохраните `google()` и `mavenCentral()`.

~~~kotlin
maven {
    url = uri("repository")
    content { includeGroup("dev.tilemap") }
}
~~~

Для HTTPS подключите в `app/build.gradle.kts` один артефакт. Он включает ядро, Ktor, движок OkHttp и разрешение INTERNET через слияние манифестов.

~~~kotlin
dependencies {
    implementation("dev.tilemap:tilemap-ktor:0.1.0-SNAPSHOT")
}
~~~

Для локальных данных или собственного сетевого клиента достаточно ядра.

~~~kotlin
dependencies {
    implementation("dev.tilemap:tilemap:0.1.0-SNAPSHOT")
}
~~~

Эти координаты пока доступны локально. Gradle выбирает вариант Android и загружает его зависимости. Отдельно добавлять MapComposeMP не требуется. Для публикации из исходников библиотеки используйте инструкцию из основного проекта.

## Проверка из консоли

~~~powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:checkAndroidVariant
.\gradlew.bat :network:assembleDebug :network:assembleRelease :network:checkNetworkVariant
~~~

Проверка записывает графы в `app/build/graphs` и `network/build/graphs`. Убедитесь, что в `releaseCompileClasspath.txt` есть `dev.tilemap:tilemap-android`. Отдельная зависимость движка в графе отсутствует. TileMap содержит изменённую версию [MapComposeMP](https://github.com/p-lr/MapComposeMP) от Pierre Laurence и участников проекта ([Apache 2.0](https://github.com/p-lr/MapComposeMP/blob/78500f506ca4f6bf3bd80c189966164251fdabff/LICENSE)).

## Проверка доступности

В проект включён [инструментальный тест](app/src/androidTest/java/dev/tilemap/androidexample/MarkerAccessibilityTest.java). Для его запуска на одном выделенном эмуляторе с портретной ориентацией выполните `.\gradlew.bat :app:connectedDebugAndroidTest`. Тесты проверяют дерево доступности Android, действия, Tab и Enter. Ещё один сценарий добавляет 257 интерактивных меток и отправляет касание в центр доступной метки из последней порции. Для ручной проверки с TalkBack коснитесь значка и дважды нажмите в другом месте экрана. Счётчик должен увеличиться на единицу.

## Ошибки в Compose

Для своего сообщения или кнопки используйте `state.tileError`. Состояние обновляется на UI-потоке. Пример работает в обычном Android-приложении с Compose Foundation и зависимостью tilemap-ktor.

~~~kotlin
@Composable
fun MapScreen(url: String) {
    val state = rememberTileMapState(GeoPoint(0.0, 0.0), 2.0)
    Column(Modifier.fillMaxSize()) {
        TileMap(url = url, state = state, modifier = Modifier.weight(1f))
        state.tileError?.let { error ->
            val message = when (error.kind) {
                TileErrorKind.NETWORK -> "Нет соединения с сервером карты"
                TileErrorKind.TIMEOUT -> "Сервер не успел ответить"
                TileErrorKind.HTTP_STATUS -> "Ответ сервера ${error.httpStatus}"
                else -> "Часть карты недоступна"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(message, Modifier.weight(1f))
                if (state.isReady && state.loadState.failed > 0 && (error.retryable || error.kind == TileErrorKind.INVALID_IMAGE)) {
                    BasicText("Повторить", Modifier.clickable { state.retryFailedTiles() }.padding(16.dp))
                }
                BasicText("Скрыть", Modifier.clickable { state.dismissTileError() }.padding(16.dp))
            }
        }
    }
}
~~~

- `tileError` — последняя ошибка одного тайла текущего слоя. Успех соседней ячейки её не скроет. Нормальный результат для той же ячейки, в том числе отсутствие тайла, снимает ошибку. Это последнее сообщение, без подсчёта неисправных тайлов или определения доступности интернета. При панорамировании ошибка может относиться к уже невидимой ячейке.
- `retryFailedTiles()` повторяет видимые ошибки основы один раз. Для одного адреса используйте `state.retryFailedTiles { it.tile == error.tile }`. У `TileOverlayState` есть такой же метод. Для включения кнопки ориентируйтесь на `loadState.failed`.
- `dismissTileError()` скрывает сообщение без сетевой операции. Следующий сбой может появиться снова. `reloadTiles()` начинает новое поколение всего слоя, сбрасывает ошибку сразу и требует готовой карты. Обе функции вызываются на UI-потоке. Не вызывайте повтор автоматически из тела композиции.
- Замена id или revision, закрытие карты и повторная загрузка сбрасывают состояние. Оно не сохраняется с камерой. Старые запросы не могут подменить ошибку нового поколения. Отмена не считается сбоем. У сетевого источника 204/404 считаются отсутствием тайла, 401/403 можно обработать как отказ в доступе.
- Для отдельного действия используйте существующий `onTileError` у обеих перегрузок TileMap. Например, передайте событие в модель экрана для обновления авторизации. Обработчик получает уведомления на UI-потоке с ограниченной очередью и дедупликацией. Состояние отражает последний результат и может отличаться от более раннего события в очереди. Не показывайте одно сообщение сразу обоими способами.
- Для эффекта в Compose используйте `LaunchedEffect(state.tileError)` с проверкой на null. Эффект перезапускается при смене ключа, включая смену координаты. Для одного общего сообщения на тип сбоя используйте ключ `state.tileError?.kind`. Для событий, которые нельзя терять, считайте запросы на уровне своего источника.
- В TileError доступны sourceId, tile, kind, httpStatus и retryable. Адрес сервера, исходное исключение, заголовки и тело ответа не передаются. Не помещайте секреты в собственные идентификаторы. Невалидный шаблон проверяйте через isValidTileUrlTemplate до вызова карты.
