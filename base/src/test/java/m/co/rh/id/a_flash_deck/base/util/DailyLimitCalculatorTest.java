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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;
import m.co.rh.id.a_flash_deck.base.model.LimitedStudySelection;

public class DailyLimitCalculatorTest {

    @Test
    public void allowance_zeroLimitIsUnlimited() {
        assertEquals(Integer.MAX_VALUE, DailyLimitCalculator.allowance(0, 0));
        assertEquals(Integer.MAX_VALUE, DailyLimitCalculator.allowance(0, 500));
    }

    @Test
    public void allowance_negativeLimitIsUnlimited() {
        assertEquals(Integer.MAX_VALUE, DailyLimitCalculator.allowance(-5, 0));
        assertEquals(Integer.MAX_VALUE, DailyLimitCalculator.allowance(-5, 500));
    }

    @Test
    public void allowance_doneEqualsLimit_isZero() {
        assertEquals(0, DailyLimitCalculator.allowance(20, 20));
        assertEquals(0, DailyLimitCalculator.allowance(200, 200));
    }

    @Test
    public void allowance_doneAboveLimit_clampedAtZero() {
        // limit lowered mid-day below the already done count (amendment S5)
        assertEquals(0, DailyLimitCalculator.allowance(10, 20));
        assertEquals(0, DailyLimitCalculator.allowance(5, 6));
    }

    @Test
    public void allowance_partial_returnsDifference() {
        assertEquals(15, DailyLimitCalculator.allowance(20, 5));
        assertEquals(199, DailyLimitCalculator.allowance(200, 1));
    }

    @Test
    public void trim_unlimitedDecks_selectEverything() {
        Deck deck = buildDeck(1L, 0, 0);
        List<Card> dueCards = buildCardList(deck.id, 5);
        List<Card> newCards = buildCardList(deck.id, 5);

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                Collections.emptyList(), Collections.emptyList());

