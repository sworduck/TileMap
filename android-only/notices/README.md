# Сторонние компоненты

[MapComposeMP 1.1.7](https://github.com/p-lr/MapComposeMP/tree/78500f506ca4f6bf3bd80c189966164251fdabff) разработан Pierre Laurence и участниками проекта. TileMap включает изменённый код библиотеки в отдельном внутреннем пакете. Изменены видимость, параметры компиляции, обработка длительных жестов и порядок загрузки видимых тайлов. Условия указаны в [лицензии проекта](https://github.com/p-lr/MapComposeMP/blob/78500f506ca4f6bf3bd80c189966164251fdabff/LICENSE).

В сетевом модуле использован список заблокированных ключей из [OkHttp 5.5.1](https://github.com/square/okhttp/tree/parent-5.5.1), © 2026 OkHttp Authors, Apache License 2.0. Дайджесты из `CertificateBlocklist.kt` переведены в формат открытого API CertificatePinner. Проверка выполняется до отправки HTTP-запроса.

[Список зависимостей Android](dependencies.csv) содержит координаты Maven, название лицензии в POM, варианты приложения и ссылки на метаданные. Включены родительские модули и платформенные варианты до оптимизации R8. Часть модулей предоставляет только метаданные.

- [Apache License 2.0](Apache-2.0.txt) — MapComposeMP, AndroidX, Compose, Kotlin, Ktor, OkHttp и другие компоненты, отмеченные в списке.
- [MIT](slf4j-MIT.txt) — slf4j-api 2.0.17, QOS.ch Sarl.

Собственный код TileMap распространяется по [MIT](TileMap-MIT.txt). Для встроенных фрагментов MapComposeMP и OkHttp действует [Apache-2.0](Apache-2.0.txt). Лицензии зависимостей указаны отдельно. Условия поставщика карт, атрибуцию и разрешения на кэширование необходимо проверить для выбранного источника.
