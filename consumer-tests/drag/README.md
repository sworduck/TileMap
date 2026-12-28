# Проверка draggableMarker и locationPicker на Android

Генератор создаёт два изолированных проекта. Обычное приложение использует Kotlin Android и Compose без плагина KMP. В KMP тот же [экран](MapScreen.kt) лежит в `shared/src/commonMain`. Тестовая оболочка [MainActivity](MainActivity.kt) отправляет MotionEvent в приложение на эмуляторе. Сеть не нужна, тайлы запрашиваются у пустого локального источника. Требуются Android SDK 36, JDK 21, Python и отдельный запущенный эмулятор с включённым экраном.

Из корня TileMap в PowerShell можно собрать локальный Maven-репозиторий и выполнить проверки. Для существующей публикации укажите её путь в `$repo` и пропустите задачу публикации.

~~~powershell
$work = Join-Path ([IO.Path]::GetTempPath()) ("tilemap-drag-" + [guid]::NewGuid())
$repo = Join-Path $work "repository"
New-Item -ItemType Directory -Path $work | Out-Null
.\gradlew.bat "-Dmaven.repo.local=$repo" :tilemap:publishToMavenLocal
if ($LASTEXITCODE) { throw "Publication failed" }
foreach ($kind in "android", "kmp") {
    $project = Join-Path $work $kind
    python -B consumer-tests/drag/prepare.py $kind $project --repo $repo
    if ($LASTEXITCODE) { throw "Generate $kind" }
    $tasks = @(":app:assembleDebug", ":app:assembleRelease", ":app:checkConsumer")
    if ($kind -eq "kmp") { $tasks += ":shared:compileKotlinDesktop" }
    & "$project/gradlew.bat" -p $project @tasks --max-workers=2 --dependency-verification=strict
    if ($LASTEXITCODE) { throw "Build $kind" }
}
& "$env:ANDROID_HOME/platform-tools/adb.exe" devices
python -B consumer-tests/drag/run_emulator.py $work --serial emulator-5554
~~~

Замените `emulator-5554` на серийный номер тестового эмулятора. По умолчанию проверяются оба выпускных APK с R8, подписанных тестовым ключом. Для отладочного варианта добавьте `--variant debug`. Скрипт устанавливает приложения, запускает сценарии и останавливает приложения после проверки. Он читает журнал запущенного процесса и требует семнадцать успешных сценариев для каждого проекта.

Проверяются короткое нажатие, перенос после удержания и по порогу движения, системная отмена, выключенные жесты камеры, отключённый перенос, быстрая прокрутка до удержания, Web Mercator, ограничение по оси и удаление во время движения. В журнале `events` содержит по порядку число начал, изменений, завершений, отмен, кликов, событий нижележащих объектов и навигационных жестов. `delta` и `camera` измеряются в физических пикселях. Для переноса разрешена ошибка менее одного пикселя.

Ещё семь сценариев в [PickerChecks.kt](PickerChecks.kt) проверяют перенос карты под прицелом, обратную проекцию GeoPoint, положение значка в RTL, запрет подтверждения, отмену, поля вокруг плана и изменение высоты нижней панели. Для них `events` показывает число жестов навигации, кликов фона и отмен. У своего значка расстояние от ожидаемого якоря до фактической точки измеряется в пикселях. Порог для этой проверки составляет один физический пиксель. Для стандартной кнопки принятую координату сверяем с `screenToPoint`.
