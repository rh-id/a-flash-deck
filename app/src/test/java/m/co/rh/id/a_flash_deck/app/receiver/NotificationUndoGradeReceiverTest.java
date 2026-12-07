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

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

/**
 * JVM-level check of the pure action-string logic of the follow-up's Undo
 * action: Android dedupes PendingIntents by requestCode +
 * Intent.filterEquals and ignores extras, so the undo action must stay
 * stable and filterEquals-distinct from every shade grade action, or a
 * PendingIntent could silently collapse into the wrong handler.
 */
public class NotificationUndoGradeReceiverTest {

    @Test
    public void buildUndoAction_isStableAndDistinctFromGradeActions() {
        String undoAction = NotificationUndoGradeReceiver.buildUndoAction();
        assertNotNull(undoAction);
        // stable across calls, the PendingIntent dedup relies on it
        assertEquals(undoAction, NotificationUndoGradeReceiver.buildUndoAction());
        for (int grade = 0; grade <= 3; grade++) {
            assertNotEquals(undoAction, NotificationGradeReceiver.buildGradeAction(grade));
        }
    }
}
