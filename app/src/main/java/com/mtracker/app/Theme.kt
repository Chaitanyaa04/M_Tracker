package com.mtracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

@Immutable
data class LedgerColors(
    val bg: Color, val surface: Color, val raised: Color, val border: Color,
    val text: Color, val muted: Color,
    val accent: Color, val onAccent: Color,
    val green: Color, val red: Color,
    val dark: Boolean = true
)

/**
 * OLED keeps a true black background, but cards and dialogs sit on stepped greys with a
 * visible outline. Pure black on near-black made controls hard to tell apart.
 */
val OledColors = LedgerColors(
    bg = Color(0xFF000000), surface = Color(0xFF141414), raised = Color(0xFF202020), border = Color(0xFF3A3A3A),
    text = Color(0xFFF7F7F7), muted = Color(0xFF9C9C9C),
    accent = Color(0xFFFFFFFF), onAccent = Color(0xFF000000),
    green = Color(0xFF4ADE80), red = Color(0xFFF87171)
)
val PaperColors = LedgerColors(
    bg = Color(0xFFFAFAFA), surface = Color(0xFFFFFFFF), raised = Color(0xFFF2F2F2), border = Color(0xFFDCDCDC),
    text = Color(0xFF111111), muted = Color(0xFF5F5F5F),
    accent = Color(0xFF000000), onAccent = Color(0xFFFFFFFF),
    green = Color(0xFF2E7D32), red = Color(0xFFB91C1C), dark = false
)
val SoftDarkColors = LedgerColors(
    bg = Color(0xFF111214), surface = Color(0xFF1B1D21), raised = Color(0xFF282C33), border = Color(0xFF42464F),
    text = Color(0xFFECECEC), muted = Color(0xFFA5A5A5),
    accent = Color(0xFFE8E8E8), onAccent = Color(0xFF111214),
    green = Color(0xFF6EE7A0), red = Color(0xFFF87171)
)

val LocalLedger = staticCompositionLocalOf { OledColors }
val LocalHaptics = compositionLocalOf { true }
val L: LedgerColors @Composable @ReadOnlyComposable get() = LocalLedger.current

@Composable
fun LedgerTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "OLED" -> true; "PAPER" -> false; "SOFT_DARK" -> true; else -> isSystemInDarkTheme() }
    val c = when {
        mode == "OLED" -> OledColors
        mode == "SOFT_DARK" -> SoftDarkColors
        dark -> SoftDarkColors   // System dark uses the gentler charcoal palette.
        else -> PaperColors
    }
    val scheme = if (dark) darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.muted,
        outline = c.border, surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.muted,
        outline = c.border, surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised
    )
    val r = RoundedCornerShape(6.dp)
    CompositionLocalProvider(LocalLedger provides c) {
        MaterialTheme(
            colorScheme = scheme, typography = LedgerTypography,
            shapes = Shapes(extraSmall = r, small = r, medium = r, large = r, extraLarge = r),
            content = content
        )
    }
}

val LocalNegParen = androidx.compose.runtime.staticCompositionLocalOf { false }

// ---------- formatting ----------
fun fmtMoney(v: Double, parenNeg: Boolean = false): String {
    val f = NumberFormat.getNumberInstance(Locale("en", "IN"))
    f.minimumFractionDigits = 2; f.maximumFractionDigits = 2
    val absStr = "₹" + f.format(abs(v))
    return when {
        v >= -0.004 -> absStr
        parenNeg -> "($absStr)"
        else -> "−$absStr"
    }
}
fun inr(v: Double): String = fmtMoney(abs(v))
@Composable
fun inrS(v: Double): String = fmtMoney(v, LocalNegParen.current)

