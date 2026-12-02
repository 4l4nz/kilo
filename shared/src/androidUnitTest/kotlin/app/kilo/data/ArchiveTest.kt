package app.kilo.data

import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveTest {
    @Test fun zipsAndUnzips() {
        val entries = linkedMapOf("kilo-backup.json" to "{\"app\":\"Kilo\"}".encodeToByteArray(), "workouts.csv" to "a,b\r\n1,2".encodeToByteArray())
        val back = Archive.unzip(Archive.zip(entries))
        assertEquals(entries.keys, back.keys)
        entries.forEach { (k, v) -> assertEquals(v.decodeToString(), back.getValue(k).decodeToString()) }
    }
}
