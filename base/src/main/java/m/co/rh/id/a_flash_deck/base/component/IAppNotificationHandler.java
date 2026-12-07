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

package m.co.rh.id.a_flash_deck.base.component;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import io.reactivex.rxjava3.core.Flowable;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.entity.NotificationTimer;
import m.co.rh.id.a_flash_deck.base.model.NotificationTimerEvent;

public interface IAppNotificationHandler {
    String KEY_INT_REQUEST_ID = "KEY_INT_REQUEST_ID";
    /**
     * Extra key for the timer notification grade actions; the value must be
     * one of {@code ReviewScheduler.GRADE_AGAIN} .. {@code GRADE_EASY}.
     */
    String KEY_INT_GRADE = "KEY_INT_GRADE";
    /**
     * Extra key for the answer-reveal follow-up's Undo action; the id of
     * the card whose shade grade the Undo reverts.
     */
    String KEY_LONG_CARD_ID = "KEY_LONG_CARD_ID";
    /**
     * Extra key for the answer-reveal follow-up's Undo action; the
     * {@code GradeUndo} payload captured when the shade grade was applied,
     * carried back so the grade can be undone atomically.
     */
    String KEY_SERIALIZABLE_GRADE_UNDO = "KEY_SERIALIZABLE_GRADE_UNDO";
    /**
     * Extra key for the play-voice action; when true the follow-up's
     * recorded ANSWER voice file is played instead of the question's.
     * Play voice always means a recorded voice file, never text-to-speech.
     */
    String KEY_BOOLEAN_PLAY_ANSWER_VOICE = "KEY_BOOLEAN_PLAY_ANSWER_VOICE";
    String CHANNEL_ID_NOTIFICATION_TIMER = "CHANNEL_ID_NOTIFICATION_TIMER";
    String GROUP_KEY_NOTIFICATION_TIMER = "GROUP_KEY_NOTIFICATION_TIMER";
    String CHANNEL_ID_GENERAL_MESSAGE = "CHANNEL_ID_GENERAL_MESSAGE";
    String GROUP_KEY_GENERAL_MESSAGE = "GROUP_KEY_GENERAL_MESSAGE";
    String GROUP_KEY_DECK_MESSAGE = "GROUP_KEY_DECK_MESSAGE";
    int GROUP_SUMMARY_ID_NOTIFICATION_TIMER = 0;


    void postNotificationTimer(NotificationTimer notificationTimer, Card selectedCard);

    void postGeneralMessage(String title, String content);

    void postDeckMessage(String title, String content, long deckId);

    void removeNotification(Intent intent);

    void processNotification(@NonNull Intent intent);

    Flowable<NotificationTimerEvent> getTimerNotificationEventFlow();

    Flowable<Deck> getDeckMessageEventFlow();

    @WorkerThread
    void cancelNotificationSync(NotificationTimer notificationTimer);

    /**
     * Records a grade for the card shown in the timer notification referenced
     * by {@code intent} (must carry {@link #KEY_INT_REQUEST_ID} and
     * {@link #KEY_INT_GRADE}) through the same grading path as the in-app
     * test flow, then removes the notification and posts the answer-reveal
     * follow-up (shows the graded card's answer with Undo and Done
     * actions). Out-of-range grades are ignored.
     */
    void gradeNotificationCard(Intent intent);

    /**
     * Plays the recorded voice file of the card shown in the timer or
     * follow-up notification referenced by {@code intent} (must carry
     * {@link #KEY_INT_REQUEST_ID}; when {@link #KEY_BOOLEAN_PLAY_ANSWER_VOICE} is
     * true the card's recorded answer voice is played, otherwise its
     * recorded question voice). A silent no-op when the notification row,
     * the card or the voice file is gone.
     */
    void playVoice(Intent intent);

    /**
     * Undoes the shade grade carried by the answer-reveal follow-up
     * referenced by {@code intent} (must carry {@link #KEY_INT_REQUEST_ID},
     * {@link #KEY_LONG_CARD_ID} and {@link #KEY_SERIALIZABLE_GRADE_UNDO}).
     * No-op when the follow-up was already removed; the undo is skipped
     * (and the stale follow-up dismissed) when the card was regraded
     * in-app meanwhile.
     */
    void undoNotificationGrade(Intent intent);

    /**
     * Deletes stale {@code android_notification} rows whose system
     * notification is no longer posted (force-stop, notification-listener
     * dismissals, channel deletion, OEM clear-all). Runs asynchronously on
     * the shared executor; intended to be called once at app start.
     */
    void reconcileStaleNotifications();
}
