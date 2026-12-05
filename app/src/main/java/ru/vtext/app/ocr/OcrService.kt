package ru.vtext.app.ocr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.vtext.app.MainActivity
import ru.vtext.app.R
import ru.vtext.app.VtextApp

/**
 * Foreground-сервис распознавания скана.
 *
 * `OcrRunner` работает в scope приложения, но без сервиса система может убить
 * процесс, пока пользователь листает другие приложения. Сервис держит процесс
 * живым, показывает прогресс в уведомлении и даёт кнопку «Отмена».
 *
 * Сервис только наблюдает за состоянием раннера: запуск и отмена идут через
 * `OcrRunner`, а сервис живёт ровно столько, сколько `state.running`.
 */
class OcrService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var runner: OcrRunner

    @Volatile
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        runner = (application as VtextApp).container.ocrRunner
        createChannel()
        // Первое уведомление должно быть сразу, иначе система убьёт сервис
        // за 5 секунд (startForegroundService).
        startForegroundCompat(buildNotification(progress = -1, page = 0, pages = 0))
        scope.launch {
            runner.state.collect { state ->
                if (state.running) {
                    notify(state)
                } else {
                    stopWork()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            runner.cancel()
            stopWork()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        isRunning = false
        super.onDestroy()
    }

    private fun stopWork() {
        if (stopping) return
        stopping = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(state: OcrRunner.State) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val percent = (state.progress * 100).toInt()
        NotificationManagerCompat.from(this).notify(
            NOTIFICATION_ID,
            buildNotification(percent, state.page, state.pageCount),
        )
    }

    private fun buildNotification(progress: Int, page: Int, pages: Int): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val text = when {
            pages <= 0 -> getString(R.string.ocr_notification_preparing)
            page <= 0 -> getString(R.string.ocr_notification_pages, 1, pages)
            else -> getString(R.string.ocr_notification_pages, page, pages)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vtext)
            .setContentTitle(getString(R.string.ocr_notification_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), pages <= 0)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.cancel),
                serviceIntent(ACTION_CANCEL),
            )
            .build()
    }

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, OcrService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.ocr_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.ocr_notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "ocr"
        private const val NOTIFICATION_ID = 2
        private const val ACTION_CANCEL = "ru.vtext.app.action.OCR_CANCEL"

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Поднимает сервис, чтобы распознавание переживало уход из приложения. */
        fun start(context: Context) {
            if (isRunning) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, OcrService::class.java),
                )
            }
        }
    }
}
