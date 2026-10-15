package com.joao.echolauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Recebe o disparo do AlarmManager e abre a tela do alarme tocando. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL) ?: ""

        if (id == AlarmScheduler.TIMER_ID) TimerStore.clear(context)

        // Alarme da lista: desativa se for "uma vez" ou agenda a próxima repetição
        AlarmStore.all(context).firstOrNull { it.id == id }?.let { alarm ->
            if (alarm.days == 0) {
                alarm.enabled = false
                AlarmStore.upsert(context, alarm)
            } else {
                AlarmScheduler.update(context, alarm)
            }
        }

        val ring = Intent(context, AlarmRingActivity::class.java)
            .putExtra(AlarmScheduler.EXTRA_LABEL, label)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        // Notificação em tela cheia: garante que o alarme apareça mesmo com outro app aberto
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Alarmes", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
            }
        )
        val pi = PendingIntent.getActivity(
            context, 0, ring,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(if (label.isNotBlank()) label else "Alarme")
            .setContentText("Toque para abrir")
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        nm.notify(NOTIFICATION_ID, notification)

        // Como o launcher costuma estar na tela, também tenta abrir direto
        try {
            context.startActivity(ring)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val CHANNEL = "alarmes"
        const val NOTIFICATION_ID = 42
    }
}

/** Depois de reiniciar o Echo, agenda os alarmes de novo. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.rescheduleAll(context)
    }
}
