package com.mtracker.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    var edit by remember { mutableStateOf<String?>(null) }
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
        rows.forEach { c -> item(key = c) { BudgetRow(c, byCat[c] ?: 0.0, caps[c]) { edit = c } } }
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
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = L.surface, shape = RoundedCornerShape(10.dp),
            title = { Cap("Monthly cap · $key", color = L.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Amount (INR)", v, { v = it }, kb = KeyboardType.Decimal)
                    CapInfo("Daily tracking", "Off means no daily limit or warning for this head.", color = L.text)
                    SwitchRow("Track daily", trackDaily) { trackDaily = it }
                }
            },
            confirmButton = {
                TextButton({
                    vm.prefs.setMonthlyOnlyHead(key, !trackDaily)
                    vm.setBudget(key, v.toDoubleOrNull() ?: 0.0)
                    edit = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton({
                        vm.setBudget(key, 0.0)
                        vm.prefs.setMonthlyOnlyHead(key, false)
                        edit = null
                    }) { Text("Clear") }
                    TextButton({ edit = null }) { Text("Cancel") }
                }
            }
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
    var edit by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val t0 = today()
    val counted = txns.filter { it.type == "EXPENSE" && !it.excludeFromBudget }
    val inMonth = counted.filter { it.date >= monthStart() }
    val beforeToday = inMonth.filter { it.date < t0 }
    val todays = counted.filter { it.date == t0 }
    val byHead = todays.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val byHeadMonth = inMonth.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val beforeByHead = beforeToday.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val total = todays.sumOf { it.myAmount }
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
    val capHeads = (caps.keys + trackedMonthlyCaps.keys).filterNot(monthlyOnly::contains).distinct()
    val limit = capHeads.mapNotNull { capFor(it) }.sum().takeIf { capHeads.isNotEmpty() }?.coerceAtLeast(0.0)
    val limitDetail = if (capHeads.isEmpty()) "Add a cap for a head"
    else "Built from ${capHeads.size} head cap${if (capHeads.size == 1) "" else "s"}"
    fun headDetail(key: String): String? {
        val cap = monthlyCaps[key] ?: return null
        val left = maxOf(0.0, cap - (byHeadMonth[key] ?: 0.0))
        val even = BudgetMath.even(cap, daysInMonth)
        val adjustedNow = BudgetMath.adjusted(cap, beforeByHead[key] ?: 0.0, daysLeft)
        return if (adjusted) "Adjusted ${inr(adjustedNow)} · ${inr(left)} remaining"
        else "Even ${inr(even)} · ${inr(left)} remaining"
    }
    fun overallDetail(): String? {
        if (trackedMonthlyCaps.isEmpty()) return null
        val left = trackedMonthlyCaps.entries.sumOf { (key, cap) -> maxOf(0.0, cap - (byHeadMonth[key] ?: 0.0)) }
        val even = trackedMonthlyCaps.values.sumOf { BudgetMath.even(it, daysInMonth) }
        val adjustedNow = trackedMonthlyCaps.entries.sumOf { (key, cap) ->
            BudgetMath.adjusted(cap, beforeByHead[key] ?: 0.0, daysLeft)
        }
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
            BudgetHero(
                spent = total,
                title = "Daily limit",
                cap = limit,
                detail = limitDetail,
                monthDetail = overallDetail(),
                toggleLabel = if (adjusted) "Using adjusted caps after overspend." else "Using an even share of each cap.",
                adjusted = adjusted,
                onToggle = { vm.prefs.setAdjustedDaily(it) }
            )
        }
        rows.forEach { h ->
            item(key = "d$h") {
                BudgetRow(
                    h, byHead[h] ?: 0.0, capFor(h), noteExtra = headDetail(h)
                ) { edit = h }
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
                    BudgetRow(h, byHeadMonth[h] ?: 0.0, monthlyCaps[h]) { edit = h }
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
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = L.surface, shape = RoundedCornerShape(10.dp),
            title = { Cap("Cap · $key", color = L.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Amount per day (INR)", v, { v = it }, kb = KeyboardType.Decimal)
                    CapInfo("Daily tracking", "Off uses only your monthly cap; no daily warning for this head.", color = L.text)
                    SwitchRow("Track daily", trackDaily) { trackDaily = it }
                }
            },
            confirmButton = {
                TextButton({
                    vm.prefs.setMonthlyOnlyHead(key, !trackDaily)
                    vm.setBudget(DAY_PREFIX + key, if (trackDaily) v.toDoubleOrNull() ?: 0.0 else 0.0)
                    edit = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton({
                        vm.setBudget(DAY_PREFIX + key, 0.0)
                        vm.prefs.setMonthlyOnlyHead(key, false)
                        edit = null
                    }) { Text("Clear") }
                    TextButton({ edit = null }) { Text("Cancel") }
                }
            }
        )
    }
}
