package com.mtracker.app

import android.app.DatePickerDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

private const val FLOW_DAY = 0
private const val FLOW_MONTH = 1
private const val FLOW_WEEK = 2
private const val RANGE_CUSTOM = 5

private data class CashBucket(val label: String, val from: Long, val to: Long, val net: Double, val inflow: Double, val outflow: Double)
private enum class DrillKind { TRANSACTIONS, DAILY_AVERAGE, BIGGEST_DAY, WEEKLY_RHYTHM }
private data class DrillRequest(
    val kind: DrillKind, val title: String, val subtitle: String, val from: Long, val to: Long,
    val head: String? = null, val merchant: String? = null, val tag: String? = null, val day: Long? = null
)

fun trendSeries(txns: List<Txn>, days: Int, now: LocalDate = LocalDate.now()): List<Pair<String, Double>> {
    if (days <= 0) return emptyList()
    val window = txns.filter { it.date >= dayMillis(now.minusDays((days - 1).toLong())) }
    val byDate = window.groupBy { it.date }
    var balance = 0.0
    for (i in days downTo 1) balance += byDate[dayMillis(now.minusDays(i.toLong()))]?.sumOf { it.accountDelta() } ?: 0.0
    val anchor = (days - 1) / 7 * 7
    return (anchor downTo 0 step 7).map { ago ->
        val d = now.minusDays(ago.toLong())
        val prev = d.minusDays(6)
        for (i in 7 downTo 1) {
            val day = d.minusDays(i.toLong())
            if (!day.isBefore(prev)) balance += byDate[dayMillis(day)]?.sumOf { it.accountDelta() } ?: 0.0
        }
        DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).format(d) to balance
    }
}

private fun prettyDate(ms: Long): String = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)
    .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate())
