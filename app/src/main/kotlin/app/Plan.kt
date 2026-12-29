package at.sprout.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val shortMonth = DateTimeFormatter.ofPattern("LLL", Locale.GERMAN)
private val longMonth = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.GERMAN)
private fun LocalDate.short() = "$dayOfMonth.$monthValue."

/** Der sichtbare Zeitraum; [at] rechnet ein Datum in einen Anteil der Breite um. */
private class Scale(val start: LocalDate, val end: LocalDate) {
    private val days = ChronoUnit.DAYS.between(start, end).toFloat()
    fun at(d: LocalDate) = ChronoUnit.DAYS.between(start, d) / days
    operator fun contains(d: LocalDate) = d >= start && d < end
}

private const val PAGES = 400

/** Balkenplan zum Wischen: sechs Monate je Seite, nach dem Antippen eines Monats einer. */
@Composable
fun GanttView(items: Map<String, Record>, t: Timeline, today: LocalDate, open: (Record) -> Unit) {
    var first by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var zoom by rememberSaveable { mutableStateOf(false) }
    var closed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    key(zoom) {
        val months = if (zoom) 1L else 6L
        val anchor = YearMonth.parse(rememberSaveable { first })
        fun month(page: Int) = anchor.plusMonths((page - PAGES / 2) * months)
        val pager = rememberPagerState(PAGES / 2) { PAGES }
        val scope = rememberCoroutineScope()
        LaunchedEffect(pager.settledPage) { first = "${month(pager.settledPage)}" }
        val shown = month(pager.currentPage)
        val todayPage = PAGES / 2 + ChronoUnit.MONTHS.between(anchor, YearMonth.from(today)).floorDiv(months).toInt()
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Früher") }
                Text(if (zoom) shown.format(longMonth) else "${shown.format(shortMonth)} – ${shown.plusMonths(5).format(shortMonth)} ${shown.plusMonths(5).year}",
                    Modifier.weight(1f).testTag("range"), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                if (todayPage != pager.currentPage) TextButton({ scope.launch { pager.animateScrollToPage(todayPage) } }) { Text("Heute") }
                if (zoom) TextButton({ zoom = false }, Modifier.testTag("zoom-out")) { Text("6 Monate") }
                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Später") }
            }
            HorizontalPager(pager, Modifier.weight(1f).testTag("pager")) { p ->
                GanttPage(items, t, today, month(p), months, closed, { closed = it }, open) { first = "$it"; zoom = true }
            }
        }
    }
}

@Composable
private fun GanttPage(
    items: Map<String, Record>, t: Timeline, today: LocalDate, month: YearMonth, months: Long,
    closed: List<String>, setClosed: (List<String>) -> Unit, open: (Record) -> Unit, zoomTo: (YearMonth) -> Unit,
) {
    val zoom = months == 1L
    val scale = Scale(month.atDay(1), month.plusMonths(months).atDay(1))
    val lanes = remember(items, month, months) { Gantt.bars(items, t, scale.start, scale.end) }
    val people = remember(items) { people(items.values) }
    val base = t.birth ?: t.edd

    val scheme = MaterialTheme.colorScheme
    val lines = if (zoom) (0L..4L).map { scale.start.plusWeeks(it) }.filter { it in scale } else (0 until months).map { month.plusMonths(it).atDay(1) }
    val grid = Modifier.drawBehind {
        fun line(d: LocalDate, c: Color, w: Float, dash: PathEffect? = null) =
            (scale.at(d) * size.width).let { drawLine(c, Offset(it, 0f), Offset(it, size.height), w, pathEffect = dash) }
        lines.forEach { line(it, scheme.surfaceVariant, 1.dp.toPx()) }
        if (base in scale) line(base, scheme.primary, 2.dp.toPx(), PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        if (today in scale) line(today, scheme.onSurface, 2.dp.toPx())
    }

    val openVisit = rememberVisit(items, open)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp).testTag("axis")) {
            Row(Modifier.fillMaxWidth()) {
                if (zoom) lines.forEachIndexed { i, d ->
                    val days = ChronoUnit.DAYS.between(d, lines.getOrNull(i + 1) ?: scale.end)
                    Text(d.short(), Modifier.weight(days.toFloat()), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                } else (0 until months).map { month.plusMonths(it) }.forEach { m ->
                    Text(
                        m.format(shortMonth).trimEnd('.'),
                        Modifier.weight(m.lengthOfMonth().toFloat()).clickable(onClickLabel = "Vergrößern") { zoomTo(m) }
                            .testTag("month-$m").heightIn(min = 40.dp).wrapContentHeight(),
                        style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                    )
                }
            }
            Markers(scale, listOfNotNull(
                Triple(today, "Heute", scheme.onSurface), Triple(base, (if (t.birth == null) "Termin " else "Geburt ") + base.short(), scheme.primary),
            ).filter { it.first in scale })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("list"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
            if (lanes.isEmpty()) item { Text("In diesem Zeitraum ist nichts eingetragen.", Modifier.padding(vertical = 24.dp)) }
            lanes.forEach { (lane, bars) ->
                val isClosed = lane.name in closed
                item(lane.name) {
                    Box(Modifier.fillMaxWidth().then(grid).clickable(onClickLabel = if (isClosed) "Aufklappen" else "Zuklappen") {
                        setClosed(if (isClosed) closed - lane.name else closed + lane.name)
                    }.heightIn(min = 44.dp), Alignment.CenterStart) {
                        Text(lane.label + if (isClosed) " (${bars.size})" else "", Modifier.background(scheme.surface).padding(end = 8.dp),
                            style = MaterialTheme.typography.titleSmall, color = scheme.primary)
                    }
                }
                if (!isClosed) items(bars, { it.entry.record.id }) { b -> BarRow(b, scale, people, grid) { openVisit(b.together) } }
            }
        }
    }
}

