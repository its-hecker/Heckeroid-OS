// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile toggling Heckeroid's Axion-style Sidebar edge rail. */
public final class SidebarTileService extends TileService {
    @Override
    public void onStartListening() {
        sync();
    }

    @Override
    public void onClick() {
        boolean next = !SidebarPrefs.isSidebarEnabled(this);
        SidebarPrefs.setSidebarEnabled(this, next);
        sync();
    }

    private void sync() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean enabled = SidebarPrefs.isSidebarEnabled(this);
        tile.setLabel(getString(R.string.sidebar_title));
        tile.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
