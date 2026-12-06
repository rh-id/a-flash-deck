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

package m.co.rh.id.a_flash_deck.app.widget;

import android.content.Context;

import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

import co.rh.id.lib.rx3_utils.subject.QueueSubject;
import io.reactivex.rxjava3.core.BackpressureStrategy;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.a_flash_deck.base.provider.notifier.TestChangeNotifier;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderDisposable;
import m.co.rh.id.aprovider.ProviderValue;

/**
 * The single scheduler for the due-count home-screen widget.
 * All widget refreshes funnel into one WorkManager unique work name with
 * {@link ExistingWorkPolicy#REPLACE}, so bursts of deck/card/test changes
 * collapse into a single pending {@link DueCountWidgetWorker} run.
 * <p>
 * Eagerly registered (registerAsync) in the app provider module so its
 * notifier subscriptions are live for the whole process lifetime. Also owns
 * the widget-tap QueueSubject: MainActivity parses the tap intent and pushes
 * an event here, HomePage consumes it with the same delayed guard used for
 * notification taps so a cold start (splash replaces the home route after
 * 1s) never drops the tap.
 */
public class WidgetUpdateScheduler implements ProviderDisposable {
    private static final String TAG = WidgetUpdateScheduler.class.getName();

    /**
     * Unique name of the one-shot widget update work, shared by all trigger
     * paths (widget provider callbacks, in-app change notifiers, shade grades,
     * date/time changes, theme changes).
     */
    public static final String UNIQUE_WORK_NAME_UPDATE = "due_count_widget_update";

    /**
     * Unique name of the daily midnight periodic widget update work.
     */
    public static final String UNIQUE_WORK_NAME_PERIODIC = "due_count_widget_periodic_update";

    /**
     * Debounce window that collapses notifier change bursts into one refresh.
     */
    private static final long CHANGE_DEBOUNCE_MILLIS = 500;

    private final ProviderValue<WorkManager> mWorkManager;
    private final ProviderValue<ILogger> mLogger;
    private final QueueSubject<WidgetTapEvent> mWidgetTapSubject;
    private final CompositeDisposable mCompositeDisposable;

    public WidgetUpdateScheduler(Provider provider) {
        mWorkManager = provider.lazyGet(WorkManager.class);
        mLogger = provider.lazyGet(ILogger.class);
        mWidgetTapSubject = new QueueSubject<>();
        mCompositeDisposable = new CompositeDisposable();
        DeckChangeNotifier deckChangeNotifier = provider.get(DeckChangeNotifier.class);
        TestChangeNotifier testChangeNotifier = provider.get(TestChangeNotifier.class);
        // any deck/card change (added/updated/deck/move/suspend) refreshes the
        // widget counts; debounced so bulk operations (e.g. import) enqueue the
        // update work only once
        mCompositeDisposable.add(Flowable.mergeArray(
                        toObjectFlow(deckChangeNotifier.getAddedDeckFlow()),
                        toObjectFlow(deckChangeNotifier.getUpdatedDeckFlow()),
                        toObjectFlow(deckChangeNotifier.getDeletedDeckFlow()),
                        toObjectFlow(deckChangeNotifier.getAddedCardFlow()),
                        toObjectFlow(deckChangeNotifier.getUpdatedCardFlow()),
                        toObjectFlow(deckChangeNotifier.getDeletedCardFlow()),
                        toObjectFlow(deckChangeNotifier.getMovedCardFlow()),
                        toObjectFlow(deckChangeNotifier.getSuspendStateChangedFlow()))
                .debounce(CHANGE_DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS)
                .subscribe(event -> updateAll()));
        // test state changes fire per card shown (grading refreshes counts),
        // stop test refreshes too; the shade grade path fires no notifier at
        // all and is refreshed directly from AppNotificationHandler
        mCompositeDisposable.add(Flowable.mergeArray(
                        toObjectFlow(testChangeNotifier.getStopTestEventFlow()),
                        toObjectFlow(testChangeNotifier.getTestStateChangeFlow()))
                .debounce(CHANGE_DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS)
                .subscribe(event -> updateAll()));
    }

