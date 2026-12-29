# tilemap-editor

Дополнительная зависимость для рисования и правки линий и полигонов в Compose. Работает на Android без плагина KMP у потребителя, в Android-части KMP и на Desktop JVM. Использует публичный API TileMap. В приложениях, которые подключили только ядро, кода редактора нет.

## Подключение

Подключите `google()` и `mavenCentral()` в `dependencyResolutionManagement.repositories`. В обычном Android-проекте с Compose добавьте в `app/build.gradle.kts` одну зависимость.

```kotlin
dependencies {
    implementation("io.github.sworduck:tilemap-editor:0.1.0")
}
```

В KMP используйте ту же строку в `commonMain.dependencies`. Ядро подключается транзитивно. Сеть, источник тайлов, хранилище и права доступа определяет приложение. Для работы с HTTP, MBTiles или массовым слоем дорог можно дополнительно подключить соответствующий модуль.

## Один модуль, два уровня API

**Simple** даёт готовую карту с кнопками, прицелом и историей. Можно передать существующие точки или начать с пустого экрана.

```kotlin
import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.TileSource
import dev.tilemap.editor.LineEditorMap

@Composable
fun TrackEditor(
    source: TileSource<GeoPoint>,
    points: List<GeoPoint>,
    accept: (List<GeoPoint>) -> Unit
) {
    LineEditorMap(source, points, onDone = accept)
}
```

В `PolygonEditorMap` результат состоит из внешнего кольца и списка отверстий. Выходные кольца открытые, без повтора первой точки. Пустой эскиз допускает отмену добавления точки. Review проверяет форму и открывает редактирование, Done передаёт результат приложению. Кнопка Done сама не записывает данные. Для одного документа на разных подложках передайте одинаковый `sessionKey`, например `accountId to documentId`. По умолчанию ключ равен ID источника. Смена проекции или сетки открывает новый черновик. При передаче своей камеры приложение управляет начальным масштабом.

**Advanced** позволяет сохранить собственный `TileMap`, заменить ручки, подписи, кнопки, палитру, прицел и режим предпросмотра. Вызовите `rememberLineEditorState` или `rememberPolygonEditorState` и передайте результат в слой `lineEditor` или `polygonEditor`. Один и тот же источник и камера должны использоваться в состоянии и на карте. Для своей панели доступны `EditorToolbar`, `EditorButton` и отдельные команды состояния.

Для сохранения между запусками моделью `GeometryEditor` владеет приложение. Для проверки координат линии передайте `lineSpace = space` в конструктор. Создавайте модель в состоянии экрана и подключайте к карте через `rememberLineEditing` или `rememberPolygonEditing`. Используйте `VertexPath` и `Vertex` для постоянных ID и атрибутов, `EditorCheckpoint` для восстановления, `EditorSession` для последовательной записи с проверкой версии. В Simple состояние по умолчанию живёт в композиции.

[Инструкция, миграция и API](../examples/geometry-editor/API.md) · Модель · Линии · Полигоны · Жизненный цикл

## Границы модуля

- Пакет `dev.tilemap.editor` содержит общую модель, проверки, отрисовку, привязку к камере, панель и контракты хранения. Нет зависимости от исходников приложения, Android View, Google Maps или внутреннего движка карт.
- В [примерах](../examples/geometry-editor/) остались Android ViewModel, локальная запись, навигация, клавиатурные сокращения, строки приложения и конкретные экраны. Для замены английских подписей, сообщений и описаний ручек передайте свою реализацию `EditorStrings` через `LocalEditorStrings`.
- Редактируется один объект. Можно создать линию и внешний контур, менять существующие отверстия. Добавление новых отверстий, операции над несколькими участками и привязка к дорожному графу в этот модуль не входят.
- Для перехода с экспериментального `example.editor` нужно заменить локальную зависимость и импорты. Между Simple и Advanced переключение зависит только от вызовов в коде.

## Запуск примеров

[Готовые команды для Android и KMP](../examples/geometry-editor/README.md) используют Maven Central. Параметр `--repo` нужен только для проверки локальных сборок ниже.

## Проверка из исходников

Из корня TileMap в PowerShell с JDK 21 и Android SDK выполните следующие команды. В примерах используются Gradle 8.14.9, AGP 8.13.2, Kotlin 2.4.21, compileSdk 36 и minSdk 24. Версия Gradle, которой собирается сам репозиторий, относится к разработке библиотеки.

```powershell
$repo = "$pwd/android-only/repository"
.\gradlew.bat "-Dmaven.repo.local=$repo" :tilemap:publishToMavenLocal :tilemap-editor:publishToMavenLocal
.\gradlew.bat :tilemap-editor:check :tilemap-editor:checkLegacyAbi checkAndroidAbi :sample:desktopTest --tests "example.editor.*"
$work = "build/editor-consumers"
foreach ($kind in "android", "kmp") {
    foreach ($variant in "simple", "advanced") {
        $dir = "$work/$kind-$variant"
        $options = @()
        if ($kind -eq "android" -and $variant -eq "advanced") { $options += "--polygon" }
        python -B examples/geometry-editor/prepare.py $kind $dir --repo $repo --variant $variant @options
        if ($LASTEXITCODE) { throw $dir }
        $tasks = @(":app:assembleDebug", ":app:assembleRelease", ":app:checkConsumer")
        if ($kind -eq "kmp") { $tasks += ":shared:compileKotlinDesktop" }
        & "$dir/gradlew.bat" -p $dir @tasks --dependency-verification strict
        if ($LASTEXITCODE) { throw $dir }
    }
}
python -B examples/geometry-editor/verify_variants.py $work
```

Для каждого запуска генератора нужен новый каталог. Ключ `--variant` выбирает экран приложения. Оба режима используют одинаковый AAR. Для отдельных прогонов [сценариев на эмуляторе](../examples/geometry-editor/verify_emulator.py) нужен установленный APK и чистые данные. Укажите `--serial emulator-5584` с фактическим номером эмулятора, `--kind android` или `--kind kmp` и режим `--simple`, `--polygon` или `--lifecycle`. Жесты проверены на API 26, 1080 × 2400, 420 dpi.
