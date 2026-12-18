package com.callhelper

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Shows "Call back Priya" at the right time. Tapping it opens the dialer with the number ready. */
class ReminderReceiver : BroadcastReceiver() {

    companion object {
        private const val CHANNEL = "call_back_reminders"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_NUMBER = "number"

        fun schedule(c: Context, name: String, number: String, atMillis: Long) {
            val intent = Intent(c, ReminderReceiver::class.java)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_NUMBER, number)
            val pi = PendingIntent.getBroadcast(
                c, number.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val am = c.getSystemService(AlarmManager::class.java)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }

    override fun onReceive(c: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_NAME) ?: "your caller"
        val number = intent.getStringExtra(EXTRA_NUMBER) ?: return

        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Call back reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        val dial = PendingIntent.getActivity(
            c, number.hashCode(),
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Call back $name")
            .setContentText("You told $name you would call back. Tap to call.")
            .setContentIntent(dial)
            .addAction(Notification.Action.Builder(null, "Call now", dial).build())
            .setAutoCancel(true)
            .build()
        nm.notify(number.hashCode(), n)
    }
}
