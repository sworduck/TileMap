# Растровые MBTiles на Android

`tilemap-mbtiles` открывает готовый архив SQLite для чтения и предоставляет обычный `TileSource<GeoPoint>`. Он работает с `TileMap` и `tileOverlay`. Для чтения карты не требуются интернет, сервер, ключ или сетевой модуль. В архиве должны быть растровые PNG, JPEG или WebP одного размера. Векторные PBF/MLT не поддерживаются.

## Обычный Android Studio

В `settings.gradle.kts` проверьте, что `dependencyResolutionManagement.repositories` содержит `google()` и `mavenCentral()`. В `app/build.gradle.kts` укажите зависимость той же версии, что и остальные модули TileMap.

~~~kotlin
dependencies {
    implementation("io.github.sworduck:tilemap-mbtiles:0.2.0")
}
~~~

Ядро приходит транзитивно. Пример требует Jetpack Compose. Адаптер собран с `minSdk 24` и `compileSdk 36`. Проверены Gradle 8.14.9 и AGP 8.13.2 в приложении без плагина Multiplatform.

## Первый экран

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.MbTilesError
import dev.tilemap.MbTilesState
import dev.tilemap.TileMap
import dev.tilemap.rememberMbTiles
import dev.tilemap.rememberTileMapState
import java.io.File

@Composable
fun OfflineMap(
    file: File,
    loading: @Composable () -> Unit,
    error: @Composable (MbTilesError, retry: () -> Unit) -> Unit
) {
    when (val map = rememberMbTiles(file)) {
        MbTilesState.Loading -> loading()
        is MbTilesState.Failed -> error(map.reason, map.retry)
        is MbTilesState.Ready -> with(map.archive) {
            TileMap(
                tileSource = source,
                state = rememberTileMapState(initialCenter, initialZoom)
            )
        }
    }
}
~~~

`loading` и `error` — ваши composable-функции. Например, если проект уже использует Material 3, в экране можно вызвать следующий код с его компонентами.

~~~kotlin
OfflineMap(
    file = localFile,
    loading = { CircularProgressIndicator() },
    error = { reason, retry ->
        Button(onClick = retry) { Text("Открыть ещё раз ($reason)") }
    }
)
~~~

`localFile` должен указывать на уже существующий файл на устройстве. Для данных в каталоге приложения подойдёт `File(context.filesDir, "region.mbtiles")` после импорта. `content://` от системного выбора документа не является файловым путём. Скопируйте поток в отдельный временный файл приложения на IO-диспетчере, проверьте свободное место, размер и источник, затем замените ссылку на готовую версию. Не копируйте файл внутри тела composable при каждой рекомпозиции.

Принимайте только доверенные базы. Адаптер использует системный SQLite и открывает файл только на чтение. Приложение должно хранить неизменяемый файл до завершения всех чтений. Для архива с WAL подготовьте завершённую копию со всеми данными в основном файле. Безопаснее записать обновление в новый файл, переключить экран на него и освободить старый после закрытия. Метаданные архива могут содержать сторонний текст. Отображайте необходимую атрибуцию по условиям набора данных, не исполняйте разметку из него.

## Управление и настройка

Для стандартного файла достаточно `rememberMbTiles(file)`. Пример для нестандартного экспортёра, который хранит строки с севера на юг.

~~~kotlin
val result = rememberMbTiles(
    file = file,
    options = MbTilesOptions(
        rows = MbTilesRows.Xyz,
        zoomRange = 4..8,
        tileSize = 256,
        id = "field-survey",
        revision = "2026-06",
        maxTileBytes = 2 * 1024 * 1024
    )
)
~~~

Импортируйте `dev.tilemap.MbTilesOptions` и `dev.tilemap.MbTilesRows`. Все настройки необязательны.

| Параметр | По умолчанию | Влияние |
|---|---|---|
| `rows` | `Tms` | Для стандартного MBTiles строка равна `2^z − 1 − y`. Выберите `Xyz` для нестандартного хранения. Вызывающий код всегда передаёт XYZ |
| `zoomRange` | Из `minzoom` и `maxzoom` либо из таблицы | Абсолютные уровни. Явное значение заменяет подсказки файла. Должна существовать хотя бы одна подходящая плитка |
| `tileSize` | Из заголовка изображения | Проверяет ожидаемый размер без масштабирования. До 4096 px на сторону. Для тайлов 256 px максимальный уровень 22, для 512 px — 21 |
| `id` | Уникальный для открытия | Задайте постоянный публичный идентификатор, если кэшируете данные между открытиями. Не используйте путь к файлу и секреты |
| `revision` | `"1"` | Меняйте при обновлении данных с тем же ID. Смена настроек перезапускает открытие |
| `maxTileBytes` | 1 МиБ | Лимит закодированного изображения. Превышение даёт `TileTooLarge`. Увеличивайте с учётом памяти устройства |

Возвращаемые `archive.initialCenter` и `archive.initialZoom` — подсказки только для первой камеры. Приоритет имеет доступный `center` из метаданных, потом центр прямоугольника покрытия и затем реальная плитка. Можно передать собственный `TileMapState`. Для подложки и локальной накладки одновременно используйте два отдельных источника.

