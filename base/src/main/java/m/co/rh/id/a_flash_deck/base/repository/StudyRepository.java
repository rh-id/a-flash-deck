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

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.dao.CardReviewStateDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.dao.ReviewLogDao;
import m.co.rh.id.a_flash_deck.base.dao.StudyDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.CardReviewState;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.entity.ReviewLog;
import m.co.rh.id.a_flash_deck.base.util.DailyLimitCalculator;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;
import m.co.rh.id.a_flash_deck.base.util.FsrsScheduler;
import m.co.rh.id.a_flash_deck.base.util.FsrsParams;
import m.co.rh.id.a_flash_deck.base.model.GradeUndo;
import m.co.rh.id.a_flash_deck.base.model.LimitedDueCounts;
import m.co.rh.id.a_flash_deck.base.model.LimitedStudySelection;
import m.co.rh.id.a_flash_deck.base.util.ReviewScheduler;
import m.co.rh.id.a_flash_deck.base.model.ReviewStateSnapshot;
import m.co.rh.id.a_flash_deck.base.util.ReviewStatsCalculator;
import m.co.rh.id.a_flash_deck.base.util.SchedulerMode;
import m.co.rh.id.a_flash_deck.base.room.AppDatabase;

/**
 * Repository for study-domain persistence: grade writes, suspend state,
 * due-card selection and count, review-state reads
 */
public class StudyRepository {

    private AppDatabase mAppDatabase;
    private StudyDao mStudyDao;
    private CardReviewStateDao mReviewStateDao;
    private final ReviewLogDao mReviewLogDao;
    private AppSharedPreferences mAppSharedPreferences;

    public StudyRepository(AppDatabase appDatabase, StudyDao studyDao,
                           CardReviewStateDao reviewStateDao,
                           ReviewLogDao reviewLogDao,
                           AppSharedPreferences appSharedPreferences) {
        mAppDatabase = appDatabase;
        mStudyDao = studyDao;
        mReviewStateDao = reviewStateDao;
        mReviewLogDao = reviewLogDao;
        mAppSharedPreferences = appSharedPreferences;
    }

    /**
     * Applies a study grade to the card's review state and schedules the next
     * due date time. Review-state rows are created lazily (on first grade or
     * first suspend), so grading a never-studied card creates its row here.
     * <p>
     * Both schedulers are advanced on every grade (dual-write): FSRS-6 first
     * (it captures the previous last_review_date_time for the elapsed days,
     * updates stability/difficulty and then stamps last_review_date_time),
     * then SM-2-lite (it overwrites due_date_time with the SM-2 due and
     * updates interval_days/ease_factor/repetitions/lapses; its new-card
     * check is unaffected because FSRS only stamps last_review_date_time).
     * Afterwards, when FSRS is the active mode, due_date_time is overridden
     * with the FSRS due date; in SM-2 mode the SM-2 due date stays.
     * Also appends a ReviewLog entry (including the answer timing split and
     * the reversed flag) so the statistics page can report daily
     * review counts, streak and retention.
     * The find-or-create-and-schedule runs in a transaction so a concurrent
     * suspend cannot interleave between the read and the upsert.
     *
     * @return the undo payload of the applied grade; its
     * reviewStateRowIsNew is true when the card had no review state row
     * before this grade (the snapshot is then null since there was nothing
     * to capture). Carry it in the test state so a later regrade of the
     * same card appearance can replace this grade atomically via
     * {@link #regrade}
     */
    public GradeUndo applyGrade(long cardId, long deckId, int grade, Date now,
                                long timeBeforeRevealMs, long timeAfterRevealMs,
                                boolean reversed) {
        return mAppDatabase.runInTransaction(() ->
                applyGradeInTransaction(cardId, deckId, grade, now,
                        timeBeforeRevealMs, timeAfterRevealMs, reversed));
    }

