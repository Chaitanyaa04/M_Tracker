package com.mtracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.min

@Composable
fun MonthPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val heads by vm.visibleCategories.collectAsState()
    val usage by vm.usage.collectAsState()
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
        item {
            Column(Modifier.padding(24.dp, 12.dp, 24.dp, 16.dp)) {
                CapInfo("Counted this month", "All expenses count here. Overall is the sum of your head caps; caps reset on the 1st.", color = L.text)
                Spacer(Modifier.height(6.dp))
                Num(inr(total), size = 46.sp, weight = FontWeight.Light)
            }
            Hairline()
        }
        item { OverallBudgetCard("Overall", total, overallCap, overallDetail) }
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
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = L.surface, shape = RoundedCornerShape(10.dp),
            title = { Cap("Monthly cap · $key", color = L.text) },
            text = { Field("Amount (INR)", v, { v = it }, kb = KeyboardType.Decimal) },
            confirmButton = { TextButton({ vm.setBudget(key, v.toDoubleOrNull() ?: 0.0); edit = null }) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton({ vm.setBudget(key, 0.0); edit = null }) { Text("Clear") }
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
            Num(note, size = 12.sp, color = if (over) L.red else L.muted)
            if (noteExtra != null) {
                Spacer(Modifier.height(2.dp))
                Num(noteExtra, size = 12.sp, color = L.muted)
            }
        }
        Hairline()
    }
}

/** Derived totals get their own tinted card: it is a result, not another editable cap. */
@Composable
fun OverallBudgetCard(
    title: String, spent: Double, cap: Double?,
    detail: String, monthDetail: String? = null
) {
    val over = cap != null && spent > cap
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(shape)
            .background(L.accent.copy(alpha = 0.12f))
            .border(1.dp, L.accent.copy(alpha = 0.5f), shape).padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(L.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Flag, null, tint = L.accent, modifier = Modifier.size(20.dp)) }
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
        Num(note, size = 12.sp, color = if (over) L.red else L.muted)
        if (monthDetail != null) {
            Spacer(Modifier.height(2.dp))
            Num(monthDetail, size = 12.sp, color = L.muted)
        }
    }
}

@Composable
fun PlanScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.padding(24.dp, 4.dp, 24.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Today", view == 0) { view = 0 }
            Chip("This month", view == 1) { view = 1 }
        }
        if (view == 0) DayPlan(vm, Modifier.weight(1f)) else MonthPlan(vm, Modifier.weight(1f))
    }
}

/** The same idea as the monthly plan, for a single day. */
@Composable
fun DayPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val heads by vm.visibleCategories.collectAsState()
    val usage by vm.usage.collectAsState()
    var edit by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val t0 = today()
    var showMonth by rememberSaveable { mutableStateOf(false) }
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
    val now = LocalDate.now()
    val daysLeft = now.lengthOfMonth() - now.dayOfMonth + 1
    fun autoFor(key: String): Double? = monthlyCaps[key]?.let { cap ->
        val spent = beforeByHead[key] ?: 0.0
        maxOf(0.0, cap - spent) / daysLeft
    }
    fun capFor(key: String): Double? = caps[key] ?: autoFor(key)
    val capHeads = (caps.keys + monthlyCaps.keys).distinct()
    val limit = capHeads.mapNotNull { capFor(it) }.sum().takeIf { capHeads.isNotEmpty() }?.coerceAtLeast(0.0)
    val limitDetail = if (capHeads.isEmpty()) "Add a cap for a head"
    else "Built from ${capHeads.size} head cap${if (capHeads.size == 1) "" else "s"}"
    fun monthDetail(key: String): String? {
        val cap = monthlyCaps[key] ?: return null
        if (!showMonth) return null
        val spent = byHeadMonth[key] ?: 0.0
        return "${inr(maxOf(0.0, cap - spent))} left this month · $daysLeft days left"
    }
    fun overallMonthDetail(): String? {
        if (!showMonth || monthlyCaps.isEmpty()) return null
        val left = monthlyCaps.entries.sumOf { (key, cap) -> maxOf(0.0, cap - (byHeadMonth[key] ?: 0.0)) }
        return "${inr(left)} left this month · $daysLeft days left"
    }
    val rows = (byHead.keys + caps.keys + monthlyCaps.keys).distinct()
        .sortedWith(compareByDescending<String> { caps.containsKey(it) || monthlyCaps.containsKey(it) }.thenByDescending { byHead[it] ?: 0.0 })

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(24.dp, 12.dp, 24.dp, 16.dp)) {
                CapInfo("Spent today", "Daily limits come from your head caps and the days left this month.", color = L.text)
                Spacer(Modifier.height(6.dp))
                Num(inr(total), size = 46.sp, weight = FontWeight.Light)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        limit == null -> "Add a daily or monthly cap for a head to get a daily limit."
                        else -> "Daily limit ${inr(limit)}, built from your head caps."
                    }, color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                )
                SwitchInfoRow("Monthly left", "Show how much is left this month under each cap.", showMonth) { showMonth = it }
            }
            Hairline()
        }
        item {
            OverallBudgetCard("Daily limit", total, limit, limitDetail, overallMonthDetail())
        }
        rows.forEach { h ->
            item(key = "d$h") {
                BudgetRow(
                    h, byHead[h] ?: 0.0, capFor(h), noteExtra = monthDetail(h)
                ) { edit = h }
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
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = L.surface, shape = RoundedCornerShape(10.dp),
            title = { Cap("Daily cap · $key", color = L.text) },
            text = { Field("Amount per day (INR)", v, { v = it }, kb = KeyboardType.Decimal) },
            confirmButton = { TextButton({ vm.setBudget(DAY_PREFIX + key, v.toDoubleOrNull() ?: 0.0); edit = null }) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton({ vm.setBudget(DAY_PREFIX + key, 0.0); edit = null }) { Text("Clear") }
                    TextButton({ edit = null }) { Text("Cancel") }
                }
            }
        )
    }
}
