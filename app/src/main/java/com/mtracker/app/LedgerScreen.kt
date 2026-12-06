package com.mtracker.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

data class DetectStatus(val label: String, val ok: Boolean)

fun shortDate(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val pattern = if (d.year == LocalDate.now().year) "d MMM" else "d MMM yyyy"
    return d.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}

fun dayLabel(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val t = LocalDate.now()
    return when {
        d == t -> "Today"
        d == t.minusDays(1) -> "Yesterday"
        else -> shortDate(ms)
    }
}

/** Adds the actual date beside Today / Yesterday, and stays short elsewhere. */
fun dayHeading(ms: Long): String {
    val label = dayLabel(ms)
    return if (label == "Today" || label == "Yesterday") "$label · ${shortDate(ms)}" else label
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    vm: MainViewModel,
    onDelete: (Txn) -> Unit, onPending: (Pending, String) -> Unit,
    focusPending: Int = 0, modifier: Modifier = Modifier
) {
    val txns by vm.txns.collectAsState()
    val accs by vm.orderedAccounts.collectAsState()
    val pending by vm.pending.collectAsState()
    val streak by vm.streak.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val people by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val showDaily by vm.prefs.showDailyCard.collectAsState()
    val monthlyOnly by vm.prefs.monthlyOnlyHeads.collectAsState()
    val paren by vm.prefs.parenNegatives.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf("TODAY") }
    var selectedDay by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(period, offset) { selectedDay = 0L }
    LaunchedEffect(focusPending) {
        if (focusPending > 0) {
            period = "TODAY"
            offset = 0
            selectedDay = 0L
            searching = false
            query = ""
        }
    }

    val sel = LocalDate.now().withDayOfMonth(1).plusMonths(offset.toLong())
    val lo = dayMillis(sel)
    val hi = dayMillis(sel.plusMonths(1))
    val inMonth = txns.filter { it.date in lo until hi }
    val todayStart = today()
    val dayTxns = txns.filter { it.date == todayStart }
    val q = query.trim()
    val isSearch = searching && q.isNotEmpty()
    fun netOf(list: List<Txn>) =
        list.filter { it.type == "INCOME" }.sumOf { it.amount } - list.filter { it.type == "EXPENSE" }.sumOf { it.myAmount }
    val dayGroups = remember(inMonth) { inMonth.groupBy { it.date }.entries.toList().sortedByDescending { it.key } }
    val shown = when {
        isSearch -> txns.filter { t ->
            t.merchant.contains(q, true) || t.note.contains(q, true) || t.category.contains(q, true) ||
                t.tag.contains(q, true) || (names[t.accountId] ?: "").contains(q, true) ||
                (tripNames[t.tripId] ?: "").contains(q, true) || fmtAmt(t.amount).contains(q)
        }
        period == "TODAY" -> dayTxns
        selectedDay != 0L -> inMonth.filter { it.date == selectedDay }
        else -> emptyList()
    }
    val groups = remember(shown) { shown.groupBy { it.date }.entries.toList().sortedByDescending { it.key } }
    val netByDate = remember(groups) { groups.associate { (date, list) -> date to netOf(list) } }
    val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH).format(sel)

    // Safe-to-spend uses the same cap maths as Budgets, head by head.
    val adjusted by vm.prefs.adjustedDaily.collectAsState()
    val monthlyCaps = budgets.filter { !it.name.startsWith(DAY_PREFIX) && it.name != OVERALL }
        .associate { it.name to it.amount }
    val dailyCaps = budgets.filter { it.name.startsWith(DAY_PREFIX) && it.name.removePrefix(DAY_PREFIX) != OVERALL }
        .associate { it.name.removePrefix(DAY_PREFIX) to it.amount }
    val now = LocalDate.now()
    val daysInMonth = now.lengthOfMonth()
    val counted = txns.filter { it.type == "EXPENSE" && !it.excludeFromBudget && it.date >= monthStart() }
    val todayByHead = counted.filter { it.date == todayStart }
        .groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val monthByHead = counted.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val beforeByHead = counted.filter { it.date < todayStart }
        .groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val limit = todayLimit(
        monthlyCaps = monthlyCaps, monthlyOnly = monthlyOnly, dailyCaps = dailyCaps,
        beforeByHead = beforeByHead, todayByHead = todayByHead, monthByHead = monthByHead,
        daysInMonth = daysInMonth, dayOfMonth = now.dayOfMonth, adjusted = adjusted
    )

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(24.dp, 12.dp, 24.dp, 18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (period == "MONTH") Row(verticalAlignment = Alignment.CenterVertically) {
                        Cap("‹", Modifier.clickable { if (selectedDay != 0L) selectedDay = 0L else offset-- }
                            .padding(end = 10.dp, top = 8.dp, bottom = 8.dp), color = L.text)
                        if (selectedDay != 0L) Cap(shortDate(selectedDay), color = L.text) else {
                            Cap(monthName, color = L.muted)
                            if (offset < 0) Cap("›", Modifier.clickable { offset++ }.padding(start = 10.dp, top = 8.dp, bottom = 8.dp), color = L.text)
                        }
                    } else Cap(dayHeading(todayStart), color = L.text)
                    Spacer(Modifier.weight(1f))
                    val seg = RoundedCornerShape(11.dp)
                    Row(Modifier.clip(seg).background(L.bg).border(1.dp, L.border, seg)) {
                        listOf("TODAY" to "Today", "MONTH" to "Month").forEach { (k, label) ->
                            val on = period == k
                            Box(Modifier.clip(seg).background(if (on) L.accent else Color.Transparent)
                                .clickable { period = k; selectedDay = 0L }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                                Text(label, color = if (on) L.onAccent else L.muted, fontSize = 11.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (searching) "Close search" else "Search",
                        tint = L.text,
                        modifier = Modifier.size(20.dp).clickable {
                            searching = !searching
                            if (!searching) query = ""
                        }
                    )
                }
                if (period == "TODAY" && offset == 0 && !searching) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = L.accent, modifier = Modifier.size(15.dp))
                            Cap("${streak.first}-day streak", color = L.accent)
                        }
                        if (!streak.second) Cap("No spend today ✓", Modifier.clickable { vm.markNoSpend() }, color = L.green)
                    }
                }
                Spacer(Modifier.height(10.dp))
                val dayPicked = period == "MONTH" && selectedDay != 0L
                val heroList = when {
                    dayPicked -> inMonth.filter { it.date == selectedDay }
                    period == "MONTH" -> inMonth
                    else -> dayTxns
                }
                val heroOut = heroList.filter { it.type == "EXPENSE" }.sumOf { it.myAmount }
                val heroInc = heroList.filter { it.type == "INCOME" }.sumOf { it.amount }
                NetHero("Balance", heroInc - heroOut, heroOut, heroInc, paren)
                if (period == "TODAY" && limit.hasCap && !searching) {
                    Spacer(Modifier.height(10.dp))
                    if (showDaily) SafeStrip(limit, adjusted) { vm.prefs.setAdjustedDaily(it) }
                    else Text(
                        "Daily card hidden. Turn it on in Settings → Appearance.",
                        color = L.muted, fontSize = 12.sp
                    )
                }
                if (searching) {
                    Spacer(Modifier.height(12.dp))
                    Field(
                        "Search entries", query, { query = it },
                        imeAction = ImeAction.Search, autoFocus = true
                    )
                }
            }
            Hairline()
        }
        if (period == "TODAY" && offset == 0 && !isSearch && pending.isNotEmpty()) {
            item(key = "ph") { Cap("Unlogged payments · ${pending.size}", Modifier.padding(24.dp, 16.dp, 24.dp, 4.dp), color = L.red) }
            items(pending, key = { "p${it.id}" }) { p -> PendingRow(p, onPending) }
        }
        if (period == "MONTH" && !isSearch) {
            item(key = "dh") { Cap("Days", Modifier.padding(24.dp, 16.dp, 24.dp, 4.dp), color = L.text) }
            dayGroups.forEach { (date, list) ->
                item(key = "d$date") {
                    DaySummaryRow(date, netOf(list), list.size, selectedDay == date, paren,
                        modifier = Modifier.animateItemPlacement()) {
                        selectedDay = if (selectedDay == date) 0L else date
                    }
                }
                if (selectedDay == date) item(key = "g$date") {
                    Box(Modifier.animateItemPlacement()) {
                        DayEntriesPanel(list, names, people, tripNames,
                            onOpen = { vm.edit(it) }, onDelete = onDelete, compact = true)
                    }
                }
            }
            if (selectedDay == 0L) item(key = "dtip") {
                Text("Tap a day for its entries.", color = L.muted, fontSize = 13.sp,
                    modifier = Modifier.padding(24.dp, 8.dp))
            }
        } else {
            if (shown.isEmpty()) item {
                Text(
                    if (isSearch) "No matches for “$q”." else if (period == "TODAY") "Nothing logged today." else "Nothing logged that day.",
                    color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 8.dp)
                )
            }
            groups.forEach { (date, list) ->
                // The date and balance already sit in the header for a single day; only repeat
                // the band when a search spans several days.
                if (isSearch || groups.size > 1) item(key = "h$date") { DayHeaderRow(date, netByDate[date] ?: 0.0, paren) }
                item(key = "g$date") {
                    DayEntriesPanel(list, names, people, tripNames,
                        onOpen = { vm.edit(it) }, onDelete = onDelete)
                }
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }
}

