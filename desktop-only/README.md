# Проверка Desktop JVM

Проекты `local` и `network` получают TileMap 0.1.0 из Maven Central. Для данных примеров нужны папки `desktop-only` и `sample/fixtures` из этого репозитория.

В корне TileMap на Windows x64 с JDK 21 выполните следующие команды.

~~~powershell
.\gradlew.bat -p desktop-only clean smoke
~~~

[local](local/src/main/kotlin/Main.kt) проверяет свои байты, маршрут, команду камеры и замену этажа. [network](network/src/main/kotlin/Main.kt) использует готовый клиент, проверяет обе перегрузки, оформление, выборку по области, расширение DSL и перехват до HTTP. Сетевой адрес указывает на закрытый порт loopback. Внешний поставщик не требуется. Для успешной загрузки на экране cache используется локальная картинка.

В каждом модуле появятся кадры `build/frames` и графы `build/graphs`. В runtime добавлены coroutines-swing и skiko-awt-runtime-windows-x64. Тест запускается без окна. Для интерактивного просмотра основной демонстрации в корне TileMap выполните `.\gradlew.bat :sample:runDesktop`.
