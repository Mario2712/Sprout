package at.sprout.core

/** Vorschläge für Ort und Arzt/Ärztin aus früheren Terminen und den Kontakten. */
object Suggest {
    private fun events(items: Map<String, Record>, r: Record) = items.values.filter {
        (it.type == Types.EXAM || it.type == Types.APPOINTMENT) && !it.deleted && it.id != r.id
    }

    /** z. B. „exam:su“ für alle Schwangerenuntersuchungen; eigene Termine nach Titel */
    private fun category(r: Record) = if (Catalog.exam(r.id) != null) r.id.trimEnd { it.isDigit() } else r[K.TITLE].trim().lowercase()

    /** Zuerst die gleiche Art von Untersuchung, dann derselbe Abschnitt (Schwangerschaft oder Kind), dann das Neueste. */
    fun values(items: Map<String, Record>, r: Record, key: String): List<String> {
        val child = Catalog.exam(r.id)?.child
        val used = events(items, r).filter { it[key].isNotBlank() }.sortedWith(
            compareBy({ category(it) != category(r) }, { child == null || Catalog.exam(it.id)?.child != child }, { -(it.fields[key]?.t ?: 0) }),
        ).map { it[key].trim() }
        val contacts = items.values.filter { it.type == Types.CONTACT && !it.deleted }.sortedBy { it[K.TITLE] }
            .map { it[if (key == K.DOCTOR) K.TITLE else K.PLACE].trim() }
        val own = if (key == K.PLACE) listOfNotNull(place(items, r)) else emptyList()
        return (own + used + contacts).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }

    private val roles = listOf("Frauenärztin", "Geburtsklinik", "Hausärztin", "Hebamme", "Kinderarzt/-ärztin")

    /** Vorhandene Kategorien. Termine und Aufgaben teilen sie sich, Fragen gelten Kontakten oder deren Rolle. */
    fun groups(items: Map<String, Record>, type: String): List<String> {
        val types = when (type) {
            Types.TASK, Types.APPOINTMENT -> setOf(Types.TASK, Types.APPOINTMENT)
            Types.QUESTION -> setOf(Types.QUESTION, Types.CONTACT)
            else -> setOf(type)
        }
        val used = items.values.filter { it.type in types && !it.deleted }.map { it[K.GROUP].trim() }
        val fixed = when (type) {
            Types.QUESTION, Types.CONTACT -> roles
            Types.NOTE -> listOf("Dokumente", "Geburt", "Versicherung")
            else -> emptyList()
        }
        return (used + fixed).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedBy { Search.plain(it) }
    }

    /** „kliniktasche “ meint die vorhandene „Kliniktasche“. */
    fun group(existing: List<String>, typed: String): String = typed.trim().let { t -> existing.firstOrNull { it.equals(t, true) } ?: t }

    /** Ort, der zuletzt zu dieser Ärztin oder diesem Arzt gehört hat, sonst die Adresse aus den Kontakten. */
    fun place(items: Map<String, Record>, r: Record): String? {
        val who = r[K.DOCTOR].trim()
        if (who.isEmpty()) return null
        return events(items, r).filter { it[K.DOCTOR].trim().equals(who, true) && it[K.PLACE].isNotBlank() }.maxByOrNull { it.fields[K.PLACE]?.t ?: 0 }?.get(K.PLACE)?.trim()
            ?: items.values.firstOrNull { it.type == Types.CONTACT && !it.deleted && it[K.TITLE].trim().equals(who, true) && it[K.PLACE].isNotBlank() }?.get(K.PLACE)?.trim()
    }
}
