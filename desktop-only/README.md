# Проверка Desktop JVM

Отдельная Gradle-сборка на Kotlin JVM и Compose Compiler. Проекты local и network получают опубликованные зависимости из `../android-only/repository`. Для запуска нужны все варианты Maven из исходного проекта, включая Desktop. В архив Android Studio включены только варианты для Android.

В корне TileMap на Windows x64 с JDK 21 выполните следующие команды.

~~~powershell
.\gradlew.bat "-Dmaven.repo.local=$pwd/android-only/repository" :tilemap:publishToMavenLocal :tilemap-ktor:publishToMavenLocal
.\gradlew.bat -p desktop-only clean smoke
~~~

[local](local/src/main/kotlin/Main.kt) проверяет свои байты, маршрут, команду камеры и замену этажа. [network](network/src/main/kotlin/Main.kt) использует готовый клиент, проверяет обе перегрузки, оформление, выборку по области, расширение DSL и перехват до HTTP. Сетевой адрес указывает на закрытый порт loopback. Внешний поставщик не требуется. Для успешной загрузки на экране cache используется локальная картинка.

В каждом модуле появятся кадры `build/frames` и графы `build/graphs`. В runtime добавлены coroutines-swing и skiko-awt-runtime-windows-x64. Тест запускается без окна. Для интерактивного просмотра основной демонстрации в корне TileMap выполните `.\gradlew.bat :sample:runDesktop`.
