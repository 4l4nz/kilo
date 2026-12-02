package app.kilo.data

import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.training.TrainingSettings
import app.kilo.sources.AppScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Training preferences and the gear you own, one JSON setting. */
class TrainingSettingsRepository(
    private val dao: SettingDao,
    scope: AppScope,
) {
    private val lock = Mutex()

    val settings: StateFlow<TrainingSettings> = dao.observe(KEY).map(::decode).stateIn(scope, SharingStarted.Eagerly, TrainingSettings())

    suspend fun current(): TrainingSettings = decode(dao.get(KEY))

    suspend fun update(change: (TrainingSettings) -> TrainingSettings) = lock.withLock {
        val next = change(current())
        dao.put(SettingEntity(KEY, TrainingJson.encodeToString(next)))
    }

    suspend fun toggleFavourite(exerciseId: String) = update { s ->
        s.copy(favourites = if (exerciseId in s.favourites) s.favourites - exerciseId else s.favourites + exerciseId)
    }

    suspend fun setExerciseNote(exerciseId: String, note: String) = update { s ->
        val text = note.trim().take(500)
        s.copy(exerciseNotes = if (text.isEmpty()) s.exerciseNotes - exerciseId else s.exerciseNotes + (exerciseId to text))
    }

    private fun decode(s: String?): TrainingSettings =
        s?.let { runCatching { TrainingJson.decodeFromString<TrainingSettings>(it) }.getOrNull() } ?: TrainingSettings()

    companion object {
        const val KEY = "training.settings"
    }
}
