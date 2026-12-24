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

package m.co.rh.id.a_flash_deck.base.dao;

import androidx.room.Dao;
import androidx.room.Query;

import java.util.List;

import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;

/**
 * DAO that handles study selection queries
 */
@Dao
public abstract class StudyDao {

    /**
     * A card is selectable when it has no review-state row (new/never studied)
     * or when its row is not suspended and it is due.
     * The suspended and due checks MUST stay INSIDE the due branch: for a
     * missing row (LEFT JOIN) every card_review_state column is NULL and
     * both "NULL = 0" and "NULL <= :now" evaluate to NULL (not true), which
     * would drop never-studied cards. due_date_time is also NULL for a row
     * lazily created by suspending a never-studied card, so the explicit
     * IS NULL check keeps such cards selectable again after unsuspend.
     */
    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE (card_review_state.card_id IS NULL " +
            "OR (card_review_state.suspended = 0 " +
            "AND (card_review_state.due_date_time IS NULL OR card_review_state.due_date_time <= :now))) " +
            "ORDER BY card.ordinal ASC, card.id ASC")
    public abstract List<Card> findDueAndNewCards(long now);

    @Query("SELECT COUNT(*) FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE (card_review_state.card_id IS NULL " +
            "OR (card_review_state.suspended = 0 " +
            "AND (card_review_state.due_date_time IS NULL OR card_review_state.due_date_time <= :now)))")
    public abstract int countDueAndNewCards(long now);

    /**
     * A card is new when it has no review-state row (never studied), so the
     * count is simply the number of cards missing a review-state row.
     */
    @Query("SELECT COUNT(*) FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card_review_state.card_id IS NULL")
    public abstract int countNewCards();

    /**
     * Per-deck count of due or new cards. Same due/null handling as
     * {@link #countDueAndNewCards(long)}: the suspended and due checks MUST
     * stay INSIDE the due branch, because for a missing row (LEFT JOIN) every
     * card_review_state column is NULL and both "NULL = 0" and "NULL <= :now"
     * evaluate to NULL (not true), which would drop never-studied cards.
     * due_date_time is also NULL for a row lazily created by suspending a
     * never-studied card, so the explicit IS NULL check keeps such cards
     * counted after unsuspend.
     */
    @Query("SELECT card.deck_id AS deckId, COUNT(*) AS count " +
            "FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE (card_review_state.card_id IS NULL " +
            "OR (card_review_state.suspended = 0 " +
            "AND (card_review_state.due_date_time IS NULL OR card_review_state.due_date_time <= :now))) " +
            "GROUP BY card.deck_id")
    public abstract List<DeckDueCount> countDueAndNewCardsByDeckId(long now);

    /**
     * Count of due or new cards of a single deck. Same due/null handling as
     * {@link #countDueAndNewCards(long)}: the suspended and due checks MUST
     * stay INSIDE the due branch, because for a missing row (LEFT JOIN) every
     * card_review_state column is NULL and both "NULL = 0" and "NULL <= :now"
     * evaluate to NULL (not true), which would drop never-studied cards.
     * due_date_time is also NULL for a row lazily created by suspending a
     * never-studied card, so the explicit IS NULL check keeps such cards
     * counted after unsuspend.
     */
    @Query("SELECT COUNT(*) FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card.deck_id = :deckId " +
            "AND (card_review_state.card_id IS NULL " +
            "OR (card_review_state.suspended = 0 " +
            "AND (card_review_state.due_date_time IS NULL OR card_review_state.due_date_time <= :now)))")
    public abstract int countDueAndNewCardsBySingleDeckId(long deckId, long now);

