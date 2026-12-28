# Проверка опубликованного tilemap-mbtiles

[Инструкция для приложения](../../docs/mbtiles.md) · [Пример экрана](OfflineMap.kt) · [Проверки SQLite](ArchiveChecks.kt) · [Проверки Compose](MainActivity.kt)

Генератор создаёт обычный Android-проект и проект с `shared/commonMain`. В обычном проекте из модулей TileMap объявлен только `dev.tilemap:tilemap-mbtiles`. Во втором `app` получает AAR, а общий экран — `dev.tilemap:tilemap`. Используется [экран из исследования](MapScreen.kt). Лабораторный `ArchiveProbe` в эти проекты не копируется. Подключаются локальные Maven-артефакты, состав зависимостей проверяет `checkArchive`.

Из корня TileMap в PowerShell, с JDK 21 и Android SDK 36. Для теста запуска нужен отдельный эмулятор и `ANDROID_HOME`. В CI выполняются сборки без эмулятора. Воспроизвести их можно и без внешних файлов.

~~~powershell
$work = Join-Path $env:TEMP ("mbtiles-consumer-" + [guid]::NewGuid())
$repo = "$work/repository"
& .\gradlew.bat "-Dmaven.repo.local=$repo" :tilemap:publishToMavenLocal :tilemap-mbtiles:publishToMavenLocal --dependency-verification strict
if ($LASTEXITCODE) { throw "Ошибка локальной публикации" }
$serial = "emulator-5554"
$data = @()
$mode = @()
foreach ($kind in "android","kmp") {
    $d = "$work/$kind"
    python -B consumer-tests/mbtiles/prepare.py $kind $d --repo $repo @data
    if ($LASTEXITCODE) { throw "Ошибка подготовки" }
    $tasks = @(":app:assembleDebug",":app:assembleRelease",":app:checkArchive")
    if ($kind -eq "kmp") { $tasks += ":shared:compileKotlinDesktop" }
    & "$d/gradlew.bat" -p $d @tasks --dependency-verification strict
    if ($LASTEXITCODE) { throw "Ошибка сборки" }
    python -B consumer-tests/mbtiles/run_emulator.py $kind $d --serial $serial @mode
    if ($LASTEXITCODE) { throw "Ошибка прогона" }
}
~~~

Для расширенной проверки перед циклом замените массивы `$data` и `$mode`. Используйте первые два архива исследования. Подготовка проверяет их SHA-256. APK с данными предназначены для локальных тестов.

~~~powershell
$data = @("--countries", "$files/countries.mbtiles", "--region", "$files/plain_3.mbtiles")
$mode = @("--real-files")
~~~

## Что проверено

- Gradle 8.14.5 и AGP 8.13.2, Kotlin 2.3.10, minSdk 24, compileSdk 36. Оба приложения собраны в Debug и Release с R8. Проверена компиляция общего экрана KMP для Desktop.
- [Android API 26](results/android.txt) и [KMP на Android API 26](results/kmp.txt) прошли тесты со сгенерированными SQLite-файлами и двумя открытыми растровыми архивами. Проверены TMS, XYZ, PNG 512 с чтением по частям, JPEG, WebP, PBF, ошибочные байты, лимит размера, неполное покрытие, наложение, отмена и повтор открытия. При 100 повторных открытиях и закрытии при восьми конкурентных читателях количество дескрипторов отслеживаемого файла вернулось к исходному. До закрытия тест проверяет, что открытый файл действительно виден. Идентичность проверяется по устройству и inode.
- [Обычный Android на телефоне API 37](results/phone.txt) прошёл три последовательных запуска. Тест на 100 повторных открытий добавлен после проверки телефона и запускался на эмуляторе. Порядок номеров строк проверен на программно созданном XYZ-файле и в двух реальных TMS-файлах. Инъекция двух ошибок через `intercept` проверяет обработчики и координаты.
- Графы приложений не включают Room, AndroidX SQLite, JDBC, Ktor, OkHttp и модуль дорог. Проверки открытия не являются замерами задержек на больших картах. Большие многогигабайтные файлы и скорость под нагрузкой на разных моделях телефонов отдельно не проверялись.
