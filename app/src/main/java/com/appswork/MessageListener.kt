package com.appswork

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/** Turns chat notifications into floating cards. Nothing is stored or sent anywhere. */
class MessageListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!prefs(this).getBoolean("cards", false)) return
        val notification = sbn.notification
        val summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (!isMessage(sbn.packageName, notification.category, sbn.isOngoing, summary)) return
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val intent = Intent(this, FloatService::class.java).setAction(FloatService.MESSAGE)
            .putExtra("package", sbn.packageName)
            .putExtra("title", title)
            .putExtra("text", text)
            .putExtra("intent", notification.contentIntent)
        // Android may refuse to start a service from the background; a missed card is not worth a crash.
        runCatching { startForegroundService(intent) }.onFailure { Log.w("AppsWork", "card", it) }
    }
}
