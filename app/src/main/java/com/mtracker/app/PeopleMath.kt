package com.mtracker.app

/** Pure people rules shared by the repository, view model, and JVM unit tests. */
object PeopleMath {
    /** Backup restore rejects names over 100 characters, so keep every write inside that limit. */
    fun name(raw: String): String = raw.trim().take(100)

    /** Auto-generated settlement rows. Removing one leaves its group/trip debt settled with no money trail. */
    fun isSettlement(t: Txn): Boolean = t.type == "PERSON_IN" || t.type == "PERSON_OUT" || t.type == "PERSON_ADJ"

    /**
     * personId -> balance. Positive = they owe you, negative = you owe them.
     * Old splits carry `owed` on a person row; new one-row splits carry shares on the "you" row.
     * A person row is never double-counted from metadata, and note-only rows never create dues.
     */
    fun balances(txns: List<Txn>): Map<Long, Double> = buildMap {
        txns.forEach { t ->
            if (t.personId != 0L) {
                put(t.personId, (get(t.personId) ?: 0.0) + t.owed)
            } else if (t.type == "EXPENSE") {
                val sp = parseSplit(t.items)
                if (sp?.oneRow == true && !sp.noteOnly) {
                    sp.shares.forEach { (id, amount) ->
                        if (id != 0L && amount != 0.0) put(id, (get(id) ?: 0.0) + amount)
                    }
                }
            }
        }
    }
}
