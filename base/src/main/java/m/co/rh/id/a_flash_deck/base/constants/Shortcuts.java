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

package m.co.rh.id.a_flash_deck.base.constants;

public class Shortcuts {
    public static final String ID_SHUFFLE_CARD_WITH_DECK_ID_ = "ID_SHUFFLE_CARD_WITH_DECK_ID_";

    /**
     * Id of the dynamic "Study due" launcher shortcut, showing the number of
     * due/new cards and launching the study-due flow.
     */
    public static final String ID_STUDY_DUE = "ID_STUDY_DUE";

    /**
     * Custom action of the "Study due" shortcut intent. A custom action is
     * required because {@link android.content.Intent#ACTION_VIEW} collides
     * with MainActivity's file-import handling, while
     * {@link android.content.Intent#ACTION_CREATE_SHORTCUT} is already the
     * pinned shuffle-shortcut dispatch action.
     */
    public static final String ACTION_STUDY_DUE = "m.co.rh.id.a_flash_deck.action.STUDY_DUE";

    private Shortcuts() {
    }
}