@Composable
fun PendingRow(p: Pending, onAction: (Pending, String) -> Unit) {
    val whenText = Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
    Column {
        Row(Modifier.padding(24.dp, 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(L.red.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.NotificationsActive, null, tint = L.red, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Payment via ${p.label}", color = L.text, fontSize = 15.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(whenText, color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Expense", true) { onAction(p, "EXPENSE") }
                    Chip("Income", false) { onAction(p, "INCOME") }
                    Chip("Ignore", false) { onAction(p, "DISMISS") }
                }
            }
        }
        Hairline()
    }
}

@Composable
fun StatusPill(s: DetectStatus, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.clip(shape).border(1.dp, L.border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).background(if (s.ok) L.green else L.red, CircleShape))
        Spacer(Modifier.width(8.dp))
        Cap(s.label + " · " + if (s.ok) "On" else "Enable access", color = L.text)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxnRow(
    t: Txn, names: Map<Long, String>, people: Map<Long, String>, tripNames: Map<Long, String>, onClick: () -> Unit, onDelete: () -> Unit,
    modifier: Modifier = Modifier, divider: Boolean = true, canDelete: Boolean = true
) {
    // confirmValueChange must stay side-effect free. Deleting from inside it can remove this row
    // mid-gesture and crash the app; run the delete only after the swipe has been confirmed.
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        // Accept Settled too, so reset() can return a failed delete to its original place.
        it == SwipeToDismissBoxValue.Settled ||
            (canDelete && it == SwipeToDismissBoxValue.EndToStart)
    })
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            state.reset()
        }
    }
    SwipeToDismissBox(
        state = state, modifier = modifier, enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = canDelete,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(L.red.copy(alpha = 0.15f)).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
                Cap("Delete", color = L.red)
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().background(L.surface).clickable(onClick = onClick)) {
            val who = people[t.personId]
            val isPerson = t.type.startsWith("PERSON")
            val title = when (t.type) {
                "TRANSFER" -> "Transfer"
                "PERSON_OUT" -> "Lent to ${who ?: "someone"}"
                "PERSON_IN" -> "Received from ${who ?: "someone"}"
                "PERSON_ADJ" -> "${who ?: "Someone"} paid for you"
                else -> t.note.ifBlank { t.merchant }.ifBlank { t.category }
            }
            val n = itemCount(t.items)
            val oneRowSplit = if (t.type == "EXPENSE" && t.personId == 0L) parseSplit(t.items) else null
            val splitWith = oneRowSplit?.shares?.keys?.mapNotNull { people[it] }?.joinToString(", ") ?: ""
            val sub = when {
                t.type == "TRANSFER" -> "${names[t.accountId] ?: "?"} → ${t.toAccountId?.let { names[it] } ?: "?"}"
                isPerson -> listOfNotNull(names[t.accountId], t.note.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { "People" }
                else -> listOfNotNull(
                    t.merchant.takeIf { it.isNotBlank() && it != title }, t.category, names[t.accountId],
                    if (t.routeFrom.isNotBlank()) "${t.routeFrom} → ${t.routeTo}" else null,
                    tripNames[t.tripId]?.let { "event: $it" },
                    if (n > 0) "$n items" else null,
                    if (splitWith.isNotBlank()) {
                        if (oneRowSplit?.noteOnly == true) "note only with $splitWith · no dues"
                        else "split with $splitWith · you pay ${inr(t.myAmount)}"
                    } else null,
                    who?.let { w ->
                        when {
                            splitGroupId(t.items) != 0L -> "split with $w · ${inr(t.owed)}"
                            t.owed >= t.amount - 0.005 && t.owed > 0 -> "$w owes all"
                            t.owed > 0 -> "split with $w"
                            else -> "with $w"
                        }
                    },
                    t.tag.takeIf { it.isNotBlank() }?.let { "#$it" },
                    if (t.excludeFromBudget) "excluded" else null
                ).joinToString(" · ")
            }
            Row(Modifier.fillMaxWidth().padding(18.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    t.type == "TRANSFER" -> HeadTile("Transfer", 42.dp, stored = "swap")
                    isPerson -> HeadTile(who ?: "People", 42.dp, stored = "person")
                    else -> HeadTile(t.category, 42.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = L.text, fontSize = 15.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(sub, color = L.muted, fontSize = 12.sp, maxLines = 1)
                }
                Spacer(Modifier.width(12.dp))
                when (t.type) {
                    "INCOME", "PERSON_IN" -> Num("+" + inr(t.amount), color = L.green)
                    "EXPENSE", "PERSON_OUT" -> Num("−" + inr(t.amount))
                    else -> Num(inr(t.amount), color = L.muted)
                }
            }
            if (divider) Hairline(Modifier.padding(start = 74.dp))
        }
    }
}

