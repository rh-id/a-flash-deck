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

package m.co.rh.id.a_flash_deck.app.provider.component;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * JVM-level check of the pure helpers behind the dynamic "Study due"
 * launcher shortcut: the long-label formatting and the add/update/skip
 * decision that conserves the ShortcutManager update quota (skip an
 * unchanged shortcut, update a changed one, add a missing one).
 */
public class AppShortcutHandlerTest {

    @Test
    public void formatStudyDueLongLabel_formatsCount() {
        assertEquals("Study due (12)",
                AppShortcutHandler.formatStudyDueLongLabel("Study due (%1$d)", 12));
        assertEquals("Study due (0)",
                AppShortcutHandler.formatStudyDueLongLabel("Study due (%1$d)", 0));
    }

    @Test
    public void decideShortcutUpdate_addsAbsentShortcut() {
        assertEquals(AppShortcutHandler.SHORTCUT_ADD,
                AppShortcutHandler.decideShortcutUpdate(false, null, "Study due (12)"));
    }

    @Test
    public void decideShortcutUpdate_skipsUnchangedLabel() {
        assertEquals(AppShortcutHandler.SHORTCUT_SKIP,
                AppShortcutHandler.decideShortcutUpdate(true, "Study due (12)", "Study due (12)"));
    }

    @Test
    public void decideShortcutUpdate_updatesChangedLabel() {
        assertEquals(AppShortcutHandler.SHORTCUT_UPDATE,
                AppShortcutHandler.decideShortcutUpdate(true, "Study due (12)", "Study due (13)"));
    }
}
