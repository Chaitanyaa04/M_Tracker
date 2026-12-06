package com.mtracker.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.min

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonthPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val heads by vm.visibleCategories.collectAsState()
    val usage by vm.usage.collectAsState()
    val monthlyOnly by vm.prefs.monthlyOnlyHeads.collectAsState()
    val accs by vm.accounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }
    var edit by remember { mutableStateOf<String?>(null) }
    var drillHead by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val start = monthStart()
    val counted = txns.filter { it.type == "EXPENSE" && !it.excludeFromBudget && it.date >= start }
    val byCat = counted.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    // Overall is never stored separately. It is always the sum of the head caps below it.
    val caps = budgets.filter { !it.name.startsWith(DAY_PREFIX) && it.name != OVERALL }
        .associate { it.name to it.amount }
    val total = counted.sumOf { it.myAmount }
    val overallCap = caps.values.sum().takeIf { caps.isNotEmpty() }
    val overallDetail = if (caps.isEmpty()) "Add a cap for a head" else "Built from ${caps.size} head cap${if (caps.size == 1) "" else "s"}"
    val rows = (byCat.keys + caps.keys).distinct()
        .sortedWith(compareByDescending<String> { caps.containsKey(it) }.thenByDescending { byCat[it] ?: 0.0 })

    LazyColumn(modifier.fillMaxSize()) {
        stickyHeader(key = "summary") {
            BudgetHero(
                spent = total,
                title = "Monthly limit",
                cap = overallCap,
                detail = overallDetail
            )
        }
        rows.forEach { c -> item(key = c) { BudgetRow(c, byCat[c] ?: 0.0, caps[c]) { drillHead = c } } }
        item { Box(Modifier.padding(24.dp)) { MonoButton("+ Cap for another head", { picking = true }, filled = false) } }
        item { Spacer(Modifier.height(110.dp)) }
    }

    if (picking) HeadsSheet(
        heads = heads, initialKind = "EXPENSE", selected = null, usage = usage, showKindSwitch = false,
        onPick = { n, _ -> picking = false; edit = n },
        onCreate = { n, k, ic -> vm.addHead(n, k, ic); picking = false; edit = n },
        onDismiss = { picking = false }
    )

    edit?.let { key ->
        var v by remember(key) { mutableStateOf(caps[key]?.let { fmtAmt(it) } ?: "") }
        var trackDaily by remember(key) { mutableStateOf(!monthlyOnly.contains(key)) }
        AppSheet(onDismiss = { edit = null }, heightFraction = 0.54f) {
            SheetHeader("Monthly cap · $key", "One head, one monthly limit", { edit = null })
            SheetSection("Limit", "Set to zero or clear to remove it.") {
                Field("Amount (INR)", v, { v = cleanAmount(it) }, kb = KeyboardType.Decimal)
            }
            SheetSection("Daily tracking", "Opt out when this head is not a daily habit.") {
                SwitchInfoRow("Track daily", "Off means no daily limit or warning for this head.", trackDaily) { trackDaily = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Clear", {
                    vm.setBudget(key, 0.0)
                    vm.prefs.setMonthlyOnlyHead(key, false)
                    edit = null
                }, Modifier.weight(1f), filled = false)
                MonoButton("Save", {
                    vm.prefs.setMonthlyOnlyHead(key, !trackDaily)
                    vm.setBudget(key, v.toDoubleOrNull() ?: 0.0)
                    edit = null
                }, Modifier.weight(1f))
            }
        }
    }

    drillHead?.let { h ->
        HeadTransactionsSheet(
            head = h,
            periodLabel = "This month",
            txns = txns.filter { it.category == h && it.date >= start },
            names = names, people = peopleNames, tripNames = tripNames,
            capLabel = "Monthly cap",
            onOpen = { drillHead = null; vm.edit(it) },
            onEditCap = { drillHead = null; edit = h },
            onDismiss = { drillHead = null }
        )
    }
}

