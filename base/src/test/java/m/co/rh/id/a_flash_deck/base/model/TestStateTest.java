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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Arrays;
import java.util.Date;

import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.CardReviewState;
import m.co.rh.id.a_flash_deck.base.util.ReviewScheduler;
import m.co.rh.id.a_flash_deck.base.util.TestMode;

public class TestStateTest {

    private static final long BASE_TIME_MS = 1_700_000_000_000L;

    private static Card newCard(long id) {
        Card card = new Card();
        card.id = id;
        card.question = "Question " + id;
        card.answer = "Answer " + id;
        return card;
    }

    private static TestState newTestState(Card... cards) {
        return new TestState(Arrays.asList(cards), 1L);
    }

    @Test
    public void recordAnswer_incrementsGradeCountsAndAccumulatesElapsed() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        testState.recordAnswer(ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        testState.recordAnswer(ReviewScheduler.GRADE_EASY, BASE_TIME_MS + 9000);
        int[] gradeCounts = testState.getGradeCounts();
        assertEquals(1, gradeCounts[ReviewScheduler.GRADE_GOOD]);
        assertEquals(1, gradeCounts[ReviewScheduler.GRADE_EASY]);
        assertEquals(0, gradeCounts[ReviewScheduler.GRADE_AGAIN]);
        assertEquals(2, testState.getTotalAnswers());
        assertEquals(9000, testState.getElapsedMs());
    }

