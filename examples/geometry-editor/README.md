# TileMap · Редактор линии

[Подключение и API](API.md) · [Сборка и проверка](../../tilemap-editor/README.md) · Аудит прототипа

Из корня TileMap выполните одну из команд. Первая создаёт обычный проект Android с простым редактором, вторая — KMP с редактированием полигона. Для каждой команды нужен новый каталог.

~~~sh
python -B examples/geometry-editor/prepare.py android build/editor --variant simple
python -B examples/geometry-editor/prepare.py kmp build/polygon --polygon
~~~

В Android Studio откройте созданный каталог с `settings.gradle.kts`. Выберите Gradle JDK 21. В примере используются Android SDK 36, minSdk 24, Gradle 8.14.9, AGP 8.13.2 и Kotlin 2.4.21. На первой сборке Gradle может загрузить зависимости. Gradle получает библиотеку из Maven Central. Схема города уже включена. Запущенному приложению не нужны ключ, GPS и сеть.

### Попробовать

1. Потяните любую пронумерованную точку. Оранжевые отрезки следуют за пальцем. Отпустите его и нажмите «Назад», затем «Повтор».
2. Потяните «+» между вершинами и отпустите в стороне от линии. За один шаг добавится точка в новом месте. Короткое нажатие на «+» вставляет середину отрезка.
3. Нажмите на номер и выберите «Прицел». Двигайте карту под неподвижным прицелом. После остановки нажмите «Применить». Для выхода без изменения трека нажмите «Отмена» или системную кнопку возврата. Положение карты сохраняется.
4. Для короткого отрезка выберите его начало и нажмите «Вставить». У последней точки вставка идёт перед ней. При нажатии «Удалить» останутся минимум две вершины.
5. «Сброс» предлагает отменить все правки с момента сохранения. Касание фона снимает выделение. Системная кнопка возврата во время переноса отменяет текущий жест. Кнопка «Назад» на панели отменяет уже принятую правку.

### Что скопировать в своё приложение

- [MapScreen.kt](MapScreen.kt) показывает карту, пример панели управления, подсказки и локализацию.
- [LineEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/LineEditor.kt) добавляет расширение `lineEditor`, ручки и рисование предпросмотра.
- [LineEditorState.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/LineEditorState.kt) координирует перемещение, вставку и прицел.
- [EditGeometry.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/EditGeometry.kt), [VertexChange.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/VertexChange.kt), [GeometryEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/GeometryEditor.kt) и [RememberEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/RememberEditor.kt) описывают модель правок, историю и проверку версий.

Для интеграции подключите `io.github.sworduck:tilemap-editor:0.1.0` и импортируйте `dev.tilemap.editor.*`. В исходниках примера нет дополнительного SDK карт или зависимости на Android View. Смотрите [восстановление черновика и переключение между картами](LIFECYCLE.md).

## Проверка в репозитории

[Редактор участка с отверстиями](POLYGON.md)

Руководство по редактированию линии · Модель редактора
