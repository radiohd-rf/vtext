package ru.vtext.app.data

import android.content.Context
import java.util.Calendar

/**
 * Статистика чтения: сколько минут читали по дням.
 *
 * Хранится только сумма секунд на дату (`day_20261130`), поэтому «сегодня»,
 * «дней в этом месяце» и «серия подряд» считаются на месте и не требуют сети.
 * День считается прочитанным, если набралась хотя бы минута.
 */
class ReadingStatsStore(context: Context) {

    private val prefs = context.getSharedPreferences("reading_stats", Context.MODE_PRIVATE)

    /** Добавляет прочитанное время к сегодняшнему дню. */
    fun addSeconds(seconds: Int) {
        if (seconds <= 0) return
        val key = key(Calendar.getInstance())
        prefs.edit().putInt(key, prefs.getInt(key, 0) + seconds).apply()
    }

    /** Полные минуты за сегодня. */
    fun minutesToday(): Int = prefs.getInt(key(Calendar.getInstance()), 0) / 60

    /** Сколько дней в текущем месяце читали хотя бы минуту. */
    fun daysThisMonth(): Int {
        val now = Calendar.getInstance()
        val day = Calendar.getInstance().apply {
            set(Calendar.YEAR, now.get(Calendar.YEAR))
            set(Calendar.MONTH, now.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var count = 0
        while (day.get(Calendar.MONTH) == now.get(Calendar.MONTH)) {
            if (prefs.getInt(key(day), 0) >= 60) count++
            day.add(Calendar.DAY_OF_MONTH, 1)
        }
        return count
    }

    /** Дней подряд (сегодня или до вчера, если сегодня ещё не читали). */
    fun streakDays(): Int {
        val day = Calendar.getInstance()
        if (prefs.getInt(key(day), 0) < 60) {
            day.add(Calendar.DAY_OF_MONTH, -1)
        }
        var streak = 0
        while (prefs.getInt(key(day), 0) >= 60) {
            streak++
            day.add(Calendar.DAY_OF_MONTH, -1)
        }
        return streak
    }

    private fun key(calendar: Calendar): String = "day_%04d%02d%02d".format(
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
    )
}