@Composable
fun BudgetRow(
    title: String, spent: Double, cap: Double?,
    noteExtra: String? = null, onClick: () -> Unit
) {
    val over = cap != null && spent > cap
    Column {
        Column(Modifier.clickable(onClick = onClick).padding(24.dp, 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HeadTile(title, 34.dp)
                Spacer(Modifier.width(12.dp))
                Text(title, color = L.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Num(inr(spent) + (if (cap != null) " / " + inr(cap) else ""), size = 13.sp, color = if (over) L.red else L.text)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(L.border)) {
                if (cap != null && cap > 0) Box(
                    Modifier.fillMaxWidth(min(1.0, spent / cap).toFloat()).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                        .background(if (over) L.red else L.accent)
                )
            }
            Spacer(Modifier.height(8.dp))
            val note = when {
                cap == null -> "No cap · tap to set"
                over -> "Exceeded by " + inr(spent - cap)
                else -> inr(cap - spent) + " left"
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (over) Icon(Icons.Rounded.Warning, contentDescription = "Over limit", tint = L.red, modifier = Modifier.size(15.dp))
                Num(note, size = 12.sp, color = if (over) L.red else L.muted)
            }
            if (noteExtra != null) {
                Spacer(Modifier.height(2.dp))
                Num(noteExtra, size = 12.sp, color = L.muted)
            }
        }
        Hairline()
    }
}

/** One pinned summary: the tinted card is the only place the amount is shown. */
@Composable
fun BudgetHero(
    spent: Double, title: String, cap: Double?, detail: String,
    monthDetail: String? = null, toggleLabel: String? = null,
    adjusted: Boolean = false, onToggle: ((Boolean) -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth().background(L.bg)
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp)
    ) {
        if (toggleLabel != null && onToggle != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(toggleLabel, Modifier.weight(1f), color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                DailyModeToggle(adjusted, onToggle)
            }
            Spacer(Modifier.height(8.dp))
        }
        OverallBudgetCard(title, spent, cap, detail, monthDetail, modifier = Modifier)
        Hairline(Modifier.padding(top = 10.dp))
    }
}

/** Derived totals get their own tinted card: it is a result, not another editable cap. */
@Composable
fun OverallBudgetCard(
    title: String, spent: Double, cap: Double?,
    detail: String, monthDetail: String? = null, modifier: Modifier = Modifier
) {
    val over = cap != null && spent > cap
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(if (over) L.red.copy(alpha = 0.12f) else L.accent.copy(alpha = 0.12f))
            .border(1.dp, if (over) L.red.copy(alpha = 0.55f) else L.accent.copy(alpha = 0.5f), shape).padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (over) L.red.copy(alpha = 0.22f) else L.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) { Icon(if (over) Icons.Rounded.Warning else Icons.Rounded.Savings, null,
                tint = if (over) L.red else L.accent, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = L.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(detail, color = L.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(14.dp))
        Num(
            inr(spent) + if (cap != null) " / " + inr(cap) else "",
            size = 22.sp, weight = FontWeight.Light, color = if (over) L.red else L.text
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(L.accent.copy(alpha = 0.18f))
        ) {
            if (cap != null && cap > 0) Box(
                Modifier.fillMaxWidth(min(1.0, spent / cap).toFloat()).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                    .background(if (over) L.red else L.accent)
            )
        }
        Spacer(Modifier.height(8.dp))
        val note = when {
            cap == null -> "Add head caps to build this total"
            over -> "Exceeded by " + inr(spent - cap)
            else -> inr(cap - spent) + " left"
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (over) Icon(Icons.Rounded.Warning, contentDescription = "Over limit", tint = L.red, modifier = Modifier.size(16.dp))
            Num(note, size = 12.sp, color = if (over) L.red else L.muted)
        }
        if (monthDetail != null) {
            Spacer(Modifier.height(2.dp))
            Num(monthDetail, size = 12.sp, color = L.muted)
        }
    }
}