    /**
     * Cards in the given decks that are due or new. Same due/null handling as
     * {@link #countDueAndNewCards(long)}: the suspended and due checks MUST
     * stay INSIDE the due branch, because for a missing row (LEFT JOIN) every
     * card_review_state column is NULL and both "NULL = 0" and "NULL <= :now"
     * evaluate to NULL (not true), which would drop never-studied cards.
     * due_date_time is also NULL for a row lazily created by suspending a
     * never-studied card, so the explicit IS NULL check keeps such cards
     * selectable again after unsuspend.
     * Batching mirrors CardDao.findCardByDeckIds; ordering is not needed (caller shuffles).
     */
    public List<Card> findDueAndNewCardsByDeckIds(List<Long> deckIds, long now) {
        return DaoBatchQueryUtil.queryInBatches(deckIds, deckIdsBatch ->
                getDueAndNewCardsByDeckIds(deckIdsBatch, now));
    }

    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card.deck_id IN (:deckIds) " +
            "AND (card_review_state.card_id IS NULL " +
            "OR (card_review_state.suspended = 0 " +
            "AND (card_review_state.due_date_time IS NULL OR card_review_state.due_date_time <= :now)))")
    abstract List<Card> getDueAndNewCardsByDeckIds(List<Long> deckIds, long now);

    /**
     * Cards in the given decks that are not suspended. A missing review-state row
     * (LEFT JOIN NULL) means a new/never-studied card, which is not suspended.
     * Batching mirrors CardDao.findCardByDeckIds; ordering is not needed (caller shuffles).
     */
    public List<Card> findNonSuspendedCardsByDeckIds(List<Long> deckIds) {
        return DaoBatchQueryUtil.queryInBatches(deckIds, this::getNonSuspendedCardsByDeckIds);
    }

    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card.deck_id IN (:deckIds) " +
            "AND (card_review_state.card_id IS NULL OR card_review_state.suspended = 0)")
    abstract List<Card> getNonSuspendedCardsByDeckIds(List<Long> deckIds);

    /**
     * Same as findNonSuspendedCardsByDeckIds but filtered by card ids (bot suggestion flow).
     * A missing review-state row (LEFT JOIN NULL) means a new/never-studied card,
     * which is not suspended.
     */
    public List<Card> findNonSuspendedCardsByCardIds(List<Long> cardIds) {
        return DaoBatchQueryUtil.queryInBatches(cardIds, this::getNonSuspendedCardsByCardIds);
    }

    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card.id IN (:cardIds) " +
            "AND (card_review_state.card_id IS NULL OR card_review_state.suspended = 0)")
    abstract List<Card> getNonSuspendedCardsByCardIds(List<Long> cardIds);

    /**
     * Cards whose first-ever review is today or later (never graded before
     * the given day start). "Never graded" = no review-state row at all OR
     * a row with last_review_date_time NULL — the latter covers rows
     * lazily created by suspending a never-studied card, which must stay
     * classified new (their last_review_date_time is NULL, unlike a graded
     * card's row). Suspended cards are NOT filtered here: the caller
     * intersects with the selectable due/new list, which already excludes
     * suspended cards.
     */
    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE (card_review_state.card_id IS NULL " +
            "OR card_review_state.last_review_date_time IS NULL) " +
            "ORDER BY card.ordinal ASC, card.id ASC")
    public abstract List<Card> findNewCards();

    /**
     * New (never graded) cards of the given decks. Same membership
     * predicate as {@link #findNewCards()}: no review-state row, or a row
     * whose last_review_date_time is NULL (lazily created by suspending a
     * never-studied card). Suspended cards are NOT filtered here: the
     * caller intersects with the selectable due/new list, which already
     * excludes suspended cards.
     * Batching mirrors CardDao.findCardByDeckIds; ordering is not needed (caller shuffles).
     */
    public List<Card> findNewCardsByDeckIds(List<Long> deckIds) {
        return DaoBatchQueryUtil.queryInBatches(deckIds, this::getNewCardsByDeckIds);
    }

    @Query("SELECT card.* FROM card LEFT JOIN card_review_state ON card.id = card_review_state.card_id " +
            "WHERE card.deck_id IN (:deckIds) " +
            "AND (card_review_state.card_id IS NULL " +
            "OR card_review_state.last_review_date_time IS NULL)")
    abstract List<Card> getNewCardsByDeckIds(List<Long> deckIds);

    /**
     * Per-deck count of reviews done today (grades at or after the given
     * day start), EXCLUDING AGAIN grades — AGAIN repetitions must not
     * consume the daily review allowance, so only non-AGAIN rows count.
     * TRAP: this query MUST join card and group by card.deck_id (the deck
     * the card belongs to NOW), NOT group by review_log.deck_id —
     * MoveCardCmd moves cards between decks while review_log.deck_id stays
     * the deck-at-review-time, so grouping by the log column would
     * attribute a moved card's reviews to its old deck forever.
     * Regrade/undo DELETES the review_log row, so a regraded or undone
     * grade self-corrects the count.
     */
    @Query("SELECT card.deck_id AS deckId, COUNT(*) AS count " +
            "FROM review_log JOIN card ON card.id = review_log.card_id " +
            "WHERE review_log.created_date_time >= :dayStart " +
            "AND review_log.grade != :gradeAgain " +
            "GROUP BY card.deck_id")
    public abstract List<DeckDueCount> countReviewsDoneTodayByDeckId(long dayStart, int gradeAgain);

    /**
     * Per-deck count of cards introduced today: distinct cards whose
     * FIRST-EVER review log row is at or after the given day start.
     * Includes AGAIN grades (a new card answered AGAIN counts as
     * introduced). TRAP: this query MUST join card and group by
     * card.deck_id (the deck the card belongs to NOW), NOT group by
     * review_log.deck_id — MoveCardCmd moves cards between decks while
     * review_log.deck_id stays the deck-at-review-time, so grouping by the
     * log column would attribute introduced cards to their old deck
     * forever.
     */
    @Query("SELECT card.deck_id AS deckId, COUNT(DISTINCT review_log.card_id) AS count " +
            "FROM review_log JOIN card ON card.id = review_log.card_id " +
            "WHERE review_log.created_date_time >= :dayStart " +
            "AND review_log.card_id NOT IN " +
            "(SELECT card_id FROM review_log WHERE created_date_time < :dayStart) " +
            "GROUP BY card.deck_id")
    public abstract List<DeckDueCount> countIntroducedTodayByDeckId(long dayStart);
}
