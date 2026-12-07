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

package m.co.rh.id.a_flash_deck.app.provider.component;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.io.File;
import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.ReentrantLock;

import co.rh.id.lib.rx3_utils.subject.QueueSubject;
import io.reactivex.rxjava3.core.BackpressureStrategy;
import io.reactivex.rxjava3.core.Flowable;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.CardShowActivity;
import m.co.rh.id.a_flash_deck.app.MainActivity;
import m.co.rh.id.a_flash_deck.app.receiver.NotificationDeleteReceiver;
import m.co.rh.id.a_flash_deck.app.receiver.NotificationGradeReceiver;
import m.co.rh.id.a_flash_deck.app.receiver.NotificationPlayVoiceReceiver;
import m.co.rh.id.a_flash_deck.app.receiver.NotificationUndoGradeReceiver;
import m.co.rh.id.a_flash_deck.app.widget.WidgetUpdateScheduler;
import m.co.rh.id.a_flash_deck.base.component.AudioService;
import m.co.rh.id.a_flash_deck.base.component.IAppNotificationHandler;
import m.co.rh.id.a_flash_deck.base.component.MarkdownRenderer;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.dao.NotificationTimerDao;
import m.co.rh.id.a_flash_deck.base.entity.AndroidNotification;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.entity.NotificationTimer;
import m.co.rh.id.a_flash_deck.base.model.GradeUndo;
import m.co.rh.id.a_flash_deck.base.model.NotificationTimerEvent;
import m.co.rh.id.a_flash_deck.base.model.ReviewScheduler;
import m.co.rh.id.a_flash_deck.base.provider.CardMediaStore;
import m.co.rh.id.a_flash_deck.base.repository.AndroidNotificationRepository;
import m.co.rh.id.a_flash_deck.base.repository.StudyRepository;
import m.co.rh.id.a_flash_deck.bot.provider.component.BotAnalytics;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderValue;

public class AppNotificationHandler implements IAppNotificationHandler {
    private static final String TAG = AppNotificationHandler.class.getName();
    // Text colors of the timer notification's custom view: RemoteViews
    // cannot resolve theme attributes, so two fixed ~87% primary colors are
    // picked in code per night mode (see pickNotificationTextColor)
    private static final int NOTIFICATION_TEXT_COLOR_LIGHT_SHADE = 0xDE000000;
    private static final int NOTIFICATION_TEXT_COLOR_DARK_SHADE = 0xDEFFFFFF;

    private final Context mAppContext;
    private final ProviderValue<ExecutorService> mExecutorService;
    private final ProviderValue<AndroidNotificationRepository> mAndroidNotificationRepo;
    private final ProviderValue<NotificationTimerDao> mNotificationTimerDao;
    private final ProviderValue<DeckDao> mDeckDao;
    private final ProviderValue<CardDao> mCardDao;
    private final ProviderValue<CardMediaStore> mCardMediaStore;
    private final ProviderValue<AudioService> mAudioService;
    private final ProviderValue<BotAnalytics> mBotAnalytics;
    private final ProviderValue<ILogger> mLogger;
    private final ProviderValue<StudyRepository> mStudyRepository;
    private final ProviderValue<MarkdownRenderer> mMarkdownRenderer;
    private final ProviderValue<WidgetUpdateScheduler> mWidgetUpdateScheduler;
    private final QueueSubject<NotificationTimerEvent> mNotificationTimerSubject;
    private final QueueSubject<Deck> mDeckMessageSubject;
    private final ReentrantLock mLock;

    public AppNotificationHandler(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mExecutorService = provider.lazyGet(ExecutorService.class);
        mAndroidNotificationRepo = provider.lazyGet(AndroidNotificationRepository.class);
        mNotificationTimerDao = provider.lazyGet(NotificationTimerDao.class);
        mDeckDao = provider.lazyGet(DeckDao.class);
        mCardDao = provider.lazyGet(CardDao.class);
        mCardMediaStore = provider.lazyGet(CardMediaStore.class);
        mAudioService = provider.lazyGet(AudioService.class);
        mBotAnalytics = provider.lazyGet(BotAnalytics.class);
        mLogger = provider.lazyGet(ILogger.class);
        mStudyRepository = provider.lazyGet(StudyRepository.class);
        mMarkdownRenderer = provider.lazyGet(MarkdownRenderer.class);
        mWidgetUpdateScheduler = provider.lazyGet(WidgetUpdateScheduler.class);
        mNotificationTimerSubject = new QueueSubject<>();
        mDeckMessageSubject = new QueueSubject<>();
        mLock = new ReentrantLock();
    }

