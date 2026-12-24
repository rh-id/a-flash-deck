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

package m.co.rh.id.a_flash_deck.base;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.dao.CardReviewStateDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.dao.ReviewLogDao;
import m.co.rh.id.a_flash_deck.base.dao.StudyDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.CardReviewState;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.entity.ReviewLog;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;
import m.co.rh.id.a_flash_deck.base.util.ReviewScheduler;
import m.co.rh.id.a_flash_deck.base.util.ReviewStatsCalculator;
import m.co.rh.id.a_flash_deck.base.room.AppDatabase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class StudyDaoDueQueryTest {

    private AppDatabase db;
    private DeckDao deckDao;
    private CardDao cardDao;
    private CardReviewStateDao reviewStateDao;
    private ReviewLogDao reviewLogDao;
    private StudyDao studyDao;

    @Before
    public void createDb() {
        db = Room.inMemoryDatabaseBuilder(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                AppDatabase.class)
                .allowMainThreadQueries()
                .build();
        deckDao = db.deckDao();
        cardDao = db.cardDao();
        reviewStateDao = db.cardReviewStateDao();
        reviewLogDao = db.reviewLogDao();
        studyDao = db.studyDao();
    }

    @After
    public void closeDb() {
        db.close();
    }

    @Test
    public void findDueAndNewCardsByDeckIds_includesNewAndDueCardsOfRequestedDecksOnly() {
        Deck deck = buildDeck("Deck A");
        Deck otherDeck = buildDeck("Deck B");
        deckDao.insertDeck(deck);
        deckDao.insertDeck(otherDeck);

        // no review-state row -> new card, selectable
        Card newCard = buildCard(deck.id, 0);
        // due date in the past -> due, selectable
        Card dueCard = buildCard(deck.id, 1);
        // due date in the future -> not selectable
        Card futureCard = buildCard(deck.id, 2);
        // suspended -> not selectable
        Card suspendedCard = buildCard(deck.id, 3);
        // due card of a different deck -> excluded when filtering by deck ids
        Card otherDeckCard = buildCard(otherDeck.id, 4);
        cardDao.insertCard(newCard);
        cardDao.insertCard(dueCard);
        cardDao.insertCard(futureCard);
        cardDao.insertCard(suspendedCard);
        cardDao.insertCard(otherDeckCard);

        long now = System.currentTimeMillis();
        insertState(dueCard, now - 1, false);
        insertState(futureCard, now + 60000, false);
        insertState(suspendedCard, now - 1, true);
        insertState(otherDeckCard, now - 1, false);

        List<Long> deckIds = Collections.singletonList(deck.id);
        List<Card> result = studyDao.findDueAndNewCardsByDeckIds(deckIds, now);

        Set<Long> resultIds = new HashSet<>();
        for (Card card : result) {
            resultIds.add(card.id);
        }
        assertEquals(new HashSet<>(Arrays.asList(newCard.id, dueCard.id)), resultIds);

        assertEquals(2, studyDao.countDueAndNewCardsBySingleDeckId(deck.id, now));
        assertEquals(1, studyDao.countDueAndNewCardsBySingleDeckId(otherDeck.id, now));
    }

    @Test
    public void findDueAndNewCardsByDeckIds_nullAndEmptyInput() {
        List<Card> nullResult = studyDao.findDueAndNewCardsByDeckIds(null,
                System.currentTimeMillis());
        assertNotNull(nullResult);
        assertEquals(0, nullResult.size());

        List<Card> emptyResult = studyDao.findDueAndNewCardsByDeckIds(new ArrayList<>(),
                System.currentTimeMillis());
        assertNotNull(emptyResult);
        assertEquals(0, emptyResult.size());
    }

    @Test
    public void countDueAndNewCardsBySingleDeckId_suspendedRowDoesNotDropNeverStudiedCards() {
        Deck deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);

        // never studied, no review-state row at all
        Card neverStudied = buildCard(deck.id, 0);
        // suspend before first grade lazily creates a review-state row with
        // suspended = 1 and due_date_time NULL
        Card suspendedNeverStudied = buildCard(deck.id, 1);
        cardDao.insertCard(neverStudied);
        cardDao.insertCard(suspendedNeverStudied);

        insertState(suspendedNeverStudied, null, true);

        long now = System.currentTimeMillis();
        // the suspended NULL-due row must not break the LEFT JOIN handling:
        // the never-studied card without any row stays selectable
        assertEquals(1, studyDao.countDueAndNewCardsBySingleDeckId(deck.id, now));

        List<Card> result = studyDao.findDueAndNewCardsByDeckIds(
                Collections.singletonList(deck.id), now);
        assertEquals(1, result.size());
        assertEquals(neverStudied.id, result.get(0).id);

        // unsuspending the lazily created row (due still NULL) makes the
        // card selectable again
        insertState(suspendedNeverStudied, null, false);
        assertEquals(2, studyDao.countDueAndNewCardsBySingleDeckId(deck.id, now));

        List<Card> resultAfterUnsuspend = studyDao.findDueAndNewCardsByDeckIds(
                Collections.singletonList(deck.id), now);
        assertEquals(2, resultAfterUnsuspend.size());
        Set<Long> resultIds = new HashSet<>();
        for (Card card : resultAfterUnsuspend) {
            resultIds.add(card.id);
        }
        assertTrue(resultIds.contains(suspendedNeverStudied.id));
    }

    private void insertState(Card card, Long dueDateTimeMillis, boolean suspended) {
        CardReviewState cardReviewState = new CardReviewState();
        cardReviewState.cardId = card.id;
        cardReviewState.suspended = suspended;
        if (dueDateTimeMillis != null) {
            cardReviewState.dueDateTime = new Date(dueDateTimeMillis);
        }
        reviewStateDao.insertReviewState(cardReviewState);
    }

    private long insertReviewLog(Card card, Long deckId, int grade, long when) {
        ReviewLog reviewLog = new ReviewLog();
        reviewLog.cardId = card.id;
        reviewLog.deckId = deckId;
        reviewLog.grade = grade;
        reviewLog.createdDateTime = new Date(when);
        return reviewLogDao.insertReviewLog(reviewLog);
    }

    private int findCount(List<DeckDueCount> counts, Long deckId) {
        for (DeckDueCount deckDueCount : counts) {
            if (deckDueCount.deckId == deckId) {
                return deckDueCount.count;
            }
        }
        return 0;
    }

    @Test
    public void countReviewsDoneTodayByDeckId_excludesAgain_andGroupsByCurrentDeck() {
        Deck deckA = buildDeck("Deck A");
        Deck deckB = buildDeck("Deck B");
        deckDao.insertDeck(deckA);
        deckDao.insertDeck(deckB);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));

        Card cardA = buildCard(deckA.id, 0);
        Card cardB = buildCard(deckB.id, 1);
        cardDao.insertCard(cardA);
        cardDao.insertCard(cardB);

        insertReviewLog(cardA, deckA.id, ReviewScheduler.GRADE_GOOD, now);
        // AGAIN grades must not consume the review allowance
        insertReviewLog(cardA, deckA.id, ReviewScheduler.GRADE_AGAIN, now);
        insertReviewLog(cardB, deckB.id, ReviewScheduler.GRADE_HARD, now);

        List<DeckDueCount> counts = studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN);
        assertEquals(2, counts.size());
        assertEquals(1, findCount(counts, deckA.id));
        assertEquals(1, findCount(counts, deckB.id));
    }

    @Test
    public void countReviewsDoneTodayByDeckId_regradeDeleteSelfCorrects() {
        Deck deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        Card card = buildCard(deck.id, 0);
        cardDao.insertCard(card);

        // a regrade/undo DELETES the review log row, so the done-today
        // count must roll back with it
        long reviewLogId = insertReviewLog(card, deck.id, ReviewScheduler.GRADE_GOOD, now);
        assertEquals(1, findCount(studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN), deck.id));
        reviewLogDao.deleteById(reviewLogId);
        assertEquals(0, findCount(studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN), deck.id));
    }

    @Test
    public void countReviewsDoneTodayByDeckId_movedCard_countsForItsNewDeck() {
        Deck deckA = buildDeck("Deck A");
        Deck deckB = buildDeck("Deck B");
        deckDao.insertDeck(deckA);
        deckDao.insertDeck(deckB);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        Card card = buildCard(deckA.id, 0);
        cardDao.insertCard(card);
        insertReviewLog(card, deckA.id, ReviewScheduler.GRADE_GOOD, now);
        assertEquals(1, findCount(studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN), deckA.id));

        // MoveCardCmd moves the card between decks while review_log.deck_id
        // stays the deck-at-review-time: the review must count for the
        // card's CURRENT deck (B), not the old one (A)
        cardDao.moveCardToDeck(card, deckB);
        List<DeckDueCount> counts = studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN);
        assertEquals(0, findCount(counts, deckA.id));
        assertEquals(1, findCount(counts, deckB.id));

        // same attribution rule for the introduced-today query
        List<DeckDueCount> introduced = studyDao.countIntroducedTodayByDeckId(dayStart);
        assertEquals(0, findCount(introduced, deckA.id));
        assertEquals(1, findCount(introduced, deckB.id));
    }

    @Test
    public void countIntroducedTodayByDeckId_firstEverAnswerTodayCounts_includingAgain() {
        Deck deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        Card introducedAgain = buildCard(deck.id, 0);
        Card notIntroduced = buildCard(deck.id, 1);
        cardDao.insertCard(introducedAgain);
        cardDao.insertCard(notIntroduced);

        // a new card answered AGAIN today still counts as introduced today
        insertReviewLog(introducedAgain, deck.id, ReviewScheduler.GRADE_AGAIN, now);

        List<DeckDueCount> introduced = studyDao.countIntroducedTodayByDeckId(dayStart);
        assertEquals(1, findCount(introduced, deck.id));
    }

    @Test
    public void countIntroducedTodayByDeckId_cardFirstStudiedBeforeToday_excluded() {
        Deck deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        Card oldCard = buildCard(deck.id, 0);
        cardDao.insertCard(oldCard);

        // first-ever answer was before today's day start: not introduced today
        insertReviewLog(oldCard, deck.id, ReviewScheduler.GRADE_GOOD, dayStart - 60_000);
        // a further review today must not change that
        insertReviewLog(oldCard, deck.id, ReviewScheduler.GRADE_GOOD, now);

        assertEquals(0, findCount(studyDao.countIntroducedTodayByDeckId(dayStart), deck.id));
        // but the review done today still consumes the review allowance
        assertEquals(1, findCount(studyDao.countReviewsDoneTodayByDeckId(
                dayStart, ReviewScheduler.GRADE_AGAIN), deck.id));
    }

    @Test
    public void countIntroducedTodayByDeckId_andReviewsDone_perDeckIndependence() {
        Deck deckA = buildDeck("Deck A");
        Deck deckB = buildDeck("Deck B");
        deckDao.insertDeck(deckA);
        deckDao.insertDeck(deckB);
        long now = System.currentTimeMillis();
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        Card cardA = buildCard(deckA.id, 0);
        Card cardB1 = buildCard(deckB.id, 1);
        Card cardB2 = buildCard(deckB.id, 2);
        cardDao.insertCard(cardA);
        cardDao.insertCard(cardB1);
        cardDao.insertCard(cardB2);
        insertReviewLog(cardA, deckA.id, ReviewScheduler.GRADE_GOOD, now);
        insertReviewLog(cardB1, deckB.id, ReviewScheduler.GRADE_GOOD, now);
        insertReviewLog(cardB2, deckB.id, ReviewScheduler.GRADE_HARD, now);

        List<DeckDueCount> introduced = studyDao.countIntroducedTodayByDeckId(dayStart);
        assertEquals(1, findCount(introduced, deckA.id));
        assertEquals(2, findCount(introduced, deckB.id));
    }

    @Test
    public void findNewCards_suspendedNeverStudiedCard_staysClassifiedNew() {
        Deck deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);
        long now = System.currentTimeMillis();

        // never studied, no review-state row at all
        Card neverStudied = buildCard(deck.id, 0);
        // suspend before first grade lazily creates a review-state row with
        // suspended = 1, due NULL and last_review NULL
        Card suspendedNeverStudied = buildCard(deck.id, 1);
        // studied card: its row has last_review set, must NOT be new
        Card studiedCard = buildCard(deck.id, 2);
        cardDao.insertCard(neverStudied);
        cardDao.insertCard(suspendedNeverStudied);
        cardDao.insertCard(studiedCard);
        insertState(suspendedNeverStudied, null, true);
        CardReviewState studiedState = new CardReviewState();
        studiedState.cardId = studiedCard.id;
        studiedState.suspended = false;
        studiedState.dueDateTime = new Date(now - 1);
        studiedState.lastReviewDateTime = new Date(now);
        reviewStateDao.insertReviewState(studiedState);

        // the list-new query classifies BOTH never-graded cards as new,
        // regardless of the suspended flag (the caller intersects with the
        // selectable list, which excludes suspended cards)
        List<Long> newCardIds = new ArrayList<>();
        for (Card card : studyDao.findNewCards()) {
            newCardIds.add(card.id);
        }
        assertEquals(2, newCardIds.size());
        assertTrue(newCardIds.contains(neverStudied.id));
        assertTrue(newCardIds.contains(suspendedNeverStudied.id));
        assertFalse(newCardIds.contains(studiedCard.id));

        // the selectable due/new list still excludes the suspended card
        List<Long> selectableIds = new ArrayList<>();
        for (Card card : studyDao.findDueAndNewCards(now)) {
            selectableIds.add(card.id);
        }
        assertTrue(selectableIds.contains(neverStudied.id));
        assertFalse(selectableIds.contains(suspendedNeverStudied.id));

        // unsuspending the lazily created row (due still NULL) makes the
        // card selectable again, still classified new
        insertState(suspendedNeverStudied, null, false);
        selectableIds.clear();
        for (Card card : studyDao.findDueAndNewCards(now)) {
            selectableIds.add(card.id);
        }
        assertTrue(selectableIds.contains(suspendedNeverStudied.id));
        List<Long> newCardIdsAfterUnsuspend = new ArrayList<>();
        for (Card card : studyDao.findNewCardsByDeckIds(
                Collections.singletonList(deck.id))) {
            newCardIdsAfterUnsuspend.add(card.id);
        }
        assertTrue(newCardIdsAfterUnsuspend.contains(suspendedNeverStudied.id));
    }

    @Test
    public void findNewCardsByDeckIds_returnsOnlyRequestedDecks() {
        Deck deckA = buildDeck("Deck A");
        Deck deckB = buildDeck("Deck B");
        deckDao.insertDeck(deckA);
        deckDao.insertDeck(deckB);
        Card cardA = buildCard(deckA.id, 0);
        Card cardB = buildCard(deckB.id, 1);
        cardDao.insertCard(cardA);
        cardDao.insertCard(cardB);

        List<Card> result = studyDao.findNewCardsByDeckIds(
                Collections.singletonList(deckA.id));
        assertEquals(1, result.size());
        assertEquals(cardA.id, result.get(0).id);
    }

    private Deck buildDeck(String name) {
        Deck deck = new Deck();
        deck.name = name;
        return deck;
    }

    private Card buildCard(Long deckId, int i) {
        Card card = new Card();
        card.deckId = deckId;
        card.question = "q" + i;
        card.answer = "a" + i;
        return card;
    }
}
