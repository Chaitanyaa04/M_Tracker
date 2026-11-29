package com.mtracker.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

fun trendSeries(txns: List<Txn>, accs: List<Account>, lo: Long, hi: Long): List<Double> {
    val z = ZoneId.systemDefault()
    val opening = accs.sumOf { it.openingBalance }
    val flows = txns.filter { it.accountDelta() != 0.0 }.sortedBy { it.date }
    if (flows.isEmpty()) return emptyList()
    val d0 = Instant.ofEpochMilli(if (lo == 0L) flows.first().date else lo).atZone(z).toLocalDate()
    val d1 = Instant.ofEpochMilli(minOf(hi, today())).atZone(z).toLocalDate()
    val n = (ChronoUnit.DAYS.between(d0, d1).toInt() + 1).coerceIn(1, 4000)
    val out = ArrayList<Double>(n)
    var run = 0.0
    var idx = 0
    for (i in 0 until n) {
        val dm = dayMillis(d0.plusDays(i.toLong()))
        while (idx < flows.size && flows[idx].date <= dm) {
            val t = flows[idx++]
            run += t.accountDelta()
        }
        out.add(opening + run)
    }
    if (out.size <= 240) return out
    val step = out.size / 240.0
    return (0 until 240).map { out[(it * step).toInt()] } + out.last()
}

private fun prettyDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    .format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))

