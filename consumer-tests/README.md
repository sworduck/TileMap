# Проверки внешних потребителей TileMap

Для запуска приложения откройте [готовые примеры Android Studio](../examples/). Здесь собраны дополнительные конфигурации и тестовые сценарии для CI.

В сгенерированных проектах с флагом `--agp8` версии плагинов Kotlin и Compose остаются 2.4.21. Для штатного R8 8.13.19 выбран язык Kotlin 2.3. [Варианты настройки](../docs/compatibility.md).

[Проверка импорта в Android Studio](studio/README.md) выполняется на чистом проекте с `--agp8`. Строгая проверка учитывает также исходники и Javadoc, которые IDE запрашивает отдельно от сборки APK. Контрольные суммы нужны тестовым проектам с verification-metadata.xml. Копировать эту конфигурацию для подключения библиотеки не требуется.

Два независимых Gradle-проекта проверяют публикацию как в приложении пользователя. Код экрана один и тот же. У обычного проекта есть только `:app`. У KMP-проекта UI размещён в `:shared/commonMain`, а входная Activity и клиент приложения остаются в `:app`. Результаты этапа 14.

[Отдельный Android-адаптер MBTiles](mbtiles/README.md) проверяется с реальной Maven-зависимостью, без сетевого клиента и без доступа к проектам библиотеки.

[Проверка переноса маркеров и прицела](drag/README.md) проходит в двух независимых проектах на Gradle 8 и AGP 8. Один использует обычный Kotlin Android, второй запускает тот же Compose-экран из KMP.

## Проверка примеров README

[Генератор](prepare.py) берёт примеры из [русского README](../README.ru.md) и сверяет дубликаты в [английском README](../README.md) через [общий с Maven-архивом парсер](../tools/readme_examples.py). Первые два фрагмента настройки Gradle сверяются с проектом. Каждый следующий блок Kotlin начинается с комментария с именем файла и компилируется в собственном файле с указанными импортами. Генератор отклоняет пропущенные примеры и импорты со звёздочкой.

