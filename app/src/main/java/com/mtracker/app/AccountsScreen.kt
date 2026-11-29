package com.mtracker.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private fun typeName(t: String) = when (t) {
    "CASH" -> "Cash"
    "CARD" -> "Credit card"
    "UPI" -> "UPI wallet"
    "WALLET" -> "Wallet / UPI"
    "BANK" -> "Bank account"
    else -> t.lowercase().replaceFirstChar { it.uppercase() }
}

/** UPI and wallets behave the same here, so they share one meaningful type. Old UPI data stays valid. */
private fun isWalletLike(t: String) = t == "WALLET" || t == "UPI"

private val ACCOUNT_TYPES = listOf(
    "Bank account" to "BANK", "Cash" to "CASH",
    "Wallet / UPI" to "WALLET", "Credit card" to "CARD", "Custom…" to "CUSTOM"
)

/** Custom labels are stored as short uppercase tokens so backups stay portable and safe to parse. */
private fun customAccountType(raw: String): String {
    val s = raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "_").trim('_')
    return if (s.length < 3) "OTHER" else s.take(24)
}

private fun delta(t: Txn, id: Long): Double = LedgerMath.delta(t, id)

/** Balance of one account over the last [days] days, for the card sparkline. */
fun accountSeries(a: Account, txns: List<Txn>, days: Int = 30): List<Double> {
    val flows = txns.filter { it.accountId == a.id || it.toAccountId == a.id }.sortedBy { it.date }
    val start = LocalDate.now().minusDays((days - 1).toLong())
    var run = a.openingBalance
    var idx = 0
    val out = ArrayList<Double>(days)
    for (i in 0 until days) {
        val dm = dayMillis(start.plusDays(i.toLong()))
        while (idx < flows.size && flows[idx].date <= dm) { run += delta(flows[idx], a.id); idx++ }
        out.add(run)
    }
    return out
}

