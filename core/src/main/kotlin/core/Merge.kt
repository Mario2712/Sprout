package at.sprout.core

/**
 * Zusammenführen zweier Stände, feldweise: Die jüngere Änderung gewinnt.
 * Kommutativ, assoziativ und idempotent, daher ist die Reihenfolge der Synchronisierung egal.
 */
object Merge {
    const val TRASH_MILLIS = 30L * 24 * 60 * 60 * 1000

    private val FILE_KEYS = setOf(K.PATH, K.SIZE, K.REMOVED)

    private val order = compareBy<Field>({ it.t }, { it.by }, { it.v })

    fun field(a: Field, b: Field): Field = if (order.compare(a, b) >= 0) a else b

    fun record(a: Record, b: Record): Record =
        Record(a.id, maxOf(a.type, b.type), a.fields.combine(b.fields, ::field))

    fun stores(a: Store, b: Store): Store =
        Store(maxOf(a.version, b.version), a.records.combine(b.records, ::record))

    /** Endgültig gelöscht: seit mehr als 30 Tagen im Papierkorb oder von Hand geleert. Ein späteres Löschen beginnt wieder im Papierkorb. */
    fun isPurged(r: Record, now: Long): Boolean {
        val mark = r.fields[K.DELETED]?.takeIf { it.v == "1" } ?: return false
        return now - mark.t > TRASH_MILLIS || r.fields[K.PURGED]?.let { it.v == "1" && it.t >= mark.t } == true
    }

    /** Leert endgültig Gelöschtes. Die Löschmarke bleibt, sonst käme es vom anderen Handy zurück. */
    fun purge(store: Store, now: Long): Store = store.copy(
        records = store.records.mapValues { (_, r) ->
            // Bei Dateien bleibt der Pfad, damit sie auch in der Dropbox gelöscht werden können.
            if (isPurged(r, now)) r.copy(fields = r.fields.filterKeys { it == K.DELETED || it == K.PURGED || r.type == Types.FILE && it in FILE_KEYS })
            else r
        },
    )

    /** Schreibt nur tatsächlich geänderte Felder. Geht auch bei falsch gehender Uhr nie hinter Gesehenes zurück. */
    fun edit(store: Store, id: String, type: String, changes: Map<String, String>, now: Long, by: String): Store {
        // Nur dieser eine Eintrag samt Vorgabe, nicht der ganze Bestand: läuft bei jedem Antippen.
        val shown = store.records[id].let { own -> Catalog.base[id]?.let { base -> own?.let { record(base, it) } ?: base } ?: own }
        val stored = store.records[id] ?: Record(id, type)
        val changed = changes.filter { (k, v) -> shown?.get(k).orEmpty() != v }
        if (changed.isEmpty() && store.records.containsKey(id)) return store
        val fields = stored.fields + changed.mapValues { (k, v) ->
            Field(v, maxOf(now, (stored.fields[k]?.t ?: 0) + 1), by)
        }
        return store.copy(records = store.records + (id to stored.copy(fields = fields)))
    }

    /** Einträge, die eine andere Person seit [before] geändert hat. */
    fun changedByOthers(before: Store, after: Store, me: String): List<Record> {
        val shown = Catalog.effective(after)
        return after.records.values.filter { r ->
            r.type != Types.FILE || r[K.UPLOADED] == "1" && r[K.REMOVED] != "1" && Files.parents(r).any { it in shown }
        }.filter { r ->
            val old = before.records[r.id]?.fields.orEmpty()
            r.fields.any { (k, f) -> f.by != me && !AutoBackup.isInternal(k) && old[k] != f }
        }.mapNotNull { shown[it.id] }
    }

    private fun <V> Map<String, V>.combine(other: Map<String, V>, f: (V, V) -> V): Map<String, V> {
        val out = toMutableMap()
        for ((k, v) in other) out[k] = out[k]?.let { f(it, v) } ?: v
        return out.toSortedMap()
    }
}