    /**
     * Replaces a previously applied grade atomically: undoes the previous
     * grade (deletes its review log row and restores the review state it
     * was built on) and then schedules the new grade, all inside ONE Room
     * transaction so the review state, the review log and the schedulers
     * can never observe a half-applied undo.
     * <p>
     * Undo rules: when the previous grade created the card's review state
     * row (reviewStateRowIsNew), the row is deleted so the regrade treats
     * the card as new again (a suspend read on that row before the delete
     * is carried into the recreated row); otherwise the pre-grade snapshot
     * is restored onto the current row. Either way a suspend that happened
     * between the grade and this regrade is kept, while the scheduling
     * state itself rolls back (FSRS stability and difficulty are not
     * re-derivable, hence the snapshot).
     * The new grade then runs the exact same apply sequence as
     * {@link #applyGrade} and its fresh undo payload is returned, so grades
     * can be replaced repeatedly (e.g. regrading the same card appearance
     * several times after navigating back).
     *
     * @param previous the undo payload of the grade to replace, as returned
     * by the applyGrade/regrade call that recorded it
     * @return the undo payload of the newly applied grade
     */
    public GradeUndo regrade(long cardId, long deckId, int grade, Date now,
                             long timeBeforeRevealMs, long timeAfterRevealMs,
                             boolean reversed, GradeUndo previous) {
        return mAppDatabase.runInTransaction(() -> {
            undoPreviousGrade(cardId, previous);
            return applyGradeInTransaction(cardId, deckId, grade, now,
                    timeBeforeRevealMs, timeAfterRevealMs, reversed);
        });
    }

    /**
     * Undoes a previously applied grade from outside the test flow (e.g.
     * the Undo action on the notification-shade answer-reveal follow-up),
     * guarded so only the card's LATEST grade can be undone. The undo is
     * rejected (returns false without touching anything) when the card's
     * latest review log entry is not the one the given undo payload points
     * at — i.e. a newer grade exists (the user regraded the card in-app
     * meanwhile) or the card has no review log at all.
     * <p>
     * The guard deliberately runs INSIDE the same Room transaction as the
     * undo: in-app grading does not take the notification handler's lock,
     * so Room's transaction (single write connection) is the only
     * serialization between a concurrent in-app grade and this undo — a
     * guard outside the transaction would be a check-then-act race that
     * could delete a review_log row appended after the guard read and then
     * roll the review state back over it, silently corrupting history.
     * <p>
     * The undo itself follows the {@link #regrade} rules: the grade's
     * review_log row is deleted and the review state rolls back to its
     * pre-grade snapshot (or, when the grade created the lazily created
     * row, the row is deleted — a suspend that happened after the grade is
     * kept by carrying it into the recreated fresh row).
     *
     * @param cardId   the graded card
     * @param previous the undo payload captured when the grade was applied,
     *                 as returned by {@link #applyGrade}
     * @return true when the grade was undone, false when it was no longer
     * the card's latest grade (nothing is modified then)
     */
    public boolean undoGrade(long cardId, GradeUndo previous) {
        return mAppDatabase.runInTransaction(() -> {
            ReviewLog latestLog = mReviewLogDao.findLatestReviewLogByCardId(cardId);
            if (latestLog == null || latestLog.id == null
                    || latestLog.id != previous.reviewLogId) {
                return false;
            }
            undoPreviousGrade(cardId, previous);
            return true;
        });
    }

    /**
     * Undoes a previous grade in place (must run inside a transaction):
     * deletes the review log row the grade appended and rolls the review
     * state row back to its pre-grade snapshot, preserving the suspended
     * flag currently persisted (see {@link #regrade})
     */
    private void undoPreviousGrade(long cardId, GradeUndo previous) {
        // Linear-undo limitation (accepted, inherent to the position-based
        // design): regrading an EARLIER appearance of a card discards the
        // scheduler effect of any LATER grade of the same card (e.g. a
        // graded AGAIN duplicate) — in both branches the review state rolls
        // back to before the regraded grade. That later grade's review_log
        // row survives, so the log and the review state can diverge for
        // such a card.
        mReviewLogDao.deleteById(previous.reviewLogId);
        if (previous.reviewStateRowIsNew) {
            // the previous grade created the row, remove whatever exists so
            // the regrade starts from a clean new-card state
            CardReviewState row = mReviewStateDao.findByCardId(cardId);
            mReviewStateDao.deleteByCardId(cardId);
            // keep a suspend that happened between grade and regrade: the
            // row goes away with the undo, but the flag is carried into the
            // recreated (otherwise fresh) row, so the grade-apply below
            // finds it again and stays consistent for future regrades
            if (row != null && row.suspended) {
                CardReviewState recreatedRow = ReviewScheduler.newCardReviewState(cardId);
                recreatedRow.suspended = true;
                mReviewStateDao.insertReviewState(recreatedRow);
            }
        } else if (previous.previousState != null) {
            CardReviewState row = mReviewStateDao.findByCardId(cardId);
            if (row != null) {
                // keep the suspend that is currently persisted, not the one
                // from the snapshot: a suspend between grade and regrade
                // must survive the restore
                boolean suspendedBeforeRestore = row.suspended;
                previous.previousState.restoreInto(row);
                row.suspended = suspendedBeforeRestore;
                mReviewStateDao.insertReviewState(row);
            }
            // row already gone (e.g. deck/card deletion): nothing to
            // restore, the grade-apply below recreates a fresh row
        }
    }

