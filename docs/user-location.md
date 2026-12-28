# Моё местоположение

### Если приложение уже получает координаты

Добавьте `userLocation` внутрь `TileMap` или `OsmMap`. Вся отрисовка находится в `dev.tilemap:tilemap` и работает в общем коде Android и Desktop. Источником может быть состояние Compose, результат подписки во ViewModel или тестовый маршрут.

```kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.*

@Composable
fun MyMap(source: TileSource<GeoPoint>, fix: UserLocation?) {
    TileMap(tileSource = source) {
        userLocation(fix, contentDescription = "Моё местоположение")
    }
}
```

Например, `UserLocation(GeoPoint(55.7512, 37.6184), accuracyMeters = 25.0, bearingDegrees = 90.0)` покажет точку, область точности и стрелку на восток. Передайте `null`, когда позицию показывать нельзя. Карту можно двигать независимо от точки. Слой не объединяет её с кластерами других маркеров.

### Если координаты нужны от Android

Для обычного Android-проекта добавьте зависимость в `app/build.gradle.kts`. [Как подключить локальный Maven](local-install.md). Минимальная версия Android — API 24. Поддерживается обычный плагин приложения с Compose без KMP.

```kotlin
implementation("dev.tilemap:tilemap-location:0.1.0-SNAPSHOT")
```

Модуль подключает ядро. Для `OsmMap` добавьте также `dev.tilemap:tilemap-ktor:0.1.0-SNAPSHOT`. В проекте с KMP оставьте `tilemap-location` в Android-приложении или `androidMain`. Общему экрану достаточно передать `UserLocation?`. В Desktop координату предоставляет приложение.

Манифест библиотеки не добавляет разрешений геолокации. В манифесте приложения перед `<application>` объявите нужный уровень доступа.

```xml
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
```