private fun rangeText(from: Long, to: Long): String = "${prettyDate(from)} - ${prettyDate((to - 86_400_000L).coerceAtLeast(from))}"
private fun selectedRange(range: Int, cFrom: Long, cTo: Long, now: LocalDate = LocalDate.now()): Pair<Long, Long> {
    if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) return cFrom to cTo
    return when (range.coerceIn(0, 4)) {
        0 -> dayMillis(now.minusDays(29)) to Long.MAX_VALUE
        1 -> dayMillis(now.minusDays(89)) to Long.MAX_VALUE
        2 -> dayMillis(now.minusDays(181)) to Long.MAX_VALUE
        3 -> dayMillis(now.minusDays(364)) to Long.MAX_VALUE
        else -> 0L to Long.MAX_VALUE
    }
}
private fun previousRange(range: Int, cFrom: Long, cTo: Long, now: LocalDate = LocalDate.now()): Pair<Long, Long>? {
    if (range in 0..3) {
        val days = listOf(30L, 90L, 182L, 365L)[range]
        return dayMillis(now.minusDays(days * 2 - 1)) to dayMillis(now.minusDays(days))
    }
    if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) {
        val fromDate = Instant.ofEpochMilli(cFrom).atZone(ZoneId.systemDefault()).toLocalDate()
        val toDate = Instant.ofEpochMilli(cTo - 1).atZone(ZoneId.systemDefault()).toLocalDate()
        val len = ChronoUnit.DAYS.between(fromDate, toDate) + 1
        return dayMillis(fromDate.minusDays(len)) to cFrom
    }
    return null
}
private fun inRange(date: Long, from: Long, to: Long) = date >= from && date < to
private fun isSpendTxn(t: Txn) = t.type == "EXPENSE" && !t.excludeFromBudget
private fun isIncomeTxn(t: Txn) = t.type == "INCOME" && !t.excludeFromBudget
private fun isAdjustmentTxn(t: Txn) = t.excludeFromBudget && (t.type == "INCOME" || t.type == "EXPENSE")

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val accs by vm.accounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var cFrom by rememberSaveable { mutableLongStateOf(0L) }
    var cTo by rememberSaveable { mutableLongStateOf(0L) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var flowMode by rememberSaveable { mutableIntStateOf(FLOW_WEEK) }
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var drill by remember { mutableStateOf<DrillRequest?>(null) }

    val now = LocalDate.now()
    val (lo, hi) = selectedRange(range, cFrom, cTo, now)
    val ex = remember(txns, lo, hi) { txns.filter { isSpendTxn(it) && inRange(it.date, lo, hi) } }
    val total = ex.sumOf { it.myAmount }
    val cats = ex.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val merchants = ex.filter { it.merchant.isNotBlank() }.groupBy { it.merchant.trim() }
        .mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val tags = ex.filter { it.tag.isNotBlank() }.groupBy { "#" + it.tag.trim() }
        .mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val series = remember(ex) { trendSeries(ex, 90) }
    val topCat = cats.firstOrNull(); val topMer = merchants.firstOrNull()
    val byDate = ex.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val busiest = byDate.maxByOrNull { it.value }
    val active = byDate.size.coerceAtLeast(1)
    val avg = total / active
    val prev = previousRange(range, cFrom, cTo, now)
    val prevSpend = prev?.let { (pLo, pHi) -> txns.filter { isSpendTxn(it) && inRange(it.date, pLo, pHi) }.sumOf { it.myAmount } } ?: 0.0
    val hasPrev = prev != null && prevSpend > 0.0
    val chg = if (hasPrev) ((total - prevSpend) / prevSpend) * 100 else 0.0
    val up = total >= prevSpend
    val periodLabel = if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) rangeText(cFrom, cTo)
        else listOf("Last 30 days", "Last 3 months", "Last 6 months", "Last year", "All time")[range.coerceIn(0, 4)]

    LazyColumn(modifier.fillMaxSize().background(L.bg)) {
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(L.bg).padding(horizontal = 24.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cap("Period", color = L.text); Spacer(Modifier.weight(1f))
                    if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) Text(rangeText(cFrom, cTo), color = L.muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1M", "3M", "6M", "1Y", "All", "Custom").forEachIndexed { i, l -> Chip(l, range == i) { if (i == RANGE_CUSTOM) picker = true else range = i } }
                }
            }
            Hairline()
        }
        item {
            Column(Modifier.padding(24.dp)) {
                Cap("Total spend · $periodLabel", color = L.text)
                Spacer(Modifier.height(8.dp))
                Num(inr(total), size = 48.sp, weight = FontWeight.Light)
                Spacer(Modifier.height(6.dp))
                Text("Excludes balance adjustments and budget-excluded rows.", color = L.muted, fontSize = 12.sp)
            }
        }
        item { CashFlow(txns, flowMode, { flowMode = it }) { b -> drill = DrillRequest(DrillKind.TRANSACTIONS, b.label, rangeText(b.from, b.to), b.from, b.to) } }
        item { Cap("What stands out", Modifier.padding(24.dp, 24.dp, 24.dp, 12.dp), color = L.text) }
        item {
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InsightCard("Daily average", inrS(avg), Modifier.weight(1f)) { drill = DrillRequest(DrillKind.DAILY_AVERAGE, "Daily average", periodLabel, lo, hi) }
                InsightCard("Biggest day", busiest?.let { b -> Pair(dayHeading(b.key), inrS(b.value)) } ?: "—", Modifier.weight(1f)) {
                    busiest?.let { b -> drill = DrillRequest(DrillKind.BIGGEST_DAY, "Biggest day", dayHeading(b.key), b.key, b.key + 86_400_000L, day = b.key) }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
        item {
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InsightCard("Top head", topCat?.let { val pct = if (total > 0) (it.second / total * 100).toInt() else 0; it.first to "${inrS(it.second)} · $pct% of spend" } ?: "—", Modifier.weight(1f)) {
                    topCat?.let { drill = DrillRequest(DrillKind.TRANSACTIONS, it.first, "Top head · $periodLabel", lo, hi, head = it.first) }
                }
                InsightCard("Top merchant", topMer?.let { it.first to inrS(it.second) } ?: "—", Modifier.weight(1f)) {
                    topMer?.let { drill = DrillRequest(DrillKind.TRANSACTIONS, it.first, "Top merchant · $periodLabel", lo, hi, merchant = it.first) }
                }
            }
        }
        item { Hairline() }
        if (hasPrev) { item { ComparisonCard(total, prevSpend, chg, up) }; item { Hairline() } }
        item { Cap("Balance trend", Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Box(Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)).background(L.surface).padding(horizontal = 12.dp, vertical = 14.dp)) {
                if (series.size > 1) TrendChart(series) else Text("Not enough data for a trend yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            }
            Spacer(Modifier.height(24.dp))
        }
        item { Hairline() }
        item {
            WeeklyRhythm(ex, weekOffset, onOffset = { weekOffset = it }, onDay = { day, label ->
                drill = DrillRequest(DrillKind.TRANSACTIONS, label, "Weekly rhythm · $periodLabel", day, day + 86_400_000L, day = day)
            }, onHead = { drill = DrillRequest(DrillKind.WEEKLY_RHYTHM, "Weekly rhythm", periodLabel, lo, hi) })
        }
        item { Spacer(Modifier.height(24.dp)); Hairline() }
        item { Ranked("Spend by head", cats, heads = true) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Head · $periodLabel", lo, hi, head = name) } }
        item { Ranked("Top merchants", merchants) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Merchant · $periodLabel", lo, hi, merchant = name) } }
        item { Ranked("Spend by tag", tags) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Tag · $periodLabel", lo, hi, tag = name.removePrefix("#")) } }
        item { Spacer(Modifier.height(40.dp)) }
    }

    drill?.let { d -> DrillSheet(d, txns, names, peopleNames, vm) { drill = null } }
    if (picker) DatePickerDialog(LocalContext.current, { _, y, m, d ->
        val s = dayMillis(LocalDate.of(y, m + 1, d))
        if (cFrom == 0L || cTo != 0L) { cFrom = s; cTo = 0L }
        else {
            if (s >= cFrom) cTo = dayMillis(LocalDate.of(y, m + 1, d).plusDays(1))
            else { cTo = dayMillis(Instant.ofEpochMilli(cFrom).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1)); cFrom = s }
            range = RANGE_CUSTOM; picker = false
        }
    }, now.year, now.monthValue - 1, now.dayOfMonth).apply {
        setOnDismissListener { if (cTo == 0L) { cFrom = 0L; picker = false } }
        setTitle(if (cFrom == 0L || cTo != 0L) "Start date" else "End date")
    }.show()
}

@Composable
fun InsightCard(title: String, body: Any?, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.clip(shape).background(L.surface).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cap(title, Modifier.weight(1f))
                if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(8.dp))
            when (body) {
                is Pair<*, *> -> { Text(body.first.toString(), color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Light, maxLines = 1); Text(body.second.toString(), color = L.muted, fontSize = 13.sp, maxLines = 1) }
                is String -> Text(body, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
                else -> Text("—", color = L.muted, fontSize = 20.sp)
            }
        }
    }
}

