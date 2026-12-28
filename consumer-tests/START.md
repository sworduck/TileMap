# TileMap · @variant

[Совместимость R8 с Kotlin](https://developer.android.com/studio/build/kotlin-d8-r8-versions) зависит от инструментов приложения. Для Gradle 8 и AGP 8.13.2 в примере используется компилятор Kotlin 2.4.21 с языком 2.3.

Откройте эту папку в Android Studio с Gradle JDK 21 и установленным SDK 36. Выберите модуль `app` и устройство с Android API 24 или новее. Gradle скачает внешние зависимости при первом подключении. Локальная публикация `dev.tilemap:@artifact:0.1.0-SNAPSHOT` вместе с исходниками уже лежит в `repository`.

## Первый экран

Карта открывается на локальных тайлах из `app/src/main/assets/city`. Нажмите на вокзал, затем на группу остановок. Измените масштаб, закройте карту и верните её. Выбранные точки и масштаб сохранятся. Ключи и сервер для этого экрана не нужны.

- [Код карты](@sourceMapScreen.kt) содержит источник, камеру, линию, одиночную метку, кластер и кнопки.
- [Запуск Android](app/src/main/kotlin/example/MainActivity.kt) передаёт данные из assets.
- [Сборка приложения](app/build.gradle.kts) задаёт зависимости. Для проверки выполните `./gradlew :app:assembleDebug :app:checkConsumer`. В PowerShell используйте `.\gradlew.bat`.

@extra