    /**
     * The transaction body shared by {@link #applyGrade} and
     * {@link #regrade}: snapshots the current review state (when a row
     * exists), runs the dual scheduler write and appends the review log
     * entry
     */
    private GradeUndo applyGradeInTransaction(long cardId, long deckId, int grade, Date now,
                                              long timeBeforeRevealMs, long timeAfterRevealMs,
                                              boolean reversed) {
        CardReviewState cardReviewState = mReviewStateDao.findByCardId(cardId);
        // capture the pre-grade state BEFORE any scheduler mutates the row,
        // the snapshot is the only way back once stability/difficulty are
        // overwritten
        boolean rowIsNew = cardReviewState == null;
        ReviewStateSnapshot snapshot = rowIsNew ? null : ReviewStateSnapshot.of(cardReviewState);
        if (cardReviewState == null) {
            cardReviewState = ReviewScheduler.newCardReviewState(cardId);
        }
        int schedulerMode = mAppSharedPreferences.getSchedulerMode();
        double desiredRetention = mAppSharedPreferences.getDesiredRetention();
        FsrsScheduler.schedule(cardReviewState, grade, now, desiredRetention);
        ReviewScheduler.schedule(cardReviewState, grade, now);
        if (schedulerMode == SchedulerMode.FSRS) {
            cardReviewState.dueDateTime = FsrsScheduler.computeDueDate(
                    cardReviewState, grade, now, desiredRetention);
        }
        mReviewStateDao.insertReviewState(cardReviewState);
        ReviewLog reviewLog = new ReviewLog();
        reviewLog.cardId = cardId;
        reviewLog.deckId = deckId;
        reviewLog.grade = grade;
        reviewLog.createdDateTime = new Date(now.getTime());
        reviewLog.timeBeforeRevealMs = timeBeforeRevealMs;
        reviewLog.timeAfterRevealMs = timeAfterRevealMs;
        reviewLog.reversed = reversed;
        long reviewLogId = mReviewLogDao.insertReviewLog(reviewLog);
        return new GradeUndo(reviewLogId, rowIsNew, snapshot);
    }

    /**
     * One-shot background recompute of the due date time of every reviewed
     * card, to run after the scheduler mode or the FSRS desired retention
     * changed. The stored scheduler states are not touched (they are kept
     * up to date by the dual-write in {@link #applyGrade}):
     * SM-2 mode: due = last_review + min(interval_days, 365) days.
     * FSRS mode: due = last_review + FsrsScheduler.intervalDays(
     * stability, desiredRetention) days; rows without FSRS state yet
     * (stability &lt;= 0) use max(interval_days, 0.5) as stability for this
     * computation only (the real seeding happens on the next grade); rows
     * whose latest review log grade is AGAIN stay due in 10 minutes.
     * Serialized against concurrent grades because both run inside Room
     * transactions (single write connection).
     *
     * @return a background Single that emits the number of recomputed rows
     */
    public Single<Integer> rescheduleAllForSchedulerChange() {
        return Single.fromCallable(() -> {
            int schedulerMode = mAppSharedPreferences.getSchedulerMode();
            double desiredRetention = mAppSharedPreferences.getDesiredRetention();
            return mAppDatabase.runInTransaction(() -> {
                List<CardReviewState> reviewStates =
                        mReviewStateDao.findReviewedStates();
                if (reviewStates.isEmpty()) {
                    return 0;
                }
                Map<Long, ReviewLog> latestLogByCardId = new HashMap<>();
                for (ReviewLog reviewLog
                        : mReviewLogDao.findLatestReviewLogs()) {
                    latestLogByCardId.put(reviewLog.cardId, reviewLog);
                }
                for (CardReviewState reviewState : reviewStates) {
                    reviewState.dueDateTime = computeDueDateForSchedulerChange(
                            reviewState, latestLogByCardId.get(reviewState.cardId),
                            schedulerMode, desiredRetention);
                    mReviewStateDao.insertReviewState(reviewState);
                }
                return reviewStates.size();
            });
        }).subscribeOn(Schedulers.io());
    }

