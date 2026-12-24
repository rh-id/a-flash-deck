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

package m.co.rh.id.a_flash_deck.base.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;
import m.co.rh.id.a_flash_deck.base.model.LimitedStudySelection;

/**
 * Pure static math of the per-deck daily study limits, kept free of
 * Android/Room dependencies so it is unit-testable on the JVM.
 * <p>
 * A deck limit of 0 (or a negative value) means unlimited. The review
 * allowance counts non-AGAIN grades done today (AGAIN repetitions do not
 * consume the allowance); the new allowance counts cards introduced today
 * (their first-ever review log row is today, including an AGAIN grade).
 */
public final class DailyLimitCalculator {

    private DailyLimitCalculator() {
    }

    /**
     * @return the remaining daily allowance for a deck: unlimited
     * ({@code Integer.MAX_VALUE}) when {@code limit <= 0}, otherwise
     * {@code limit - done} clamped at 0 (a limit lowered below the already
     * done count mid-day must not produce a negative allowance)
     */
    public static int allowance(int limit, int done) {
        if (limit <= 0) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, limit - done);
    }

    /**
     * Trims the selectable due and new cards by each deck's remaining daily
     * allowances. Input order is preserved within each group; the selection
     * keeps the due and new groups separate so the caller can shuffle each
     * group and concatenate due-first. Cards of decks missing from the
     * {@code decks} list (and cards without a deck) are treated as
     * unlimited (fail-open).
     *
     * @param selectableDueCards  selectable due (already studied) cards
     * @param selectableNewCards  selectable new (never graded) cards
     * @param decks               all decks, providing the per-deck limits
     * @param reviewsDoneToday    per-deck count of non-AGAIN grades done today
     * @param introducedToday     per-deck count of cards whose first-ever
     *                            review log row is today
     * @return the trimmed selection with the exact held-back card lists
     */
    public static LimitedStudySelection trim(List<Card> selectableDueCards,
                                             List<Card> selectableNewCards,
                                             List<Deck> decks,
                                             List<DeckDueCount> reviewsDoneToday,
                                             List<DeckDueCount> introducedToday) {
        Map<Long, Integer> reviewsDone = toCountMap(reviewsDoneToday);
        Map<Long, Integer> introduced = toCountMap(introducedToday);
        Map<Long, Deck> deckById = new HashMap<>();
        if (decks != null) {
            for (Deck deck : decks) {
                if (deck != null && deck.id != null) {
                    deckById.put(deck.id, deck);
                }
            }
        }
        Map<Long, Integer> reviewAllowanceCache = new HashMap<>();
        Map<Long, Integer> newAllowanceCache = new HashMap<>();
        List<Card> dueCards = new ArrayList<>();
        List<Card> heldBackDueCards = new ArrayList<>();
        splitByAllowance(selectableDueCards, deckById, reviewsDone,
                reviewAllowanceCache, true, dueCards, heldBackDueCards);
        List<Card> newCards = new ArrayList<>();
        List<Card> heldBackNewCards = new ArrayList<>();
        splitByAllowance(selectableNewCards, deckById, introduced,
                newAllowanceCache, false, newCards, heldBackNewCards);
        return new LimitedStudySelection(dueCards, newCards,
                heldBackDueCards, heldBackNewCards);
    }

    /**
     * @return the ids of the given selected cards grouped by their deck,
     * used to derive the per-deck limited counts from one shared trim
     */
    public static Map<Long, Integer> countSelectedByDeckId(List<Card> selectedCards) {
        Map<Long, Integer> countsByDeckId = new HashMap<>();
        if (selectedCards == null) {
            return countsByDeckId;
        }
        for (Card card : selectedCards) {
            if (card == null || card.deckId == null) {
                continue;
            }
            Integer count = countsByDeckId.get(card.deckId);
            countsByDeckId.put(card.deckId, count == null ? 1 : count + 1);
        }
        return countsByDeckId;
    }

    /**
     * @return the total remaining new-card allowance across the given
     * decks (sum of the per-deck new allowances), e.g. for the widget's
     * "new" figure. The sum saturates at {@code Integer.MAX_VALUE} so an
     * unlimited deck mixed with limited decks can never wrap negative
     */
    public static int totalRemainingNewAllowance(List<Deck> decks,
                                                 List<DeckDueCount> introducedToday) {
        Map<Long, Integer> introduced = toCountMap(introducedToday);
        long total = 0;
        if (decks != null) {
            for (Deck deck : decks) {
                if (deck == null || deck.id == null) {
                    continue;
                }
                Integer done = introduced.get(deck.id);
                total += allowance(deck.newCardsPerDay, done == null ? 0 : done);
                if (total >= Integer.MAX_VALUE) {
                    return Integer.MAX_VALUE;
                }
            }
        }
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    /**
     * Walks the given selectable cards in order, taking cards while the
     * deck's remaining allowance lasts and holding the rest back
     */
    private static void splitByAllowance(List<Card> selectableCards,
                                         Map<Long, Deck> deckById,
                                         Map<Long, Integer> doneToday,
                                         Map<Long, Integer> allowanceCache,
                                         boolean reviewAllowance,
                                         List<Card> selected,
                                         List<Card> heldBack) {
        if (selectableCards == null) {
            return;
        }
        for (Card card : selectableCards) {
            if (card == null) {
                continue;
            }
            int remaining = remainingAllowance(card.deckId, deckById, doneToday,
                    allowanceCache, reviewAllowance);
            if (remaining > 0) {
                selected.add(card);
                if (card.deckId != null) {
                    allowanceCache.put(card.deckId, remaining - 1);
                }
            } else {
                heldBack.add(card);
            }
        }
    }

    /**
     * Remaining allowance of one deck, computed lazily and cached
     */
    private static int remainingAllowance(Long deckId,
                                          Map<Long, Deck> deckById,
                                          Map<Long, Integer> doneToday,
                                          Map<Long, Integer> allowanceCache,
                                          boolean reviewAllowance) {
        if (deckId == null) {
            // card without a deck: fail-open unlimited
            return Integer.MAX_VALUE;
        }
        Integer cached = allowanceCache.get(deckId);
        if (cached != null) {
            return cached;
        }
        Deck deck = deckById.get(deckId);
        // a deck missing from the decks list: fail-open unlimited
        int limit = deck == null ? 0
                : (reviewAllowance ? deck.maxReviewsPerDay : deck.newCardsPerDay);
        Integer done = doneToday.get(deckId);
        int remaining = allowance(limit, done == null ? 0 : done);
        allowanceCache.put(deckId, remaining);
        return remaining;
    }

    private static Map<Long, Integer> toCountMap(List<DeckDueCount> deckDueCounts) {
        Map<Long, Integer> counts = new HashMap<>();
        if (deckDueCounts != null) {
            for (DeckDueCount deckDueCount : deckDueCounts) {
                if (deckDueCount != null) {
                    counts.put(deckDueCount.deckId, deckDueCount.count);
                }
            }
        }
        return counts;
    }
}
