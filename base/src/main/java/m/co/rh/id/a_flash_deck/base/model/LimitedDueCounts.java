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

package m.co.rh.id.a_flash_deck.base.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Due/new counts after applying the per-deck daily study limits.
 * Computed by StudyRepository through the exact same trim that assembles
 * the limited study session, so the count surfaces can never disagree
 * with what a started session would actually contain. The statistics page
 * keeps the TRUE totals.
 */
public class LimitedDueCounts implements Serializable {

    /**
     * Due + new card count within the daily limits across all decks
     */
    public int totalLimitedCount;

    /**
     * Per-deck due + new card counts within the daily limits (only decks
     * with a non-zero limited count, like the true per-deck counts)
     */
    public List<DeckDueCount> deckLimitedCounts = new ArrayList<>();

    /**
     * Sum of the per-deck remaining new-card allowances; the widget's
     * separate "new" figure is min(trueNewSelectableCount, this)
     */
    public int remainingNewAllowance;

    /**
     * True count of selectable new (never graded) cards across all decks,
     * before the limits
     */
    public int trueNewSelectableCount;
}
