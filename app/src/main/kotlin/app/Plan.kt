package at.sprout.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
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
import kotlin.math.ceil
import kotlin.math.floor

private val shortMonth = DateTimeFormatter.ofPattern("LLL", Locale.GERMAN)
private val longMonth = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.GERMAN)
private fun LocalDate.short() = "$dayOfMonth.$monthValue."

/**
 * Zeitachse. Verschoben wird nur [origin]; gelesen wird es erst beim Anordnen und Zeichnen,
 * damit beim Schieben nicht jede Zeile neu aufgebaut werden muss.
 */
private class Axis(val ref: LocalDate, origin: MutableFloatState, span: MutableFloatState) {
    /** Tage zwischen [ref] und dem linken Rand */
    var origin by origin
    /** Sichtbare Tage */
    var span by span
    fun day(d: LocalDate) = ChronoUnit.DAYS.between(ref, d).toFloat()
    fun x(d: LocalDate, width: Int) = (day(d) - origin) / span * width
    val first: LocalDate get() = ref.plusDays(floor(origin).toLong())
    val last: LocalDate get() = ref.plusDays(ceil(origin + span).toLong() - 1)
    operator fun contains(d: LocalDate) = d in first..last
    /** Monat am linken Rand; ein paar Resttage davor zählen nicht. */
    val month: YearMonth get() = YearMonth.from(first.plusDays((span / 12).toLong()))
}

private const val OVERVIEW = 182f