@Composable
fun Sparkline(v: List<Double>, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        if (v.size < 2) return@Canvas
        val mn = v.min(); val mx = v.max()
        val span = if (mx - mn > 0) mx - mn else 1.0
        val pad = 3.dp.toPx()
        val path = Path()
        v.forEachIndexed { i, y ->
            val px = size.width * i / (v.size - 1)
            val py = size.height - pad - ((y - mn) / span * (size.height - 2 * pad)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
fun AccountCard(
    a: Account, balance: Double, series: List<Double>, hide: Boolean, parens: Boolean = false,
    onEdit: (() -> Unit)? = null, onAdjust: (() -> Unit)? = null
) {
    val base = cardColor(a.color)
    // Card gradients are saturated, so their foreground token stays white in every theme.
    val white = Color.White
    Box(
        Modifier.fillMaxWidth().height(184.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(base, lerp(base, Color.Black, 0.5f))))
            .padding(20.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Text(a.name, color = white, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cap(typeName(a.type), color = white.copy(alpha = 0.6f))
                    if (onAdjust != null) Icon(Icons.Rounded.Tune, "Adjust current balance",
                        tint = white.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp).clickable(onClick = onAdjust))
                    if (onEdit != null) Icon(Icons.Rounded.Edit, "Edit account", tint = white.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp).clickable(onClick = onEdit))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Cap(if (a.type == "CARD" && balance < 0) "Owed" else "Balance", color = white.copy(alpha = 0.6f))
                    Spacer(Modifier.height(4.dp))
                    val txt = if (hide) "••••••" else if (a.type == "CARD" && balance < 0) inr(balance) else balanceText(balance, parens)
                    Num(txt, size = 30.sp, color = white, weight = FontWeight.Light)
                }
                Sparkline(series, Modifier.width(96.dp).height(46.dp), white.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun AddCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().height(184.dp).clip(shape).border(1.dp, L.border, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("+", color = L.text, fontSize = 36.sp, fontWeight = FontWeight.Light)
            Cap("Add account", color = L.text)
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column { Cap(label); Spacer(Modifier.height(4.dp)); Num(value, size = 15.sp) }
}

@Composable
fun WalletView(vm: MainViewModel, onTransfer: () -> Unit, onMsg: (String) -> Unit, modifier: Modifier = Modifier) {
    val allAccs by vm.orderedAccounts.collectAsState()
    val bal by vm.balances.collectAsState()
    val txns by vm.txns.collectAsState()
    val hide by vm.prefs.hideBalances.collectAsState()
    val parens by vm.prefs.parenNegatives.collectAsState()
    val order by vm.prefs.accountOrder.collectAsState()
    val accs = remember(allAccs, order) {
        val active = allAccs.filter { !it.archived }
        val byId = active.associateBy { it.id }
        order.mapNotNull(byId::get) + active.filter { it.id !in order }
    }
    var reordering by remember { mutableStateOf(false) }
    var draggingId by remember { mutableLongStateOf(0L) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    var adjustCandidate by remember { mutableStateOf<Account?>(null) }
    var deleteCandidate by remember { mutableStateOf<Account?>(null) }
    var selectedId by remember { mutableLongStateOf(-1L) }
    val pager = rememberPagerState { accs.size + 1 }
    // Track the account, not its page number, so archiving one card cannot silently
    // make Edit / Recent point at a different account.
    LaunchedEffect(accs) {
        if (selectedId == -1L) selectedId = accs.firstOrNull()?.id ?: 0L
        val target = if (selectedId == 0L) accs.size else accs.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }
        if (target in 0 until pager.pageCount && pager.currentPage != target) pager.scrollToPage(target)
    }
    LaunchedEffect(pager.currentPage) {
        selectedId = accs.getOrNull(pager.currentPage)?.id ?: 0L
    }
    fun m(s: String) = if (hide) "••••••" else s
    fun total(type: String) = accs.filter { it.type == type }.sumOf { bal[it.id] ?: 0.0 }
    val net = accs.sumOf { bal[it.id] ?: 0.0 }
    val cashBank = total("BANK") + total("CASH")
    val owed = -total("CARD")
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val cur = accs.firstOrNull { it.id == selectedId }
    val currentIndex = if (selectedId == 0L) accs.size else accs.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }

    fun moveAccount(id: Long, steps: Int) {
        val from = accs.indexOfFirst { it.id == id }
        if (from < 0 || accs.size < 2) return
        val to = (from + steps).coerceIn(0, accs.lastIndex)
        if (from == to) return
        val next = accs.map { it.id }.toMutableList().also { it.add(to, it.removeAt(from)) }
        vm.prefs.setAccountOrder(next)
    }

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(24.dp, 12.dp, 24.dp, 18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    CapInfo("Net worth", "Money across your active accounts. Cards owed are subtracted.", color = L.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(
                            if (hide) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle balances", tint = L.text,
                            modifier = Modifier.size(20.dp).clickable { vm.prefs.setHide(!hide) }
                        )
                        Icon(Icons.Rounded.SwapHoriz, "Transfer money", tint = L.text,
                            modifier = Modifier.size(20.dp).clickable(onClick = onTransfer))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Num(m(balanceText(net, parens)), size = 46.sp, weight = FontWeight.Light, color = if (net < 0 && !hide) L.red else L.text)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    Stat("Cash & bank", m(inrS(cashBank)))
                    Stat("Cards owed", m(inr(owed)))
                    Stat("Wallets & UPI", m(inrS(accs.filter { isWalletLike(it.type) }.sumOf { bal[it.id] ?: 0.0 })))
                }
            }
        }
        item {
            HorizontalPager(
                pager, userScrollEnabled = !reordering,
                contentPadding = PaddingValues(horizontal = 24.dp), pageSpacing = 12.dp
            ) { i ->
                if (i < accs.size) {
                    val a = accs[i]
                    var pageWidthPx by remember { mutableFloatStateOf(1f) }
                    Box(
                        Modifier.fillMaxWidth()
                            .onSizeChanged { pageWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                            .graphicsLayer(
                                scaleX = if (draggingId == a.id) 0.97f else 1f,
                                scaleY = if (draggingId == a.id) 0.97f else 1f
                            )
                            .pointerInput(a.id) {
                                var total = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { reordering = true; draggingId = a.id; total = 0f },
                                    onDragEnd = {
                                        val steps = (total / pageWidthPx).roundToInt()
                                        reordering = false
                                        draggingId = 0L
                                        if (steps != 0) moveAccount(a.id, steps)
                                    },
                                    onDragCancel = { reordering = false; draggingId = 0L; total = 0f }
                                ) { change, drag ->
                                    change.consume()
                                    total += drag.x
                                }
                            }
                    ) {
                        AccountCard(a, bal[a.id] ?: 0.0,
                            remember(a, txns) { accountSeries(a, txns) }, hide, parens,
                            onEdit = { editing = a }, onAdjust = { adjustCandidate = a })
                    }
                } else AddCard { adding = true }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                repeat(accs.size + 1) { i ->
                    Box(Modifier.padding(3.dp).size(if (i == currentIndex) 7.dp else 5.dp).background(if (i == currentIndex) L.text else L.border, CircleShape))
                }
            }
            Cap("Long-press a card and drag left or right to reorder",
                Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp), color = L.muted)
            Hairline(Modifier.padding(top = 8.dp))
        }
        if (cur != null) {
            val mine = txns.filter { it.accountId == cur.id || it.toAccountId == cur.id }.take(15)
            item(key = "rh") { Cap("Recent · ${cur.name}", Modifier.padding(24.dp, 20.dp, 24.dp, 6.dp), color = L.text) }
            if (mine.isEmpty()) item(key = "re") { Text("No activity yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 8.dp)) }
            items(mine, key = { "a${cur.id}-${it.id}" }) { t ->
                val d = delta(t, cur.id)
                val canOpen = !t.type.startsWith("PERSON")
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(24.dp, 11.dp)
                            .then(if (canOpen) Modifier.clickable { vm.edit(t) } else Modifier),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (t.type == "TRANSFER") HeadTile("Transfer", 38.dp, stored = "swap") else HeadTile(t.category, 38.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (t.type == "TRANSFER") "Transfer" else t.note.ifBlank { t.merchant }.ifBlank { t.category }, color = L.text, fontSize = 15.sp, maxLines = 1)
                            Text(
                                dayHeading(t.date) + if (t.type == "TRANSFER") " · ${names[t.accountId] ?: "?"} → ${t.toAccountId?.let { names[it] } ?: "?"}" else " · ${t.category}",
                                color = L.muted, fontSize = 12.sp, maxLines = 1
                            )
                        }
                        Num((if (d >= 0) "+" else "−") + inr(d), size = 15.sp, color = if (d >= 0) L.green else L.text)
                        if (canOpen) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.ChevronRight, "Open transaction", tint = L.muted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Hairline(Modifier.padding(start = 76.dp))
                }
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }

    if (adding) AccountDialog(null, { adding = false }, { vm.saveAccount(it); adding = false }, {})
    adjustCandidate?.let { a ->
        BalanceAdjustDialog(a, bal[a.id] ?: 0.0,
            onDismiss = { adjustCandidate = null },
            onConfirm = { target ->
                vm.adjustBalance(a.id, target) { _, msg -> onMsg(msg) }
                adjustCandidate = null
            })
    }
    editing?.let { a ->
        AccountDialog(a, { editing = null }, { vm.saveAccount(it); editing = null }, { deleteCandidate = a; editing = null })
    }
    deleteCandidate?.let { a ->
        ConfirmDeleteAccountDialog(
            a,
            { vm.deleteAccount(a.id); deleteCandidate = null },
            { deleteCandidate = null }
        )
    }
}

@Composable
private fun BalanceAdjustDialog(
    account: Account, current: Double, onDismiss: () -> Unit, onConfirm: (Double) -> Unit
) {
    var text by remember { mutableStateOf(fmtAmt(current)) }
    val target = text.toDoubleOrNull()
    val gap = target?.let { round2(it - current) }
    val valid = gap != null && abs(gap) >= 0.005
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = L.surface, shape = RoundedCornerShape(20.dp),
        title = { Cap("Adjust ${account.name} balance", color = L.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Current ledger balance: ${inr(current)}", color = L.muted, fontSize = 13.sp)
                Field("Actual balance (₹)", text, { text = cleanAmount(it) },
                    kb = KeyboardType.Decimal, autoFocus = true)
                CapInfo(
                    "Ledger entry",
                    if (valid) "A ${if (gap!! > 0) "income" else "expense"} of ${inr(abs(gap))} will be saved under Suspense and excluded from budgets."
                    else "Enter a different balance to record a Suspense adjustment.",
                    color = L.text
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { if (valid) onConfirm(round2(target!!)) }) {
                Text("Save adjustment", color = if (valid) L.accent else L.muted)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDeleteAccountDialog(account: Account, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = L.surface,
        title = { Cap("Delete ${account.name}?", color = L.text) },
        text = { Text("Its ordinary transactions are moved to the Recycle Bin, so they can be restored later. Settlement records stay in your history so group and event debts keep their money trail. The account itself is archived and hidden from pickers. Repeating entries and pending prompts for this account will be removed.", color = L.muted, fontSize = 13.sp) },
        confirmButton = { TextButton(onConfirm) { Text("Delete", color = L.red) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AccountDialog(account: Account?, onDismiss: () -> Unit, onSave: (Account) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(account?.name ?: "") }
    var type by remember { mutableStateOf(account?.type ?: "BANK") }
    var customType by remember {
        mutableStateOf(account?.type?.takeIf { t -> ACCOUNT_TYPES.none { it.second == t } } ?: "")
    }
    var color by remember { mutableIntStateOf(account?.color ?: ((name.length + 3) % CARD_COLORS.size)) }
    var archived by remember { mutableStateOf(account?.archived ?: false) }
    var isDefault by remember { mutableStateOf(account?.isDefault ?: false) }
    var openingText by remember {
        mutableStateOf(account?.let { fmtAmt(if (it.type == "CARD") -it.openingBalance else it.openingBalance) } ?: "")
    }
    val openLabel = if (type == "CARD") "Amount owed (INR)" else "Opening balance (INR)"
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = L.surface, shape = RoundedCornerShape(10.dp),
        title = { Cap(if (account == null) "New account" else "Edit account", color = L.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Field("Name", name, { name = it })
                CapInfo(
                    "Type",
                    "Bank, cash and card change how balances are grouped. Wallet / UPI are the same here; cards store what you owe.",
                    color = L.text
                )
                Picker("", typeName(type), ACCOUNT_TYPES, { type = it })
                Text(
                    when (type) {
                        "BANK" -> "Savings or current account. Balance can go negative only if you enter it that way."
                        "CASH" -> "Money you carry. No special rules."
                        "CARD" -> "Enter the amount owed. A negative balance means you owe the card."
                        "WALLET", "UPI" -> "UPI apps and prepaid wallets behave the same: a plain balance."
                        else -> "Your own label. No special rules, and it stays inside your backup."
                    }, color = L.muted, fontSize = 12.sp
                )
                if (type == "CUSTOM") Field("Custom type (e.g. Gold)", customType, { customType = it })
                Field(openLabel, openingText, { openingText = it }, kb = KeyboardType.Decimal)
                SwitchRow("Use as default account", isDefault) { isDefault = it }
                SwitchRow("Archive (hide from pickers)", archived) { archived = it }
                Cap("Card colour", color = L.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    CARD_COLORS.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(32.dp).background(c, CircleShape)
                                .border(if (i == color) 2.dp else 1.dp, if (i == color) L.text else L.border, CircleShape)
                                .clickable { color = i }
                        )
                    }
                }
                if (account != null) Text("Deleting archives the account, moves its ordinary transactions to the Recycle Bin, and keeps settlement history.", color = L.muted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton({
                val v = openingText.toDoubleOrNull() ?: 0.0
                if (name.isNotBlank()) {
                    val savedType = if (type == "CUSTOM") customAccountType(customType) else type
                    onSave(Account(account?.id ?: 0, name.trim(), savedType, if (type == "CARD") -abs(v) else v, color, archived, isDefault && !archived))
                }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (account != null) TextButton(onDelete) { Text("Delete", color = L.red) }
                TextButton(onDismiss) { Text("Cancel") }
            }
        }
    )
}

/** Wallet cards for your accounts, a Splits view for people, and trips with their own debts. */
@Composable
fun AccountsScreen(
    vm: MainViewModel, onTransfer: () -> Unit, onMsg: (String) -> Unit, modifier: Modifier = Modifier
) {
    var view by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.padding(24.dp, 4.dp, 24.dp, 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Chip("Wallet", view == 0) { view = 0 }
            Chip("Splits", view == 1) { view = 1 }
            Chip("Events", view == 2) { view = 2 }
        }
        when (view) {
            0 -> WalletView(vm, onTransfer, onMsg, Modifier.weight(1f))
            1 -> PeopleView(vm, Modifier.weight(1f))
            else -> TripsView(vm, Modifier.weight(1f))
        }
    }
}
