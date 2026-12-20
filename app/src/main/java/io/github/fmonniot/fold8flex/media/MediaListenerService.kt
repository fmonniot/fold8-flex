package io.github.fmonniot.fold8flex.media

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Empty notification listener. We never read notifications: being an enabled listener is simply
 * what lets [android.media.session.MediaSessionManager.getActiveSessions] hand us other apps'
 * media sessions (YouTube's included) without a system permission.
 */
class MediaListenerService : NotificationListenerService() {
    companion object {
        fun component(context: Context) = ComponentName(context, MediaListenerService::class.java)

        /**
         * Uses the public API: reading the hidden "enabled_notification_listeners" setting
         * directly is unreliable for apps targeting recent SDKs.
         */
        fun isEnabled(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}