private fun rangeText(lo: Long, hi: Long): String {
    val end = if (hi == Long.MAX_VALUE) System.currentTimeMillis() else hi
    return if (lo == 0L) "from ${prettyDate(end)}" else "${prettyDate(lo)} – ${prettyDate(end)}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val accs by vm.orderedAccounts.collectAsState()
    var range by rememberSaveable { mutableIntStateOf(0) }
    var cFrom by rememberSaveable { mutableLongStateOf(0L) }
    var cTo by rememberSaveable { mutableLongStateOf(0L) }
    var showRange by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    var flowMode by rememberSaveable { mutableIntStateOf(FLOW_WEEK) }
    val ranges = listOf("1M" to 1, "3M" to 3, "6M" to 6, "1Y" to 12, "All" to 0)

    val (lo, hi) = if (range == 5 && cTo != 0L) cFrom to cTo
    else if (range == 5) 0L to Long.MAX_VALUE
    else {
        val m = ranges[range].second
        (if (m == 0) 0L else dayMillis(LocalDate.now().minusMonths(m.toLong()))) to Long.MAX_VALUE
    }
    val ex = remember(txns, lo, hi) { txns.filter { it.type == "EXPENSE" && it.date in lo..hi } }
    val total = ex.sumOf { it.myAmount }
    val cats = remember(ex) { ex.groupBy { it.category }.map { it.key to it.value.sumOf { t -> t.myAmount } }.sortedByDescending { it.second } }
    val merchants = remember(ex) {
        ex.filter { it.merchant.isNotBlank() }.groupBy { it.merchant.trim() }
            .map { it.key to it.value.sumOf { t -> t.myAmount } }.sortedByDescending { it.second }
    }
    val tags = remember(ex) {
        ex.filter { it.tag.isNotBlank() }.groupBy { "#" + it.tag.trim() }
            .map { it.key to it.value.sumOf { t -> t.myAmount } }.sortedByDescending { it.second }
    }
    val series = remember(txns, accs, lo, hi) { trendSeries(txns, accs.filter { !it.archived }, lo, hi) }

    val z = ZoneId.systemDefault()
    val startDate = Instant.ofEpochMilli(if (lo == 0L) (ex.minOfOrNull { it.date } ?: today()) else lo).atZone(z).toLocalDate()
    val endDate = Instant.ofEpochMilli(minOf(hi, System.currentTimeMillis())).atZone(z).toLocalDate()
    val days = (ChronoUnit.DAYS.between(startDate, endDate) + 1).coerceAtLeast(1)
    val dailyAvg = total / days
    val biggestDay = ex.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.myAmount } }.maxByOrNull { it.value }
    var d = startDate
    val weekdayTotals = DoubleArray(7)
    ex.forEach { weekdayTotals[Instant.ofEpochMilli(it.date).atZone(z).toLocalDate().dayOfWeek.value - 1] += it.myAmount }
    val weekdayCounts = IntArray(7)
    d = startDate
    while (!d.isAfter(endDate) && ChronoUnit.DAYS.between(startDate, d) < 4000) {
        weekdayCounts[d.dayOfWeek.value - 1]++
        d = d.plusDays(1)
    }
    val weekdayAvgs = DoubleArray(7) { i -> if (weekdayCounts[i] > 0) weekdayTotals[i] / weekdayCounts[i] else 0.0 }

    val previous: Triple<Long, Long, Double>? = remember(txns, range, cFrom, cTo) {
        when {
            range == 5 && cTo != cFrom && cTo > cFrom -> {
                val len = cTo - cFrom
                Triple(cFrom - len, cFrom, txns.filter { it.type == "EXPENSE" && it.date in (cFrom - len) until cFrom }.sumOf { it.myAmount })
            }
            range == 5 -> null
            else -> {
                val m = ranges[range].second
                if (m == 0) null else {
                    val to = dayMillis(LocalDate.now().minusMonths(m.toLong()))
                    val from = dayMillis(LocalDate.now().minusMonths((m * 2).toLong()))
                    Triple(from, to, txns.filter { it.type == "EXPENSE" && it.date in from until to }.sumOf { it.myAmount })
                }
            }
        }
    }

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(24.dp, 16.dp, 24.dp, 16.dp)) {
                Cap("Total spend", color = L.text)
                Spacer(Modifier.height(8.dp))
                Num(inr(total), size = 44.sp, weight = FontWeight.Light)
                Spacer(Modifier.height(2.dp))
                Text(rangeText(lo, minOf(hi, System.currentTimeMillis())), color = L.muted.copy(alpha = 0.72f), fontSize = 12.sp)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ranges.forEachIndexed { i, r -> Chip(r.first, range == i) { range = i } }
                    Chip(if (range == 5 && cTo != 0L) "Custom ✓" else "Custom", range == 5) { showRange = true }
                }
            }
            Hairline()
        }
        // Cash flow is the quickest answer to "where did my money go?", so keep it up front.
        item { CashFlow(txns, flowMode, { flowMode = it }, { l, a, b -> period = Triple(l, a, b) }) }
        item {
            Column(Modifier.padding(24.dp, 20.dp)) {
                Cap("What stands out", color = L.text)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InsightCard(
                        "Daily average", inr(dailyAvg), "$days days counted", rangeText(lo, minOf(hi, System.currentTimeMillis())),
                        modifier = Modifier.weight(1f)
                    )
                    InsightCard(
                        "Biggest day", biggestDay?.let { inr(it.value) } ?: "—",
                        biggestDay?.key?.let { dayLabel(it) } ?: "No spending yet",
                        biggestDay?.key?.let { prettyDate(it) } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InsightCard(
                        "Top head", cats.firstOrNull()?.first ?: "—",
                        cats.firstOrNull()?.let { inr(it.second) } ?: "No data",
                        rangeText(lo, minOf(hi, System.currentTimeMillis())),
                        modifier = Modifier.weight(1f)
                    )
                    InsightCard(
                        "Top merchant", merchants.firstOrNull()?.first ?: "—",
                        merchants.firstOrNull()?.let { inr(it.second) } ?: "No data",
                        rangeText(lo, minOf(hi, System.currentTimeMillis())),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Hairline()
        }
        if (previous != null) item {
            ComparisonCard(
                current = total, previous = previous.third,
                currentLabel = rangeText(lo, minOf(hi, System.currentTimeMillis())),
                previousLabel = rangeText(previous.first, previous.second)
            )
            Hairline()
        }
        item {
            Column(Modifier.padding(24.dp, 20.dp)) {
                Cap("Balance trend", color = L.text)
                Spacer(Modifier.height(8.dp))
                if (series.size >= 2) {
                    val first = series.first(); val last = series.last(); val delta = last - first
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Num(inrS(last), size = 26.sp, weight = FontWeight.Light)
                        Num(
                            (if (delta >= 0) "▲ +" else "▼ −") + inr(delta) +
                                (if (first != 0.0) "  " + String.format(Locale.US, "%.1f", abs(delta / first) * 100) + "%" else ""),
                            size = 13.sp, color = if (delta >= 0) L.green else L.red
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    TrendChart(series)
                    Text(rangeText(lo, minOf(hi, System.currentTimeMillis())), color = L.muted.copy(alpha = 0.72f), fontSize = 11.sp)
                } else Text("Log a few transactions to see your trend.", color = L.muted, fontSize = 13.sp)
            }
            Hairline()
        }
        item {
            WeekdayPattern(weekdayAvgs)
            Hairline()
        }
        item { Ranked("Spend by head", cats, heads = true) }
        item { Ranked("Top merchants", merchants) }
        item { Ranked("Spend by tag", tags) }
        item { Spacer(Modifier.height(96.dp)) }
    }

    period?.let { PeriodSheet(it.first, it.second, it.third, vm) { period = null } }

    if (showRange) {
        val st = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton({
                    val a = st.selectedStartDateMillis; val b = st.selectedEndDateMillis
                    if (a != null && b != null) { cFrom = pickerToLocal(a); cTo = pickerToLocal(b); range = 5 }
                    showRange = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ showRange = false }) { Text("Cancel") } }
        ) { DateRangePicker(st, modifier = Modifier.height(500.dp)) }
    }
}