    @Override
    public void postNotificationTimer(NotificationTimer notificationTimer, Card selectedCard) {
        if (ActivityCompat.checkSelfPermission(mAppContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Bitmap questionImage = null;
        mLock.lock();
        try {
            createNotificationTimerNotificationChannel();
            AndroidNotification androidNotification = new AndroidNotification();
            androidNotification.groupKey = GROUP_KEY_NOTIFICATION_TIMER;
            androidNotification.refId = notificationTimer.id;
            mAndroidNotificationRepo.get().insertNotification(androidNotification);
            Intent receiverIntent = new Intent(mAppContext, CardShowActivity.class);
            receiverIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);

            int intentFlag = PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pendingIntent = PendingIntent.getActivity(mAppContext, androidNotification.requestId, receiverIntent,
                    intentFlag);
            Intent deleteIntent = new Intent(mAppContext, NotificationDeleteReceiver.class);
            deleteIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);
            PendingIntent deletePendingIntent = PendingIntent.getBroadcast(mAppContext, androidNotification.requestId, deleteIntent,
                    intentFlag);
            String title = mAppContext.getString(R.string.notification_title_flash_question);
            // Notifications render plain text only — strip Markdown/LaTeX syntax
            // (e.g. **bold** -> bold, \(x^2\) -> readable text) so users don't
            // see raw markup in the notification body.
            String content = mMarkdownRenderer.get().toPlainText(selectedCard.question);
            // The platform renders at most 3 notification actions even when
            // expanded, so the four grade buttons plus play-voice are laid
            // out in a custom RemoteViews view instead of addAction() (the
            // AnkiDroid approach). DecoratedCustomViewStyle keeps the system
            // chrome (app name, time, expand behavior) around it, and the
            // same view is set as collapsed AND expanded content so the
            // buttons are always available; contentTitle/contentText remain
            // as the fallback text for surfaces that skip custom views.
            RemoteViews questionView = new RemoteViews(mAppContext.getPackageName(),
                    R.layout.notification_timer_question);
            questionView.setTextViewText(R.id.text_question_title, title);
            questionView.setTextViewText(R.id.text_question_body, content);
            // RemoteViews cannot resolve theme attributes, pick a readable
            // primary text color for the current shade in code
            int notificationTextColor = pickNotificationTextColor(mAppContext.getResources().getConfiguration().uiMode);
            questionView.setTextColor(R.id.text_question_title, notificationTextColor);
            questionView.setTextColor(R.id.text_question_body, notificationTextColor);
            questionView.setTextColor(R.id.action_again, notificationTextColor);
            questionView.setTextColor(R.id.action_good, notificationTextColor);
            questionView.setTextColor(R.id.action_hard, notificationTextColor);
            questionView.setTextColor(R.id.action_easy, notificationTextColor);
            questionView.setTextColor(R.id.action_voice, notificationTextColor);
            questionView.setTextViewText(R.id.action_again, mAppContext.getString(R.string.grade_again));
            questionView.setTextViewText(R.id.action_good, mAppContext.getString(R.string.grade_good));
            questionView.setTextViewText(R.id.action_hard, mAppContext.getString(R.string.grade_hard));
            questionView.setTextViewText(R.id.action_easy, mAppContext.getString(R.string.grade_easy));
            if (selectedCard.questionImage != null) {
                // the question image moves from BigPictureStyle into the
                // custom view: styles no longer apply next to a custom view
                File questionImageFile = mCardMediaStore.get().getCardQuestionImage(selectedCard.questionImage);
                questionImage = BitmapFactory.decodeFile(questionImageFile.getAbsolutePath());
                questionView.setImageViewBitmap(R.id.image_question, questionImage);
                questionView.setViewVisibility(R.id.image_question, View.VISIBLE);
            }
            // Grade actions (Again / Good / Hard / Easy) allow grading the
            // card directly from the notification shade, persisting through
            // the same grading path as the in-app test flow. The
            // PendingIntents and their requestCode scheme are unchanged by
            // the move from addAction to the custom view.
            questionView.setOnClickPendingIntent(R.id.action_again,
                    buildGradePendingIntent(ReviewScheduler.GRADE_AGAIN, androidNotification, intentFlag));
            questionView.setOnClickPendingIntent(R.id.action_good,
                    buildGradePendingIntent(ReviewScheduler.GRADE_GOOD, androidNotification, intentFlag));
            questionView.setOnClickPendingIntent(R.id.action_hard,
                    buildGradePendingIntent(ReviewScheduler.GRADE_HARD, androidNotification, intentFlag));
            questionView.setOnClickPendingIntent(R.id.action_easy,
                    buildGradePendingIntent(ReviewScheduler.GRADE_EASY, androidNotification, intentFlag));
            // Play voice means the card's RECORDED question voice file, not
            // text-to-speech: only show the button when the card has one.
            if (selectedCard.questionVoice != null) {
                Intent questionVoiceIntent = new Intent(mAppContext, NotificationPlayVoiceReceiver.class);
                questionVoiceIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);
                PendingIntent questionVoicePendingIntent = PendingIntent.getBroadcast(mAppContext, androidNotification.requestId, questionVoiceIntent,
                        intentFlag);
                questionView.setOnClickPendingIntent(R.id.action_voice, questionVoicePendingIntent);
                questionView.setTextViewText(R.id.action_voice, mAppContext.getString(R.string.play_voice));
                questionView.setViewVisibility(R.id.action_voice, View.VISIBLE);
            } else {
                questionView.setViewVisibility(R.id.action_voice, View.GONE);
            }
            NotificationCompat.Builder builder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_NOTIFICATION_TIMER)
                    .setSmallIcon(R.drawable.ic_notification_launcher)
                    .setColorized(true)
                    .setColor(mAppContext.getResources().getColor(R.color.teal_custom, mAppContext.getTheme()))
                    .setContentTitle(title)
                    .setContentText(content)
                    .setStyle(new NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(questionView)
                    .setCustomBigContentView(questionView)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(pendingIntent)
                    .setDeleteIntent(deletePendingIntent)
                    .setGroup(GROUP_KEY_NOTIFICATION_TIMER)
                    .setAutoCancel(true);

            NotificationManagerCompat notificationManagerCompat = NotificationManagerCompat.from(mAppContext);
            notificationManagerCompat.notify(GROUP_KEY_NOTIFICATION_TIMER,
                    androidNotification.requestId,
                    builder.build());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                NotificationCompat.Builder summaryBuilder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_NOTIFICATION_TIMER)
                        .setSmallIcon(R.drawable.ic_notification_launcher)
                        .setColorized(true)
                        .setColor(mAppContext.getColor(R.color.teal_custom))
                        .setContentTitle(mAppContext.getString(R.string.notification_title_flash_question))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setGroup(GROUP_KEY_NOTIFICATION_TIMER)
                        .setGroupSummary(true);
                notificationManagerCompat.notify(GROUP_KEY_NOTIFICATION_TIMER, GROUP_SUMMARY_ID_NOTIFICATION_TIMER, summaryBuilder.build());
            }
        } finally {
            if (questionImage != null) {
                questionImage.recycle();
            }
            mLock.unlock();
        }
    }

    /**
     * Picks the primary text color of the timer notification's custom view
     * for the current notification shade: RemoteViews cannot resolve theme
     * attributes, so the night mode is read from the configuration and one
     * of two fixed ~87% primary colors is returned (black-ish on the light
     * shade, white-ish on the dark shade). Static and framework-free apart
     * from the mask constants so it stays unit-testable on the JVM.
     *
     * @param uiMode the current {@code Configuration.uiMode} value
     * @return a readable text color for the light or the dark shade
     */
    static int pickNotificationTextColor(int uiMode) {
        int nightMode = uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            return NOTIFICATION_TEXT_COLOR_DARK_SHADE;
        }
        return NOTIFICATION_TEXT_COLOR_LIGHT_SHADE;
    }

    private void createNotificationTimerNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = mAppContext.getString(R.string.notification_name_notification_timer);
            String description = mAppContext.getString(R.string.notification_description_notification_timer);
            int importance = NotificationManager.IMPORTANCE_DEFAULT;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID_NOTIFICATION_TIMER,
                    name, importance);
            channel.setDescription(description);

            NotificationManager notificationManager = mAppContext.getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
    }

    /**
     * Builds the PendingIntent of one shade grade action (Again / Good /
     * Hard / Easy) for the card shown by the given timer notification,
     * wired to the custom-view grade button grid (the platform caps
     * addAction at 3 buttons, so the buttons live in the RemoteViews
     * layout instead).
     * <p>
     * Android dedupes PendingIntents by requestCode + Intent.filterEquals and
     * does NOT compare extras, so the grade intent gets a filterEquals-distinct
     * action per grade ({@link NotificationGradeReceiver#buildGradeAction})
     * plus a requestCode derived from the notification's own requestId to make
     * silent collapse into the wrong grade impossible. The grade value itself
     * is also carried as the {@link #KEY_INT_GRADE} extra.
     * <p>
     * requestId increments once per notification, so {@code requestId * 10 +
     * grade} yields a unique requestCode for every (notification, grade) pair.
     */
    private PendingIntent buildGradePendingIntent(int grade,
                                                 AndroidNotification androidNotification, int intentFlag) {
        Intent gradeIntent = new Intent(mAppContext, NotificationGradeReceiver.class);
        gradeIntent.setAction(NotificationGradeReceiver.buildGradeAction(grade));
        gradeIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);
        gradeIntent.putExtra(KEY_INT_GRADE, grade);
        // requestCode = requestId * 10 + grade: notification and grade are
        // both encoded into the requestCode, so (notification, grade) pairs
        // never share a PendingIntent even though extras are ignored by the
        // dedup logic.
        return PendingIntent.getBroadcast(mAppContext,
                androidNotification.requestId * 10 + grade, gradeIntent, intentFlag);
    }

    @Override
    public void postGeneralMessage(String title, String content) {
        if (ActivityCompat.checkSelfPermission(mAppContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        mLock.lock();
        try {
            createGeneralMessageNotificationChannel();
            AndroidNotification androidNotification = new AndroidNotification();
            androidNotification.groupKey = GROUP_KEY_GENERAL_MESSAGE;
            mAndroidNotificationRepo.get().insertNotification(androidNotification);
            Intent receiverIntent = new Intent(mAppContext, MainActivity.class);
            receiverIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);

            int intentFlag = PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pendingIntent = PendingIntent.getActivity(mAppContext, androidNotification.requestId, receiverIntent,
                    intentFlag);
            Intent deleteIntent = new Intent(mAppContext, NotificationDeleteReceiver.class);
            deleteIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);
            PendingIntent deletePendingIntent = PendingIntent.getBroadcast(mAppContext, androidNotification.requestId, deleteIntent,
                    intentFlag);
            NotificationCompat.Builder builder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_GENERAL_MESSAGE)
                    .setSmallIcon(R.drawable.ic_notification_launcher)
                    .setColorized(true)
                    .setColor(mAppContext.getResources().getColor(R.color.teal_custom, mAppContext.getTheme()))
                    .setContentTitle(title)
                    .setContentText(content)
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText(content))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(pendingIntent)
                    .setDeleteIntent(deletePendingIntent)
                    .setGroup(GROUP_KEY_GENERAL_MESSAGE)
                    .setAutoCancel(true);
            NotificationManagerCompat notificationManagerCompat = NotificationManagerCompat.from(mAppContext);
            notificationManagerCompat.notify(GROUP_KEY_GENERAL_MESSAGE,
                    androidNotification.requestId,
                    builder.build());
        } finally {
            mLock.unlock();
        }
    }

    @Override
    public void postDeckMessage(String title, String content, long deckId) {
        if (ActivityCompat.checkSelfPermission(mAppContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        mLock.lock();
        try {
            createGeneralMessageNotificationChannel();
            AndroidNotification androidNotification = new AndroidNotification();
            androidNotification.groupKey = GROUP_KEY_DECK_MESSAGE;
            androidNotification.refId = deckId;
            mAndroidNotificationRepo.get().insertNotification(androidNotification);
            Intent receiverIntent = new Intent(mAppContext, MainActivity.class);
            receiverIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);

            int intentFlag = PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pendingIntent = PendingIntent.getActivity(mAppContext, androidNotification.requestId, receiverIntent,
                    intentFlag);
            Intent deleteIntent = new Intent(mAppContext, NotificationDeleteReceiver.class);
            deleteIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) androidNotification.requestId);
            PendingIntent deletePendingIntent = PendingIntent.getBroadcast(mAppContext, androidNotification.requestId, deleteIntent,
                    intentFlag);
            NotificationCompat.Builder builder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_GENERAL_MESSAGE)
                    .setSmallIcon(R.drawable.ic_notification_launcher)
                    .setColorized(true)
                    .setColor(mAppContext.getResources().getColor(R.color.teal_custom, mAppContext.getTheme()))
                    .setContentTitle(title)
                    .setContentText(content)
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText(content))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(pendingIntent)
                    .setDeleteIntent(deletePendingIntent)
                    .setGroup(GROUP_KEY_DECK_MESSAGE)
                    .setAutoCancel(true);
            NotificationManagerCompat notificationManagerCompat = NotificationManagerCompat.from(mAppContext);
            notificationManagerCompat.notify(GROUP_KEY_DECK_MESSAGE,
                    androidNotification.requestId,
                    builder.build());
        } finally {
            mLock.unlock();
        }
    }

    private void createGeneralMessageNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = mAppContext.getString(R.string.notification_name_general_message);
            String description = mAppContext.getString(R.string.notification_description_general_message);
            int importance = NotificationManager.IMPORTANCE_DEFAULT;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID_GENERAL_MESSAGE,
                    name, importance);
            channel.setDescription(description);

            NotificationManager notificationManager = mAppContext.getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
    }

    @Override
    public void removeNotification(Intent intent) {
        Serializable serializable = intent.getSerializableExtra(KEY_INT_REQUEST_ID);
        if (serializable instanceof Integer) {
            mExecutorService.get().execute(() ->
            {
                mLock.lock();
                try {
                    AndroidNotification androidNotification =
                            mAndroidNotificationRepo.get().findByRequestId((int) serializable);
                    if (androidNotification != null) {
                        if (androidNotification.groupKey.equals(GROUP_KEY_NOTIFICATION_TIMER)) {
                            NotificationTimer notificationTimer = mNotificationTimerDao.get().findById(androidNotification.refId);
                            if (notificationTimer != null && notificationTimer.currentCardId != null) {
                                mBotAnalytics.get().trackDeleteNotification(notificationTimer.currentCardId);
                            }
                        }
                        deleteNotificationRecordAndCancel(androidNotification);
                    }
                } finally {
                    mLock.unlock();
                }
            });
        }
    }

    @Override
    public void processNotification(@NonNull Intent intent) {
        Serializable serializable = intent.getSerializableExtra(KEY_INT_REQUEST_ID);
        if (serializable instanceof Integer) {
            mExecutorService.get().execute(() -> {
                mLock.lock();
                try {
                    AndroidNotification androidNotification =
                            mAndroidNotificationRepo.get().findByRequestId((int) serializable);
                    if (androidNotification != null) {
                        if (androidNotification.groupKey.equals(GROUP_KEY_NOTIFICATION_TIMER)) {
                            NotificationTimer notificationTimer = mNotificationTimerDao.get().findById(androidNotification.refId);
                            if (notificationTimer != null && notificationTimer.currentCardId != null) {
                                mBotAnalytics.get().trackOpenNotification(notificationTimer.currentCardId);
                                Card card = mCardDao.get().getCardByCardId(notificationTimer.currentCardId);
                                if (card != null) {
                                    mNotificationTimerSubject.onNext(new NotificationTimerEvent(notificationTimer, card));
                                }
                            }
                        } else if (androidNotification.groupKey.equals(GROUP_KEY_DECK_MESSAGE)) {
                            Deck deck = mDeckDao.get().getDeckById(androidNotification.refId);
                            if (deck != null) {
                                mDeckMessageSubject.onNext(deck);
                            }
                        }
                        // delete after process notification
                        mAndroidNotificationRepo.get().deleteNotification(androidNotification);
                        // Dismiss the system notification. The child is normally
                        // auto-cancelled by the system on tap; this is a safety net
                        // for OEM ROMs, and is required for the timer group, whose
                        // summary (ID 0) has no content intent and would otherwise
                        // linger as a blank notification after answering/exiting.
                        cancelSystemNotifications(androidNotification.groupKey, androidNotification.requestId);
                    }
                } finally {
                    mLock.unlock();
                }
            });
        }
    }

    @Override
    public Flowable<NotificationTimerEvent> getTimerNotificationEventFlow() {
        return Flowable.fromObservable(mNotificationTimerSubject, BackpressureStrategy.BUFFER);
    }

    @Override
    public Flowable<Deck> getDeckMessageEventFlow() {
        return Flowable.fromObservable(mDeckMessageSubject, BackpressureStrategy.BUFFER);
    }

    /**
     * Deletes the {@code android_notification} record and dismisses its
     * system notification, including the timer group summary when it is the
     * last timer child (see {@link #cancelSystemNotifications(String, int)}).
     * Shared by the swipe-dismiss path ({@link #removeNotification(Intent)}),
     * the shade-grade path ({@link #gradeNotificationCard(Intent)}) and the
     * follow-up undo path ({@link #undoNotificationGrade(Intent)}).
     * Unlike the dismiss path, shade grades and undos carry no delete
     * analytics.
     * Must be called while holding {@link #mLock}.
     */
    private void deleteNotificationRecordAndCancel(AndroidNotification androidNotification) {
        mAndroidNotificationRepo.get().deleteNotification(androidNotification);
        // Dismiss the system notification. The child is normally
        // removed by the swipe itself; this is a safety net for OEM
        // ROMs, and is required for the timer group, whose summary
        // (ID 0) has no content intent and would otherwise linger.
        cancelSystemNotifications(androidNotification.groupKey, androidNotification.requestId);
    }

    /**
     * Cancel the child system notification identified by {@code groupKey} and
     * {@code requestId}. For the timer group (the only one that posts a group
     * summary with no content intent), also cancel the summary
     * (ID {@link #GROUP_SUMMARY_ID_NOTIFICATION_TIMER}) when no timer
     * notifications remain, so it does not linger as a blank notification.
     * <p>
     * Cancelling the child explicitly is a safety net for {@code setAutoCancel}
     * not firing reliably on some OEM ROMs; for groups with no summary it is
     * otherwise redundant with the system's own dismissal.
     * <p>
     * Must be called after the corresponding {@code android_notification}
     * record has been deleted so the count reflects the post-delete state.
     * Safe to call from any thread.
     */
    private void cancelSystemNotifications(String groupKey, int requestId) {
        NotificationManagerCompat notificationManagerCompat = NotificationManagerCompat.from(mAppContext);
        notificationManagerCompat.cancel(groupKey, requestId);
        // The timer group posts a summary (ID 0) with no content intent that is
        // never auto-dismissed. Cancel it only when no timer children remain, so
        // other still-live timers keep their grouping. Cancelling a summary that
        // isn't posted (e.g. when dismissing a non-timer notification) is a no-op.
        if (mAndroidNotificationRepo.get().countByGroupKey(GROUP_KEY_NOTIFICATION_TIMER) == 0) {
            notificationManagerCompat.cancel(GROUP_KEY_NOTIFICATION_TIMER, GROUP_SUMMARY_ID_NOTIFICATION_TIMER);
        }
    }

    @Override
    public void cancelNotificationSync(NotificationTimer notificationTimer) {
        mLock.lock();
        try {
            AndroidNotification androidNotification = mAndroidNotificationRepo.get().findByGroupTagAndRefId(GROUP_KEY_NOTIFICATION_TIMER, notificationTimer.id);
            if (androidNotification != null) {
                mAndroidNotificationRepo.get().deleteNotification(androidNotification);
                cancelSystemNotifications(GROUP_KEY_NOTIFICATION_TIMER, androidNotification.requestId);
            }
        } finally {
            mLock.unlock();
        }
    }

    @Override
    public void playVoice(Intent intent) {
        Serializable serializable = intent.getSerializableExtra(KEY_INT_REQUEST_ID);
        if (serializable instanceof Integer) {
            // the follow-up's voice action carries KEY_BOOLEAN_PLAY_ANSWER_VOICE to
            // request the recorded answer file instead of the question's
            boolean playAnswer = intent.getBooleanExtra(KEY_BOOLEAN_PLAY_ANSWER_VOICE, false);
            mExecutorService.get().execute(() -> {
                mLock.lock();
                try {
                    AndroidNotification androidNotification =
                            mAndroidNotificationRepo.get().findByRequestId((int) serializable);
                    if (androidNotification != null && androidNotification.groupKey.equals(GROUP_KEY_NOTIFICATION_TIMER)) {
                        NotificationTimer notificationTimer = mNotificationTimerDao.get().findById(androidNotification.refId);
                        if (notificationTimer != null && notificationTimer.currentCardId != null) {
                            Card card = mCardDao.get().getCardByCardId(notificationTimer.currentCardId);
                            if (card != null) {
                                // play voice is recording-only: both buttons
                                // are shown exactly when the card has the
                                // recorded file, so a null file here means the
                                // card was edited since posting — a silent no-op
                                String voiceFile = playAnswer ? card.answerVoice : card.questionVoice;
                                if (voiceFile != null) {
                                    File voiceFileToPlay = playAnswer
                                            ? mCardMediaStore.get().getCardAnswerVoice(voiceFile)
                                            : mCardMediaStore.get().getCardQuestionVoice(voiceFile);
                                    mAudioService.get().playRecording(Uri.fromFile(voiceFileToPlay));
                                } else {
                                    mLogger.get().d(TAG, "No recorded voice for notification playback, cardId=" + card.id);
                                }
                            }
                        }
                    }
                } finally {
                    mLock.unlock();
                }
            });
        }
    }

    @Override
    public void gradeNotificationCard(Intent intent) {
        Serializable requestIdSerializable = intent.getSerializableExtra(KEY_INT_REQUEST_ID);
        Serializable gradeSerializable = intent.getSerializableExtra(KEY_INT_GRADE);
        if (requestIdSerializable instanceof Integer && gradeSerializable instanceof Integer) {
            int grade = (int) gradeSerializable;
            if (grade < ReviewScheduler.GRADE_AGAIN || grade > ReviewScheduler.GRADE_EASY) {
                mLogger.get().w(TAG, "Ignoring grade out of range from notification: " + grade);
                return;
            }
            int requestId = (int) requestIdSerializable;
            mExecutorService.get().execute(() -> {
                mLock.lock();
                try {
                    AndroidNotification androidNotification =
                            mAndroidNotificationRepo.get().findByRequestId(requestId);
                    if (androidNotification == null) {
                        // Record already cleaned up (double tap or expiry) — a
                        // no-op keeps the receiver idempotent.
                        return;
                    }
                    boolean graded = false;
                    GradeUndo gradeUndo = null;
                    Card card = null;
                    if (androidNotification.groupKey.equals(GROUP_KEY_NOTIFICATION_TIMER)) {
                        NotificationTimer notificationTimer = mNotificationTimerDao.get().findById(androidNotification.refId);
                        if (notificationTimer != null && notificationTimer.currentCardId != null) {
                            card = mCardDao.get().getCardByCardId(notificationTimer.currentCardId);
                            if (card != null) {
                                // Grade through the same path as the in-app test
                                // flow: updates CardReviewState and appends a
                                // ReviewLog row so statistics stay consistent.
                                // Shade grades have no reveal timing, and
                                // worker-path cards are never reversed.
                                // The returned undo payload is carried into the
                                // answer-reveal follow-up's Undo action below so
                                // the grade can be taken back from the shade.
                                gradeUndo = mStudyRepository.get().applyGrade(card.id, card.deckId, grade,
                                        new Date(), 0, 0, false);
                                graded = true;
                                // the shade grade path fires no change notifier,
                                // refresh the due-count widget directly
                                mWidgetUpdateScheduler.get().updateAll();
                            }
                        }
                    }
                    if (!graded) {
                        // Timer or card already gone — no analytics event for the
                        // grade, just clean the stale notification up as the
                        // dismiss path would.
                        mLogger.get().d(TAG, "Grade action found no card, requestId=" + requestId);
                    }
                    deleteNotificationRecordAndCancel(androidNotification);
                    if (graded) {
                        // The question notification is gone, reveal the answer in
                        // a follow-up so the answer is not lost to the grade and
                        // the shade grade can still be undone. Kept inside the
                        // same locked worker so no timer tick or other shade
                        // action can interleave between the question cleanup and
                        // the follow-up post.
                        postAnswerRevealNotification(androidNotification.refId, card, gradeUndo);
                    }
                } finally {
                    mLock.unlock();
                }
            });
        } else {
            mLogger.get().d(TAG, "Grade action missing request id or grade extra");
        }
    }

    /**
     * Posts the answer-reveal follow-up notification after a shade grade:
     * it shows the card's answer (the question notification was just
     * deleted, so without this the answer would never be shown) together
     * with an Undo action (takes the grade back via
     * {@link #undoNotificationGrade(Intent)}) and a Done action (plain
     * removal). The follow-up is intentionally silent — audio is only via
     * the Play voice action (the card's recorded answerVoice file); the
     * owner declined TTS auto-speak for the follow-up.
     * <p>
     * The follow-up gets its OWN {@code android_notification} row (same
     * TIMER groupKey, same timer refId as the question row): inserting it
     * only AFTER the question row was deleted keeps the invariant of at
     * most one live row per (TIMER groupKey, refId) — question or
     * follow-up, never both — and the next timer tick's pre-post
     * {@link #cancelNotificationSync(NotificationTimer)} (resolving
     * {@code findByGroupTagAndRefId}) cancels any lingering follow-up
     * before the next question is posted (e.g. the 10-minute AGAIN
     * re-fire). Its fresh requestId is the base of every PendingIntent
     * below; the question notification's requestId is never reused.
     * <p>
     * Must be called while holding {@link #mLock}.
     */
    private void postAnswerRevealNotification(Long timerId, Card card, GradeUndo gradeUndo) {
        // A follow-up posts a NEW system notification, so the
        // POST_NOTIFICATIONS grant must be checked here too — the existing
        // receiver paths never needed it because they only clean up
        // notifications that were already posted.
        if (ActivityCompat.checkSelfPermission(mAppContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Bitmap answerImage = null;
        Bitmap answerImageThumbnail = null;
        try {
            createNotificationTimerNotificationChannel();
            AndroidNotification followUpNotification = new AndroidNotification();
            followUpNotification.groupKey = GROUP_KEY_NOTIFICATION_TIMER;
            // same refId as the deleted question row: the follow-up belongs
            // to the same timer, so cancelNotificationSync keeps resolving it
            followUpNotification.refId = timerId;
            mAndroidNotificationRepo.get().insertNotification(followUpNotification);
            int followUpRequestId = followUpNotification.requestId;

            int intentFlag = PendingIntent.FLAG_IMMUTABLE;
            Intent contentIntent = new Intent(mAppContext, CardShowActivity.class);
            contentIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) followUpRequestId);
            PendingIntent contentPendingIntent = PendingIntent.getActivity(mAppContext, followUpRequestId, contentIntent,
                    intentFlag);
            // The Done action deliberately shares ONE PendingIntent with the
            // delete intent: same receiver component, no action, same
            // requestCode means Android's PendingIntent dedup collapses them
            // — which is safe because both do exactly the same idempotent
            // removal ({@link #removeNotification(Intent)}).
            Intent deleteIntent = new Intent(mAppContext, NotificationDeleteReceiver.class);
            deleteIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) followUpRequestId);
            PendingIntent donePendingIntent = PendingIntent.getBroadcast(mAppContext, followUpRequestId, deleteIntent,
                    intentFlag);
            // Undo must NOT collapse into the Done/delete PendingIntent: it
            // uses a different receiver plus a filterEquals-distinct action
            // (NotificationUndoGradeReceiver.buildUndoAction) and a
            // distinct requestCode. RequestCode scheme: requestId * 10 + n
            // where n mirrors the grade actions (0..3) and 4 marks the
            // follow-up's Undo — collision-free since grade max 3 < 10.
            Intent undoIntent = new Intent(mAppContext, NotificationUndoGradeReceiver.class);
            undoIntent.setAction(NotificationUndoGradeReceiver.buildUndoAction());
            undoIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) followUpRequestId);
            undoIntent.putExtra(KEY_LONG_CARD_ID, card.id);
            undoIntent.putExtra(KEY_SERIALIZABLE_GRADE_UNDO, gradeUndo);
            PendingIntent undoPendingIntent = PendingIntent.getBroadcast(mAppContext,
                    followUpRequestId * 10 + 4, undoIntent, intentFlag);
            String title = mAppContext.getString(R.string.notification_answer_title);
            // Notifications render plain text only — strip Markdown/LaTeX
            // syntax (e.g. **bold** -> bold, \(x^2\) -> readable text) so
            // users don't see raw markup in the notification body (mirrors
            // the question path).
            String content = mMarkdownRenderer.get().toPlainText(card.answer);
            NotificationCompat.Builder builder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_NOTIFICATION_TIMER)
                    .setSmallIcon(R.drawable.ic_notification_launcher)
                    .setColorized(true)
                    .setColor(mAppContext.getResources().getColor(R.color.teal_custom, mAppContext.getTheme()))
                    .setContentTitle(title)
                    .setContentText(content)
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText(content))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(contentPendingIntent)
                    .setDeleteIntent(donePendingIntent)
                    .setGroup(GROUP_KEY_NOTIFICATION_TIMER)
                    .setAutoCancel(true);
            if (card.answerImage != null) {
                File answerImageFile = mCardMediaStore.get().getCardAnswerImage(card.answerImage);
                File answerImageThumbnailFile = mCardMediaStore.get().getCardAnswerImageThumbnail(card.answerImage);
                answerImage = BitmapFactory.decodeFile(answerImageFile.getAbsolutePath());
                answerImageThumbnail = BitmapFactory.decodeFile(answerImageThumbnailFile.getAbsolutePath());
                builder.setLargeIcon(answerImageThumbnail);
                builder.setStyle(new NotificationCompat.BigPictureStyle()
                        .setSummaryText(content)
                        .bigPicture(answerImage));
            }
            builder.addAction(0, mAppContext.getString(R.string.undo), undoPendingIntent);
            builder.addAction(0, mAppContext.getString(R.string.done), donePendingIntent);
            // Play voice means the card's RECORDED answer voice file, not
            // text-to-speech. The follow-up stays on the standard builder:
            // Undo / Done / play-voice = 3 actions, exactly at the
            // platform's 3-action cap. The PendingIntent cannot collapse
            // into the Done/delete or Undo ones: a different receiver
            // component makes filterEquals differ regardless of the shared
            // requestCode scheme, and the follow-up requestId is unique to
            // this row.
            if (card.answerVoice != null) {
                Intent answerVoiceIntent = new Intent(mAppContext, NotificationPlayVoiceReceiver.class);
                answerVoiceIntent.putExtra(KEY_INT_REQUEST_ID, (Integer) followUpRequestId);
                // target the recorded ANSWER file, not the question's
                answerVoiceIntent.putExtra(KEY_BOOLEAN_PLAY_ANSWER_VOICE, true);
                PendingIntent answerVoicePendingIntent = PendingIntent.getBroadcast(mAppContext, followUpRequestId, answerVoiceIntent,
                        intentFlag);
                builder.addAction(0, mAppContext.getString(R.string.play_voice), answerVoicePendingIntent);
            }

            NotificationManagerCompat notificationManagerCompat = NotificationManagerCompat.from(mAppContext);
            notificationManagerCompat.notify(GROUP_KEY_NOTIFICATION_TIMER,
                    followUpRequestId,
                    builder.build());
            // Re-post the group summary: deleteNotificationRecordAndCancel
            // above may have cancelled it (the graded question was the last
            // timer child while the follow-up row did not exist yet).
            // Re-notifying the same summary id with the same look is
            // idempotent, exactly like the question path's post.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                NotificationCompat.Builder summaryBuilder = new NotificationCompat.Builder(mAppContext, CHANNEL_ID_NOTIFICATION_TIMER)
                        .setSmallIcon(R.drawable.ic_notification_launcher)
                        .setColorized(true)
                        .setColor(mAppContext.getColor(R.color.teal_custom))
                        .setContentTitle(mAppContext.getString(R.string.notification_title_flash_question))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setGroup(GROUP_KEY_NOTIFICATION_TIMER)
                        .setGroupSummary(true);
                notificationManagerCompat.notify(GROUP_KEY_NOTIFICATION_TIMER, GROUP_SUMMARY_ID_NOTIFICATION_TIMER, summaryBuilder.build());
            }

            // The follow-up is intentionally silent — audio is only via the
            // Play voice action (the card's recorded answerVoice file); the
            // owner declined TTS auto-speak for the follow-up.
        } finally {
            if (answerImage != null) {
                answerImage.recycle();
            }
            if (answerImageThumbnail != null) {
                answerImageThumbnail.recycle();
            }
        }
    }

    @Override
    public void undoNotificationGrade(Intent intent) {
        Serializable requestIdSerializable;
        Serializable cardIdSerializable;
        Serializable gradeUndoSerializable;
        try {
            requestIdSerializable = intent.getSerializableExtra(KEY_INT_REQUEST_ID);
            cardIdSerializable = intent.getSerializableExtra(KEY_LONG_CARD_ID);
            gradeUndoSerializable = intent.getSerializableExtra(KEY_SERIALIZABLE_GRADE_UNDO);
        } catch (Exception e) {
            // The GradeUndo extra is the first deep Serializable carried in a
            // PendingIntent: if its class graph changes across releases while
            // an old follow-up with a live Undo PendingIntent still sits in
            // the shade, deserialization throws here — treat it like every
            // other stale intent and no-op instead of crashing the receiver.
            mLogger.get().w(TAG, "Undo action extra failed to deserialize, ignoring: " + e.getMessage());
            return;
        }
        if (requestIdSerializable instanceof Integer
                && cardIdSerializable instanceof Long
                && gradeUndoSerializable instanceof GradeUndo) {
            int requestId = (int) requestIdSerializable;
            long cardId = (long) cardIdSerializable;
            GradeUndo gradeUndo = (GradeUndo) gradeUndoSerializable;
            mExecutorService.get().execute(() -> {
                mLock.lock();
                try {
                    AndroidNotification androidNotification =
                            mAndroidNotificationRepo.get().findByRequestId(requestId);
                    if (androidNotification == null) {
                        // Follow-up already removed (Done, swipe, tap or an
                        // earlier undo) — the grade stays, idempotent no-op.
                        return;
                    }
                    if (mStudyRepository.get().undoGrade(cardId, gradeUndo)) {
                        // the undone grade changed the due count again, and
                        // the undo path fires no change notifier, refresh the
                        // due-count widget directly
                        mWidgetUpdateScheduler.get().updateAll();
                    } else {
                        // The card was regraded in-app meanwhile (its latest
                        // review log row no longer matches the undo payload) —
                        // undoing now would corrupt the review history, so it
                        // is skipped. The follow-up is stale either way and is
                        // dismissed below.
                        mLogger.get().d(TAG, "Undo skipped, card " + cardId
                                + " was regraded in-app meanwhile, requestId=" + requestId);
                    }
                    deleteNotificationRecordAndCancel(androidNotification);
                } finally {
                    mLock.unlock();
                }
            });
        } else {
            mLogger.get().d(TAG, "Undo action missing request id, card id or grade undo extra");
        }
    }

    /**
     * Deletes stale {@code android_notification} rows: rows whose system
     * notification is no longer posted. Stale rows are left behind when the
     * notification disappears WITHOUT its delete/broadcast path running:
     * a force-stop (stopped-state apps drop broadcasts), dismissals through
     * a notification-listener service, deletion of the notification channel,
     * or an OEM clear-all. Process death before a broadcast is NOT a cause
     * (manifest receivers cold-start the process, so the broadcast still
     * arrives). Until swept, a stale row makes the next timer tick's
     * pre-post {@link #cancelNotificationSync(NotificationTimer)} cancel
     * nothing while the new question is posted anyway, and the requestId
     * counter keeps marching — the sweep just keeps the table consistent.
     * <p>
     * Called once at app start (the provider registers the handler eagerly
     * and kicks this off right after construction). Holding
     * {@link #mLock} for the whole sweep makes it mutually exclusive with
     * post/grade/cancel, closing the insert-before-notify race: a row
     * inserted by a concurrent post is never judged against an
     * active-notification snapshot taken before that post's notify() ran.
     * <p>
     * The sweep matches the (tag, id) PAIR of each active notification —
     * never the id alone (ids are shared across group keys). Known, accepted
     * corner (out of scope to fix): the timer group summary posts at id
     * {@link #GROUP_SUMMARY_ID_NOTIFICATION_TIMER} (= 0) with the same tag,
     * and a fresh-install requestId counter also starts at 0, so a
     * (groupKey, 0) match can come from the summary alone; the sweep errs on
     * the side of keeping such a row rather than deleting a possibly live
     * one, and the id-0 collision itself is left untouched.
     */
    @Override
    public void reconcileStaleNotifications() {
        mExecutorService.get().execute(() -> {
            mLock.lock();
            try {
                List<AndroidNotification> androidNotifications =
                        mAndroidNotificationRepo.get().getAll();
                if (androidNotifications.isEmpty()) {
                    return;
                }
                List<StatusBarNotification> activeNotifications =
                        NotificationManagerCompat.from(mAppContext).getActiveNotifications();
                for (AndroidNotification androidNotification : androidNotifications) {
                    boolean live = false;
                    for (StatusBarNotification activeNotification : activeNotifications) {
                        // every child posts notify(groupKey, requestId), so the
                        // row is live only when BOTH the tag equals its groupKey
                        // AND the id equals its requestId
                        if (androidNotification.groupKey.equals(activeNotification.getTag())
                                && activeNotification.getId() == androidNotification.requestId) {
                            live = true;
                            break;
                        }
                    }
                    if (!live) {
                        mAndroidNotificationRepo.get().deleteNotificationByRequestId(androidNotification.requestId);
                    }
                }
            } finally {
                mLock.unlock();
            }
        });
    }
}
