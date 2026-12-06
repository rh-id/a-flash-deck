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

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

import m.co.rh.id.a_flash_deck.base.BaseApplication;
import m.co.rh.id.aprovider.Provider;

/**
 * The due-count home-screen widget provider. All lifecycle callbacks funnel
 * into {@link WidgetUpdateScheduler} unique work - the actual queries and
 * RemoteViews building happen in {@link DueCountWidgetWorker} (broadcast
 * receivers must not hold the process for database work, no goAsync here).
 */
public class DueCountWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        // fires on widget add and on system-triggered updates; unique work
        // with REPLACE collapses concurrent triggers into one run
        getScheduler(context).updateAll();
    }

    @Override
    public void onEnabled(Context context) {
        // first widget instance placed: refresh immediately and start the
        // daily midnight periodic refresh
        WidgetUpdateScheduler scheduler = getScheduler(context);
        scheduler.updateAll();
        scheduler.scheduleDailyUpdate();
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        // widget was resized: re-run the worker, it reads each instance's
        // options itself and collapses the deck rows when the widget is
        // about one cell high (totals row + caption only)
        getScheduler(context).updateAll();
    }

    @Override
    public void onDisabled(Context context) {
        // last widget instance removed: stop the periodic refresh
        getScheduler(context).cancelDailyUpdate();
    }

    private WidgetUpdateScheduler getScheduler(Context context) {
        Provider provider = BaseApplication.of(context).getProvider();
        return provider.get(WidgetUpdateScheduler.class);
    }
}