@Composable
fun BudgetsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val view by vm.prefs.budgetView.collectAsState()
    Column(modifier.fillMaxSize()) {
        Row(Modifier.padding(24.dp, 4.dp, 24.dp, 8.dp)) {
            SegmentedChoice(
                labels = listOf("Day", "Month"),
                selected = if (view == "DAY") 0 else 1,
                onSelect = { vm.prefs.setBudgetView(if (it == 0) "DAY" else "MONTH") }
            )
        }
        if (view == "DAY") DayPlan(vm, Modifier.weight(1f)) else MonthPlan(vm, Modifier.weight(1f))
    }
}

/** The same idea as the monthly plan, for a single day. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DayPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val heads by vm.visibleCategories.collectAsState()
    val usage by vm.usage.collectAsState()
    val adjusted by vm.prefs.adjustedDaily.collectAsState()
    val monthlyOnly by vm.prefs.monthlyOnlyHeads.collectAsState()
    val accs by vm.accounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }
    var edit by remember { mutableStateOf<String?>(null) }
    var drillHead by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val t0 = today()
    val counted = txns.filter { it.type == "EXPENSE" && !it.excludeFromBudget }
    val inMonth = counted.filter { it.date >= monthStart() }
    val beforeToday = inMonth.filter { it.date < t0 }
    val todays = counted.filter { it.date == t0 }
    val byHead = todays.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val byHeadMonth = inMonth.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val beforeByHead = beforeToday.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    // Monthly-only heads are shown separately below; they must not count toward the daily limit above.
    val caps = budgets.filter { it.name.startsWith(DAY_PREFIX) }
        .associate { it.name.removePrefix(DAY_PREFIX) to it.amount }
        .filterKeys { it != OVERALL }
    // Overall is derived: one head cap plus whatever the monthly plan gives each other head.
    val monthlyCaps = budgets.filter { !it.name.startsWith(DAY_PREFIX) && it.name != OVERALL }
        .associate { it.name to it.amount }
    val trackedMonthlyCaps = monthlyCaps.filterKeys { !monthlyOnly.contains(it) }
    val monthlyOnlyCaps = monthlyCaps.filterKeys(monthlyOnly::contains)
    val now = LocalDate.now()
    val daysInMonth = now.lengthOfMonth()
    val daysLeft = daysInMonth - now.dayOfMonth + 1
    fun evenFor(key: String): Double? =
        caps[key] ?: trackedMonthlyCaps[key]?.let { BudgetMath.even(it, daysInMonth) }
    fun adjustedFor(key: String): Double? =
        caps[key] ?: trackedMonthlyCaps[key]?.let { BudgetMath.adjusted(it, beforeByHead[key] ?: 0.0, daysLeft) }
    fun capFor(key: String): Double? =
        if (monthlyOnly.contains(key)) null else if (adjusted) adjustedFor(key) else evenFor(key)
    val limit = todayLimit(
        monthlyCaps = monthlyCaps, monthlyOnly = monthlyOnly, dailyCaps = caps,
        beforeByHead = beforeByHead, todayByHead = byHead, monthByHead = byHeadMonth,
        daysInMonth = daysInMonth, dayOfMonth = now.dayOfMonth, adjusted = adjusted
    )
    fun headDetail(key: String): String? {
        val cap = monthlyCaps[key] ?: return null
        val left = maxOf(0.0, cap - (byHeadMonth[key] ?: 0.0))
        val even = BudgetMath.even(cap, daysInMonth)
        val adjustedNow = BudgetMath.adjusted(cap, beforeByHead[key] ?: 0.0, daysLeft)
        return if (adjusted) "Adjusted ${inr(adjustedNow)} · ${inr(left)} remaining"
        else "Even ${inr(even)} · ${inr(left)} remaining"
    }
    val rows = (byHead.keys + caps.keys + monthlyCaps.keys).distinct()
        .filterNot(monthlyOnly::contains)
        .sortedWith(compareByDescending<String> { caps.containsKey(it) || monthlyCaps.containsKey(it) }.thenByDescending { byHead[it] ?: 0.0 })
    val monthlyRows = (monthlyOnlyCaps.keys + byHeadMonth.keys.filter(monthlyOnly::contains)).distinct()
        .sortedByDescending { byHeadMonth[it] ?: 0.0 }

    LazyColumn(modifier.fillMaxSize()) {
        stickyHeader(key = "summary") {
            DailyLimitCard(limit, adjusted) { vm.prefs.setAdjustedDaily(it) }
        }
        rows.forEach { h ->
            item(key = "d$h") {
                BudgetRow(
                    h, byHead[h] ?: 0.0, capFor(h), noteExtra = headDetail(h)
                ) { drillHead = h }
            }
        }
        if (monthlyRows.isNotEmpty()) {
            item(key = "monthly-only-header") {
                CapInfo(
                    "Monthly only", "A few times a month, so there is no daily limit.",
                    Modifier.padding(24.dp, 18.dp, 24.dp, 4.dp), color = L.text
                )
            }
            monthlyRows.forEach { h ->
                item(key = "m$h") {
                    BudgetRow(h, byHeadMonth[h] ?: 0.0, monthlyCaps[h]) { drillHead = h }
                }
            }
        }
        item { Box(Modifier.padding(24.dp)) { MonoButton("+ Daily cap for a head", { picking = true }, filled = false) } }
        item { Spacer(Modifier.height(110.dp)) }
    }

    if (picking) HeadsSheet(
        heads = heads, initialKind = "EXPENSE", selected = null, usage = usage, showKindSwitch = false,
        onPick = { n, _ -> picking = false; edit = n },
        onCreate = { n, k, ic -> vm.addHead(n, k, ic); picking = false; edit = n },
        onDismiss = { picking = false }
    )
    edit?.let { key ->
        var v by remember(key) { mutableStateOf(caps[key]?.let { fmtAmt(it) } ?: "") }
        var trackDaily by remember(key) { mutableStateOf(!monthlyOnly.contains(key)) }
        AppSheet(onDismiss = { edit = null }, heightFraction = 0.54f) {
            SheetHeader("Daily cap · $key", "A steady ceiling for this head", { edit = null })
            SheetSection("Limit", "Set to zero or clear to remove it.") {
                Field("Amount per day (INR)", v, { v = cleanAmount(it) }, kb = KeyboardType.Decimal)
            }
            SheetSection("Daily tracking", "Opt out when this head is not a daily habit.") {
                SwitchInfoRow("Track daily", "Off uses only your monthly cap; no daily warning for this head.", trackDaily) { trackDaily = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Clear", {
                    vm.setBudget(DAY_PREFIX + key, 0.0)
                    vm.prefs.setMonthlyOnlyHead(key, false)
                    edit = null
                }, Modifier.weight(1f), filled = false)
                MonoButton("Save", {
                    vm.prefs.setMonthlyOnlyHead(key, !trackDaily)
                    vm.setBudget(DAY_PREFIX + key, if (trackDaily) v.toDoubleOrNull() ?: 0.0 else 0.0)
                    edit = null
                }, Modifier.weight(1f))
            }
        }
    }

    drillHead?.let { h ->
        val monthly = monthlyOnly.contains(h)
        HeadTransactionsSheet(
            head = h,
            periodLabel = if (monthly) "This month" else "Today",
            txns = txns.filter { it.category == h && (if (monthly) it.date >= monthStart() else it.date == t0) },
            names = names, people = peopleNames, tripNames = tripNames,
            capLabel = if (monthly) "Monthly cap" else "Daily cap",
            onOpen = { drillHead = null; vm.edit(it) },
            onEditCap = { drillHead = null; edit = h },
            onDismiss = { drillHead = null }
        )
    }
}

/**
 * The daily allowance, one calm card: what is left, how much of today's share is used,
 * how that pace lands against the monthly caps, and an Even / Adjusted switch.
 */
