package com.mtracker.app

/** Local, additive encoding for payment-app -> account links. Old single-account data migrates in AppPrefs. */
object AppLinks {
    fun encode(links: Map<String, Set<Long>>): String =
        links.entries
            .filter { it.value.isNotEmpty() }
            .sortedBy { it.key }
            .joinToString(";") { entry ->
                val ids = entry.value.filter { it > 0L }.distinct().sorted().joinToString(",")
                "${entry.key}=$ids"
            }

    fun decode(raw: String?): Map<String, Set<Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(";").mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0 || at == part.lastIndex) return@mapNotNull null
            val pkg = part.substring(0, at).trim()
            val ids = part.substring(at + 1).split(',')
                .mapNotNull { it.trim().toLongOrNull()?.takeIf { id -> id > 0L } }
                .toSet()
            if (pkg.isEmpty() || ids.isEmpty()) null else pkg to ids
        }.toMap()
    }
}