    @Test
    public void recordAnswer_unknownGrade_doesNotThrowAndDoesNotCount() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        testState.recordAnswer(99, BASE_TIME_MS + 1000);
        assertEquals(0, testState.getTotalAnswers());
        assertEquals(1000, testState.getElapsedMs());
    }

    @Test
    public void recordAnswer_withReveal_splitsBeforeAndAfterReveal() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        testState.markAnswerRevealed(BASE_TIME_MS + 2000);
        TestState.AnswerTiming timing = testState.recordAnswer(
                ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        assertEquals(2000, timing.beforeRevealMs);
        assertEquals(3000, timing.afterRevealMs);
        assertEquals(5000, testState.getElapsedMs());
    }

    @Test
    public void recordAnswer_withoutReveal_countsFullDeltaAsBeforeReveal() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        TestState.AnswerTiming timing = testState.recordAnswer(
                ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 4000);
        assertEquals(4000, timing.beforeRevealMs);
        assertEquals(0, timing.afterRevealMs);
    }

    @Test
    public void onCardShown_resetsAnswerRevealed() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.onSessionStarted(BASE_TIME_MS);
        testState.markAnswerRevealed(BASE_TIME_MS + 1000);
        testState.onCardShown(BASE_TIME_MS + 2000);
        TestState.AnswerTiming timing = testState.recordAnswer(
                ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        assertEquals(3000, timing.beforeRevealMs);
        assertEquals(0, timing.afterRevealMs);
    }

    @Test
    public void getGradeCounts_returnsClone() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        testState.recordAnswer(ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 1000);
        int[] gradeCounts = testState.getGradeCounts();
        gradeCounts[ReviewScheduler.GRADE_GOOD] = 99;
        assertEquals(1, testState.getGradeCounts()[ReviewScheduler.GRADE_GOOD]);
    }

    @Test
    public void requeueCurrentCard_appendsSameInstanceAndIncrementsTotal() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.requeueCurrentCard();
        assertEquals(3, testState.getTotalCards());
        assertSame(card1, testState.currentCard());
        testState.nextCard();
        assertSame(card2, testState.currentCard());
        testState.nextCard();
        assertSame(card1, testState.currentCard());
    }

    @Test
    public void serialization_roundTrip_preservesState() throws Exception {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.onSessionStarted(BASE_TIME_MS);
        testState.recordAnswer(ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        testState.requeueCurrentCard();
        testState.nextCard();

        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (ObjectOutputStream objectOutputStream = new ObjectOutputStream(byteArrayOutputStream)) {
            objectOutputStream.writeObject(testState);
        }
        TestState deserialized;
        try (ObjectInputStream objectInputStream = new ObjectInputStream(
                new ByteArrayInputStream(byteArrayOutputStream.toByteArray()))) {
            deserialized = (TestState) objectInputStream.readObject();
        }

        assertEquals(1L, deserialized.getTestId());
        assertEquals(1, deserialized.getCurrentCardIndex());
        assertEquals(3, deserialized.getTotalCards());
        assertEquals(1, deserialized.getGradeCounts()[ReviewScheduler.GRADE_GOOD]);
        assertEquals(1, deserialized.getTotalAnswers());
        assertEquals(5000, deserialized.getElapsedMs());
    }

    @Test
    public void mcqDefaults_afterConstruction() {
        TestState testState = newTestState(newCard(1));
        assertEquals(TestMode.SELF_GRADE, testState.getTestMode());
        assertNull(testState.getMcqOptions(1L));
        assertNull(testState.consumePendingExclusions(1L));
    }

    @Test
    public void setTestMode_normalizesUnknownValues() {
        TestState testState = newTestState(newCard(1));
        testState.setTestMode(TestMode.MULTIPLE_CHOICE);
        assertEquals(TestMode.MULTIPLE_CHOICE, testState.getTestMode());
        testState.setTestMode(99);
        assertEquals(TestMode.SELF_GRADE, testState.getTestMode());
    }

    @Test
    public void mcqState_roundTripsThroughSerialization() throws Exception {
        TestState testState = newTestState(newCard(1), newCard(2), newCard(3), newCard(4));
        testState.setTestMode(TestMode.MULTIPLE_CHOICE);
        McqOptions options = new McqOptions(
                Arrays.asList("Correct", "D2", "D3", "D4"), 0,
                Arrays.asList(2L, 3L, 4L));
        testState.putMcqOptions(1L, options);
        testState.stashPendingExclusions(1L, Arrays.asList(2L, 3L, 4L));

        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (ObjectOutputStream objectOutputStream = new ObjectOutputStream(byteArrayOutputStream)) {
            objectOutputStream.writeObject(testState);
        }
        TestState deserialized;
        try (ObjectInputStream objectInputStream = new ObjectInputStream(
                new ByteArrayInputStream(byteArrayOutputStream.toByteArray()))) {
            deserialized = (TestState) objectInputStream.readObject();
        }

        assertEquals(TestMode.MULTIPLE_CHOICE, deserialized.getTestMode());
        McqOptions deserializedOptions = deserialized.getMcqOptions(1L);
        assertNotNull(deserializedOptions);
        assertEquals(options.getOptionTexts(), deserializedOptions.getOptionTexts());
        assertEquals(options.getCorrectIndex(), deserializedOptions.getCorrectIndex());
        assertEquals(options.getDistractorCardIds(), deserializedOptions.getDistractorCardIds());
        assertEquals(Arrays.asList(2L, 3L, 4L),
                deserialized.consumePendingExclusions(1L));
        assertNull(deserialized.consumePendingExclusions(1L));
    }

    @Test
    public void consumePendingExclusions_returnsStashedIdsOnceThenNull() {
        TestState testState = newTestState(newCard(1));
        assertNull(testState.consumePendingExclusions(1L));
        testState.stashPendingExclusions(1L, Arrays.asList(2L, 3L));
        assertEquals(Arrays.asList(2L, 3L), testState.consumePendingExclusions(1L));
        assertNull(testState.consumePendingExclusions(1L));
        // stashing again after consumption works independently
        testState.stashPendingExclusions(1L, Arrays.asList(4L));
        assertEquals(Arrays.asList(4L), testState.consumePendingExclusions(1L));
    }

    @Test
    public void peekPendingExclusions_readsWithoutRemoving() {
        TestState testState = newTestState(newCard(1));
        assertNull(testState.peekPendingExclusions(1L));
        testState.stashPendingExclusions(1L, Arrays.asList(2L, 3L));
        // peeking is non-destructive: repeated peeks are stable
        assertEquals(Arrays.asList(2L, 3L), testState.peekPendingExclusions(1L));
        assertEquals(Arrays.asList(2L, 3L), testState.peekPendingExclusions(1L));
        // consume still removes the entry exactly once afterwards
        assertEquals(Arrays.asList(2L, 3L), testState.consumePendingExclusions(1L));
        assertNull(testState.peekPendingExclusions(1L));
        assertNull(testState.consumePendingExclusions(1L));
    }

    @Test
    public void removeMcqOptions_dropsStoredOptions() {
        TestState testState = newTestState(newCard(1));
        testState.putMcqOptions(1L, new McqOptions(
                Arrays.asList("Correct", "D2", "D3"), 0, Arrays.asList(2L, 3L)));
        assertNotNull(testState.getMcqOptions(1L));
        testState.removeMcqOptions(1L);
        assertNull(testState.getMcqOptions(1L));
    }

    private static TestState.AnswerTiming newTiming(long beforeRevealMs, long afterRevealMs) {
        return new TestState.AnswerTiming(beforeRevealMs, afterRevealMs);
    }

    private static ReviewStateSnapshot newSnapshot() {
        CardReviewState reviewState = new CardReviewState();
        reviewState.cardId = 7L;
        reviewState.dueDateTime = new Date(BASE_TIME_MS + 86_400_000L);
        reviewState.intervalDays = 3.5;
        reviewState.easeFactor = 2.5;
        reviewState.repetitions = 2;
        reviewState.lapses = 1;
        reviewState.lastReviewDateTime = new Date(BASE_TIME_MS);
        reviewState.suspended = true;
        reviewState.stability = 4.2;
        reviewState.difficulty = 5.1;
        return ReviewStateSnapshot.of(reviewState);
    }

    @Test
    public void gradedAppearances_defaultToEmpty() {
        TestState testState = newTestState(newCard(1), newCard(2));
        // mirrors the MCQ defaults test: a fresh state has no graded
        // appearances at all
        assertFalse(testState.isAppearanceGraded(0));
        assertFalse(testState.isAppearanceGraded(1));
        assertNull(testState.getGradedAppearance(0));
    }

    @Test
    public void gradedAppearances_mapStaysUsableAfterRoundTripWithoutEntries()
            throws Exception {
        // a state serialized without any graded appearance must still come
        // back with a usable (non-null, queryable) map — mirrors how the
        // MCQ defaults keep working across serialization
        TestState testState = newTestState(newCard(1), newCard(2));

        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (ObjectOutputStream objectOutputStream = new ObjectOutputStream(byteArrayOutputStream)) {
            objectOutputStream.writeObject(testState);
        }
        TestState deserialized;
        try (ObjectInputStream objectInputStream = new ObjectInputStream(
                new ByteArrayInputStream(byteArrayOutputStream.toByteArray()))) {
            deserialized = (TestState) objectInputStream.readObject();
        }

        assertFalse(deserialized.isAppearanceGraded(0));
        assertNull(deserialized.getGradedAppearance(1));
        // the map must stay writable after the round trip
        deserialized.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_GOOD, newTiming(1000, 1000), -1,
                new GradeUndo(1L, true, null)));
        assertTrue(deserialized.isAppearanceGraded(0));
    }

    @Test
    public void gradedAppearances_roundTripThroughSerialization() throws Exception {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.onSessionStarted(BASE_TIME_MS);
        TestState.AnswerTiming timing =
                testState.recordAnswer(ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        ReviewStateSnapshot snapshot = newSnapshot();
        GradeUndo undo = new GradeUndo(42L, false, snapshot);
        testState.putGradedAppearance(new TestState.GradedAppearance(
                0, ReviewScheduler.GRADE_GOOD, timing, -1, undo));

        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (ObjectOutputStream objectOutputStream = new ObjectOutputStream(byteArrayOutputStream)) {
            objectOutputStream.writeObject(testState);
        }
        TestState deserialized;
        try (ObjectInputStream objectInputStream = new ObjectInputStream(
                new ByteArrayInputStream(byteArrayOutputStream.toByteArray()))) {
            deserialized = (TestState) objectInputStream.readObject();
        }

        // the graded appearance map itself survives with its entry
        assertTrue(deserialized.isAppearanceGraded(0));
        assertFalse(deserialized.isAppearanceGraded(1));
        TestState.GradedAppearance deserializedAppearance = deserialized.getGradedAppearance(0);
        assertNotNull(deserializedAppearance);
        assertEquals(0, deserializedAppearance.position);
        assertEquals(ReviewScheduler.GRADE_GOOD, deserializedAppearance.grade);
        assertEquals(timing.beforeRevealMs, deserializedAppearance.timing.beforeRevealMs);
        assertEquals(timing.afterRevealMs, deserializedAppearance.timing.afterRevealMs);
        assertEquals(-1, deserializedAppearance.requeuedPosition);
        // nested undo payload incl. the review state snapshot survives too
        GradeUndo deserializedUndo = deserializedAppearance.undo;
        assertNotNull(deserializedUndo);
        assertEquals(42L, deserializedUndo.reviewLogId);
        assertFalse(deserializedUndo.reviewStateRowIsNew);
        assertNotNull(deserializedUndo.previousState);
        // restoring the deserialized snapshot reproduces the original row
        CardReviewState restored = new CardReviewState();
        deserializedUndo.previousState.restoreInto(restored);
        assertEquals(7L, restored.cardId.longValue());
        assertEquals(new Date(BASE_TIME_MS + 86_400_000L), restored.dueDateTime);
        assertEquals(3.5, restored.intervalDays, 0.0);
        assertEquals(2.5, restored.easeFactor, 0.0);
        assertEquals(2, restored.repetitions);
        assertEquals(1, restored.lapses);
        assertEquals(new Date(BASE_TIME_MS), restored.lastReviewDateTime);
        assertTrue(restored.suspended);
        assertEquals(4.2, restored.stability, 0.0);
        assertEquals(5.1, restored.difficulty, 0.0);
    }

    @Test
    public void unrecordAnswer_revertsCountsAndElapsed() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        TestState.AnswerTiming timing = testState.recordAnswer(
                ReviewScheduler.GRADE_GOOD, BASE_TIME_MS + 5000);
        assertEquals(1, testState.getTotalAnswers());
        assertEquals(5000, testState.getElapsedMs());
        testState.unrecordAnswer(ReviewScheduler.GRADE_GOOD, timing);
        assertEquals(0, testState.getTotalAnswers());
        assertEquals(0, testState.getGradeCounts()[ReviewScheduler.GRADE_GOOD]);
        assertEquals(0, testState.getElapsedMs());
    }

    @Test
    public void unrecordAnswer_outOfRangeGrade_onlyRevertsElapsed() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        // an out-of-range grade never counted on record, so unrecord must
        // keep the counts untouched while still reverting the elapsed time
        TestState.AnswerTiming timing = testState.recordAnswer(99, BASE_TIME_MS + 2000);
        assertEquals(0, testState.getTotalAnswers());
        testState.unrecordAnswer(99, timing);
        assertEquals(0, testState.getTotalAnswers());
        assertEquals(0, testState.getElapsedMs());
    }

    @Test
    public void unrecordAnswer_clampsAtZero() {
        TestState testState = newTestState(newCard(1));
        testState.onSessionStarted(BASE_TIME_MS);
        // unrecording without a prior record must never drive the counters
        // negative
        testState.unrecordAnswer(ReviewScheduler.GRADE_GOOD,
                newTiming(60000, 30000));
        assertEquals(0, testState.getTotalAnswers());
        assertEquals(0, testState.getGradeCounts()[ReviewScheduler.GRADE_GOOD]);
        assertEquals(0, testState.getElapsedMs());
    }

    @Test
    public void removeRequeuedDuplicate_removesUngradedDuplicateAboveCurrentIndex() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.onSessionStarted(BASE_TIME_MS);
        // grade card1 AGAIN: appearance at position 0, duplicate at 2
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_AGAIN, newTiming(1000, 1000), 2,
                new GradeUndo(1L, true, null)));
        testState.requeueCurrentCard();
        assertEquals(3, testState.getTotalCards());
        assertTrue(testState.removeRequeuedDuplicate(2));
        assertEquals(2, testState.getTotalCards());
        // the appearance below the removed position is untouched
        assertTrue(testState.isAppearanceGraded(0));
        assertEquals(2, testState.getGradedAppearance(0).requeuedPosition);
        assertFalse(testState.isAppearanceGraded(2));
    }

    @Test
    public void removeRequeuedDuplicate_shiftsGradedAppearancesAboveDown() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        Card card3 = newCard(3);
        TestState testState = newTestState(card1, card2, card3);
        // two graded appearances above the position to remove; removing
        // position 1 shifts the appearance at position 2 down with the list
        TestState.GradedAppearance above = new TestState.GradedAppearance(2,
                ReviewScheduler.GRADE_EASY, newTiming(1000, 1000), -1,
                new GradeUndo(3L, true, null));
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_GOOD, newTiming(1000, 1000), -1,
                new GradeUndo(1L, true, null)));
        testState.putGradedAppearance(above);
        assertTrue(testState.removeRequeuedDuplicate(1));
        assertEquals(2, testState.getTotalCards());
        assertFalse(testState.isAppearanceGraded(2));
        TestState.GradedAppearance shifted = testState.getGradedAppearance(1);
        assertNotNull(shifted);
        assertEquals(ReviewScheduler.GRADE_EASY, shifted.grade);
        // the shifted appearance's position field keeps matching its key
        assertEquals(1, shifted.position);
        assertTrue(testState.isAppearanceGraded(0));
    }

    @Test
    public void removeRequeuedDuplicate_noOpWhenTargetGraded() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.requeueCurrentCard();
        // the duplicate at position 2 was graded meanwhile, it must be kept
        testState.putGradedAppearance(new TestState.GradedAppearance(2,
                ReviewScheduler.GRADE_GOOD, newTiming(1000, 1000), -1,
                new GradeUndo(2L, true, null)));
        assertFalse(testState.removeRequeuedDuplicate(2));
        assertEquals(3, testState.getTotalCards());
        assertTrue(testState.isAppearanceGraded(2));
    }

    @Test
    public void removeRequeuedDuplicate_noOpWhenTargetAtOrBelowCurrentIndexOrOutOfRange() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        testState.nextCard();
        assertEquals(1, testState.getCurrentCardIndex());
        assertFalse(testState.removeRequeuedDuplicate(1));
        assertFalse(testState.removeRequeuedDuplicate(0));
        assertFalse(testState.removeRequeuedDuplicate(2));
        assertEquals(2, testState.getTotalCards());
    }

    @Test
    public void isAppearanceGraded_falseForOutOfRangePositions() {
        TestState testState = newTestState(newCard(1), newCard(2));
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_GOOD, newTiming(1000, 1000), -1,
                new GradeUndo(1L, true, null)));
        assertFalse(testState.isAppearanceGraded(-1));
        assertFalse(testState.isAppearanceGraded(2));
    }

    @Test
    public void requeuedCard_secondAppearanceGradedIndependently() {
        Card card1 = newCard(1);
        Card card2 = newCard(2);
        TestState testState = newTestState(card1, card2);
        // first appearance of card1 graded AGAIN at position 0, requeued
        // duplicate at position 2
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_AGAIN, newTiming(1000, 500), 2,
                new GradeUndo(1L, true, null)));
        testState.requeueCurrentCard();
        testState.nextCard();
        testState.nextCard();
        assertSame(card1, testState.currentCard());
        // the second appearance of the SAME card is a position of its own
        // and is graded independently of the first appearance
        testState.putGradedAppearance(new TestState.GradedAppearance(2,
                ReviewScheduler.GRADE_GOOD, newTiming(800, 200), -1,
                new GradeUndo(2L, false, newSnapshot())));
        assertTrue(testState.isAppearanceGraded(0));
        assertTrue(testState.isAppearanceGraded(2));
        assertEquals(ReviewScheduler.GRADE_AGAIN,
                testState.getGradedAppearance(0).grade);
        assertEquals(ReviewScheduler.GRADE_GOOD,
                testState.getGradedAppearance(2).grade);
        // note: AGAIN -> AGAIN on the same position keeps the existing
        // requeue instead of appending a second duplicate — that rule lives
        // in TestStateModifier.applyRegrade, so a replacement at the same
        // position (putGradedAppearance) never stacks duplicates
    }

    @Test
    public void putGradedAppearance_replacesEntryAtSamePosition() throws Exception {
        TestState testState = newTestState(newCard(1), newCard(2));
        // AGAIN -> AGAIN regrade of position 0 replaces the tracked
        // appearance in place, keeping the original requeue position
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_AGAIN, newTiming(1000, 500), 2,
                new GradeUndo(1L, true, null)));
        testState.putGradedAppearance(new TestState.GradedAppearance(0,
                ReviewScheduler.GRADE_AGAIN, newTiming(1200, 300), 2,
                new GradeUndo(9L, true, null)));
        TestState.GradedAppearance replaced = testState.getGradedAppearance(0);
        assertEquals(ReviewScheduler.GRADE_AGAIN, replaced.grade);
        assertEquals(2, replaced.requeuedPosition);
        assertEquals(9L, replaced.undo.reviewLogId);
        assertEquals(1200, replaced.timing.beforeRevealMs);
        assertEquals(300, replaced.timing.afterRevealMs);
    }
}
