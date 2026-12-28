package com.cottoloed.tesmcomposemap

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal data class Check(val id: String, val title: String, val steps: String, val expected: String)

internal val liveChecks = listOf(
    Check("O01", "Первый экран",
        "Не двигайте карту. Дождитесь появления улиц и остановки счётчика.",
        "Петербург, z 16. Читаются подписи, видны линия, метка площади и © OpenStreetMap. При повторном открытии допустимо 0 запросов."),
    Check("O02", "Переключение слоёв",
        "На загруженной карте нажмите метку. Выключите и верните линию. Не двигайте карту.",
        "Выбор сохранился. В отчёте одна метка, ноль нажатий на фон и ноль новых запросов."),
    Check("O03", "Стыки при сдвиге",
        "Если есть запас, медленно сдвиньте карту на четверть ширины. Дождитесь края и нажмите «К центру».",
        "На новом краю допустимы запросы. Дороги и набережные непрерывны, знакомые кварталы вернулись на место."),
    Check("O04", "Чёткость подписей",
        "Необязательно. Только при достаточном запасе на целый экран нажмите «+» один раз. Дождитесь загрузки. Нажмите «К центру».",
        "На z 17 подписи становятся чёткими. После возврата на z 16 нет старых фрагментов. При нехватке тайлов пропустите.")
)

internal val checks = listOf(
    Check("R01", "Привязка метки",
        "От центра медленно сдвиньте карту на ширину значка, затем верните. Следите за нижним кончиком метки и синим кольцом.",
        "Кольцо, линия и кончик движутся вместе с улицей. После остановки нет скачка. В центре кольцо совпадает с крестом."),
    Check("R02", "Метка или фон",
        "С включёнными метками нажмите середину центральной метки. Начните с неё короткое перетаскивание, отпустите и коснитесь пустой карты.",
        "В отчёте ровно одна метка и один фон. Перетаскивание сдвигает карту без дополнительного выбора."),
    Check("R03", "Отмена анимации",
        "Нажмите «Прервать полёт» поверх карты. После остановки сдвиньте карту пальцем. Проверьте «К центру» и ещё один сдвиг.",
        "В отчёте stop +1. При stop +0 пропустите замер. Обе прокрутки работают. Центр не отскакивает к старой цели. После остановки idle стабилен."),
    Check("R04", "Нижняя панель",
        "Откройте «Панель». Сначала сместится только крест. Нажмите «К центру» при открытой панели и посмотрите итог. После закрытия снова нажмите «К центру».",
        "До команды расстояние равно половине высоты панели. После команды кольцо и крест совпадают. Ориентир на z 16 — до 2 px."),
    Check("R05", "Возврат меток",
        "Уменьшите масштаб щипком или кнопкой «−», сдвиньте карту и нажмите «К центру». Спрячьте и верните метки. Нажмите центральную.",
        "Все метки внутри окна восстановлены и доступны. Пропуски фона на новом масштабе возможны в режиме кэша."),
    Check("R06", "Повторное чтение",
        "На исходном масштабе нажмите «Перечитать». На OSM будет использован только кэш. Дождитесь восстановления карты.",
        "Ранее видимая область возвращается без сети. На OSM растёт число чтений с диска. Сравните пропуски и ошибки."),
    Check("R07", "Доступность",
        "С включённым TalkBack найдите центральную метку, активируйте один раз и перейдите к кнопкам масштаба.",
        "Метка имеет имя. Один выбор, ноль нажатий на фон. У кнопок понятные названия."),
    Check("R08", "Две метки в одной точке",
        "Нажмите верхнюю оранжевую метку. Выберите «Сменить порядок» и нажмите верхнюю метку ещё раз.",
        "Сначала выбрана «Вторая», затем исходная центральная метка. Два выбора, ноль нажатий на фон."),
    Check("R09", "Медленный сдвиг",
        "На пустом месте сдвиньте карту на 50 dp за полсекунды. Верните центр. Повторите за 3 секунды, начните двигаться сразу. Дождитесь остановки.",
        "Сравните оба сдвига. Если медленный жест не сработал, сохраните итог и запишите длительность. Проверьте, работает ли следующий обычный жест.")
)

// Read counters only on demand. Never log URLs, map coordinates or exception messages.
internal class Observations {
    var pins = 0
    var background = 0
    var idle = 0
    var errors = 0
    var stops = 0
    var lastFailure = "—"
    var history = ""
    fun pin(label: String) {
        pins++
        history = (history + " " + label).takeLast(80)
    }
}

