package at.sprout.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime

/** Einträge aus einer Datei übernehmen. Was ihr selbst schon geändert oder gelöscht habt, bleibt unberührt. */
object Import {
    const val MAX_BYTES = 1024 * 1024

    @Serializable
    data class Item(
        val id: String, val type: String, val fields: Map<String, String>,
        /** Frühere Importwerte: Steht noch genau das im Feld, darf der neue Wert es ersetzen. */
        val was: Map<String, String> = emptyMap(),
    )

    @Serializable
    private data class Doc(val sproutImport: Int, val entries: List<Item>)

    private class Plan(val item: Item, val changes: Map<String, String>)

    private val json = Json { ignoreUnknownKeys = true }
    private val ID = Regex("[A-Za-z0-9:_-]{1,64}")
    private val TYPES = setOf(
        Types.EXAM, Types.APPOINTMENT, Types.SHOPPING, Types.TASK, Types.CONTACT, Types.NOTE, Types.NAME, Types.PERIOD, Types.QUESTION,
    )
    private val FIELDS = setOf(
        K.TITLE, K.STATUS, K.DATE, K.TIME, K.PLACE, K.DOCTOR, K.COMPANION, K.NOTE, K.QUESTIONS, K.DONE, K.ACTIVE, K.DUE, K.GROUP,
        K.LINK, K.PRICE, K.PRIORITY, K.ASSIGNEE, K.ORIGIN, K.PHONE, K.PHASE, K.VACCINE, K.END, K.MEDICAL, K.EVENT,
    )
    private val PERSON = listOf(K.ASSIGNEE, K.COMPANION)

    private fun valid(key: String, v: String) = when (key) {
        K.DATE, K.END -> runCatching { LocalDate.parse(v) }.isSuccess
        K.TIME -> runCatching { LocalTime.parse(v) }.isSuccess
        K.DUE -> Regex("[EB][+-]\\d{1,4}").matches(v) || runCatching { LocalDate.parse(v) }.isSuccess
        K.STATUS -> ExamStatus.entries.any { it.key == v }
        K.PHASE -> Phase.of(v) != null
        K.DONE, K.ACTIVE, K.MEDICAL -> v == "1"
        else -> v.length <= 5000
    }

    /** Wirft IllegalArgumentException mit einer Meldung für die Anzeige. */
    fun parse(text: String): List<Item> {
        val doc = try {
            json.decodeFromString<Doc>(text)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Das ist keine Sprout-Importdatei.", e)
        }
        require(doc.sproutImport == 1) { "Die Datei braucht eine neuere App-Version." }
        doc.entries.forEach { i ->
            val name = i.fields[K.TITLE] ?: i.id
            val known = Catalog.base[i.id]
            require(ID.matches(i.id) && i.type in TYPES && (known == null || known.type == i.type)) { "Ungültiger Eintrag: $name" }
            require(known != null || !i.fields[K.TITLE].isNullOrBlank()) { "Eintrag ohne Titel: $name" }
            i.fields.forEach { (k, v) -> require(k in FIELDS && valid(k, v)) { "Ungültiges Feld „$k“ bei: $name" } }
        }
        require(doc.entries.isNotEmpty() && doc.entries.distinctBy { it.id }.size == doc.entries.size) { "Die Datei ist leer oder enthält Einträge doppelt." }
        return doc.entries
    }

    /** Personen in der Datei, z. B. „Mama“, die in der App anders heißen können. */
    fun people(items: List<Item>): List<String> =
        items.flatMap { i -> PERSON.mapNotNull { i.fields[it] } }.filter { it.isNotBlank() && it != BOTH }.distinct()

    fun rename(items: List<Item>, names: Map<String, String>): List<Item> = items.map { i ->
        i.copy(fields = i.fields.mapValues { (k, v) -> if (k in PERSON) names[v] ?: v else v })
    }

    private fun plan(store: Store, items: List<Item>): List<Plan> = items.mapNotNull { i ->
        val old = store.records[i.id]
        if (old != null && (old.deleted || old.type != i.type)) return@mapNotNull null
        val shown = Catalog.base[i.id]
        // Eigene Eingaben haben Vorrang, auch ein bewusst geleertes Feld.
        val changes = i.fields.filter { (k, v) -> (old?.fields?.containsKey(k) != true || i.was[k] == old[k]) && (old?.get(k) ?: "") != v && shown?.get(k).orEmpty() != v }
        if (changes.isEmpty()) null else Plan(i, changes)
    }

    /** Titel der Einträge, die sich ändern würden. */
    fun preview(store: Store, items: List<Item>): List<String> =
        plan(store, items).map { it.item.fields[K.TITLE] ?: Catalog.base[it.item.id]?.get(K.TITLE) ?: it.item.id }

    fun apply(store: Store, items: List<Item>, now: Long, by: String): Store =
        plan(store, items).fold(store) { s, p -> Merge.edit(s, p.item.id, p.item.type, p.changes, now, by) }
}