@Composable
fun DailyLimitCard(limit: TodayLimit, adjusted: Boolean, onModeChange: (Boolean) -> Unit) {
    val over = limit.left < 0
    val pace = when {
        limit.monthCap <= 0.0 -> "Daily caps still count, even without a monthly cap."
        limit.projected <= limit.monthCap ->
            "On pace for ${inr(limit.projected)} · ${inr(limit.monthCap - limit.projected)} under the monthly cap"
        else -> "${inr(limit.projected - limit.monthCap)} over the monthly pace at this rate"
    }
    Column(Modifier.fillMaxWidth().background(L.bg).padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Cap("Daily limit", color = L.text)
                // The rule stays visible: the number should never feel unexplained.
                Text(
                    if (adjusted) "Unspent caps move to the days left." else "A fixed share of each monthly cap.",
                    color = L.muted, fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            DailyModeToggle(adjusted, onModeChange)
        }
        Spacer(Modifier.height(12.dp))
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(L.surface)
                .border(1.dp, if (over) L.red.copy(alpha = 0.5f) else L.border, shape).padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    inr(limit.left), color = if (over) L.red else L.green,
                    fontSize = 34.sp, fontWeight = FontWeight.Light
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (over) "over today" else "left today", color = L.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${limit.daysLeft} day${if (limit.daysLeft == 1) "" else "s"} left", color = L.muted,
                    fontSize = 12.sp, modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            ThinProgress(
                limit.spentToday, limit.allowance.coerceAtLeast(0.0001), height = 7.dp,
                fill = if (over) L.red else L.accent, track = L.border.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${inr(limit.spentToday)} of ${inr(limit.allowance)} used",
                    color = L.muted, fontSize = 12.sp, modifier = Modifier.weight(1f)
                )
                if (limit.monthCap > 0.0) {
                    Text("${inr(limit.monthSpent)} of ${inr(limit.monthCap)} this month", color = L.muted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(pace, color = if (limit.monthCap > 0.0 && limit.projected > limit.monthCap) L.red else L.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
        Hairline()
    }
}

/**
 * Tapping a budget head lands here: that head's own entries, with day bands, and a pencil
 * for its cap. Nothing about the row is hidden behind a long-press.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadTransactionsSheet(
    head: String, periodLabel: String, txns: List<Txn>,
    names: Map<Long, String>, people: Map<Long, String>, tripNames: Map<Long, String>,
    capLabel: String, onOpen: (Txn) -> Unit, onEditCap: () -> Unit, onDismiss: () -> Unit
) {
    val spent = txns.filter { it.type == "EXPENSE" && !it.excludeFromBudget }.sumOf { it.myAmount }
    val sorted = txns.sortedByDescending { it.date }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.bg,
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 8.dp).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(L.border)) }
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeadTile(head, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(head, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "$periodLabel · ${txns.size} ${if (txns.size == 1) "entry" else "entries"}",
                            color = L.muted, fontSize = 12.sp
                        )
                    }
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(L.bg)
                            .border(1.dp, L.border, CircleShape).clickable(onClick = onEditCap),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Edit, capLabel, tint = L.text, modifier = Modifier.size(17.dp)) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cap("Spent", Modifier.weight(1f), color = L.muted)
                    Num(inr(spent), size = 18.sp, color = L.text)
                }
                Spacer(Modifier.height(8.dp))
                Hairline()
            }
            if (sorted.isEmpty()) {
                item {
                    Text(
                        "No entries in this head for $periodLabel.",
                        color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 16.dp)
                    )
                }
            } else {
                sorted.groupBy { it.date }.entries.forEach { (date, list) ->
                    val net = list.filter { it.type == "INCOME" }.sumOf { it.amount } -
                        list.filter { it.type == "EXPENSE" }.sumOf { it.myAmount }
                    item(key = "bh-$date") { DayHeaderRow(date, net, pad = 18.dp) }
                    items(list, key = { "bt-${it.id}" }) { t ->
                        TxnRow(t, names, people, tripNames, onClick = { onOpen(t) }, onDelete = {}, canDelete = false)
                    }
                }
            }
        }
    }
}