- С сетевым модулем проверяются `QuickStart.kt`, `PlacesMap.kt`, `MovePinMap.kt`, `PickLocationMap.kt`, `StopsMap.kt`, `RouteMap.kt`, `LayersMap.kt` и оба локальных файла. Для них достаточно `tilemap-ktor`, флаг `--roads` не требуется.
- [Круги и полигоны](../docs/features.md#круги-и-полигоны) компилируются в `DeliveryMap.kt`. Стенд фигур проверяет выбор и движение камеры.
- [Собственный диалог выбора](../docs/features.md#выбор-совпадающих-маркеров) компилируется в `StationMap.kt` во всех вариантах. Проверка на эмуляторе запускает этот пример.
- С `--local` и без `--roads` проверяются `MovePinMap.kt`, `PickLocationMap.kt`, `CityTiles.kt` и `CityMap.kt` на одном ядре. Также проверяются оба примера из [руководства по переносу](../docs/draggable-markers.md) и локальный пример [прицела](../docs/location-picker.md). Сетевые проекты дополнительно компилируют пример прицела с `OsmMap`. Чтение assets в `CityMap.kt` остаётся в приложении. Все остальные рецепты в KMP компилируются в `shared/commonMain` для Android и Desktop.
- [Проверка KDoc](check_docs.py) сверяет параметры функций карты, источников, слоёв, маркеров, групп и линий с документацией. Ключ `--repo` добавляет сверку исходников в Maven-архивах ядра, сетевого модуля и адаптера MBTiles. Подсказки в IDE проверяются отдельно.

Для проверки на Gradle 8 используйте команды раздела сборки ниже, добавьте `--agp8` при генерации и вызывайте Gradle Wrapper сгенерированного проекта.

## Через Maven Central

Запустите из корня TileMap. После генерации откройте нужный каталог в Android Studio.

~~~sh
python -B consumer-tests/prepare.py android build/map-android --agp8
python -B consumer-tests/prepare.py kmp build/map-kmp --agp8
~~~

По умолчанию используется `io.github.sworduck:tilemap-ktor:0.1.0`. Флаг `--local` выбирает локальные тайлы без сетевого клиента. Для проверки сборки самой библиотеки укажите `--repo PATH`.

## Проверка зависимостей

`prepare.py` включает проверку SHA-256 для внешних зависимостей и поставляется с контрольными суммами версии из Maven Central. При передаче `--repo` генератор добавит суммы локальной публикации. Используйте публикацию из доверенного исходного кода. После её обновления создайте проект в новом каталоге, чтобы не смешать две сборки SNAPSHOT. Указанные в стенде правила для AGP и Lint относятся к инструментам тестового проекта. Для подключения TileMap в своё приложение копировать их не требуется.

## Gradle 8

Флаг `--agp8` создаёт проект с Gradle 8.14.9, AGP 8.13.2, Kotlin 2.4.21 и явным плагином Kotlin Android в приложении. Без флага сохраняется обычная конфигурация Gradle 9. Команды запускайте из корня TileMap с JDK 21 и SDK 36, после локальной публикации всех трёх модулей. Скрипт копирует артефакты в тестовые проекты. Для проверки используйте Wrapper **внутри созданного проекта**, так как Wrapper в корне TileMap запускает другую версию Gradle.

~~~powershell
$work = "$PWD/build/consumers8"
foreach ($kind in "android","kmp") {
    python consumer-tests/prepare.py $kind "$work/$kind" --agp8 --roads
    if ($LASTEXITCODE) { throw "Generation failed for $kind" }
    & "$work/$kind/gradlew.bat" -p "$work/$kind" :app:assembleDebug :app:assembleRelease :app:checkConsumer
    if ($LASTEXITCODE) { throw "Build failed for $kind" }
}
& "$work/kmp/gradlew.bat" -p "$work/kmp" :shared:compileKotlinDesktop
python consumer-tests/prepare.py kmp "$work/legacy" --agp8 --legacy-kmp --roads
& "$work/legacy/gradlew.bat" -p "$work/legacy" :app:assembleDebug :app:assembleRelease :app:checkConsumer :shared:compileKotlinDesktop
~~~

Флаг `--legacy-kmp` использует `com.android.library` с `androidTarget()` только в проекте `kmp --agp8`. Для варианта без сети добавьте `--local`. При отсутствии `--roads` и с `--local` подключается одно ядро. Для проверки другой версии Gradle можно запустить соответствующий дистрибутив с тем же аргументом `-p`. Для установочных прогонов см. [Эмулятор и HTTPS](#эмулятор-и-https) с Wrapper соответствующего проекта. Матрица проверок и ограничения R8.

## Сборка

Команды PowerShell запускаются из корня TileMap. Нужны JDK 21, Android SDK 36, Python 3.10+ и доступ к зависимостям Gradle. Для повторного прогона используйте новый рабочий каталог.

~~~powershell
$work = "$pwd/build/consumers14"
$repo = "$work/repo"
.\gradlew.bat "-Dmaven.repo.local=$repo" :tilemap:publishToMavenLocal :tilemap-ktor:publishToMavenLocal
python consumer-tests/check_docs.py --repo $repo

foreach ($kind in "android","kmp") {
    python consumer-tests/prepare.py $kind "$work/$kind-local" --repo $repo --local
    python consumer-tests/prepare.py $kind "$work/$kind" --repo $repo
    .\gradlew.bat -p "$work/$kind-local" :app:assembleDebug :app:checkConsumer
    .\gradlew.bat -p "$work/$kind" :app:assembleDebug :app:assembleRelease :app:checkConsumer
    foreach ($scope in "releaseCompileClasspath","releaseRuntimeClasspath") {
        .\gradlew.bat -p "$work/$kind" :app:dependencyInsight --configuration $scope --dependency com.squareup.okhttp3:okhttp
    }
}
foreach ($name in "kmp-local","kmp") {
    .\gradlew.bat -p "$work/$name" :shared:transformCommonMainDependenciesMetadata :shared:compileCommonMainKotlinMetadata :shared:compileAndroidMain :shared:compileKotlinDesktop
}
~~~

Для проверки приложения с `compileSdk 36.1` и `minSdk 26` установите SDK 36.1 и добавьте `-Psdk36Minor` к командам Gradle. По умолчанию используются `compileSdk 36` и `minSdk 24`.

Gradle сохраняет списки зависимостей в `app/build/graphs`. Проверка `checkConsumer` исключает Desktop, Skiko, вторую копию MapComposeMP и ошибочную платформу OkHttp в Android runtime. Варианты `-local` дополнительно проверяют отсутствие сетевого модуля, Ktor и OkHttp. Сетевые проекты объявляют собственную зависимость на 4.12.0. Для повторения с прямой зависимостью на 5.3.2 добавьте `"-PappHttp=5.3.2"`.

## Эмулятор и HTTPS

Используйте отдельный эмулятор в портретной ориентации. Сценарий UI возвращается на домашний экран, завершает фоновый процесс тестового приложения и восстанавливает его через launcher. Выберите серийный номер из `adb devices`. Для HTTPS нужен Python-пакет `cryptography`. Конфигурация доверия ограничена localhost в отдельном APK с суффиксом `.lab`. Release лаборатории подписывается отладочным ключом с включёнными R8 и сокращением ресурсов. Обычный Release остаётся без подписи.

~~~powershell
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
$serial = "emulator-5586"
python consumer-tests/verify.py $work prepare
$fixture = "$work/fixture"
try {
    foreach ($kind in "android","kmp") {
        python consumer-tests/verify.py $work ui --project "$kind-local" --serial $serial --adb $adb
        .\gradlew.bat -p "$work/$kind" "-PtestResources=$fixture" :app:assembleDebug :app:assembleRelease :app:checkConsumer
        if ($LASTEXITCODE) { throw "Build failed" }
        $target = @("--project", $kind, "--serial", $serial, "--adb", $adb, "--lab")
        python consumer-tests/verify.py $work network @target
        python consumer-tests/verify.py $work network @target --keep-alive
        python consumer-tests/verify.py $work network @target --keep-alive --variant release
        python consumer-tests/verify.py $work network @target --http10
        python consumer-tests/verify.py $work network @target --http10 --keep-alive
        python consumer-tests/verify.py $work network @target --http10 --variant release
        python consumer-tests/verify.py $work ui @target --variant release
        .\gradlew.bat -p "$work/$kind" "-PtestResources=$fixture" "-PappHttp=5.3.2" :app:assembleDebug :app:checkConsumer
        if ($LASTEXITCODE) { throw "Build failed" }
        python consumer-tests/verify.py $work network @target --keep-alive
    }
} finally {
    Remove-Item -LiteralPath "$fixture/tls.key" -ErrorAction SilentlyContinue
}
~~~

По умолчанию стенд отвечает по HTTP/1.1 с `Connection: close`. Опция `--http10` воспроизводит ответ HTTP/1.0 без заголовка Connection, а `--keep-alive` включает постоянное соединение для выбранного протокола. Для HTTP/1.0 без keep-alive сервер проверяет `Connection: close` в последующих запросах карты B. Причина ошибки и повторная проверка.

Сервер принимает только локальные подключения через временный `adb reverse`. Карта A использует `OsmMap` с локальным URL и автоматическим User-Agent, карта B использует `rememberOsmTileSource` с переопределённым User-Agent. Сервер проверяет обе подписи и однократную выдачу кэшируемого тайла A при повторной загрузке. Первые три запроса должны пересечься до отправки ответа. Сервер проверяет заголовок приложения и его отсутствие у тайлов, ответы 503 и 200, количество запросов и разрыв соединения зависшего тайла. Тесты не обращаются к OSM. Не запускайте на перегруженной машине одновременно с R8. Используйте обычный Python без `-O`, поскольку проверки используют `assert`.

Не распространяйте рабочую папку стенда и тестовые APK. Для передачи проекта запустите `prepare.py` в чистый каталог. Он копирует только Gradle-проект, тестовые ресурсы карты, публикацию Maven, лицензию и уведомления.
