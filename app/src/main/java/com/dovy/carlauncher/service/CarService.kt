package com.dovy.carlauncher.service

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
import androidx.core.app.ServiceCompat
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.MainActivity
import com.dovy.carlauncher.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Keeps GPS and TPMS listening while another app (e.g. CarPlay) is in front,
 * and posts a heads-up alert when a tire goes low.
 */
class CarService : Service() {
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CH_STATUS, "Launcher status", NotificationManager.IMPORTANCE_MIN))
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Tire pressure alerts", NotificationManager.IMPORTANCE_HIGH))
        }
        val types = if (Build.VERSION.SDK_INT >= 29)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, 1, statusNotification(), types)
        } catch (e: Exception) {
            stopSelf(); return
        }
        val app = application as CarApp
        app.startSensors()
        job = app.scope.launch {
            app.tpms.lowTires.collect { low ->
                if (low.isEmpty()) nm.cancel(2)
                else {
                    val text = low.joinToString(", ") { pos ->
                        "${pos.label}: ${app.tpms.readingFor(pos)?.psi?.let { com.dovy.carlauncher.data.Units.pressure(it) } ?: "?"} ${com.dovy.carlauncher.data.Units.pressureLabel}"
                    }
                    nm.notify(2, NotificationCompat.Builder(this@CarService, CH_ALERT)
                        .setSmallIcon(android.R.drawable.stat_sys_warning)
                        .setContentTitle("Low tire pressure")
                        .setContentText(text)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_ALARM)
                        .setContentIntent(openApp())
                        .build())
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() { job?.cancel(); super.onDestroy() }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun statusNotification(): Notification = NotificationCompat.Builder(this, CH_STATUS)
        .setSmallIcon(R.drawable.ic_launcher_fg)
        .setContentTitle("Driveline")
        .setContentText("Monitoring GPS and tire pressure")
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setContentIntent(openApp())
        .build()

    companion object {
        private const val CH_STATUS = "status"
        private const val CH_ALERT = "tpms"

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, CarService::class.java)
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) { }
        }
    }
}
