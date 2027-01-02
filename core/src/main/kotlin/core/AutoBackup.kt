package at.sprout.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Wöchentliche Sicherung aller Einträge neben der Datendatei, reihum in vier Dateien.
 * Fotos und PDFs liegen schon einzeln in der Dropbox und sind nicht enthalten.
 */
object AutoBackup {
    private const val PREFIX = "backup"
    const val DATE = "${PREFIX}Date"
    const val SLOT = "${PREFIX}Slot"
    const val SLOTS = 4
    private const val DAYS = 7L

    @Serializable
    data class Snapshot(val sproutSnapshot: Int, val date: String, val store: Store) {
        val entries: Int get() = store.records.values.count { r -> !r.deleted && r.type != Types.FILE && r.type != Types.SETTINGS && r.fields.values.any { it.t > 0 } }
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Verwaltungsfelder der Sicherung, keine Eingaben von euch */
    fun isInternal(key: String) = key.startsWith(PREFIX)

    fun last(settings: Record?): LocalDate? = runCatching { LocalDate.parse(settings?.get(DATE).orEmpty()) }.getOrNull()

    fun due(store: Store, today: LocalDate): Boolean {
        val settings = store.records[SETTINGS_ID]
        if (settings?.get(K.EDD).isNullOrBlank()) return false
        val last = last(settings) ?: return true
        // Ein Datum in der Zukunft stammt von einer falsch gestellten Uhr.
        return last > today || ChronoUnit.DAYS.between(last, today) >= DAYS
    }

    fun nextSlot(store: Store): Int = ((store.records[SETTINGS_ID]?.get(SLOT)?.toIntOrNull() ?: -1) + 1).mod(SLOTS)
    fun path(dir: String, slot: Int) = "$dir/Sicherungen/Sicherung-${slot + 1}.json"

    fun encode(store: Store, day: LocalDate): String = json.encodeToString(Snapshot(1, "$day", store))

    fun decode(text: String): Snapshot = json.decodeFromString<Snapshot>(text).also {
        if (it.sproutSnapshot > 1 || it.store.version > Store.CURRENT_VERSION) throw NewerDataException()
        LocalDate.parse(it.date)
    }

    /**
     * Setzt alles auf den alten Stand zurück, was damals schon da war. Seither Angelegtes bleibt,
     * und nichts wird gelöscht. Das zählt als neue Eingabe und gewinnt daher auch auf dem anderen Handy.
     */
    fun restore(current: Store, old: Store, now: Long, by: String): Store = old.records.values.filter { !it.deleted }.fold(current) { s, r ->
        val cur = s.records[r.id]
        val base = Catalog.base[r.id]
        val keys = when {
            // Eine Datei ist da oder weg; alles andere verwaltet die App selbst.
            r.type == Types.FILE && cur != null -> if (cur[K.REMOVED] == "1") emptySet() else (r.fields.keys + cur.fields.keys).filter { Files.isLink(it) || it == K.PARENT }.toSet() + K.DELETED + K.PURGED
            else -> r.fields.keys + cur?.fields?.keys.orEmpty()
        }
        val changes = keys.filterNot(::isInternal).associateWith { k -> r.fields[k]?.v ?: base?.get(k).orEmpty() }
            .filter { (k, v) -> (cur?.fields?.get(k)?.v ?: base?.get(k).orEmpty()) != v }
        if (changes.isEmpty()) s else Merge.edit(s, r.id, r.type, changes, now, by)
    }

    /** Wie viele Einträge [restore] ändern würde */
    fun differences(current: Store, old: Store): Int =
        restore(current, old, 1, "").records.count { (id, r) -> r.type != Types.FILE && current.records[id] != r }
}
