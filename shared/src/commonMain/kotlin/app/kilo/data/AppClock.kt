package app.kilo.data

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

interface AppClock {
    fun now(): Instant
    val zone: TimeZone
}

object SystemAppClock : AppClock {
    override fun now(): Instant = Clock.System.now()
    override val zone: TimeZone get() = TimeZone.currentSystemDefault()
}

fun AppClock.localNow(): LocalDateTime = now().toLocalDateTime(zone)

fun AppClock.today(): LocalDate = localNow().date

fun AppClock.startOf(date: LocalDate): Instant = date.atStartOfDayIn(zone)

fun AppClock.localDateOf(instant: Instant): LocalDate = instant.toLocalDateTime(zone).date