internal data class Reading(
    val time: Long, val view: String, val pins: Int, val background: Int,
    val idle: Int, val errors: Int, val stops: Int, val history: String, val lastFailure: String,
    val traffic: Traffic?
) {
    fun compare(before: Reading): String = buildString {
        appendLine("Метки +${pins-before.pins} · Фон +${background-before.background} · idle +${idle-before.idle}")
        appendLine("Ошибки +${errors-before.errors} · stop +${stops-before.stops} · ${time-before.time} мс")
        if (pins > before.pins) appendLine("Последние выборы за сеанс ·$history")
        if (lastFailure != "—") appendLine("Последняя ошибка за сеанс · $lastFailure")
        appendLine("До · ${before.view}")
        appendLine("После · $view")
        if (traffic != null && before.traffic != null) {
            val a = before.traffic
            val b = traffic
            appendLine("Сеть +${b.attempts-a.attempts} · диск +${b.hits-a.hits} · блок +${b.blocked-a.blocked}")
            appendLine("Повтор +${b.repeated-a.repeated} · отмена +${b.cancelled-a.cancelled} · пусто +${b.empty-a.empty}")
            appendLine("Сбоев загрузчика +${b.failures-a.failures} · данные +${b.bytes-a.bytes} Б")
            append("За сеанс · сеть ${b.attempts}/$MAX_CALLS · диск ${b.hits} · блок ${b.blocked}")
            if (b.busy || a.busy) append(" · есть незавершённый запрос на границе замера")
            if (b.cacheFailed) append(" · сбой записи")
            if (b.paused) append(" · пауза")
        }
    }.trim()
}

internal class Checkbook {
    var active by mutableStateOf<Check?>(null)
    var before: Reading? = null
    val reports = mutableStateListOf<String>()
    fun clearActive() {
        active = null
        before = null
    }
}

@Composable
internal fun CheckDialog(
    book: Checkbook, session: RequestBudget?, read: () -> Reading, close: () -> Unit
) {
    val context = LocalContext.current
    val frozen = session?.cacheOnly?.collectAsState()?.value == true
    val live = session != null && !frozen
    val active = book.active
    val mode = if (live) "OSM" else if (frozen) "OSM · кэш" else "Локально"
    val measurement = remember { active to book.before?.let { read().compare(it) } }
    val diff = measurement.second.takeIf { active == measurement.first }
    fun finish(result: String) {
        book.reports.add("${active?.id} $result · $mode\n$diff")
        book.clearActive()
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (active == null) "Сценарии · $mode" else "${active.id} · ${active.title}") },
        text = {
            key(active, mode) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active == null) {
                        if (live) {
                            Text("Один проход. Перед жестами дождитесь полной картинки. При 403 или 429 завершите сеанс.")
                            OutlinedButton(onClick = { session?.freeze() }) { Text("Только кэш") }
                            Text("Откроет ${checks.size} проверок и запретит новые запросы до конца сеанса. Начатый запрос может завершиться.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("Перед каждой проверкой верните метки, линию и центр. Нажмите код в шапке для записи результата.")
                            if (frozen) Text("Вне загруженного участка возможны пробелы. Сеть отключена для новых тайлов.")
                        }
                        for (check in if (live) liveChecks else checks) {
                            OutlinedButton(onClick = {
                                book.before = read()
                                book.active = check
                            }, modifier = Modifier.fillMaxWidth()) { Text("${check.id} · ${check.title}") }
                        }
                        if (!live && !frozen) Text("Для O01–O04 откройте OpenStreetMap на основном экране.")
                        if (book.reports.isNotEmpty()) {
                            TextButton(onClick = {
                                val header = "tesmcomposemap · SDK ${Build.VERSION.SDK_INT} · ${Build.MODEL}"
                                val text = book.reports.joinToString("\n\n", prefix = "$header\n")
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("TileMap", text))
                                Toast.makeText(context, "Отчёт скопирован", Toast.LENGTH_SHORT).show()
                            }) { Text("Копировать отчёт (${book.reports.size})") }
                            book.reports.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    } else {
                        Text(active.steps)
                        Text(active.expected, color = MaterialTheme.colorScheme.primary)
                        if (diff != null) {
                            Text(diff, style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(onClick = { finish("PASS") }) { Text("Прошёл") }
                                TextButton(onClick = { finish("FAIL") }) { Text("Сбой") }
                            }
                            TextButton(onClick = { finish("SKIP") }) { Text("Пропустить") }
                        } else {
                            Text("Нажмите «К карте». После действия откройте итог по коду в шапке.")
                            TextButton(onClick = { book.clearActive() }) { Text("К списку") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("К карте") } }
    )
}
