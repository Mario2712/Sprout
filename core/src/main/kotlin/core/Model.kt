package at.sprout.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Ein einzelner Wert mit Änderungszeit (Epoch-Millis) und Person. t = 0 bedeutet Vorgabe aus dem Katalog. */
@Serializable
data class Field(val v: String, val t: Long, val by: String = "")

@Serializable
data class Record(val id: String, val type: String, val fields: Map<String, Field> = emptyMap()) {
    operator fun get(key: String): String = fields[key]?.v.orEmpty()
    val deleted: Boolean get() = this[K.DELETED] == "1"
    val lastChange: Field? get() = fields.values.filter { it.t > 0 }.maxByOrNull { it.t }
}

@Serializable
data class Store(val version: Int = CURRENT_VERSION, val records: Map<String, Record> = emptyMap()) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

class NewerDataException : Exception("Die Daten stammen aus einer neueren App-Version. Bitte Sprout aktualisieren.")

object StoreCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(store: Store): String = json.encodeToString(store)

    fun decode(text: String): Store {
        val store = json.decodeFromString<Store>(text)
        if (store.version > Store.CURRENT_VERSION) throw NewerDataException()
        return store
    }
}

/** Feldnamen */
object K {
    const val DELETED = "deleted"
    const val TITLE = "title"
    const val STATUS = "status"
    const val DATE = "date"
    const val TIME = "time"
    const val PLACE = "place"
    const val DOCTOR = "doctor"
    const val COMPANION = "companion"
    const val NOTE = "note"
    const val QUESTIONS = "questions"
    const val DONE = "done"
    const val ACTIVE = "active"
    const val DUE = "due"
    const val GROUP = "group"
    const val LINK = "link"
    const val PRICE = "price"
    const val PRIORITY = "priority"
    const val ASSIGNEE = "assignee"
    const val ORIGIN = "origin"
    const val PHONE = "phone"
    const val EDD = "edd"
    const val BIRTH = "birth"
    const val PHASE = "phase"
    const val VACCINE = "vaccine"
    const val PARENT = "parent"
    /** Fingerabdruck des Inhalts, damit dieselbe Datei nicht mehrmals hochgeladen wird */
    const val HASH = "hash"
    const val PATH = "path"
    const val SIZE = "size"
    const val UPLOADED = "uploaded"
    const val REMOVED = "removed"
    /** Von Hand endgültig gelöscht, ohne die 30 Tage abzuwarten */
    const val PURGED = "purged"
    const val END = "end"
    /** Frage: Kennung des Termins, zu dem sie gehört */
    const val EVENT = "event"
    /** Arzttermin: erscheint auch in der Vorsorge */
    const val MEDICAL = "medical"
}

object Types {
    const val EXAM = "exam"
    const val APPOINTMENT = "appointment"
    const val SHOPPING = "shopping"
    const val TASK = "task"
    const val CONTACT = "contact"
    const val NOTE = "note"
    /** Babynamen, nicht mehr in der App; nur noch für ältere Daten */
    const val NAME = "name"
    const val SETTINGS = "settings"
    const val FILE = "file"
    /** Zeitraum einer Person, z. B. Karenz */
    const val PERIOD = "period"
    const val QUESTION = "question"
}

const val SETTINGS_ID = "settings"

/** Statt eines Namens: beide zuständig */
const val BOTH = "Beide"

/** Namen aller, die schon etwas eingetragen haben. */
fun people(records: Collection<Record>): List<String> = records.asSequence()
    .flatMap { it.fields.values }.filter { it.t > 0 }.map { it.by.substringBefore('|').trim() }
    .filter { it.isNotEmpty() }.distinct().sorted().toList()

enum class ExamStatus(val key: String, val label: String) {
    OPEN("", "Offen"),
    BOOKED("booked", "Vereinbart"),
    DONE("done", "Durchgeführt"),
    CONFIRMED("confirmed", "Im Pass bestätigt"),
    SUBMITTED("submitted", "An die Kasse geschickt");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: OPEN
    }
}
