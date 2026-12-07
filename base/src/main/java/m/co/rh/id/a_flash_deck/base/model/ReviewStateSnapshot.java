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

import androidx.annotation.NonNull;

import java.io.Serializable;
import java.util.Date;

import m.co.rh.id.a_flash_deck.base.entity.CardReviewState;

/**
 * Serializable copy of a {@link CardReviewState} row, taken right before a
 * grade is applied. It exists so a regrade can undo the previous grade:
 * the schedulers overwrite the row in place and the FSRS stability and
 * difficulty are one-way functions of the grade history — once overwritten
 * they cannot be re-derived, so the only way back is this snapshot.
 * <p>
 * The snapshot is a plain value copy instead of the entity itself because
 * {@link CardReviewState} implements Serializable without a pinned
 * serialVersionUID; embedding it in the long-lived serialized TestState
 * would silently break test resume whenever the entity schema evolves.
 * The nullable Date columns are flattened to epoch ms with -1 as the
 * null sentinel to keep the snapshot self-contained.
 */
public class ReviewStateSnapshot implements Serializable {
    private static final long serialVersionUID = 1L;

    // null sentinel for the epoch-ms date fields (the entity uses nullable Date)
    public static final long DATE_NULL = -1;

    public final long cardId;
    // next due date time in epoch ms, DATE_NULL when null
    public final long dueDateTimeMs;
    public final double intervalDays;
    public final double easeFactor;
    public final int repetitions;
    public final int lapses;
    // last review date time in epoch ms, DATE_NULL when null
    public final long lastReviewDateTimeMs;
    public final boolean suspended;
    public final double stability;
    public final double difficulty;

    private ReviewStateSnapshot(long cardId, long dueDateTimeMs, double intervalDays,
                                double easeFactor, int repetitions, int lapses,
                                long lastReviewDateTimeMs, boolean suspended,
                                double stability, double difficulty) {
        this.cardId = cardId;
        this.dueDateTimeMs = dueDateTimeMs;
        this.intervalDays = intervalDays;
        this.easeFactor = easeFactor;
        this.repetitions = repetitions;
        this.lapses = lapses;
        this.lastReviewDateTimeMs = lastReviewDateTimeMs;
        this.suspended = suspended;
        this.stability = stability;
        this.difficulty = difficulty;
    }

    /**
     * Copies the given review state into an immutable snapshot, intended to
     * be taken inside the grade transaction before any scheduler mutates
     * the row
     */
    public static ReviewStateSnapshot of(@NonNull CardReviewState state) {
        return new ReviewStateSnapshot(
                state.cardId == null ? 0 : state.cardId,
                state.dueDateTime == null ? DATE_NULL : state.dueDateTime.getTime(),
                state.intervalDays,
                state.easeFactor,
                state.repetitions,
                state.lapses,
                state.lastReviewDateTime == null ? DATE_NULL : state.lastReviewDateTime.getTime(),
                state.suspended,
                state.stability,
                state.difficulty);
    }

    /**
     * Writes every captured column back onto the given entity, turning a
     * DATE_NULL sentinel back into null dates. The card id is written too,
     * so a fresh entity can be rebuilt from a snapshot alone. The suspended
     * flag is restored as captured; a caller wanting to preserve a suspend
     * that happened after the snapshot must re-apply it afterwards.
     */
    public void restoreInto(@NonNull CardReviewState state) {
        state.cardId = cardId;
        state.dueDateTime = dueDateTimeMs == DATE_NULL ? null : new Date(dueDateTimeMs);
        state.intervalDays = intervalDays;
        state.easeFactor = easeFactor;
        state.repetitions = repetitions;
        state.lapses = lapses;
        state.lastReviewDateTime = lastReviewDateTimeMs == DATE_NULL
                ? null : new Date(lastReviewDateTimeMs);
        state.suspended = suspended;
        state.stability = stability;
        state.difficulty = difficulty;
    }
}