/** Positive balances have no sign; negatives are red, with a sign or brackets by preference. */
fun balanceText(v: Double, parens: Boolean): String = when {
    v > 0.004 -> inr(v)
    v < -0.004 -> fmtMoney(v, parens)
    else -> inr(0.0)
}

@Composable
fun balanceColor(v: Double) = when {
    v < -0.004 -> L.red
    v > 0.004 -> L.green
    else -> L.text
}

@Composable
fun NetHero(label: String, net: Double, out: Double, inc: Double, parens: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(L.surface).border(1.dp, L.border, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Cap(label, color = L.text)
            InfoTip("Income minus expenses in this period. Transfers and people-only settlements don’t count.")
        }
        Spacer(Modifier.height(4.dp))
        Num(balanceText(net, parens), size = 38.sp, weight = FontWeight.Light, color = balanceColor(net))
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("↓", color = L.green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Num("Money in ${inr(inc)}", size = 12.sp, color = L.green)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("↑", color = L.red, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Num("Money out ${inr(out)}", size = 12.sp, color = L.red)
            }
        }
    }
}

@Composable
fun SafeStrip(limit: TodayLimit, adjusted: Boolean, onModeChange: (Boolean) -> Unit) {
    val over = limit.left < 0
    val monthCap = limit.monthCap
    val pace = when {
        monthCap <= 0.0 -> "Add a monthly cap to see how the month is pacing."
        limit.projected <= monthCap -> "On pace for ${inr(limit.projected)} · ${inr(monthCap - limit.projected)} under the monthly cap"
        else -> "${inr(limit.projected - monthCap)} over the monthly pace at this rate"
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(L.surface)
            .border(1.dp, if (over) L.red.copy(alpha = 0.5f) else L.border, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Cap("Safe today", color = L.text)
                // Essential rule stays in view; the long explanation does not need an info dot.
                Text(
                    if (adjusted) "Unspent caps move to the days left." else "A fixed share of each monthly cap.",
                    color = L.muted, fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            DailyModeToggle(adjusted, onModeChange)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                inr(limit.left), color = if (over) L.red else L.green,
                fontSize = 26.sp, fontWeight = FontWeight.Light
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (over) "over today" else "left today",
                color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp)
            )
            Spacer(Modifier.weight(1f))
            Text("${limit.daysLeft} day${if (limit.daysLeft == 1) "" else "s"} left", color = L.muted, fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 3.dp))
        }
        Spacer(Modifier.height(10.dp))
        ThinProgress(limit.spentToday, limit.allowance.coerceAtLeast(0.0001), height = 6.dp,
            fill = if (over) L.red else L.accent, track = L.border.copy(alpha = 0.55f))
        Spacer(Modifier.height(8.dp))
        Text(
            "${inr(limit.spentToday)} of ${inr(limit.allowance)} used",
            color = L.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(3.dp))
        Text(pace, color = if (monthCap > 0.0 && limit.projected > monthCap) L.red else L.muted, fontSize = 11.sp)
    }
}

