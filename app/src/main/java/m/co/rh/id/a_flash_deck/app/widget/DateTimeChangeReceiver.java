/*
 *     Copyright (C) 2021-present Ruby Hartono
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package m.co.rh.id.a_flash_deck.app.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import m.co.rh.id.a_flash_deck.base.BaseApplication;
import m.co.rh.id.aprovider.Provider;

/**
 * Refreshes the due-count widget when the date changes (midnight roll-over
 * moves cards into the due bucket) or the user changes the system time.
 * Both actions are protected system broadcasts, so the receiver stays
 * exported="false". No BOOT_COMPLETED needed: the daily periodic update is a
 * WorkManager unique periodic work and survives reboots on its own.
 */
public class DateTimeChangeReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        // only react to the two protected actions declared in the manifest,
        // anything else (e.g. an app-internal intent with no action) is ignored
        String action = intent.getAction();
        if (!Intent.ACTION_DATE_CHANGED.equals(action)
                && !Intent.ACTION_TIME_CHANGED.equals(action)) {
            return;
        }
        Provider provider = BaseApplication.of(context).getProvider();
        provider.get(WidgetUpdateScheduler.class).updateAll();
    }
}