// ---------- primitives ----------
/** Understated uppercase tracked label. */
@Composable
fun Cap(t: String, modifier: Modifier = Modifier, color: Color = L.muted) =
    Text(t.uppercase(), modifier, color = color,
        style = TextStyle(fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"))

/** Any number/amount: tabular figures. */
@Composable
fun Num(t: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = L.text, weight: FontWeight = FontWeight.Normal) =
    Text(t, modifier, color = color, style = TextStyle(fontSize = size, fontWeight = weight, fontFeatureSettings = "tnum"))

/** Small info button: keeps headings clean and reveals the detail only when asked. */
@Composable
fun InfoTip(text: String, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(
        modifier.size(22.dp).clip(CircleShape).tactile { open = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.Info, contentDescription = "Info",
            tint = L.muted.copy(alpha = 0.72f), modifier = Modifier.size(17.dp)
        )
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false }, containerColor = L.surface, shape = RoundedCornerShape(14.dp),
        title = { Cap("Info", color = L.text) },
        text = { Text(text, color = L.muted, fontSize = 13.sp, lineHeight = 19.sp) },
        confirmButton = { TextButton({ open = false }) { Text("OK") } }
    )
}

/** Heading plus an optional info button, one compact line. */
@Composable
fun CapInfo(
    label: String, info: String?, modifier: Modifier = Modifier,
    color: Color = L.text, required: Boolean = false
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Cap(label, color = color)
        if (required) Text("*", color = L.red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (info != null) InfoTip(info)
    }
}

/** The approved A / rupee mark, tinted for every theme instead of a plain ₹ glyph. */
@Composable
fun BrandMark(size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_brand_mark), contentDescription = "Arthak",
        tint = L.text, modifier = modifier.size(size)
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(L.border))

/**
 * The one day band used above every transaction list in the app: a quiet full-width row with
 * the date on the left (Today / Yesterday when relevant) and the day's net on the right.
 */
@Composable
fun DayHeaderRow(
    dateMs: Long, net: Double = 0.0, paren: Boolean = false,
    pad: androidx.compose.ui.unit.Dp = 24.dp, modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().background(L.bg).padding(horizontal = pad, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            dayHeading(dateMs), color = L.muted, fontSize = 11.sp,
            fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp
        )
        Spacer(Modifier.weight(1f))
        if (net != 0.0) Num(balanceText(net, paren), size = 11.sp, color = balanceColor(net))
    }
    Hairline()
}

/** Springy press feedback, so every tap feels physical. */
@Composable
fun Modifier.tactile(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 600f), label = "press")
    return this.graphicsLayer { scaleX = sc; scaleY = sc }.clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** A soft rounded surface. Used to group rows instead of drawing lines everywhere. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(L.surface, lerp(L.surface, L.bg, 0.45f))))
            .border(1.dp, L.border, shape),
        content = content
    )
}

@Composable
fun MonoButton(
    t: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true,
    enabled: Boolean = true, danger: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    val base = if (danger) L.red else L.accent
    Box(
        modifier.tactile(if (enabled) onClick else ({})).clip(shape)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(if (filled) Modifier.background(base) else Modifier.border(1.dp, if (danger) L.red else L.border, shape).background(L.surface))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(t.uppercase(), color = if (filled) L.onAccent else if (danger) L.red else L.text,
            style = TextStyle(fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium))
    }
}

@Composable
fun Chip(t: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.tactile(onClick).clip(shape)
            .then(if (selected) Modifier.background(L.accent) else Modifier.border(1.dp, L.border, shape).background(L.surface))
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(t, color = if (selected) L.onAccent else L.text, fontSize = 13.sp)
    }
}

/** Shared bottom-sheet shell: same drag handle, depth and scroll behaviour as the + entry sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    onDismiss: () -> Unit, heightFraction: Float = 0.78f,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        Column(
            Modifier.fillMaxHeight(heightFraction).verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun SheetHeader(
    title: String, subtitle: String? = null, onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Cap(subtitle, color = L.muted)
        }
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(6.dp))
        }
        if (onDelete != null) IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = L.red)
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(L.bg).border(1.dp, L.border, CircleShape)
                .clickable(onClick = onDismiss), contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, "Close", tint = L.text, modifier = Modifier.size(18.dp)) }
    }
}

/** A grouped surface inside a sheet so related controls read as one block, like the + sheet. */
@Composable
fun SheetSection(label: String, info: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(L.raised)
            .border(1.dp, L.border, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = {
            CapInfo(label, info, color = L.text)
            content()
        }
    )
}

