package io.github.fmonniot.fold8flex.media

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Empty notification listener. We never read notifications: being an enabled listener is simply
 * what lets [android.media.session.MediaSessionManager.getActiveSessions] hand us other apps'
 * media sessions (YouTube's included) without a system permission.
 */
class MediaListenerService : NotificationListenerService() {
    companion object {
        fun component(context: Context) = ComponentName(context, MediaListenerService::class.java)

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners",
            ) ?: return false
            val me = component(context)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