Если достаточно приблизительной позиции, оставьте только `COARSE`. Если нужна точная, запросите оба разрешения вместе после нажатия кнопки. Учитывайте выбор приблизительного доступа и отказ. При изменении точности система может перезапустить процесс. [Рекомендации Android](https://developer.android.com/develop/sensors-and-location/location/permissions/runtime).

В [MainActivity.kt](../examples/user-location/MainActivity.kt) есть явная кнопка, запрос доступа, повтор, переход в настройки и все состояния источника. В [LocationMap.kt](../examples/user-location/LocationMap.kt) собран общий экран. Он один раз переводит камеру к первой позиции, если пользователь ещё не двигал карту. Слежение включается отдельно.

```kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.*
import dev.tilemap.location.*

@Composable
fun AndroidPositionMap(enabled: Boolean) {
    val reading = rememberAndroidLocation(enabled)
    OsmMap {
        userLocation(reading.location, contentDescription = "Моё местоположение")
    }
}
```

Этот минимальный вариант только показывает позицию в текущем окне. Если она вне экрана, используйте центрирование или слежение ниже. Запрос разрешений и объяснение причины доступа остаются в приложении.

### Движение камеры

```kotlin
@Composable
fun TrackingMap(fix: UserLocation?) {
    val camera = rememberTileMapState(GeoPoint(55.7512, 37.6184), 14.0)
    val follow = rememberMapFollowState(initiallyEnabled = true)
    MapFollowEffect(camera, fix?.position, follow)
    androidx.compose.foundation.layout.Box {
        OsmMap(state = camera) {
            userLocation(fix, contentDescription = "Моё местоположение")
        }
        if (fix != null) MapFollowButton(follow, label = "Возобновить слежение")
    }
}
```

- Для разового возврата используйте `MapCenterButton(camera, fix.position, label = "Моя позиция")` при ненулевом значении. Кнопка сохраняет масштаб.
- Слежение останавливается при ручном жесте. `follow.resume()` возобновляет его, `follow.pause()` отключает. У `MapFollowEffect` можно задать `zoom`, `animated` и `pauseOnGesture`.
- Пока `fix == null`, камера ждёт. После паузы по жесту новая координата не возвращает карту к пользователю. Флаг слежения переживает пересоздание экрана. Подписка и координата создаются заново.

### Свой вид и обработка нажатия

Внутри карты можно заменить оформление точки целиком. Например, `onSelected` имеет тип `(UserLocation) -> Unit`.

```kotlin
userLocation(
    location = fix,
    id = "driver",
    zIndex = 1200f,
    style = UserLocationStyle(showBearing = false),
    contentDescription = "Машина водителя",
    onClick = onSelected
) { current ->
    androidx.compose.foundation.text.BasicText(if (current.bearingDegrees == null) "●" else "🚙")
}
```

Укажите уникальный `id` для каждой позиции. Имя `"$id/accuracy"` занято областью точности. `anchor` задаёт привязку внутри маркера. Для клика укажите понятное локализованное описание. Встроенная стрелка рассчитана на карту с севером вверху. Направление движения задаётся в градусах по часовой стрелке в диапазоне [0, 360). При неизвестном курсе передавайте `null`, ноль означает север. Это [курс движения по данным Android](https://developer.android.com/reference/android/location/Location#getBearing()), а ориентацию телефона можно показать своим маркером.

Круг не забирает нажатия и остаётся при замене маркера. В `UserLocationStyle` доступны цвета, обводка, видимость стрелки и круга, а также порядок среди фигур. `zIndex` самой точки задаёт порядок среди маркеров. Для положительного радиуса используется географический круг в Web Mercator. При другой проекции, выходе центра за рабочие широты или достижении полюса круг пропускается.

### Управление источником

```kotlin
val reading = rememberAndroidLocation(
    enabled = enabled,
    options = AndroidLocationOptions(
        provider = AndroidLocationProvider.Network,
        intervalMillis = 5_000,
        minDistanceMeters = 10f,
        maxAgeMillis = 60_000,
        useLastKnown = false
    )
)
```

По умолчанию `Automatic` использует доступный сетевой источник и при точном доступе GPS. Если они недоступны, на API 31+ может использоваться системный `Fused`. Можно явно выбрать `Gps`, `Network` или `Fused`. Клиент Google Play Services не требуется. Интервал 2 с запрашивается для каждого источника отдельно, минимальное смещение равно 0 м. Курс показывается при известной скорости от 1 м/с. Если известна погрешность курса, она должна быть не больше 45°. Оба порога настраиваются.

| Состояние | Что показать |
| --- | --- |
| `Inactive` | Кнопку включения. Подписки нет. |
| `PermissionRequired` | Запрос доступа или переход в настройки. Для явного `Gps` требуется точный доступ. |
| `Disabled` | Проверку настроек геолокации или другого доступного провайдера. |
| `Waiting` | Ожидание первого результата. |
| `Available` | Позицию. Уровень разрешения доступен в `access`, погрешность конкретного измерения в `location?.accuracyMeters`. |
| `Stale` | Сообщение об устаревании. Подписка продолжает ждать свежие данные. |
| `Unavailable` | Предложение выбрать доступный источник или повторно включить получение позиции. |

Только `Available` содержит позицию. По умолчанию последний известный результат принимается, если ему меньше 30 с. Время отсчитывается [по монотонным часам Android](https://developer.android.com/reference/android/location/Location#getElapsedRealtimeNanos()). Повторы и запоздалые результаты игнорируются. Приблизительное разрешение может приводить к большим интервалам между измерениями. На нашем эмуляторе система установила интервал 10 минут. При стандартном `maxAgeMillis` точка тогда пропадёт до следующего свежего измерения. Выберите срок актуальности по задаче приложения. Для своего источника в ядре свежесть контролирует приложение, поле `timeMillis` необязательно.

Источник активен только на экране в состоянии `RESUMED` при `enabled = true`. При паузе, выключении или уходе с экрана он отписывается и убирает позицию. При возврате заново проверяет доступ и провайдеров. В навигации, где несколько страниц одновременно остаются в `RESUMED`, передайте видимость страницы через `enabled`. Модуль не записывает маршрут, не запрашивает фоновый доступ и не отправляет координаты серверу TileMap. Центрирование сетевой карты приводит к запросам тайлов соответствующей области у поставщика. Для закрытого сценария передайте локальную подложку.

### Если местоположение чувствительно

Остановка подписки очищает текущую точку. У камеры свой жизненный цикл. Когда включено слежение, сохранённый центр карты может совпасть с последним местоположением. По умолчанию `rememberTileMapState` сохраняет центр и масштаб при восстановлении экрана. Для приватного экрана создайте состояние через `rememberTileMapState(saveCamera = false)` с первого показа. Центр и масштаб останутся в памяти до выхода из композиции. Если эту область нельзя показывать после выхода из аккаунта или отзыва доступа, пересоздавайте весь экран с новым несекретным ключом сессии через `key(sessionEpoch)` и открывайте безопасный обзор. Один только вызов `follow.pause()` центр не сбрасывает.

Не записывайте `UserLocation`, адреса тайлов и имена закрытых объектов в логи. Встроенный источник OSM при `diskCache = null` выбирает автоматический кэш. Для конфиденциальных данных используйте локальную карту. Для авторизованного сервиса создайте `rememberUrlTileSource` с `headers` без дискового кэша.

## Сборка примера из исходников

В корне TileMap подготовьте [локальный репозиторий](../README.ru.md#сборка). Затем выполните в PowerShell следующие команды.

```powershell
python -B examples/user-location/prepare.py android build/location-android --repo android-only/repository
python -B examples/user-location/prepare.py kmp build/location-kmp --repo android-only/repository
```

Откройте созданный каталог в Android Studio. Для локального стенда добавьте к команде `--fixture` и используйте новый каталог. В нём одна тестовая картинка повторяется на всех тайлах, разрешение INTERNET удалено. По умолчанию пример использует обычную карту OpenStreetMap.

Границы проверок и измерения
