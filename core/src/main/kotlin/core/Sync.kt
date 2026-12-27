package at.sprout.core

import java.io.IOException

/**
 * Laden, zusammenführen, zurückschreiben. Hat das andere Handy inzwischen geschrieben,
 * lehnt Dropbox den Upload ab, und es geht mit dem neuen Stand von vorne los.
 */
class Sync(
    private val remote: RemoteStore,
    private val path: String = "/sprout.json",
    /** Früherer Speicherort: wird nur gelesen, solange es [path] noch nicht gibt. */
    private val legacyPath: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun run(local: Store): Store {
        repeat(MAX_ATTEMPTS) {
            val file = remote.download(path)
            val theirs = file?.let { StoreCodec.decode(it.bytes.decodeToString()) }
            val base = theirs ?: legacyPath?.let(remote::download)?.let { StoreCodec.decode(it.bytes.decodeToString()) }
            val merged = Merge.purge(Merge.stores(base ?: Store(), local), clock())
            if (merged == theirs) return merged
            // Neues Handy im falschen oder noch leeren Ordner: keine leere Datei anlegen
            if (theirs == null && merged.records.isEmpty()) return merged
            if (remote.upload(path, StoreCodec.encode(merged).toByteArray(), file?.rev)) return merged
        }
        throw IOException("Dropbox wird gerade laufend geändert. Neuer Versuch folgt.")
    }

    companion object {
        private const val MAX_ATTEMPTS = 5
    }
}
