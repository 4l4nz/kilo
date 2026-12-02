package app.kilo.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Beta only: notes the tester jots down when something looks wrong, each with the screen it was
 * on and an optional screenshot. Kept as files beside the app's data, outside the database, so the
 * feature can be dropped without a schema change.
 */
@Serializable
data class FeedbackEntry(
    val id: Long,
    /** Epoch millis. */
    val at: Long,
    val screen: String,
    val text: String,
    val shot: Boolean = false,
    val version: String = "",
)

/** A folder of named files; the Android side keeps it under the app's private files. */
interface FeedbackFiles {
    suspend fun read(name: String): ByteArray?
    suspend fun write(name: String, bytes: ByteArray)
    suspend fun delete(name: String)
}

class FeedbackLog(
    private val files: FeedbackFiles,
    private val clock: AppClock,
    private val version: String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val state = MutableStateFlow<List<FeedbackEntry>?>(null)

    /** Newest first. */
    val entries: Flow<List<FeedbackEntry>> = flow {
        mutex.withLock { load() }
        emitAll(state.filterNotNull())
    }

    suspend fun add(screen: String, text: String, screenshot: ByteArray?): FeedbackEntry = mutex.withLock {
        val list = load()
        val now = clock.now().toEpochMilliseconds()
        val id = maxOf(now, (list.maxOfOrNull { it.id } ?: 0) + 1)
        if (screenshot != null) files.write(shotName(id), screenshot)
        val entry = FeedbackEntry(id, now, screen, text.trim(), shot = screenshot != null, version = version)
        save(listOf(entry) + list)
        entry
    }

    suspend fun delete(id: Long) = mutex.withLock {
        val list = load()
        val gone = list.firstOrNull { it.id == id } ?: return@withLock
        if (gone.shot) files.delete(shotName(id))
        save(list - gone)
    }

    suspend fun screenshot(id: Long): ByteArray? = files.read(shotName(id))

    /** feedback.md plus shots/<id>.jpg, zipped, to hand over in one file. */
    suspend fun export(): ByteArray {
        val list = mutex.withLock { load() }
        val out = linkedMapOf("feedback.md" to markdown(list, clock.now(), clock.zone).encodeToByteArray())
        list.filter { it.shot }.forEach { e -> files.read(shotName(e.id))?.let { out["shots/${e.id}.jpg"] = it } }
        return Archive.zip(out)
    }

    private suspend fun load(): List<FeedbackEntry> {
        state.value?.let { return it }
        val list = files.read(INDEX)
            ?.let { runCatching { json.decodeFromString<List<FeedbackEntry>>(it.decodeToString()) }.getOrNull() }
            .orEmpty()
            .sortedByDescending { it.id }
        state.value = list
        return list
    }

    private suspend fun save(list: List<FeedbackEntry>) {
        files.write(INDEX, json.encodeToString(list).encodeToByteArray())
        state.value = list
    }

    companion object {
        private const val INDEX = "entries.json"
        private fun shotName(id: Long) = "$id.jpg"

        /** Oldest first, so the file reads in the order things happened. */
        fun markdown(entries: List<FeedbackEntry>, exportedAt: Instant, zone: TimeZone): String = buildString {
            fun stamp(at: Instant): String {
                val t = at.toLocalDateTime(zone)
                return "${t.monthNumber}月${t.dayOfMonth}日 ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}" // i18n: zh only
            }
            val versions = entries.map { it.version }.filter { it.isNotEmpty() }.distinct()
            appendLine("# Kilo 问题反馈") // i18n: zh only
            appendLine()
            append("导出于 ${stamp(exportedAt)} · 共 ${entries.size} 条") // i18n: zh only
            if (versions.isNotEmpty()) append(" · 版本 ${versions.joinToString("、")}") // i18n: zh only
            appendLine()
            entries.sortedBy { it.id }.forEachIndexed { i, e ->
                appendLine()
                appendLine("## ${i + 1}. ${stamp(Instant.fromEpochMilliseconds(e.at))} · ${e.screen}")
                appendLine()
                if (e.text.isNotEmpty()) appendLine(e.text)
                if (e.shot) {
                    if (e.text.isNotEmpty()) appendLine()
                    appendLine("![截图](shots/${e.id}.jpg)") // i18n: zh only
                }
            }
        }
    }
}
