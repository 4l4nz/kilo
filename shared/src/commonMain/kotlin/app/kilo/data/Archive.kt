package app.kilo.data

/** Zip files in and out (the export bundle). */
expect object Archive {
    fun zip(entries: Map<String, ByteArray>): ByteArray
    fun unzip(bytes: ByteArray): Map<String, ByteArray>
}
