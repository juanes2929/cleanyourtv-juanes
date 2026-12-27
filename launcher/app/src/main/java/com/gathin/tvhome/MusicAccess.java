package com.gathin.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * Android shows what another app is playing only to an app with an approved notification listener, so NowPlaying needs
 * this one. It reads no notification. Approve with
 * {@code cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MusicAccess}.
 */
public class MusicAccess extends NotificationListenerService {
}