    /**
     * Computes the recomputed due date time of one card after a scheduler
     * setting change, based on its last_review_date_time. Does not mutate
     * the given state beyond the returned date.
     */
    private Date computeDueDateForSchedulerChange(CardReviewState reviewState,
                                                  @Nullable ReviewLog latestReviewLog,
                                                  int schedulerMode,
                                                  double desiredRetention) {
        Date lastReviewDateTime = reviewState.lastReviewDateTime;
        if (schedulerMode == SchedulerMode.FSRS) {
            // FSRS: schedule from the last review with the effective
            // stability (rows without FSRS state yet fall back to their
            // SM-2 interval, seeded for this computation only)
            CardReviewState dueComputationState = new CardReviewState();
            dueComputationState.intervalDays = reviewState.intervalDays;
            dueComputationState.stability = reviewState.stability > 0
                    ? reviewState.stability
                    : Math.max(reviewState.intervalDays,
                    FsrsParams.SEED_STABILITY_FLOOR);
            int latestGrade = latestReviewLog != null
                    ? latestReviewLog.grade
                    : ReviewScheduler.GRADE_GOOD;
            return FsrsScheduler.computeDueDate(dueComputationState, latestGrade,
                    lastReviewDateTime, desiredRetention);
        }
        // SM-2: same semantics as ReviewScheduler.dueFromInterval
        double cappedIntervalDays = Math.min(reviewState.intervalDays,
                ReviewScheduler.INTERVAL_CAP_DAYS);
        return new Date(lastReviewDateTime.getTime()
                + Math.round(cappedIntervalDays * ReviewScheduler.ONE_DAY_MS));
    }

    /**
     * Sets the suspended flag of the card's review state.
     * Review-state rows are created lazily (on first grade or first suspend),
     * so suspending a never-studied card creates its row here with
     * dueDateTime still null until the first grade; the study queries treat a
     * null dueDateTime as new/due again after unsuspend.
     * The find-or-create runs in a transaction so a concurrent grade cannot
     * interleave between the read and the upsert.
     */
    public void suspendCard(long cardId, boolean suspend) {
        mAppDatabase.runInTransaction(() -> {
            CardReviewState reviewState = mReviewStateDao.findByCardId(cardId);
            if (reviewState == null) {
                reviewState = ReviewScheduler.newCardReviewState(cardId);
            }
            reviewState.suspended = suspend;
            mReviewStateDao.insertReviewState(reviewState);
        });
    }

    /**
     * Limited counts of due/new cards across all decks, after applying the
     * per-deck daily study limits (deck.newCardsPerDay / deck.maxReviewsPerDay,
     * 0 = unlimited). The count surfaces (home button, widget, shortcut,
     * deck badges) report these numbers; the statistics page keeps the true
     * totals. Computed through the EXACT same trim that
     * {@link #findDueCardsLimited(long)} uses to assemble a session, so a
     * count and a session started at the same moment always agree.
     *
     * @param now the reference "now" used for the selectable queries and
     *            the start-of-day boundary of the done-today counts
     */
    public LimitedDueCounts getLimitedDueCounts(long now) {
        LimitedComputation computation = computeLimitedSelection(null, now);
        LimitedStudySelection selection = computation.selection;
        LimitedDueCounts limitedDueCounts = new LimitedDueCounts();
        limitedDueCounts.totalLimitedCount = selection.totalSelected();
        List<DeckDueCount> deckLimitedCounts = new ArrayList<>();
        Map<Long, Integer> selectedByDeckId = DailyLimitCalculator.countSelectedByDeckId(
                selection.getDueCards());
        Map<Long, Integer> newSelectedByDeckId = DailyLimitCalculator.countSelectedByDeckId(
                selection.getNewCards());
        // merge the due and new per-deck counts into combined rows
        Set<Long> deckIds = new HashSet<>(selectedByDeckId.keySet());
        deckIds.addAll(newSelectedByDeckId.keySet());
        for (Long deckId : deckIds) {
            DeckDueCount deckDueCount = new DeckDueCount();
            deckDueCount.deckId = deckId;
            Integer dueCount = selectedByDeckId.get(deckId);
            Integer newCount = newSelectedByDeckId.get(deckId);
            deckDueCount.count = (dueCount == null ? 0 : dueCount)
                    + (newCount == null ? 0 : newCount);
            deckLimitedCounts.add(deckDueCount);
        }
        limitedDueCounts.deckLimitedCounts = deckLimitedCounts;
        limitedDueCounts.trueNewSelectableCount = selection.getNewCards().size()
                + selection.getHeldBackNewCount();
        limitedDueCounts.remainingNewAllowance = DailyLimitCalculator
                .totalRemainingNewAllowance(computation.decks,
                        computation.introducedToday);
        return limitedDueCounts;
    }