/** One compact segmented control, shared by Budgets and Ledger so selections look and feel the same. */
@Composable
fun SegmentedChoice(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, compact: Boolean = false, fill: Boolean = false
) {
    val shape = RoundedCornerShape(11.dp)
    Row(modifier.clip(shape).background(L.bg).border(1.dp, L.border, shape)) {
        labels.forEachIndexed { i, label ->
            val active = i == selected
            Box(
                Modifier.then(if (fill) Modifier.weight(1f) else Modifier)
                    .clip(shape).background(if (active) L.accent else Color.Transparent)
                    .tactile { onSelect(i) }
                    .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 4.dp else 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, color = if (active) L.onAccent else L.muted,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}

/** A subtle progress track; always guards against NaN and zero/negative caps. */
@Composable
fun ThinProgress(
    value: Double, max: Double, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 6.dp,
    track: Color = L.border, fill: Color = L.accent
) {
    val frac = if (max > 0.0) (value / max).toFloat().coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(height / 2)).background(fill))
    }
}

/** Even gives the same cap each day; Adjusted re-spreads unspent budget over the days left. */
@Composable
fun DailyModeToggle(adjusted: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    SegmentedChoice(
        labels = listOf("Even", "Adjusted"), selected = if (adjusted) 1 else 0,
        onSelect = { onChange(it == 1) }, modifier = modifier
    )

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = L.text, fontSize = 14.sp)
        Switch(checked, onChange, colors = appSwitchColors())
    }
}

/** Same switch, with a compact info button beside the label. */
@Composable
fun SwitchInfoRow(label: String, info: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = L.text, fontSize = 14.sp)
            InfoTip(info)
        }
        Switch(checked, onChange, colors = appSwitchColors())
    }
}

@Composable
private fun appSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = L.accent, checkedThumbColor = L.onAccent, checkedBorderColor = Color.Transparent,
    uncheckedTrackColor = L.border, uncheckedThumbColor = L.muted, uncheckedBorderColor = Color.Transparent
)

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    kb: KeyboardType = KeyboardType.Text, size: TextUnit = 16.sp, secret: Boolean = false,
    focus: FocusRequester? = null, imeAction: ImeAction = ImeAction.Done,
    autoFocus: Boolean = false
) {
    val ownFocus = remember { FocusRequester() }
    val target = focus ?: ownFocus
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus, target) {
        if (autoFocus) {
            runCatching { target.requestFocus() }
            keyboard?.show()
        }
    }
    Column(modifier) {
        Cap(label)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = L.text, fontSize = size, fontFeatureSettings = "tnum"),
            cursorBrush = SolidColor(L.text),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (secret) KeyboardType.Password else kb,
                imeAction = imeAction
            ),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp)
                .focusRequester(target)
        )
        Hairline()
    }
}

/**
 * A search that costs nothing until it is wanted: one quiet magnifier, then a normal field
 * with a close button. Lists stay the hero instead of a permanent search bar above them.
 */
@Composable
fun CompactSearch(
    query: String, onQuery: (String) -> Unit, placeholder: String,
    expanded: Boolean, onExpanded: (Boolean) -> Unit,
    modifier: Modifier = Modifier, autoFocus: Boolean = true
) {
    if (!expanded) {
        Box(
            modifier.size(34.dp).clip(CircleShape).clickable { onExpanded(true) },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Search, contentDescription = "Search", tint = L.muted, modifier = Modifier.size(19.dp)) }
    } else {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field(placeholder, query, onQuery, autoFocus = autoFocus) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(L.bg).border(1.dp, L.border, CircleShape)
                    .clickable { onQuery(""); onExpanded(false) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, "Close search", tint = L.muted, modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
fun <T> Picker(label: String, value: String, options: List<Pair<String, T>>, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.clickable { expanded = true }) {
            if (label.isNotEmpty()) Cap(label)
            Text(value, color = L.text, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            Hairline()
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (n, v) ->
                DropdownMenuItem(text = { Text(n, color = L.text) }, onClick = { onPick(v); expanded = false })
            }
        }
    }
}

/** The real launcher icon of an installed app. */
@Composable
fun AppIcon(pkg: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp = remember(pkg) {
        runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(L.border), contentAlignment = Alignment.Center) {
        if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.fillMaxSize())
        else BrandMark(size = size * 0.55f)
    }
}
