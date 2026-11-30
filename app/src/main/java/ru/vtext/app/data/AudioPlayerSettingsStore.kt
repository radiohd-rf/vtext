package ru.vtext.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Настройки плеера аудиокниг: на сколько секунд перематывают кнопки «назад» и «вперёд».
 *
 * Шаг — 5 секунд, диапазон 5…120: как в Яндекс Книгах, где интервал меняется
 * степперами, а не фиксированным набором.
 */
class AudioPlayerSettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("audio_player", Context.MODE_PRIVATE)

    private val _backSkipMs = MutableStateFlow(
        snap(prefs.getInt(KEY_BACK, DEFAULT_BACK)),
    )
    val backSkipMs: StateFlow<Int> = _backSkipMs.asStateFlow()

    private val _forwardSkipMs = MutableStateFlow(
        snap(prefs.getInt(KEY_FORWARD, DEFAULT_FORWARD)),
    )
    val forwardSkipMs: StateFlow<Int> = _forwardSkipMs.asStateFlow()

    fun setBackSkip(ms: Int) {
        val value = snap(ms)
        prefs.edit().putInt(KEY_BACK, value).apply()
        _backSkipMs.value = value
    }

    fun setForwardSkip(ms: Int) {
        val value = snap(ms)
        prefs.edit().putInt(KEY_FORWARD, value).apply()
        _forwardSkipMs.value = value
    }

    companion object {
        const val STEP_MS = 5_000
        const val MIN_SKIP_MS = 5_000
        const val MAX_SKIP_MS = 120_000
        const val DEFAULT_BACK = 15_000
        const val DEFAULT_FORWARD = 30_000

        private const val KEY_BACK = "skip_back_ms"
        private const val KEY_FORWARD = "skip_forward_ms"

        /** Приводит значение к ближайшему шагу и диапазону. */
        fun snap(ms: Int): Int {
            val clamped = ms.coerceIn(MIN_SKIP_MS, MAX_SKIP_MS)
            val steps = (clamped + STEP_MS / 2) / STEP_MS
            return (steps * STEP_MS).coerceIn(MIN_SKIP_MS, MAX_SKIP_MS)
        }
    }
}
