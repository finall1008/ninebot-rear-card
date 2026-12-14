package dev.finall.ninebotrearcard.provider

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Discovery anchor for rear-card-bridge (`dev.finall.rearcardbridge.action.DATA_PROVIDER`).
 * Actual IPC calls go directly to [NinebotDataProvider] via ContentResolver.call().
 */
class NinebotDiscoveryService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
