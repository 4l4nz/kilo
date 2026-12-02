package app.kilo.data

import app.kilo.data.db.ActivityDao
import app.kilo.data.db.ActivityDayEntity
import app.kilo.domain.DayActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ActivityRepository(
    private val dao: ActivityDao,
    private val clock: AppClock,
) {
    fun day(epochDay: Int): Flow<DayActivity?> = dao.observe(epochDay).map { it?.toModel() }

    suspend fun dayNow(epochDay: Int): DayActivity? = dao.get(epochDay)?.toModel()

    suspend fun save(days: List<DayActivity>) {
        val now = clock.now().toEpochMilliseconds()
        dao.upsert(
            days.map {
                ActivityDayEntity(
                    epochDay = it.epochDay,
                    steps = it.steps,
                    activeKcal = it.activeKcal,
                    trainingKcal = it.trainingKcal,
                    trainingMinutes = it.trainingMinutes,
                    sessions = it.sessions,
                    sessionTitles = it.sessionTitles.takeIf { t -> t.isNotEmpty() }?.joinToString("\n"),
                    updatedAt = now,
                )
            },
        )
    }

    private fun ActivityDayEntity.toModel() = DayActivity(
        epochDay = epochDay,
        steps = steps,
        activeKcal = activeKcal,
        trainingKcal = trainingKcal,
        trainingMinutes = trainingMinutes,
        sessions = sessions,
        sessionTitles = sessionTitles?.split("\n").orEmpty(),
    )
}
