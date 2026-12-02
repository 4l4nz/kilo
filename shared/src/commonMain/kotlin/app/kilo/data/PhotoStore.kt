package app.kilo.data

/** Meal photos kept on the device only (PRD FD-15). */
interface PhotoStore {
    /** Saves JPEG bytes and returns a path to store with the entries. */
    suspend fun save(jpeg: ByteArray): String
    suspend fun load(path: String): ByteArray?
}
