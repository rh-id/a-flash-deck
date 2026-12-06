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

public class IntentKeys {
    public static final String LONG_DECK_ID = "KEY_LONG_DECK_ID";

    /**
     * Boolean extra set by the due-count widget totals-row tap: start the
     * study flow with all due (and new) cards across all decks.
     */
    public static final String BOOLEAN_START_DUE_TEST = "KEY_BOOLEAN_START_DUE_TEST";

    private IntentKeys() {
    }
}