    /**
     * All due/new cards across all decks within the per-deck daily study
     * limits. Cards held back by the limits are reported in the selection
     * (with their exact ids) so the caller can distinguish "nothing due"
     * from "daily limit reached" and offer the held-back cards again.
     *
     * @param now the reference "now" used for the selectable queries and
     *            the start-of-day boundary of the done-today counts
     */
    public LimitedStudySelection findDueCardsLimited(long now) {
        return computeLimitedSelection(null, now).selection;
    }

    /**
     * All due/new cards of the given decks within the per-deck daily study
     * limits, see {@link #findDueCardsLimited(long)}
     */
    public LimitedStudySelection findDueCardsLimitedByDeckIds(List<Long> deckIds, long now) {
        return computeLimitedSelection(deckIds, now).selection;
    }

    /**
     * The ONE shared implementation behind the limited counts and the
     * limited session assembly: fetches the selectable due/new cards, the
     * never-graded cards, the per-deck done-today counts and the decks,
     * then runs a single {@link DailyLimitCalculator#trim} over them.
     * Returns the trimmed selection together with the fetched decks and
     * introduced-today counts so the count path can reuse them instead of
     * re-querying.
     *
     * @param deckIds null = all decks, otherwise restricted to these decks
     */
    private LimitedComputation computeLimitedSelection(@Nullable List<Long> deckIds,
                                                       long now) {
        List<Card> selectableCards;
        List<Card> neverGradedCards;
        if (deckIds == null) {
            selectableCards = mStudyDao.findDueAndNewCards(now);
            neverGradedCards = mStudyDao.findNewCards();
        } else {
            selectableCards = mStudyDao.findDueAndNewCardsByDeckIds(deckIds, now);
            neverGradedCards = mStudyDao.findNewCardsByDeckIds(deckIds);
        }
        // the list-new queries classify suspended never-studied cards as
        // new too; the selectable list already excludes suspended cards, so
        // intersecting by card id yields exactly the selectable new cards
        Set<Long> selectableIds = new HashSet<>();
        for (Card card : selectableCards) {
            selectableIds.add(card.id);
        }
        List<Card> selectableNewCards = new ArrayList<>();
        for (Card card : neverGradedCards) {
            if (selectableIds.contains(card.id)) {
                selectableNewCards.add(card);
            }
        }
        Set<Long> newCardIds = new HashSet<>();
        for (Card card : selectableNewCards) {
            newCardIds.add(card.id);
        }
        List<Card> selectableDueCards = new ArrayList<>();
        for (Card card : selectableCards) {
            if (!newCardIds.contains(card.id)) {
                selectableDueCards.add(card);
            }
        }
        long dayStart = ReviewStatsCalculator.startOfDayMs(new Date(now));
        List<DeckDueCount> reviewsDoneToday = mStudyDao
                .countReviewsDoneTodayByDeckId(dayStart, ReviewScheduler.GRADE_AGAIN);
        List<DeckDueCount> introducedToday = mStudyDao
                .countIntroducedTodayByDeckId(dayStart);
        List<Deck> decks = getAllDecks();
        LimitedStudySelection selection = DailyLimitCalculator.trim(
                selectableDueCards, selectableNewCards,
                decks, reviewsDoneToday, introducedToday);
        return new LimitedComputation(selection, decks, introducedToday);
    }

    /**
     * Result of the shared limited-selection computation: the trimmed
     * selection plus the already-fetched decks and per-deck
     * introduced-today counts, so {@link #getLimitedDueCounts(long)} can
     * compute the remaining new allowance without duplicate queries
     */
    private static class LimitedComputation {
        final LimitedStudySelection selection;
        final List<Deck> decks;
        final List<DeckDueCount> introducedToday;

        LimitedComputation(LimitedStudySelection selection,
                           List<Deck> decks,
                           List<DeckDueCount> introducedToday) {
            this.selection = selection;
            this.decks = decks;
            this.introducedToday = introducedToday;
        }
    }

    @NonNull
    private List<Deck> getAllDecks() {
        return mAppDatabase.deckDao().getAllDecks();
    }

    /**
     * @return the review state of a card, or null when the card is
     * new/never studied (review-state rows are created lazily on
     * first grade or first suspend)
     */
    @Nullable
    public CardReviewState getReviewStateByCardId(long cardId) {
        return mReviewStateDao.findByCardId(cardId);
    }
}
