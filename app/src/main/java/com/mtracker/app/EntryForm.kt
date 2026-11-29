package com.mtracker.app

/** User-controlled layout of the transaction entry sheet. Stored locally; no network. */
enum class EntryPlacement { SHOW, MORE, HIDE }

data class EntryLayout(
    val order: List<String> = EntryForm.DEFAULT_ORDER,
    val modes: Map<String, EntryPlacement> = EntryForm.DEFAULT_MODES
)

object EntryForm {
    const val TITLE = "TITLE"
    const val AMOUNT = "AMOUNT"
    const val HEAD = "HEAD"
    const val MERCHANT = "MERCHANT"
    const val ACCOUNT = "ACCOUNT"
    const val FOR = "FOR"
    const val TAG = "TAG"
    const val DATE = "DATE"
    const val EXCLUDE = "EXCLUDE"
    const val REPEAT = "REPEAT"

    val FIELDS: List<Pair<String, String>> = listOf(
        TITLE to "Title", AMOUNT to "Amount", HEAD to "Head / category",
        MERCHANT to "Merchant", ACCOUNT to "Account", FOR to "For",
        TAG to "Tag", DATE to "Date", EXCLUDE to "Exclude from budget", REPEAT to "Repeat"
    )

    /** The order you asked for: amount and head stay near the top, detail fields fall under More. */
    val DEFAULT_ORDER: List<String> = FIELDS.map { it.first }
    val DEFAULT_MODES: Map<String, EntryPlacement> = mapOf(
        TITLE to EntryPlacement.SHOW, AMOUNT to EntryPlacement.SHOW, HEAD to EntryPlacement.SHOW,
        MERCHANT to EntryPlacement.SHOW, ACCOUNT to EntryPlacement.SHOW,
        FOR to EntryPlacement.MORE, TAG to EntryPlacement.MORE, DATE to EntryPlacement.MORE,
        EXCLUDE to EntryPlacement.MORE, REPEAT to EntryPlacement.MORE
    )

    /** Compact format: `SHOW:TITLE,AMOUNT;MORE:FOR,TAG;HIDE:DATE`. */
    fun encode(layout: EntryLayout): String {
        val order = layout.order.filter { it in DEFAULT_ORDER }.distinct() +
            DEFAULT_ORDER.filter { it !in layout.order }
        fun group(p: EntryPlacement) = order.filter { layout.modes[it] ?: DEFAULT_MODES[it] == p }
            .joinToString(",")
        return listOf(
            "ORDER:${order.joinToString(",")}",
            "SHOW:${group(EntryPlacement.SHOW)}",
            "MORE:${group(EntryPlacement.MORE)}",
            "HIDE:${group(EntryPlacement.HIDE)}"
        ).joinToString(";")
    }

    fun decode(raw: String?): EntryLayout {
        if (raw.isNullOrBlank()) return EntryLayout()
        val parts = raw.split(';').associate { part ->
            val at = part.indexOf(':')
            if (at < 0) "" to emptyList() else part.substring(0, at) to
                part.substring(at + 1).split(',').filter { it.isNotBlank() }
        }
        val storedOrder = parts["ORDER"].orEmpty().filter { it in DEFAULT_ORDER }
        val order = (storedOrder + DEFAULT_ORDER.filterNot { storedOrder.contains(it) }).distinct()
        val modes = DEFAULT_MODES.toMutableMap()
        listOf(EntryPlacement.SHOW, EntryPlacement.MORE, EntryPlacement.HIDE).forEach { p ->
            parts[p.name].orEmpty().forEach { key ->
                if (key in DEFAULT_MODES) modes[key] = p
            }
        }
        // Amount is the one field the sheet cannot work without.
        modes[AMOUNT] = EntryPlacement.SHOW
        return EntryLayout(order, modes)
    }

    fun label(key: String): String = FIELDS.firstOrNull { it.first == key }?.second ?: key

    fun move(layout: EntryLayout, key: String, steps: Int): EntryLayout {
        val from = layout.order.indexOf(key)
        if (from < 0 || layout.order.size < 2) return layout
        val to = (from + steps).coerceIn(0, layout.order.lastIndex)
        if (from == to) return layout
        val next = layout.order.toMutableList().also { it.add(to, it.removeAt(from)) }
        return layout.copy(order = next)
    }

    fun place(layout: EntryLayout, key: String, placement: EntryPlacement): EntryLayout =
        if (key == AMOUNT) layout else layout.copy(modes = layout.modes + (key to placement))
}
