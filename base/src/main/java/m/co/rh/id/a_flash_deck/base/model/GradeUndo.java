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

import androidx.annotation.Nullable;

import java.io.Serializable;

/**
 * The undo payload of one applied grade: produced by
 * StudyRepository.applyGrade / StudyRepository.regrade, stored alongside
 * the graded card appearance in the TestState and consumed by a later
 * regrade so the previous grade can be replaced atomically (delete the
 * appended review_log row and restore the pre-grade review state before
 * the new grade is scheduled). It is carried inside the serialized
 * TestState, hence the pinned serialVersionUID.
 */
public class GradeUndo implements Serializable {
    private static final long serialVersionUID = 1L;

    // id of the review_log row this grade appended, needed to delete it on undo
    public final long reviewLogId;
    // true when the card had no review_state row before this grade, so the
    // undo must delete the row instead of restoring the snapshot
    public final boolean reviewStateRowIsNew;
    // the review state as it was right before this grade was applied,
    // null when reviewStateRowIsNew is true (there was nothing to snapshot)
    @Nullable
    public final ReviewStateSnapshot previousState;

    public GradeUndo(long reviewLogId, boolean reviewStateRowIsNew,
                     @Nullable ReviewStateSnapshot previousState) {
        this.reviewLogId = reviewLogId;
        this.reviewStateRowIsNew = reviewStateRowIsNew;
        this.previousState = previousState;
    }
}