    private static Flowable<Object> toObjectFlow(Flowable<?> flow) {
        return flow.map(event -> event);
    }

    /**
     * Enqueues the widget update as unique work with REPLACE policy: any
     * pending update is replaced, so rapid triggers result in a single fresh
     * run. Safe to call from any thread, no-op when no widget instance is
     * placed (the worker itself checks).
     */
    public void updateAll() {
        try {
            mWorkManager.get().enqueueUniqueWork(UNIQUE_WORK_NAME_UPDATE,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequest.from(DueCountWidgetWorker.class));
        } catch (Throwable throwable) {
            mLogger.get().e(TAG, "Failed to enqueue due count widget update", throwable);
        }
    }

    /**
     * Schedules the daily periodic update, anchored to the next local
     * midnight (period 24h). KEEP policy keeps the existing schedule when
     * re-called (e.g. first widget added again after all were removed).
     */
    public void scheduleDailyUpdate() {
        try {
            Calendar nextMidnight = Calendar.getInstance();
            nextMidnight.set(Calendar.HOUR_OF_DAY, 0);
            nextMidnight.set(Calendar.MINUTE, 0);
            nextMidnight.set(Calendar.SECOND, 0);
            nextMidnight.set(Calendar.MILLISECOND, 0);
            // today's midnight is in the past (or now), anchor to tomorrow's
            nextMidnight.add(Calendar.DAY_OF_YEAR, 1);
            long initialDelay = nextMidnight.getTimeInMillis() - System.currentTimeMillis();
            PeriodicWorkRequest periodicWorkRequest =
                    new PeriodicWorkRequest.Builder(DueCountWidgetWorker.class, 24, TimeUnit.HOURS)
                            .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
                            .addTag(TAG)
                            .build();
            mWorkManager.get().enqueueUniquePeriodicWork(UNIQUE_WORK_NAME_PERIODIC,
                    ExistingPeriodicWorkPolicy.KEEP, periodicWorkRequest);
        } catch (Throwable throwable) {
            mLogger.get().e(TAG, "Failed to schedule due count widget daily update", throwable);
        }
    }

    /**
     * Cancels the daily periodic update (last widget instance removed).
     */
    public void cancelDailyUpdate() {
        try {
            mWorkManager.get().cancelUniqueWork(UNIQUE_WORK_NAME_PERIODIC);
        } catch (Throwable throwable) {
            mLogger.get().e(TAG, "Failed to cancel due count widget daily update", throwable);
        }
    }

    /**
     * Called by MainActivity for the widget totals-row tap (study all due
     * cards). The event is queued until HomePage subscribes, so a tap during
     * cold start (before the 1s splash finished) is never lost.
     */
    public void pushGlobalStudyTap() {
        mWidgetTapSubject.onNext(new WidgetTapEvent(WidgetTapEvent.GLOBAL_TAP));
    }

    /**
     * Called by MainActivity for a widget deck-row tap (study that deck's due
     * cards). The event is queued until HomePage subscribes.
     */
    public void pushDeckStudyTap(long deckId) {
        mWidgetTapSubject.onNext(new WidgetTapEvent(deckId));
    }

    /**
     * Flow of widget taps consumed by HomePage.
     */
    public Flowable<WidgetTapEvent> getWidgetTapEventFlow() {
        return Flowable.fromObservable(mWidgetTapSubject, BackpressureStrategy.BUFFER);
    }

    @Override
    public void dispose(Context context) {
        mCompositeDisposable.dispose();
        mCompositeDisposable.clear();
        mWidgetTapSubject.onComplete();
    }

    /**
     * A tap on the due-count widget. {@code deckId} is
     * {@link #GLOBAL_TAP} for the totals row, otherwise the tapped deck's id.
     */
    public static class WidgetTapEvent {
        public static final long GLOBAL_TAP = -1;

        public final long deckId;

        public WidgetTapEvent(long deckId) {
            this.deckId = deckId;
        }

        public boolean isGlobalTap() {
            return deckId == GLOBAL_TAP;
        }
    }
}
