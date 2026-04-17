package com.example.accs_android

import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.annotation.RequiresApi

data class AppNotification(
    val app: String,
    val title: String,
    val text: String
)


object NotificationStore {
    val notifications = mutableListOf<AppNotification>()
}
class NotificationService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification){
        val app = sbn.packageName

        val title = sbn.notification.extras.getString("android.title") ?: ""
        val text = sbn.notification.extras.getString("android.text") ?: ""

        val notif = AppNotification(
            app,
            title,
            text,
        )

        NotificationStore.notifications.add(0, notif)

        if (NotificationStore.notifications.size > 20) {
            NotificationStore.notifications.removeAt(NotificationStore.notifications.size - 1)
        }
    }
}