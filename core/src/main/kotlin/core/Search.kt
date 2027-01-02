package at.sprout.core

import java.text.Normalizer

object Search {
    private val HIDDEN = setOf(K.DELETED, K.STATUS, K.DONE, K.ACTIVE, K.PARENT, K.PATH, K.SIZE, K.UPLOADED, K.REMOVED, K.PHASE, K.DUE, K.MEDICAL, K.EVENT, K.PURGED, K.HASH)

    fun plain(s: String): String = Normalizer.normalize(s.lowercase().replace("ß", "ss"), Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }

    /** Alle Wörter müssen vorkommen, egal in welchem Feld. Treffer im Titel stehen oben. */
    fun find(items: Map<String, Record>, query: String): List<Record> {
        val words = plain(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return items.values.filter { r ->
            if (r.deleted || r.type == Types.SETTINGS || r.type == Types.NAME) return@filter false
            if (r.type == Types.FILE && (!Files.isValid(r) || Files.usedBy(items, r).isEmpty())) return@filter false
            val text = plain(r.fields.filterKeys { it !in HIDDEN && !Files.isLink(it) }.values.joinToString(" ") { it.v })
            words.all { it in text }
        }.sortedWith(compareBy({ r -> !words.all { it in plain(r[K.TITLE]) } }, { it[K.TITLE] }))
    }
}
