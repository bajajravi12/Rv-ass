package com.rvassistant.android.voice

import android.content.Intent
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

/**
 * 1-tap Quick Settings Tile ("RV Assistant").
 * Summons the Hey-Google-style floating RV popup from ANY screen with zero idle battery drain,
 * even when device OEMs kill background wake-word services.
 */
class RvQuickTileService : TileService() {

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, RvWakeWordService::class.java).apply {
            action = RvWakeWordService.ACTION_SUMMON_POPUP
        }
        runCatching {
            ContextCompat.startForegroundService(this, intent)
        }
    }
}