/** Balkenplan zum stufenlosen Schieben. Zeilen behalten ihre Höhe, solange ihr Balken zu sehen ist. */
@Composable
fun GanttView(items: Map<String, Record>, t: Timeline, today: LocalDate, open: (Record) -> Unit) {
    val ref = rememberSaveable { YearMonth.from(today).atDay(1).toString() }
    val origin = rememberSaveable { mutableFloatStateOf(0f) }
    val span = rememberSaveable { mutableFloatStateOf(OVERVIEW) }
    val axis = remember(ref) { Axis(LocalDate.parse(ref), origin, span) }
    var closed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var width by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    val people = remember(items) { people(items.values) }
    val openVisit = rememberVisit(items, open)
    val base = t.birth ?: t.edd
    val zoom = axis.span < OVERVIEW

    val all = remember(items, t) { Gantt.bars(items, t, LocalDate.MIN, LocalDate.MAX) }
    // Von 0+0 bis zum letzten Eintrag
    val limits = remember(all, axis, t) {
        val from = axis.day(t.lmp)
        from..maxOf(from, all.values.flatten().maxOfOrNull { axis.day(it.to) - OVERVIEW / 2 } ?: from)
    }
    val scroll = rememberScrollableState { dx ->
        val before = axis.origin
        axis.origin = (before - dx / width * axis.span).coerceIn(limits)
        (before - axis.origin) / axis.span * width
    }
    val list = rememberLazyListState()
    fun moveTo(m: YearMonth) {
        scope.launch {
            val target = axis.day(m.atDay(1)).coerceIn(limits)
            scroll.animateScrollBy((axis.origin - target) / axis.span * width)
            axis.origin = target
            // „Heute“ zeigt auch die obersten Zeilen wieder, egal wohin man vorher geschoben hat.
            if (m == YearMonth.from(today)) list.scrollToItem(0)
        }
    }

    // Während des Schiebens fällt keine Zeile weg, erst danach wird aufgeräumt.
    var kept by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(all) {
        snapshotFlow {
            val (from, to) = axis.first to axis.last
            scroll.isScrollInProgress to all.values.flatten().filter { it.to >= from && it.from <= to }.map { it.entry.record.id }.toSet()
        }.collect { (moving, ids) -> kept = if (moving) kept + ids else ids }
    }
    val lanes by remember(all) { derivedStateOf {
        val (from, to) = axis.first to axis.last
        all.mapValues { (_, bars) -> bars.filter { it.to >= from && it.from <= to || it.entry.record.id in kept } }.filterValues { it.isNotEmpty() }
    } }
    KeepHeight(list, lanes.flatMap { (lane, bars) -> listOf(lane.name) + if (lane.name in closed) emptyList<String>() else bars.map { it.entry.record.id } })
    val ticks by remember(axis) { derivedStateOf {
        val months = generateSequence(YearMonth.from(axis.first)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(axis.last) }.toList()
        if (axis.span < OVERVIEW) months.flatMap { m -> listOf(1, 8, 15, 22, 29).filter { it <= m.lengthOfMonth() }.map(m::atDay) } else months.map { it.atDay(1) }
    } }

    val scheme = MaterialTheme.colorScheme
    val grid = Modifier.drawBehind {
        val w = size.width.toInt()
        fun line(d: LocalDate, c: Color, thick: Float, dash: PathEffect? = null) {
            val x = axis.x(d, w)
            if (x in 0f..size.width) drawLine(c, Offset(x, 0f), Offset(x, size.height), thick, pathEffect = dash)
        }
        ticks.forEach { line(it, scheme.surfaceVariant, 1.dp.toPx()) }
        line(base, scheme.primary, 2.dp.toPx(), PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        line(today, scheme.onSurface, 2.dp.toPx())
    }

    Column(Modifier.fillMaxSize().scrollable(scroll, Orientation.Horizontal).testTag("gantt")) {
        AxisHeader(axis, today, zoom, ::moveTo) {
            axis.origin = axis.day(axis.month.atDay(1)).coerceIn(limits); axis.span = OVERVIEW
        }
        Column(Modifier.padding(horizontal = 16.dp).onSizeChanged { width = it.width.coerceAtLeast(1) }.testTag("axis")) {
            Ticks(axis, ticks, zoom) { m -> axis.span = m.lengthOfMonth().toFloat(); axis.origin = axis.day(m.atDay(1)).coerceIn(limits) }
            Markers(axis, listOf(
                Triple(today, "Heute", scheme.onSurface), Triple(base, (if (t.birth == null) "Termin " else "Geburt ") + base.short(), scheme.primary),
            ))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("list"), list, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
            if (lanes.isEmpty()) item("none") { Text("In diesem Zeitraum ist nichts eingetragen.", Modifier.padding(vertical = 24.dp)) }
            lanes.forEach { (lane, bars) ->
                val isClosed = lane.name in closed
                item(lane.name, "lane") {
                    Box(Modifier.fillMaxWidth().then(grid).clickable(onClickLabel = if (isClosed) "Aufklappen" else "Zuklappen") {
                        closed = if (isClosed) closed - lane.name else closed + lane.name
                    }.heightIn(min = 44.dp), Alignment.CenterStart) {
                        Text(lane.label + if (isClosed) " (${bars.size})" else "", Modifier.background(scheme.surface).padding(end = 8.dp),
                            style = MaterialTheme.typography.titleSmall, color = scheme.primary)
                    }
                }
                if (!isClosed) items(bars, { it.entry.record.id }, { "bar" }) { b -> BarRow(b, axis, people, grid) { openVisit(b.together) } }
            }
        }
    }
}

/** Kommen über der obersten sichtbaren Zeile welche dazu oder fallen weg, bleibt sie trotzdem auf ihrer Höhe. */
@Composable
private fun KeepHeight(list: LazyListState, keys: List<String>) {
    val previous = remember { arrayOf(keys) }
    if (previous[0] == keys) return
    val anchor = Snapshot.withoutReadObservation { list.layoutInfo.visibleItemsInfo }
        .firstOrNull { it.contentType == "bar" && it.offset >= 0 && it.key in keys }
    SideEffect {
        previous[0] = keys
        if (anchor != null) list.requestScrollToItem(keys.indexOf(anchor.key), -anchor.offset)
    }
}

@Composable
private fun AxisHeader(axis: Axis, today: LocalDate, zoom: Boolean, moveTo: (YearMonth) -> Unit, overview: () -> Unit) {
    // Nur neu aufbauen, wenn sich der Text ändert, nicht bei jeder Bewegung.
    val month by remember(axis) { derivedStateOf { axis.month } }
    val end by remember(axis) { derivedStateOf { YearMonth.from(axis.last.minusDays((axis.span / 12).toLong())) } }
    val away by remember(axis, today) { derivedStateOf { today !in axis } }
    val step = if (zoom) 1L else 3L
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ moveTo(month.minusMonths(step)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Früher") }
        Text(
            if (zoom) month.format(longMonth) else month.format(shortMonth) + (if (month.year != end.year) " ${month.year}" else "") + " – ${end.format(shortMonth)} ${end.year}",
            Modifier.weight(1f).testTag("range"), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
        )
        if (away) TextButton({ moveTo(YearMonth.from(today)) }) { Text("Heute") }
        if (zoom) TextButton(overview, Modifier.testTag("zoom-out")) { Text("6 Monate") }
        IconButton({ moveTo(month.plusMonths(step)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Später") }
    }
}

/** Monate oder Wochen über dem Plan. Der erste Name bleibt am Rand stehen, bis ihn der nächste hinausschiebt. */
@Composable
private fun Ticks(axis: Axis, ticks: List<LocalDate>, zoom: Boolean, zoomTo: (YearMonth) -> Unit) = Layout({
    ticks.forEach { d ->
        key(d) {
            val m = YearMonth.from(d)
            Text(
                if (zoom) d.short() else m.format(shortMonth).trimEnd('.'),
                if (zoom) Modifier.padding(vertical = 10.dp)
                else Modifier.clickable(onClickLabel = "Vergrößern") { zoomTo(m) }.testTag("month-$m").heightIn(min = 40.dp).widthIn(min = 40.dp).wrapContentHeight(),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
            )
        }
    }
}, Modifier.fillMaxWidth().clipToBounds()) { parts, c ->
    val p = parts.map { it.measure(Constraints()) }
    layout(c.maxWidth, p.maxOfOrNull { it.height } ?: 0) {
        p.forEachIndexed { i, b ->
            val next = ticks.getOrNull(i + 1)?.let { axis.x(it, c.maxWidth) - b.width } ?: Float.MAX_VALUE
            b.place(minOf(maxOf(axis.x(ticks[i], c.maxWidth), 0f), maxOf(next, axis.x(ticks[i], c.maxWidth))).toInt(), 0)
        }
    }
}

/** Beschriftungen der senkrechten Linien; liegen sie zu nah beisammen, rückt die spätere nach rechts. */
@Composable
private fun Markers(axis: Axis, marks: List<Triple<LocalDate, String, Color>>) {
    val sorted = marks.sortedBy { it.first }
    Layout({
        sorted.forEach { (_, text, color) -> Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1) }
    }, Modifier.fillMaxWidth()) { parts, c ->
        val all = parts.map { it.measure(Constraints()) }
        val w = c.maxWidth
        val gap = 8.dp.roundToPx()
        layout(w, all.maxOfOrNull { it.height } ?: 0) {
            val seen = sorted.indices.filter { axis.x(sorted[it].first, w) in 0f..w.toFloat() }
            val p = seen.map { all[it] }
            val x = IntArray(p.size) { i -> (axis.x(sorted[seen[i]].first, w) - p[i].width / 2f).toInt().coerceIn(0, (w - p[i].width).coerceAtLeast(0)) }
            for (i in 1 until p.size) x[i] = maxOf(x[i], x[i - 1] + p[i - 1].width + gap)
            // Am rechten Rand rückt stattdessen die frühere nach links.
            for (i in p.indices.reversed()) x[i] = minOf(x[i], (if (i == p.lastIndex) w else x[i + 1] - gap) - p[i].width).coerceAtLeast(0)
            p.forEachIndexed { i, b -> b.place(x[i], 0) }
        }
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
private fun BarRow(b: Gantt.Bar, axis: Axis, people: List<String>, grid: Modifier, onClick: () -> Unit) {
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
            left = (axis.x(b.from, w) - thick / 2f).toInt().coerceIn(0, w - thick)
        } else {
            val from = axis.x(b.from, w).toInt().coerceIn(0, w - thick)
            width = (axis.x(b.to.plusDays(1), w).toInt().coerceAtMost(w) - from).coerceAtLeast(thick)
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
