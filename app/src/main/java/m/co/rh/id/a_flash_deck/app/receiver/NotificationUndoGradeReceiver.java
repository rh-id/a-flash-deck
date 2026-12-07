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

package m.co.rh.id.a_flash_deck.app.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import m.co.rh.id.a_flash_deck.base.BaseApplication;
import m.co.rh.id.a_flash_deck.base.component.IAppNotificationHandler;
import m.co.rh.id.aprovider.Provider;

/**
 * Receives the Undo action of the answer-reveal follow-up notification
 * (shown after grading a card from the timer notification's shade): takes
 * the recorded grade back. Android dedupes PendingIntents by
 * requestCode + Intent.filterEquals and ignores extras, so the undo intent
 * carries the filterEquals-distinct action built from
 * {@link #buildUndoAction()} at posting time, keeping it from silently
 * collapsing into another PendingIntent (the follow-up's Done and delete
 * intents share one PendingIntent on purpose, the undo must stay separate
 * from both).
 */
public class NotificationUndoGradeReceiver extends BroadcastReceiver {
    private static final String ACTION_UNDO =
            "m.co.rh.id.a_flash_deck.app.receiver.NotificationUndoGradeReceiver.UNDO";

    /**
     * @return a filterEquals-distinct action string for the follow-up's undo
     * intent, so it cannot silently collapse into another PendingIntent
     */
    public static String buildUndoAction() {
        return ACTION_UNDO;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Provider provider = BaseApplication.of(context).getProvider();
        IAppNotificationHandler appNotificationHandler = provider.get(IAppNotificationHandler.class);
        appNotificationHandler.undoNotificationGrade(intent);
    }
}
