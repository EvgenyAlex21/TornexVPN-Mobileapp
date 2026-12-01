package app.tornex.vpn.platform

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.tornex.vpn.MainActivity

class TornexQuickSettingsTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("tornex://control/toggle"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this, 7401, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val state = getSharedPreferences(TornexVpnService.PREFERENCES, MODE_PRIVATE)
            .getString(TornexVpnService.PREF_STATE, TornexVpnService.STATE_DISCONNECTED)
        val active = state == TornexVpnService.STATE_TUN_READY || state == TornexVpnService.STATE_STARTING
        val paused = state == TornexVpnService.STATE_PAUSED
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Tornex VPN"
        tile.subtitle = when {
            active -> "Подключено"
            paused -> "Пауза"
            else -> "Отключено"
        }
        tile.contentDescription = when {
            active -> "Отключить VPN Tornex"
            paused -> "Возобновить VPN Tornex"
            else -> "Подключить VPN Tornex"
        }
        tile.updateTile()
    }
}
