package app.kilo.domain

import app.kilo.i18n.tr
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

object DateText {
    private val zhWeekdays = listOf("一", "二", "三", "四", "五", "六", "日") // i18n: zh only
    private val enWeekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val enMonths = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "周六" / "Sat" */
    fun weekday(day: DayOfWeek): String = tr("周" + zhWeekdays[day.ordinal], enWeekdays[day.ordinal])

    /** For lists of training days: "六" / "Sat" */
    fun weekdayShort(day: DayOfWeek): String = tr(zhWeekdays[day.ordinal], enWeekdays[day.ordinal])

    /** For narrow week strips: "六" / "S" */
    fun weekdayInitial(day: DayOfWeek): String = tr(zhWeekdays[day.ordinal], enWeekdays[day.ordinal].take(1))

    /** "11月21日 周六" / "Sat, Nov 21" */
    fun monthDayWeekday(date: LocalDate): String =
        tr("${monthDay(date)} ${weekday(date.dayOfWeek)}", "${weekday(date.dayOfWeek)}, ${monthDay(date)}")

    /** "11月21日" / "Nov 21" */
    fun monthDay(date: LocalDate): String =
        tr("${date.monthNumber}月${date.dayOfMonth}日", "${enMonths[date.monthNumber - 1]} ${date.dayOfMonth}")

    /** Axis labels: "11月" / "Nov" */
    fun monthShort(date: LocalDate): String = tr("${date.monthNumber}月", enMonths[date.monthNumber - 1])

    /** "2027 年 1 月" / "Jan 2027" */
    fun yearMonth(date: LocalDate): String =
        tr("${date.year} 年 ${date.monthNumber} 月", "${enMonths[date.monthNumber - 1]} ${date.year}")

    /** "2027年1月5日" / "Jan 5, 2027" */
    fun fullDate(date: LocalDate): String =
        tr("${date.year}年${date.monthNumber}月${date.dayOfMonth}日", "${enMonths[date.monthNumber - 1]} ${date.dayOfMonth}, ${date.year}")

    /** "07:42" */
    fun clock(time: LocalTime): String = "${pad(time.hour)}:${pad(time.minute)}"

    private fun pad(n: Int) = n.toString().padStart(2, '0')
}

object NumberText {
    /** 1800 -> "1,800"; negative numbers keep their sign with a true minus. */
    fun grouped(value: Int): String {
        val digits = kotlin.math.abs(value).toString()
        val grouped = digits.reversed().chunked(3).joinToString(",").reversed()
        return if (value < 0) "−$grouped" else grouped
    }

    /** One decimal, e.g. 72.4; trims nothing so columns stay aligned. */
    fun oneDecimal(value: Double): String {
        val scaled = kotlin.math.round(value * 10).toLong()
        val sign = if (scaled < 0) "−" else ""
        val abs = kotlin.math.abs(scaled)
        return "$sign${abs / 10}.${abs % 10}"
    }

    /** Weights and loads: 82.5 / 80 (no trailing .0), up to two decimals for 1.25 kg plates. */
    fun oneDecimalTrim(value: Double): String {
        val scaled = kotlin.math.round(value * 100).toLong()
        val sign = if (scaled < 0) "−" else ""
        val abs = kotlin.math.abs(scaled)
        val whole = abs / 100
        val frac = abs % 100
        return when {
            frac == 0L -> "$sign$whole"
            frac % 10 == 0L -> "$sign$whole.${frac / 10}"
            else -> "$sign$whole.${frac.toString().padStart(2, '0')}"
        }
    }

    /** Signed with one decimal: +0.1 / −0.4 / 0.0 */
    fun signedOneDecimal(value: Double): String {
        val text = oneDecimal(value)
        return if (value > 0.049) "+$text" else if (value < -0.049) text else "0.0"
    }
}
