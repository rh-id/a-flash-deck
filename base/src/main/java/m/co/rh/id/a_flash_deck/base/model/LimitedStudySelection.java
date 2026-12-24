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

import m.co.rh.id.a_flash_deck.base.entity.Card;

/**
 * Result of applying the per-deck daily study limits to the selectable
 * due/new cards: the cards that may be studied now, split into the due
 * group and the new group (so the session can shuffle each group
 * separately and concatenate due-first), plus the selectable cards held
 * back by the limits (kept as card lists so the "Study more (N held
 * back)" summary action can start a follow-up test with the exact ids
 * without re-querying).
 */
public class LimitedStudySelection implements Serializable {

    /**
     * Due (already studied, now due again) cards within the daily limits
     */
    private final List<Card> mDueCards;

    /**
     * New (never studied) cards within the daily limits
     */
    private final List<Card> mNewCards;

    /**
     * Selectable due cards held back by the per-deck review allowance,
     * empty for the count-only paths
     */
    private final List<Card> mHeldBackDueCards;

    /**
     * Selectable new cards held back by the per-deck new allowance,
     * empty for the count-only paths
     */
    private final List<Card> mHeldBackNewCards;

    public LimitedStudySelection(List<Card> dueCards, List<Card> newCards,
                                 List<Card> heldBackDueCards, List<Card> heldBackNewCards) {
        mDueCards = dueCards == null ? new ArrayList<>() : dueCards;
        mNewCards = newCards == null ? new ArrayList<>() : newCards;
        mHeldBackDueCards = heldBackDueCards == null
                ? new ArrayList<>() : heldBackDueCards;
        mHeldBackNewCards = heldBackNewCards == null
                ? new ArrayList<>() : heldBackNewCards;
    }

    /**
     * @return due cards within the daily limits
     */
    public List<Card> getDueCards() {
        return mDueCards;
    }

    /**
     * @return new cards within the daily limits
     */
    public List<Card> getNewCards() {
        return mNewCards;
    }

    /**
     * @return count of selectable due cards held back by the review allowance
     */
    public int getHeldBackDueCount() {
        return mHeldBackDueCards.size();
    }

    /**
     * @return count of selectable new cards held back by the new allowance
     */
    public int getHeldBackNewCount() {
        return mHeldBackNewCards.size();
    }

    /**
     * @return true when no card was selected at all but selectable cards
     * were held back by the daily limits (the "daily limit reached" case)
     */
    public boolean isOnlyHeldBack() {
        return mDueCards.isEmpty() && mNewCards.isEmpty() && totalHeldBack() > 0;
    }

    /**
     * @return total number of selected cards (due + new)
     */
    public int totalSelected() {
        return mDueCards.size() + mNewCards.size();
    }

    /**
     * @return total number of selectable cards held back by the limits
     */
    public int totalHeldBack() {
        return mHeldBackDueCards.size() + mHeldBackNewCards.size();
    }

    /**
     * @return the ids of all held-back cards, in due-then-new order
     */
    public List<Long> heldBackCardIds() {
        List<Long> cardIds = new ArrayList<>();
        for (Card card : mHeldBackDueCards) {
            cardIds.add(card.id);
        }
        for (Card card : mHeldBackNewCards) {
            cardIds.add(card.id);
        }
        return cardIds;
    }
}