@Composable
private fun DayEntriesPanel(
    list: List<Txn>, names: Map<Long, String>, people: Map<Long, String>, tripNames: Map<Long, String>,
    onOpen: (Txn) -> Unit, onDelete: (Txn) -> Unit, compact: Boolean = false, modifier: Modifier = Modifier
) {
    // Month view uses a fixed five-row-ish window; longer days scroll inside it, so the next date only moves once.
    val bounded = modifier.padding(horizontal = 16.dp)
        .let { if (compact) it.heightIn(max = 352.dp).verticalScroll(rememberScrollState()) else it }
    Panel(bounded) {
        list.forEachIndexed { i, t ->
            // Key by id so a held swipe state can never follow a different row after a save.
            key(t.id) {
                TxnRow(
                    t, names, people, tripNames,
                    onClick = { if (!t.type.startsWith("PERSON")) onOpen(t) },
                    onDelete = { onDelete(t) }, canDelete = !t.type.startsWith("PERSON"),
                    divider = i < list.lastIndex
                )
            }
        }
    }
}

@Composable
fun DaySummaryRow(
    date: Long, net: Double, count: Int, expanded: Boolean, parens: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val main = shortDate(date)
    val label = dayLabel(date)
    val isToday = label == "Today"
    val dayNumber = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault()).toLocalDate().dayOfMonth.toString()
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).clip(shape)
            .background(
                when {
                    expanded -> L.surface
                    isToday -> L.accent.copy(alpha = 0.10f)
                    else -> Color.Transparent
                }
            )
            .border(
                1.dp,
                when {
                    expanded -> L.accent.copy(alpha = 0.45f)
                    isToday -> L.accent.copy(alpha = 0.30f)
                    else -> L.border.copy(alpha = 0.45f)
                },
                shape
            )
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(if (isToday) L.accent.copy(alpha = 0.22f) else L.bg)
                .border(1.dp, if (isToday) L.accent.copy(alpha = 0.55f) else L.border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(dayNumber, color = if (isToday) L.accent else L.text, fontSize = 13.sp,
                fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = L.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                if (isToday) Cap("TODAY", color = L.accent)
            }
            Text(if (label == main) "$count entries" else "$main · $count entries",
                color = L.muted, fontSize = 11.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Num(balanceText(net, parens), size = 14.sp, color = balanceColor(net))
            Cap(if (count == 1) "1 entry" else "$count entries", color = L.muted)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(L.bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse day" else "Expand day",
                tint = if (expanded) L.accent else L.muted, modifier = Modifier.size(18.dp)
            )
        }
    }
}
