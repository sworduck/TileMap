# TileMap · Редактор линии и полигона

[Проверка восстановления черновика](recovery.md) · [River Walk с правкой в памяти](../showcase/README.md)

[Подключение и API](API.md) · [Простой вариант](SIMPLE.md) · [Участок с отверстиями](POLYGON.md)

Откройте [examples/](../) в Android Studio, выберите **simple-editor** для готовых элементов управления или **geometry-editor** для своей панели и сохранения черновика. Нажмите **Run**. Оба приложения используют `tilemap-editor` из Maven Central. Нужны Gradle JDK 21, SDK 36 и устройство с API 24 или новее. После сборки примеры работают без сети.

### Попробовать

1. Потяните любую пронумерованную точку. Оранжевые отрезки следуют за пальцем. Отпустите его и нажмите «Назад», затем «Повтор».
2. Потяните «+» между вершинами и отпустите в стороне от линии. За один шаг добавится точка в новом месте. Короткое нажатие на «+» вставляет середину отрезка.
3. Нажмите на номер и выберите «Прицел». Двигайте карту под неподвижным прицелом. После остановки нажмите «Применить». Для выхода без изменения трека нажмите «Отмена» или системную кнопку возврата. Положение карты сохраняется.
4. Для короткого отрезка выберите его начало и нажмите «Вставить». У последней точки вставка идёт перед ней. При нажатии «Удалить» останутся минимум две вершины.
5. «Сброс» предлагает отменить все правки с момента сохранения. Касание фона снимает выделение. Системная кнопка возврата во время переноса отменяет текущий жест. Кнопка «Назад» на панели отменяет уже принятую правку.

### Что скопировать в своё приложение

- [MapScreen.kt](src/main/kotlin/example/MapScreen.kt) показывает карту, пример панели управления, подсказки и локализацию.
- [LineEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/LineEditor.kt) добавляет расширение `lineEditor`, ручки и рисование предпросмотра.
- [LineEditorState.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/LineEditorState.kt) координирует перемещение, вставку и прицел.
- [EditGeometry.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/EditGeometry.kt), [VertexChange.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/VertexChange.kt), [GeometryEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/GeometryEditor.kt) и [RememberEditor.kt](../../tilemap-editor/src/commonMain/kotlin/dev/tilemap/editor/RememberEditor.kt) описывают модель правок, историю и проверку версий.

Для интеграции подключите `io.github.sworduck:tilemap-editor:0.2.0` и импортируйте `dev.tilemap.editor.*`. В исходниках примера нет дополнительного SDK карт или зависимости на Android View. Смотрите [восстановление черновика и переключение между картами](LIFECYCLE.md).
