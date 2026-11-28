package com.mtracker.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.isFinite

/**
 * Custom split metadata lives inside the existing `items` JSON column, so old backups and
 * installed databases keep working without a migration. Bill lines use "i"/"a"; this uses "s".
 */
data class SplitInfo(val groupId: Long, val shares: Map<Long, Double>)

fun parseSplit(json: String): SplitInfo? {
    return try {
        val s = JSONObject(json).optJSONObject("s") ?: return null
        val groupId = s.optLong("g", 0L)
        if (groupId == 0L) return null
        // One bad share must not hide the whole group: edit/delete still find every sibling row.
        val shares = buildMap<Long, Double> {
            s.optJSONArray("p")?.let { rows ->
                for (i in 0 until rows.length()) runCatching {
                    val row = rows.getJSONArray(i)
                    val id = row.getLong(0)
                    val amount = row.getDouble(1)
                    if (id != 0L && amount.isFinite() && amount >= 0.0) put(id, amount)
                }
            }
        }
        SplitInfo(groupId, shares)
    } catch (_: Exception) {
        null
    }
}

/** Group id is read on its own so a damaged share list cannot orphan sibling rows. */
fun splitGroupId(json: String): Long = try {
    JSONObject(json).optJSONObject("s")?.optLong("g", 0L) ?: 0L
} catch (_: Exception) {
    0L
}

/** Adds or removes split metadata without losing an itemised bill breakdown. */
fun attachSplit(json: String, split: SplitInfo?): String {
    val o = try {
        if (json.isBlank()) JSONObject() else JSONObject(json)
    } catch (_: Exception) {
        JSONObject()
    }
    if (split == null) o.remove("s") else {
        val rows = JSONArray()
        split.shares.toSortedMap().forEach { (id, amount) -> rows.put(JSONArray().put(id).put(amount)) }
        o.put("s", JSONObject().put("g", split.groupId).put("p", rows))
    }
    return if (o.length() == 0) "" else o.toString()
}
