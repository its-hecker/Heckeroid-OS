// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the Sidebar edge rail service after boot or package replacement when enabled. */
public final class SidebarBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (SidebarPrefs.isSidebarEnabled(context)) {
                SidebarService.start(context);
            }
        }
    }
}