~~~kotlin
// base и archive.source используют Web Mercator.
TileMap(tileSource = base, state = camera) {
    tileOverlay(
        id = "survey",
        source = archive.source,
        opacity = 0.65f
    )
}
~~~

Импортируйте `dev.tilemap.tileOverlay`. Слой скрывается вне своих уровней. Пределы камеры задаёт подложка. Для работы без сети достаточно подключить локальный источник. Внешняя политика `CacheOnly` при промахе кэша остановит запрос до SQLite.

## Время жизни и ошибки

- `rememberMbTiles` владеет архивом. Одни и те же файл и настройки сохраняют открытый источник. При смене ключей или уходе с экрана чтения отменяются, после них база закрывается. Отдельный `close()` не нужен.
- `withMbTiles(file, options) { archive -> … }` — suspend-функция для репозитория и нескольких экранов. Блок вызывается в контексте вызывающей корутины. Сохраните его активным, пока карты используют источник. После выхода, отмены или исключения база освобождается. Для одноразового чтения можно вернуть из блока байты.
- При открытии `MbTilesState.Failed` содержит причину `MbTilesError` и UI-действие `retry`. Низкоуровневая функция выбрасывает `MbTilesException` с тем же `reason`. Файл и URL в текст ошибки не включаются.
- Отсутствие записи даёт `null`, на карте увеличивается `loadState.missing`. Ошибка чтения видна через `onTileError` как `PROVIDER` с признаком `retryable`, превышение лимита даёт `RESPONSE_TOO_LARGE` без рекомендации повтора. Для временных ошибок вызовите `state.tryRetryFailedTiles { it.retryable }` на UI-потоке. Повреждённое изображение, пустой BLOB или иной размер в открытом архиве дают `INVALID_IMAGE`. При необходимости обработайте `MbTilesException` в `source.intercept` и пробросьте исключение дальше. Не перехватывайте отмену как ошибку сети.
- Схема должна предоставлять `metadata(name,value)` и `tiles(zoom_level,tile_column,tile_row,tile_data)` таблицами или SQL-представлениями. Для быстрого поиска нужен индекс по координатам. Недостающие уровни не дорисовываются.

~~~kotlin
import dev.tilemap.TileId
import dev.tilemap.withMbTiles
import java.io.File

suspend fun readOne(file: File): ByteArray? =
    withMbTiles(file) { it.source.load(TileId(z = 8, x = 132, y = 85)) }
~~~

## Android в KMP

В `commonMain` подключите `io.github.sworduck:tilemap:0.2.0`. В Android-приложении или `androidMain` подключите `io.github.sworduck:tilemap-mbtiles:0.2.0`. В Android-коде файл открывается тем же `rememberMbTiles`, затем в общий экран передаются `archive.source`, `archive.initialCenter` и `archive.initialZoom`. Общий код не импортирует `File` или SQLite.

~~~kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.rememberTileMapState

@Composable
fun SharedMap(source: TileSource<GeoPoint>, center: GeoPoint, zoom: Double) {
    TileMap(source, state = rememberTileMapState(center, zoom))
}
~~~

Файловый адаптер в этой версии выпускается только для Android. Для Desktop общему экрану можно передать другой источник.

## Частично повреждённые архивы

При открытии `rememberMbTiles(file)` и `withMbTiles(file)` проверяют заголовки по краям диапазона. Первые восемь адресов и до четырёх следующих групп по четыре адреса составляют быстрый поиск. Первый подходящий заголовок завершает поиск. Если быстрый поиск не дал результата, по умолчанию проверяется дополнительно до 256 адресов при суммарном лимите чтения данных тайлов 8 МиБ.

Выбор политики доступен через `dev.tilemap.MbTilesSearch`. Для обычного архива оставьте вызов без параметра `search`.

```kotlin
val search = if (searchAll) MbTilesSearch.Exhaustive else MbTilesSearch.Default
val result = rememberMbTiles(file, search = search, options = options)
```

- `Quick` оставляет только прежний быстрый поиск.
- `MbTilesSearch(maxAdditionalTiles = 512, maxAdditionalBytes = 16L * 1024 * 1024)` задаёт свой бюджет. Для отдельного лимита `null` снимает ограничение.
- `Exhaustive` разрешает поиск до конца выбранного диапазона. На большом повреждённом архиве он может занять много времени. Предложите его отдельной кнопкой, если у ошибки `sampleExhausted == true`. Параметр `search` меняется в состоянии экрана. Команда `retry()` повторяет текущую политику.

Дополнительный поиск читает адреса страницами до 64 записей, не держит в памяти весь архив и поддерживает отмену. Ограничение `maxTileBytes` сохраняется во всех режимах. `sampleExhausted` сообщает, что подходящий заголовок не найден по заданным правилам. В ограниченном режиме хорошие тайлы могут оставаться вне выборки. Открытие по заголовку не гарантирует декодирование каждой картинки. Чтение оставляет исходный файл без изменений.