@Composable
private fun InsightCard(
    label: String, value: String, note: String, date: String,
    modifier: Modifier = Modifier, tint: Color = L.text
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.height(120.dp).clip(shape).background(L.surface)
            .border(1.dp, L.border, shape).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Cap(label, color = L.muted)
        Text(value, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Column {
            Text(note, color = L.muted, fontSize = 11.sp, maxLines = 1)
            Text(date, color = L.muted.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ComparisonCard(current: Double, previous: Double, currentLabel: String, previousLabel: String) {
    val diff = current - previous
    val pct = if (previous > 0.004) abs(diff / previous) * 100 else null
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.padding(horizontal = 24.dp, vertical = 12.dp).fillMaxWidth().clip(shape)
            .background(L.surface).border(1.dp, L.border, shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Cap("Compared with the previous period", color = L.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Cap("This period", color = L.muted)
                Num(inr(current), size = 17.sp)
                Text(currentLabel, color = L.muted.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                Cap("Previous", color = L.muted)
                Num(inr(previous), size = 17.sp, color = L.muted)
                Text(previousLabel, color = L.muted.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Num(
                (if (diff >= 0) "▲ +" else "▼ −") + inr(diff) +
                    (pct?.let { "  " + String.format(Locale.US, "%.1f", it) + "%" } ?: ""),
                size = 14.sp, color = if (diff >= 0) L.red else L.green
            )
            Text(if (diff >= 0) "spending went up" else "spending went down", color = L.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun WeekdayPattern(avgs: DoubleArray) {
    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val max = avgs.maxOrNull() ?: 0.0
    val busiest = avgs.indexOfMax()
    Column(Modifier.padding(24.dp, 20.dp)) {
        Cap("Weekly rhythm", color = L.text)
        Spacer(Modifier.height(4.dp))
        Text("Average spend on each weekday in this period.", color = L.muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            avgs.forEachIndexed { i, v ->
                val h = (if (max > 0) v / max * 64.0 else 0.0).coerceAtLeast(2.0).toFloat().dp
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(5.dp, 5.dp, 2.dp, 2.dp))
                                .background(if (i == busiest) L.accent else L.border)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(labels[i], color = if (i == busiest) L.text else L.muted.copy(alpha = 0.72f), fontSize = 10.sp)
                    Text(if (max > 0) inr(v) else "—", color = L.muted, fontSize = 9.sp, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            if (max > 0) "${labels[busiest]} is your heaviest spend day." else "No spending in this period yet.",
            color = L.muted, fontSize = 12.sp
        )
    }
}

private fun DoubleArray.indexOfMax(): Int {
    var best = 0
    for (i in 1 until size) if (this[i] > this[best]) best = i
    return best
}

@Composable
fun TrendChart(v: List<Double>) {
    val line = L.text
    val base = L.border
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val mn = v.min(); val mx = v.max()
        val span = if (mx - mn > 0) mx - mn else 1.0
        val pad = 4.dp.toPx()
        val path = Path()
        v.forEachIndexed { i, y ->
            val px = size.width * i / (v.size - 1)
            val py = size.height - pad - ((y - mn) / span * (size.height - 2 * pad)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawLine(base, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        drawPath(path, line, style = Stroke(width = 1.5.dp.toPx()))
    }
}

private data class FlowRow(val label: String, val date: String, val value: Double, val range: Pair<Long, Long>)

private const val FLOW_DAY = 0
private const val FLOW_MONTH = 1   // kept so existing saved preference still means Month
private const val FLOW_WEEK = 2

@Composable
fun CashFlow(txns: List<Txn>, mode: Int, onMode: (Int) -> Unit, onOpen: (String, Long, Long) -> Unit) {
    val flows = remember(txns) { txns.filter { it.type == "EXPENSE" || it.type == "INCOME" } }
    fun net(a: Long, b: Long) = flows.filter { it.date >= a && it.date < b }.sumOf { if (it.type == "INCOME") it.amount else -it.myAmount }
    val rows: List<FlowRow> = when (mode) {
        FLOW_WEEK -> (0..5).map { k ->
            val now = LocalDate.now()
            val monday = now.minusDays((now.dayOfWeek.value - 1).toLong()).minusWeeks(k.toLong())
            val a = dayMillis(monday); val b = dayMillis(monday.plusWeeks(1))
            FlowRow(
                "Week",
                "${monday.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))} – " +
                    monday.plusDays(6).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)),
                net(a, b), a to b
            )
        }
        FLOW_MONTH -> (0..5).map { k ->
            val month = LocalDate.now().withDayOfMonth(1).minusMonths(k.toLong())
            val a = dayMillis(month); val b = dayMillis(month.plusMonths(1))
            FlowRow(
                month.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)),
                month.format(DateTimeFormatter.ofPattern("yyyy", Locale.ENGLISH)),
                net(a, b), a to b
            )
        }
        else -> (0..6).map { k ->
            val day = LocalDate.now().minusDays(k.toLong())
            val a = dayMillis(day); val b = dayMillis(day.plusDays(1))
            FlowRow(
                day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)),
                day.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)),
                net(a, b), a to b
            )
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(24.dp, 24.dp, 24.dp, 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Cap("Cash flow · tap for details", color = L.text)
            SegmentedChoice(
                labels = listOf("Day", "Week", "Month"),
                selected = when (mode) { FLOW_WEEK -> 1; FLOW_MONTH -> 2; else -> 0 },
                onSelect = { onMode(when (it) { 1 -> FLOW_WEEK; 2 -> FLOW_MONTH; else -> FLOW_DAY }) },
                compact = true
            )
        }
        Hairline()
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(row.label, row.range.first, row.range.second) }
                    .padding(24.dp, 13.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(row.label, color = L.text, fontSize = 15.sp, maxLines = 1)
                    Text(row.date, color = L.muted.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 1)
                }
                Num(
                    if (row.value > 0.004) "+" + inr(row.value) else if (row.value < -0.004) "−" + inr(row.value) else inr(0.0),
                    size = 14.sp,
                    color = if (row.value > 0.004) L.green else if (row.value < -0.004) L.red else L.muted
                )
                Text("  ›", color = L.muted, fontSize = 18.sp)
            }
            Hairline()
        }
    }
}

/** Everything logged in a chosen day or month. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodSheet(label: String, from: Long, to: Long, vm: MainViewModel, onDismiss: () -> Unit) {
    val txns by vm.txns.collectAsState()
    val accs by vm.orderedAccounts.collectAsState()
    val people by vm.peopleNames.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val list = txns.filter { it.date >= from && it.date < to }
    val out = list.filter { it.type == "EXPENSE" }.sumOf { it.myAmount }
    val inc = list.filter { it.type == "INCOME" }.sumOf { it.amount }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = L.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Cap(label, color = L.text)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryBox("Expense", inr(out), L.text, label, Modifier.weight(1f))
                SummaryBox("Income", inr(inc), L.green, label, Modifier.weight(1f))
                SummaryBox("Net", inrS(inc - out), L.text, label, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Hairline()
        LazyColumn(Modifier.heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (list.isEmpty()) item { Text("Nothing logged.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp)) }
            items(list, key = { it.id }) { t ->
                PeriodLine(t, names, people, onClick = {
                    if (!t.type.startsWith("PERSON")) { onDismiss(); vm.edit(t) }
                })
            }
        }
    }
}

@Composable
private fun SummaryBox(label: String, value: String, tint: Color, date: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(13.dp)
    Column(
        modifier.heightIn(min = 88.dp).clip(shape).background(L.bg)
            .border(1.dp, L.border, shape).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Cap(label, color = L.muted)
        Num(value, size = 15.sp, color = tint)
        Text(date, color = L.muted.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun PeriodLine(t: Txn, names: Map<Long, String>, people: Map<Long, String>, onClick: () -> Unit) {
    val who = people[t.personId]
    val title = when (t.type) {
        "TRANSFER" -> "Transfer"
        "PERSON_OUT" -> "Lent to ${who ?: "someone"}"
        "PERSON_IN" -> "Received from ${who ?: "someone"}"
        "PERSON_ADJ" -> "${who ?: "Someone"} paid for you"
        else -> t.note.ifBlank { t.merchant }.ifBlank { t.category }
    }
    val sub = listOfNotNull(
        dayLabel(t.date), t.merchant.takeIf { it.isNotBlank() && it != title },
        if (t.type.startsWith("PERSON") || t.type == "TRANSFER") null else t.category, names[t.accountId]
    ).joinToString(" · ")
    Column {
        Row(Modifier.fillMaxWidth().padding(24.dp, 12.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            when {
                t.type == "TRANSFER" -> HeadTile("Transfer", 40.dp, stored = "swap")
                t.type.startsWith("PERSON") -> HeadTile(who ?: "People", 40.dp, stored = "person")
                else -> HeadTile(t.category, 40.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = L.text, fontSize = 15.sp, maxLines = 1)
                Text(sub, color = L.muted, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.width(10.dp))
            when (t.type) {
                "INCOME", "PERSON_IN" -> Num("+" + inr(t.amount), color = L.green)
                "EXPENSE", "PERSON_OUT" -> Num("−" + inr(t.amount))
                else -> Num(inr(t.amount), color = L.muted)
            }
        }
        Hairline(Modifier.padding(start = 74.dp))
    }
}

@Composable
fun Ranked(title: String, rows: List<Pair<String, Double>>, limit: Int = 8, heads: Boolean = false) {
    Column {
        Cap(title, Modifier.padding(24.dp, 28.dp, 24.dp, 8.dp), color = L.text)
        Hairline()
        if (rows.isEmpty()) Text("No data in this period", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 14.dp))
        val max = rows.maxOfOrNull { it.second } ?: 1.0
        rows.take(limit).forEach { (n, v) ->
            Column(Modifier.padding(24.dp, 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (heads) { HeadTile(n, 30.dp); Spacer(Modifier.width(12.dp)) }
                        Text(n, color = L.text, fontSize = 15.sp, maxLines = 1)
                    }
                    Spacer(Modifier.width(12.dp))
                    Num(inr(v), size = 14.sp)
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(L.border)) {
                    Box(Modifier.fillMaxWidth((v / max).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(L.text))
                }
            }
            Hairline()
        }
    }
}