/** Beschriftungen der senkrechten Linien; liegen sie zu nah beisammen, rückt die spätere nach rechts. */
@Composable
private fun Markers(scale: Scale, marks: List<Triple<LocalDate, String, Color>>) {
    val sorted = marks.sortedBy { it.first }
    Layout({
        sorted.forEach { (_, text, color) -> Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1) }
    }, Modifier.fillMaxWidth()) { parts, c ->
        val p = parts.map { it.measure(Constraints()) }
        val w = c.maxWidth
        val gap = 8.dp.roundToPx()
        val x = IntArray(p.size)
        p.forEachIndexed { i, b -> x[i] = (scale.at(sorted[i].first) * w - b.width / 2f).toInt().coerceIn(0, (w - b.width).coerceAtLeast(0)) }
        for (i in 1 until p.size) x[i] = maxOf(x[i], x[i - 1] + p[i - 1].width + gap)
        // Am rechten Rand rückt stattdessen die frühere nach links.
        for (i in p.indices.reversed()) x[i] = minOf(x[i], (if (i == p.lastIndex) w else x[i + 1] - gap) - p[i].width).coerceAtLeast(0)
        layout(w, p.maxOfOrNull { it.height } ?: 0) { p.forEachIndexed { i, b -> b.place(x[i], 0) } }
    }
}

private fun barDates(e: Entry): String {
    val until = e.until
    return when {
        until != null -> "${e.date.short()} – ${until.short()}"
        e.kind == Entry.Kind.TASK -> "bis ${e.date.short()}"
        else -> listOf(e.date.short(), e.record[K.TIME]).filter { it.isNotBlank() }.joinToString(", ")
    } + if (e.estimated) " (geschätzt)" else ""
}

@Composable
private fun BarRow(b: Gantt.Bar, scale: Scale, people: List<String>, grid: Modifier, onClick: () -> Unit) {
    val e = b.entry
    val scheme = MaterialTheme.colorScheme
    val who = e.record[K.ASSIGNEE]
    val color = when {
        e.done -> scheme.outline
        e.kind == Entry.Kind.PERIOD -> personColor(who, people)
        e.kind == Entry.Kind.EVENT -> scheme.primary
        e.kind == Entry.Kind.TASK -> scheme.tertiary
        else -> scheme.outline.copy(alpha = 0.7f)
    }
    val label = buildAnnotatedString {
        if (e.done) append("✓ ")
        append(e.record[K.TITLE])
        if (b.together.size > 1) append(" + ${b.together.size - 1} weitere")
        if (e.kind == Entry.Kind.PERIOD && who.isNotBlank()) append(", $who")
        withStyle(SpanStyle(color = scheme.onSurfaceVariant)) { append("  ${barDates(e)}") }
    }
    Layout({
        Text(label, Modifier.background(scheme.surface).padding(end = 4.dp), color = if (e.done) scheme.onSurfaceVariant else scheme.onSurface,
            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(when {
            !b.point -> Modifier.background(color, RoundedCornerShape(6.dp))
            e.kind == Entry.Kind.TASK -> Modifier.rotate(45f).background(color, RoundedCornerShape(2.dp))
            else -> Modifier.background(color, CircleShape)
        })
    }, Modifier.fillMaxWidth().then(grid).clickable(onClick = onClick).testTag("bar-${e.record.id}")) { (text, shape), c ->
        val w = c.maxWidth
        val thick = 12.dp.roundToPx()
        val left: Int
        val width: Int
        if (b.point) {
            width = thick
            left = (scale.at(b.from) * w - thick / 2f).toInt().coerceIn(0, w - thick)
        } else {
            val from = (scale.at(b.from) * w).toInt().coerceIn(0, w - thick)
            width = ((scale.at(b.to.plusDays(1)) * w).toInt().coerceAtMost(w) - from).coerceAtLeast(thick)
            left = from
        }
        val l = text.measure(Constraints(maxWidth = w))
        val s = shape.measure(Constraints.fixed(width, thick))
        val top = 4.dp.roundToPx()
        val gap = 6.dp.roundToPx()
        layout(w, maxOf(48.dp.roundToPx(), top + l.height + gap + thick + gap)) {
            l.place(left.coerceAtMost(w - l.width).coerceAtLeast(0), top)
            s.place(left, top + l.height + gap)
        }
    }
}