@Composable
fun ComparisonCard(total: Double, previous: Double, change: Double, up: Boolean) {
    val d = abs(change).toInt(); val same = abs(total - previous) < 0.01
    val main = when { previous <= 0.0 -> "No previous period"; same -> "Same as last period"; else -> "$d% ${if (up) "more" else "less"} than last period" }
    val sub = when { previous <= 0.0 -> "—"; same -> inrS(previous); else -> "${if (up) "+" else "-"}${inrS(abs(total - previous))} vs ${inrS(previous)}" }
    Column(Modifier.padding(24.dp)) {
        Cap("Compared to last period", color = L.text); Spacer(Modifier.height(8.dp))
        Text(main, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Light); Spacer(Modifier.height(4.dp))
        Text(sub, color = L.muted, fontSize = 14.sp); Spacer(Modifier.height(10.dp))
        val mx = max(total, previous).takeIf { it > 0 } ?: 1.0
        Text("This period", color = L.muted, fontSize = 11.sp); ThinProgress(total, mx, height = 6.dp, fill = L.text)
        Spacer(Modifier.height(8.dp))
        Text("Last period", color = L.muted, fontSize = 11.sp); ThinProgress(previous, mx, height = 6.dp, fill = L.muted)
    }
}

@Composable
private fun WeeklyRhythm(ex: List<Txn>, offset: Int, onOffset: (Int) -> Unit, onDay: (Long, String) -> Unit, onHead: () -> Unit) {
    val end = LocalDate.now().plusWeeks(offset.toLong()); val start = end.minusDays(6)
    val days = (0..6).map { start.plusDays(it.toLong()) }
    val by = days.associateWith { d -> ex.filter { it.date == dayMillis(d) }.sumOf { it.myAmount } }
    val maxV = by.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0; val total = by.values.sum()
    Column(Modifier.padding(horizontal = 24.dp, vertical = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onHead)) { Cap("Weekly rhythm · tap for details", color = L.text); Text(rangeText(dayMillis(start), dayMillis(end.plusDays(1))), color = L.muted, fontSize = 12.sp) }
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Previous week", tint = L.muted, modifier = Modifier.size(20.dp).tactile { onOffset(offset - 1) })
            Spacer(Modifier.width(10.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Next week", tint = if (offset < 0) L.muted else L.border, modifier = Modifier.size(20.dp).then(if (offset < 0) Modifier.tactile { onOffset(offset + 1) } else Modifier))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            days.forEach { d ->
                val v = by[d] ?: 0.0
                Column(Modifier.weight(1f).fillMaxHeight().clickable { onDay(dayMillis(d), DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH).format(d)) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Box(Modifier.fillMaxWidth().height((72 * (v / maxV)).dp.coerceAtLeast(if (v > 0) 4.dp else 0.dp)).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(if (v > 0) L.accent else L.border.copy(alpha = 0.45f)))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { days.forEach { Text(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH).format(it).take(1), Modifier.weight(1f), color = L.muted, fontSize = 11.sp, textAlign = TextAlign.Center) } }
        Spacer(Modifier.height(8.dp))
        Text("${inrS(total)} in this 7-day window · tap a bar for that day", color = L.muted, fontSize = 12.sp)
    }
}

@Composable
fun TrendChart(series: List<Pair<String, Double>>) {
    val vals = series.map { it.second }
    val min = vals.minOrNull() ?: 0.0; val mx = vals.maxOrNull() ?: 1.0; val range = (mx - min).takeIf { it > 0 } ?: 1.0
    val accent = L.accent
    Column {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val step = size.width / (vals.size - 1).coerceAtLeast(1)
            val pts = vals.mapIndexed { i, v -> androidx.compose.ui.geometry.Offset(i * step, (size.height - ((v - min) / range * size.height).toFloat())) }
            for (i in 0 until pts.lastIndex) {
                drawLine(accent, pts[i], pts[i + 1], strokeWidth = 3f)
            }
            pts.forEach { p -> drawCircle(accent, 4f, p) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(series.first().first, series[series.size / 2].first, series.last().first).forEach { label -> Text(label, color = L.muted, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun CashFlow(txns: List<Txn>, mode: Int, onMode: (Int) -> Unit, onOpen: (CashBucket) -> Unit) {
    val now = LocalDate.now()
    val rows = remember(txns, mode, now) {
        val build: (String, Long, Long) -> CashBucket = { label, a, b ->
            val r = txns.filter { inRange(it.date, a, b) }
            val inflow = r.filter(::isIncomeTxn).sumOf { it.amount }
            val outflow = r.filter(::isSpendTxn).sumOf { it.myAmount }
            CashBucket(label, a, b, inflow - outflow, inflow, outflow)
        }
        when (mode) {
            FLOW_WEEK -> (0 to 5).map { ago ->
                val end = now.minusWeeks(ago.toLong()).with(java.time.DayOfWeek.SUNDAY); val start = end.minusDays(6)
                val a = dayMillis(start); val b = dayMillis(end.plusDays(1))
                val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
                val periodLabel = if (ago == 0) "This week" else if (ago == 1) "Last week" else "Week of $dateFormat.format(start) - ${dateFormat.format(end.minusDays(1))}"
                build(periodLabel, a, b)
            }
            FLOW_MONTH -> (0 to 5).map { ago ->
                val m = now.minusMonths(ago.toLong()); val start = m.withDayOfMonth(1); val end = m.withDayOfMonth(m.lengthOfMonth())
                val dateFormat = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
                val periodLabel = if (ago == 0) "This month" else if (ago == 1) "Last month" else "${dateFormat.format(start)} - ${dateFormat.format(end.minusDays(1))}"
                build(periodLabel, dayMillis(start), dayMillis(end.plusDays(1)))
            }
            else -> (0 to 6).map { ago ->
                val d = now.minusDays(ago.toLong())
                val periodLabel = if (ago == 0) "Today" else if (ago == 1) "Yesterday" else "${d}"
                build(periodLabel, dayMillis(d), dayMillis(d.plusDays(1)))
            }
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(24.dp, 24.dp, 24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Cap("Cash flow", color = L.text); Text("Tap a row for details", color = L.muted, fontSize = 12.sp) }
            SegmentedChoice(labels = listOf("Day", "Week", "Month"), selected = when (mode) { FLOW_WEEK -> 1; FLOW_MONTH -> 2; else -> 0 }, onSelect = { onMode(when (it) { 1 -> FLOW_WEEK; 2 -> FLOW_MONTH; else -> FLOW_DAY }) }, compact = true)
        }
        Hairline()
        rows.forEach { row ->
            val maxBar = max(row.inflow, row.outflow).takeIf { it > 0 } ?: 1.0
            Column(Modifier.fillMaxWidth().clickable { onOpen(row) }.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.label, color = L.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Num(inrS(row.net), size = 14.sp, color = if (row.net >= 0) L.green else L.red)
                    Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                }
                Spacer(Modifier.height(8.dp)); ThinProgress(row.outflow, maxBar, height = 4.dp, fill = L.text.copy(alpha = 0.85f))
            }
            Hairline()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrillSheet(request: DrillRequest, txns: List<Txn>, names: Map<Long, String>, people: Map<Long, String>, vm: MainViewModel, onDismiss: () -> Unit) {
    var sort by rememberSaveable(request.title, request.from, request.to, request.kind.name) { mutableStateOf("NEWEST") }
    var flow by rememberSaveable(request.title, request.from, request.to, request.kind.name) { mutableStateOf("ALL") }
    var accountFilter by rememberSaveable(request.title, request.from, request.to, request.kind.name) { mutableLongStateOf(0L) }
    var headFilter by rememberSaveable(request.title, request.from, request.to, request.kind.name) { mutableStateOf(request.head ?: "") }
    var merchantFilter by rememberSaveable(request.title, request.from, request.to, request.kind.name) { mutableStateOf(request.merchant ?: "") }

    val base = remember(txns, request) {
        txns.filter { inRange(it.date, request.from, request.to) }.filter { t ->
            if (request.kind == DrillKind.WEEKLY_RHYTHM) return@filter isSpendTxn(t)
            isSpendTxn(t) || isIncomeTxn(t) || isAdjustmentTxn(t)
        }
    }
    val accounts = remember(base, names) { base.map { it.accountId }.distinct().mapNotNull { id -> names[id]?.let { id to it } }.sortedBy { it.second } }
    val heads = remember(base) { base.map { it.category }.filter { it.isNotBlank() }.distinct().sorted() }
    val merchants = remember(base) { base.map { it.merchant.trim() }.filter { it.isNotBlank() }.distinct().sorted() }

    val filtered = remember(base, sort, flow, accountFilter, headFilter, merchantFilter, request) {
        base.asSequence()
            .filter { t -> request.day == null || t.date == request.day }
            .filter { t -> request.head == null || t.category == request.head }
            .filter { t -> request.merchant == null || t.merchant.trim() == request.merchant }
            .filter { t -> request.tag == null || t.tag.trim() == request.tag }
            .filter { t -> accountFilter == 0L || t.accountId == accountFilter || t.toAccountId == accountFilter }
            .filter { t -> headFilter.isBlank() || t.category == headFilter }
            .filter { t -> merchantFilter.isBlank() || t.merchant.trim() == merchantFilter }
            .filter { t -> when (flow) { "IN" -> t.type == "INCOME"; "OUT" -> t.type == "EXPENSE"; "ADJ" -> isAdjustmentTxn(t); else -> true } }
            .let { seq -> when (sort) { "OLDEST" -> seq.sortedBy { it.date }; "HIGH" -> seq.sortedByDescending { abs(if (it.type == "INCOME") it.amount else it.myAmount) }; "LOW" -> seq.sortedBy { abs(if (it.type == "INCOME") it.amount else it.myAmount) }; else -> seq.sortedByDescending { it.date } } }
            .toList()
    }
    val spent = filtered.filter(::isSpendTxn).sumOf { it.myAmount }
    val got = filtered.filter(::isIncomeTxn).sumOf { it.amount }
    val adj = filtered.filter(::isAdjustmentTxn).sumOf { if (it.type == "INCOME") it.amount else -it.amount }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = L.bg, dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 8.dp).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(L.border)) }) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            item {
                Text(request.title, color = L.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
                Text(request.subtitle, color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryBox("In", inrS(got), L.green, Modifier.weight(1f))
                    SummaryBox("Out", inrS(spent), L.red, Modifier.weight(1f))
                    SummaryBox("Net", inrS(got - spent + adj), if (got - spent + adj >= 0) L.green else L.red, Modifier.weight(1f))
                }
                if (adj != 0.0) { Spacer(Modifier.height(8.dp)); Text("Adjustments net ${inrS(adj)} · excluded from spend analytics.", color = L.muted, fontSize = 12.sp) }
                Spacer(Modifier.height(12.dp))
                DrillFilters(sort, { sort = it }, flow, { flow = it }, accounts, accountFilter, { accountFilter = it }, heads, headFilter, { headFilter = it }, merchants, merchantFilter, { merchantFilter = it }, lockHead = request.head != null, lockMerchant = request.merchant != null)
                Spacer(Modifier.height(10.dp))
            }
            if (request.kind == DrillKind.DAILY_AVERAGE) item { DailyAverageDetail(base, request.from, request.to) }
            if (request.kind == DrillKind.WEEKLY_RHYTHM) item { WeeklyRhythmDetail(base) }
            if (filtered.isEmpty()) item { Text("Nothing matches these filters.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            items(filtered, key = { it.id }) { t -> PeriodLine(t, names, people) { onDismiss(); if (!t.type.startsWith("PERSON")) vm.edit(t) } }
        }
    }
}

@Composable
private fun DrillFilters(sort: String, onSort: (String) -> Unit, flow: String, onFlow: (String) -> Unit, accounts: List<Pair<Long, String>>, account: Long, onAccount: (Long) -> Unit, heads: List<String>, head: String, onHead: (String) -> Unit, merchants: List<String>, merchant: String, onMerchant: (String) -> Unit, lockHead: Boolean, lockMerchant: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Filter pills with active state and improved visual design
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("NEWEST" to "Newest", "OLDEST" to "Oldest", "HIGH" to "Amount ↓", "LOW" to "Amount ↑").forEach { (k, l) ->
                Chip(l, sort == k, enabled = sort != null) { onSort(k) }
                    .font(Interpretation(12.sp))
                    .background(sort == k ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                    .textColor(sort == k ? L.onAccent : L.text)
            }
        }
        // Flow chips with active state
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ALL" to "All", "IN" to "In", "OUT" to "Out", "ADJ" to "Adjustments").forEach { (k, l) ->
                Chip(l, flow == k, enabled = flow != null) { onFlow(k) }
                    .font(Interpretation(12.sp))
                    .background(flow == k ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                    .textColor(flow == k ? L.onAccent : L.text)
        }
        if (accounts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All accounts", account == 0L, enabled = accounts.size > 0) { onAccount(0L) }
                .font(Interpretation(12.sp))
                .background(account == 0L ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                .textColor(account == 0L ? L.onAccent : L.text)
            accounts.forEach { (id, name) ->
                Chip(name, account == id, enabled = accounts.size > 0) { onAccount(id) }
                    .font(Interpretation(12.sp))
                    .background(account == id ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                    .textColor(account == id ? L.onAccent : L.text)
            }
        }
        if (!lockHead && heads.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All heads", head.isBlank(), enabled = heads.size > 0) { onHead("") }
                .font(Interpretation(12.sp))
                .background(head.isBlank() ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                .textColor(head.isBlank() ? L.onAccent : L.text)
            heads.take(12).forEach { h ->
                Chip(h, head == h, enabled = heads.size > 0) { onHead(h) }
                    .font(Interpretation(12.sp))
                    .background(head == h ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                    .textColor(head == h ? L.onAccent : L.text)
            }
        }
        if (!lockMerchant && merchants.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All merchants", merchant.isBlank(), enabled = merchants.size > 0) { onMerchant("") }
                .font(Interpretation(12.sp))
                .background(merchant.isBlank() ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                .textColor(merchant.isBlank() ? L.onAccent : L.text)
            merchants.take(12).forEach { m ->
                Chip(m, merchant == m, enabled = merchants.size > 0) { onMerchant(m) }
                    .font(Interpretation(12.sp))
                    .background(merchant == m ? L.accent : L.surface, shape = RoundedCornerShape(20.dp))
                    .textColor(merchant == m ? L.onAccent : L.text)
            }
        }
    }
}

@Composable
private fun DailyAverageDetail(items: List<Txn>, from: Long, to: Long) {
    val days = items.filter(::isSpendTxn).groupBy { it.date }.map { (d, list) -> d to list.sumOf { it.myAmount } }.sortedByDescending { it.second }
    val active = days.size.coerceAtLeast(1); val total = days.sumOf { it.second }
    Column(Modifier.padding(bottom = 12.dp)) {
        Text("Average ${inrS(total / active)} across $active active day${if (active == 1) "" else "s"} in ${rangeText(from, to)}.", color = L.muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        days.take(5).forEach { (d, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(shortDate(d), color = L.text, fontSize = 13.sp, modifier = Modifier.weight(1f)); Num(inrS(v), size = 13.sp, color = L.red) } }
        Hairline(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun WeeklyRhythmDetail(items: List<Txn>) {
    val byDay = (1..7).map { dow ->
        val label = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH).format(java.time.DayOfWeek.of(dow))
        val v = items.filter(::isSpendTxn).filter { Instant.ofEpochMilli(it.date).atZone(ZoneId.systemDefault()).dayOfWeek.value == dow }.sumOf { it.myAmount }
        label to v
    }
    val maxV = byDay.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1.0
    Column(Modifier.padding(bottom = 12.dp)) {
        byDay.forEach { (label, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label.take(3), color = L.muted, fontSize = 12.sp, modifier = Modifier.width(34.dp)); ThinProgress(v, maxV, modifier = Modifier.weight(1f), height = 5.dp); Spacer(Modifier.width(10.dp)); Num(inrS(v), size = 12.sp) } }
        Hairline(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SummaryBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(L.surface).padding(horizontal = 12.dp, vertical = 10.dp)) { Cap(label); Spacer(Modifier.height(4.dp)); Num(value, size = 15.sp, color = color) }
}

@Composable
private fun PeriodLine(t: Txn, names: Map<Long, String>, people: Map<Long, String>, onOpen: () -> Unit) {
    val amount = if (t.type == "INCOME") t.amount else -t.myAmount
    val who = people[t.personId]
    val isPerson = t.type.startsWith("PERSON")
    val title = when (t.type) {
        "TRANSFER" -> "Transfer"
        "PERSON_OUT" -> "Lent to ${who ?: "someone"}"
        "PERSON_IN" -> "Received from ${who ?: "someone"}"
        "PERSON_ADJ" -> "${who ?: "Someone"} paid for you"
        else -> t.note.ifBlank { t.merchant }.ifBlank { t.category }
    }
    // Minimal tile design keeping the head category tile on left
    Row(Modifier.fillMaxWidth().clickable(onOpen = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Head category tile on left (minimal version)
        HeadTile(t.category, 36.dp, stored = "minimal")
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 14.sp, maxLines = 1)
            Spacer(Modifier.height(1.dp))
            Text(sub, color = L.muted, fontSize = 11.sp, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Num(inrS(amount), size = 14.sp, color = when { t.type == "INCOME" -> L.green; t.type == "EXPENSE" -> L.red; else -> L.muted })
    }
    Hairline()
}

@Composable
fun Ranked(title: String, rows: List<Pair<String, Double>>, heads: Boolean = false, onClick: ((String) -> Unit)? = null) {
    val top = rows.take(8); val maxV = top.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1.0
    Column {
        Cap(title, Modifier.padding(24.dp, 24.dp, 24.dp, 12.dp), color = L.text)
        if (top.isEmpty()) Text("No data yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        top.forEach { (name, v) ->
            Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick(name) } else Modifier).padding(horizontal = 24.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                if (heads) { HeadTile(name, 30.dp); Spacer(Modifier.width(12.dp)) }
                Column(Modifier.weight(1f)) { Text(name, color = L.text, fontSize = 14.sp, maxLines = 1); Spacer(Modifier.height(6.dp)); ThinProgress(v, maxV, height = 3.dp) }
                Spacer(Modifier.width(12.dp)); Num(inrS(v), size = 14.sp)
                if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
        }
        Spacer(Modifier.height(12.dp)); Hairline()
    }
}
