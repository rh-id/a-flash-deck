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

package m.co.rh.id.a_flash_deck.base.repository;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.dao.CardReviewStateDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.dao.ReviewLogDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.CardReviewState;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.model.GradeUndo;
import m.co.rh.id.a_flash_deck.base.model.ReviewScheduler;
import m.co.rh.id.a_flash_deck.base.room.AppDatabase;
import m.co.rh.id.aprovider.Provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies {@link StudyRepository#undoGrade(long, GradeUndo)} end to end on
 * a real (in-memory) Room database: the latest-grade guard, the review-log
 * row deletion and both review-state undo branches (snapshot restore and
 * lazily-created-row deletion with suspend preservation).
 */
@RunWith(AndroidJUnit4.class)
public class StudyRepositoryUndoGradeTest {

    private AppDatabase db;
    private StudyRepository studyRepository;
    private DeckDao deckDao;
    private CardDao cardDao;
    private CardReviewStateDao reviewStateDao;
    private ReviewLogDao reviewLogDao;
    private ExecutorService executorService;

    private Deck deck;
    private Card card;

    @Before
    public void createDb() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .build();
        deckDao = db.deckDao();
        cardDao = db.cardDao();
        reviewStateDao = db.cardReviewStateDao();
        reviewLogDao = db.reviewLogDao();
        // StudyRepository reads the scheduler settings through
        // AppSharedPreferences, which persists via a Provider-resolved
        // ExecutorService/Handler — a minimal module registering exactly
        // those two is enough here (SM-2 defaults, no UI involved)
        executorService = Executors.newSingleThreadExecutor();
        Provider provider = Provider.createProvider(context, (providerRegistry, p) -> {
            providerRegistry.register(ExecutorService.class, () -> executorService);
            providerRegistry.register(Handler.class, () -> new Handler(Looper.getMainLooper()));
        });
        studyRepository = new StudyRepository(db, db.studyDao(), db.cardReviewStateDao(),
                db.reviewLogDao(), new AppSharedPreferences(provider));

        deck = buildDeck("Deck A");
        deckDao.insertDeck(deck);
        card = buildCard(deck.id, 0);
        cardDao.insertCard(card);
    }

    @After
    public void closeDb() {
        db.close();
        executorService.shutdownNow();
    }

    @Test
    public void undoGrade_restoresSnapshotAndRemovesReviewLog() {
        // pre-existing review state, so the grade captures a real snapshot
        // instead of taking the reviewStateRowIsNew branch
        Date previousReview = new Date(System.currentTimeMillis() - 86_400_000L);
        CardReviewState before = new CardReviewState();
        before.cardId = card.id;
        before.intervalDays = 3;
        before.easeFactor = 2.5;
        before.repetitions = 1;
        before.lapses = 0;
        before.lastReviewDateTime = previousReview;
        before.dueDateTime = new Date(previousReview.getTime() + 3 * 86_400_000L);
        reviewStateDao.insertReviewState(before);

        Date now = new Date();
        GradeUndo gradeUndo = studyRepository.applyGrade(card.id, deck.id,
                ReviewScheduler.GRADE_GOOD, now, 100, 200, false);
        assertEquals(1, reviewLogDao.countAll());
        CardReviewState afterGrade = reviewStateDao.findByCardId(card.id);
        // the grade advanced the state
        assertEquals(2, afterGrade.repetitions);

        assertTrue(studyRepository.undoGrade(card.id, gradeUndo));

        // the review_log row the grade appended is gone
        assertEquals(0, reviewLogDao.countAll());
        // the review state rolled back to the pre-grade snapshot
        CardReviewState restored = reviewStateDao.findByCardId(card.id);
        assertNotNull(restored);
        assertEquals(before.intervalDays, restored.intervalDays, 0);
        assertEquals(before.easeFactor, restored.easeFactor, 0);
        assertEquals(before.repetitions, restored.repetitions);
        assertEquals(before.lapses, restored.lapses);
        assertEquals(before.dueDateTime, restored.dueDateTime);
        assertEquals(before.lastReviewDateTime, restored.lastReviewDateTime);
    }

    @Test
    public void undoGrade_rejectsStaleUndoWhenNewerGradeExists() {
        Date firstReview = new Date(System.currentTimeMillis() - 60_000L);
        GradeUndo firstUndo = studyRepository.applyGrade(card.id, deck.id,
                ReviewScheduler.GRADE_GOOD, firstReview, 0, 0, false);
        Date secondReview = new Date();
        studyRepository.applyGrade(card.id, deck.id,
                ReviewScheduler.GRADE_EASY, secondReview, 0, 0, false);
        assertEquals(2, reviewLogDao.countAll());
        CardReviewState afterSecondGrade = reviewStateDao.findByCardId(card.id);

        // undo with the FIRST grade's payload: a newer grade exists, the
        // undo must be rejected without touching anything
        assertFalse(studyRepository.undoGrade(card.id, firstUndo));

        assertEquals(2, reviewLogDao.countAll());
        CardReviewState unchanged = reviewStateDao.findByCardId(card.id);
        assertEquals(afterSecondGrade.intervalDays, unchanged.intervalDays, 0);
        assertEquals(afterSecondGrade.easeFactor, unchanged.easeFactor, 0);
        assertEquals(afterSecondGrade.repetitions, unchanged.repetitions);
        assertEquals(afterSecondGrade.dueDateTime, unchanged.dueDateTime);
        assertEquals(afterSecondGrade.lastReviewDateTime, unchanged.lastReviewDateTime);
    }

    @Test
    public void undoGrade_rejectsWhenCardHasNoReviewLog() {
        GradeUndo staleUndo = new GradeUndo(123, false, null);
        assertFalse(studyRepository.undoGrade(card.id, staleUndo));
        assertEquals(0, reviewLogDao.countAll());
        assertNull(reviewStateDao.findByCardId(card.id));
    }

    @Test
    public void undoGrade_deletesRowCreatedByGrade() {
        // brand-new card: no review-state row before the grade, the grade
        // lazily creates it
        GradeUndo gradeUndo = studyRepository.applyGrade(card.id, deck.id,
                ReviewScheduler.GRADE_GOOD, new Date(), 0, 0, false);
        assertNotNull(reviewStateDao.findByCardId(card.id));

        assertTrue(studyRepository.undoGrade(card.id, gradeUndo));

        assertEquals(0, reviewLogDao.countAll());
        // the grade created the row, so the undo deletes it: the card is
        // new/never-studied again
        assertNull(reviewStateDao.findByCardId(card.id));
    }

    @Test
    public void undoGrade_keepsSuspendThatHappenedAfterGrade() {
        // grade a brand-new card (creates its review-state row), then
        // suspend it before the undo
        GradeUndo gradeUndo = studyRepository.applyGrade(card.id, deck.id,
                ReviewScheduler.GRADE_GOOD, new Date(), 0, 0, false);
        studyRepository.suspendCard(card.id, true);
        assertTrue(reviewStateDao.findByCardId(card.id).suspended);

        assertTrue(studyRepository.undoGrade(card.id, gradeUndo));

        assertEquals(0, reviewLogDao.countAll());
        // the row is recreated fresh (the grade had created it) but the
        // suspend that happened between grade and undo is carried into it
        CardReviewState recreated = reviewStateDao.findByCardId(card.id);
        assertNotNull(recreated);
        assertTrue(recreated.suspended);
        // everything else is back to new-card defaults
        assertEquals(0, recreated.repetitions);
        assertEquals(ReviewScheduler.EASE_INIT, recreated.easeFactor, 0);
        assertNull(recreated.dueDateTime);
        assertNull(recreated.lastReviewDateTime);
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