        assertEquals(5, selection.getDueCards().size());
        assertEquals(5, selection.getNewCards().size());
        assertEquals(0, selection.totalHeldBack());
        assertEquals(10, selection.totalSelected());
    }

    @Test
    public void trim_partialReviewAllowance_trimsDueGroupAndHoldsRestBack() {
        Deck deck = buildDeck(1L, 20, 3);
        List<Card> dueCards = buildCardList(deck.id, 5);
        List<Card> newCards = buildCardList(deck.id, 2);
        List<DeckDueCount> reviewsDone = Collections.singletonList(
                buildDeckDueCount(deck.id, 1));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                reviewsDone, Collections.emptyList());

        // allowance = 3 - 1 = 2 due cards selectable
        assertEquals(2, selection.getDueCards().size());
        assertEquals(2, selection.getNewCards().size());
        assertEquals(3, selection.getHeldBackDueCount());
        assertEquals(0, selection.getHeldBackNewCount());
    }

    @Test
    public void trim_partialNewAllowance_trimsNewGroupAndHoldsRestBack() {
        Deck deck = buildDeck(1L, 2, 200);
        List<Card> dueCards = buildCardList(deck.id, 1);
        List<Card> newCards = buildCardList(deck.id, 5);
        List<DeckDueCount> introduced = Collections.singletonList(
                buildDeckDueCount(deck.id, 1));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                Collections.emptyList(), introduced);

        assertEquals(1, selection.getDueCards().size());
        // allowance = 2 - 1 = 1 new card selectable
        assertEquals(1, selection.getNewCards().size());
        assertEquals(0, selection.getHeldBackDueCount());
        assertEquals(4, selection.getHeldBackNewCount());
    }

    @Test
    public void trim_onlyHeldBack_signalsDailyLimitReached() {
        Deck deck = buildDeck(1L, 2, 2);
        List<Card> dueCards = buildCardList(deck.id, 3);
        List<Card> newCards = buildCardList(deck.id, 4);
        List<DeckDueCount> reviewsDone = Collections.singletonList(
                buildDeckDueCount(deck.id, 5));
        List<DeckDueCount> introduced = Collections.singletonList(
                buildDeckDueCount(deck.id, 2));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                reviewsDone, introduced);

        assertEquals(0, selection.totalSelected());
        assertEquals(7, selection.totalHeldBack());
        assertTrue(selection.isOnlyHeldBack());
    }

    @Test
    public void trim_dueFirstOrdering_groupsStaySeparateAndInInputOrder() {
        Deck deck = buildDeck(1L, 0, 0);
        Card due1 = buildCard(deck.id, 1);
        Card due2 = buildCard(deck.id, 2);
        Card new1 = buildCard(deck.id, 3);
        Card new2 = buildCard(deck.id, 4);
        List<Card> dueCards = new ArrayList<>(Arrays.asList(due2, due1));
        List<Card> newCards = new ArrayList<>(Arrays.asList(new2, new1));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                Collections.emptyList(), Collections.emptyList());

        // the due and new groups stay separate so the caller can shuffle
        // each group and concatenate due-first; input order is preserved
        // within each group
        assertEquals(Arrays.asList(due2, due1), selection.getDueCards());
        assertEquals(Arrays.asList(new2, new1), selection.getNewCards());
    }

    @Test
    public void trim_decksAreIndependent() {
        Deck limitedDeck = buildDeck(1L, 1, 1);
        Deck unlimitedDeck = buildDeck(2L, 0, 0);
        List<Card> dueCards = buildCardList(limitedDeck.id, 3);
        dueCards.addAll(buildCardList(unlimitedDeck.id, 3));
        List<Card> newCards = buildCardList(limitedDeck.id, 2);
        newCards.addAll(buildCardList(unlimitedDeck.id, 2));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Arrays.asList(limitedDeck, unlimitedDeck),
                Collections.emptyList(), Collections.emptyList());

        // limited deck: 1 due + 1 new; unlimited deck: everything
        assertEquals(4, selection.getDueCards().size());
        assertEquals(3, selection.getNewCards().size());
        assertEquals(2, selection.getHeldBackDueCount());
        assertEquals(1, selection.getHeldBackNewCount());
        int limitedDeckSelected = countByDeck(selection.getDueCards(), limitedDeck.id)
                + countByDeck(selection.getNewCards(), limitedDeck.id);
        int unlimitedDeckSelected = countByDeck(selection.getDueCards(), unlimitedDeck.id)
                + countByDeck(selection.getNewCards(), unlimitedDeck.id);
        assertEquals(2, limitedDeckSelected);
        assertEquals(5, unlimitedDeckSelected);
    }

    @Test
    public void trim_cardOfUnknownDeck_isUnlimited() {
        Deck deck = buildDeck(1L, 20, 1);
        Long unknownDeckId = 99L;
        List<Card> dueCards = buildCardList(unknownDeckId, 3);

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, Collections.emptyList(),
                Collections.singletonList(deck),
                Collections.emptyList(), Collections.emptyList());

        // fail-open: a card whose deck is missing from the decks list is
        // never held back
        assertEquals(3, selection.getDueCards().size());
        assertEquals(0, selection.totalHeldBack());
    }

    @Test
    public void heldBackCardIds_dueThenNewOrder() {
        Deck deck = buildDeck(1L, 20, 2);
        List<Card> dueCards = buildCardList(deck.id, 2);
        List<Card> newCards = buildCardList(deck.id, 2);
        List<DeckDueCount> reviewsDone = Collections.singletonList(
                buildDeckDueCount(deck.id, 2));

        LimitedStudySelection selection = DailyLimitCalculator.trim(
                dueCards, newCards, Collections.singletonList(deck),
                reviewsDone, Collections.emptyList());

        List<Long> heldBackIds = selection.heldBackCardIds();
        assertEquals(2, heldBackIds.size());
        // both held-back cards are from the due group (new is unlimited),
        // in the due group's input order
        assertEquals(dueCards.get(0).id, heldBackIds.get(0));
        assertEquals(dueCards.get(1).id, heldBackIds.get(1));
    }

    @Test
    public void countSelectedByDeckId_groupsSelectedCards() {
        Deck deck1 = buildDeck(1L, 0, 0);
        Deck deck2 = buildDeck(2L, 0, 0);
        List<Card> selected = new ArrayList<>(buildCardList(deck1.id, 2));
        selected.addAll(buildCardList(deck2.id, 3));

        Map<Long, Integer> counts = DailyLimitCalculator.countSelectedByDeckId(selected);

        assertEquals(2, counts.size());
        assertEquals(Integer.valueOf(2), counts.get(deck1.id));
        assertEquals(Integer.valueOf(3), counts.get(deck2.id));
    }

    @Test
    public void totalRemainingNewAllowance_sumsPerDeckAllowances() {
        Deck unlimitedDeck = buildDeck(1L, 0, 0);
        Deck limitedDeck = buildDeck(2L, 10, 5);
        List<DeckDueCount> introduced = Collections.singletonList(
                buildDeckDueCount(limitedDeck.id, 2));

        int total = DailyLimitCalculator.totalRemainingNewAllowance(
                Arrays.asList(unlimitedDeck, limitedDeck), introduced);

        // unlimited deck contributes its huge sentinel allowance, limited
        // deck 10 - 2 = 8; the sum must saturate instead of overflow
        assertEquals(Integer.MAX_VALUE, total);
    }

    @Test
    public void totalRemainingNewAllowance_limitedOnly_clampsNegativeAllowance() {
        Deck deck1 = buildDeck(1L, 10, 20);
        Deck deck2 = buildDeck(2L, 5, 20);
        List<DeckDueCount> introduced = Arrays.asList(
                buildDeckDueCount(deck1.id, 3), buildDeckDueCount(deck2.id, 7));

        int total = DailyLimitCalculator.totalRemainingNewAllowance(
                Arrays.asList(deck1, deck2), introduced);

        // deck1: 10 - 3 = 7 remaining; deck2: done above limit, clamped to 0
        assertEquals(7, total);
    }

    private Deck buildDeck(Long id, int newCardsPerDay, int maxReviewsPerDay) {
        Deck deck = new Deck();
        deck.id = id;
        deck.name = "Deck " + id;
        deck.newCardsPerDay = newCardsPerDay;
        deck.maxReviewsPerDay = maxReviewsPerDay;
        return deck;
    }

    private List<Card> buildCardList(Long deckId, int count) {
        List<Card> cards = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            cards.add(buildCard(deckId, i));
        }
        return cards;
    }

    private Card buildCard(Long deckId, int i) {
        Card card = new Card();
        card.id = deckId * 1000 + i + 1;
        card.deckId = deckId;
        card.question = "q" + i;
        card.answer = "a" + i;
        return card;
    }

    private DeckDueCount buildDeckDueCount(Long deckId, int count) {
        DeckDueCount deckDueCount = new DeckDueCount();
        deckDueCount.deckId = deckId;
        deckDueCount.count = count;
        return deckDueCount;
    }

    private int countByDeck(List<Card> cards, Long deckId) {
        int count = 0;
        for (Card card : cards) {
            if (deckId.equals(card.deckId)) {
                count++;
            }
        }
        return count;
    }
}
