package com.peek

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick-settings tile: tap to show/hide translations. */
class ToggleTile : TileService() {

    override fun onStartListening() = update()

    override fun onClick() {
        TranslateService.setOn(!TranslateService.enabled)
        update()
    }

    private fun update() {
        qsTile?.apply {
            state = if (TranslateService.enabled && TranslateService.instance != null)
                Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
