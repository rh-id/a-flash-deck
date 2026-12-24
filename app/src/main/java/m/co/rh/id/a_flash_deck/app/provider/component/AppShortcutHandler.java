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

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;

import androidx.annotation.RequiresApi;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.BackpressureStrategy;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.subjects.BehaviorSubject;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.CardShowActivity;
import m.co.rh.id.a_flash_deck.app.MainActivity;
import m.co.rh.id.a_flash_deck.base.constants.IntentKeys;
import m.co.rh.id.a_flash_deck.base.constants.Shortcuts;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.a_flash_deck.base.repository.StudyRepository;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderDisposable;
import m.co.rh.id.aprovider.ProviderValue;

public class AppShortcutHandler implements ProviderDisposable {
    private static final String TAG = AppShortcutHandler.class.getName();

    /**
     * Decision result of {@link #decideShortcutUpdate(boolean, String, String)}:
     * the dynamic shortcut does not exist yet and must be added.
     */
    public static final int SHORTCUT_ADD = 0;
    /**
     * Decision result of {@link #decideShortcutUpdate(boolean, String, String)}:
     * the dynamic shortcut exists but its long label changed and must be updated.
     */
    public static final int SHORTCUT_UPDATE = 1;
    /**
     * Decision result of {@link #decideShortcutUpdate(boolean, String, String)}:
     * the dynamic shortcut exists with the same label, nothing to do. Preserves
     * the ShortcutManager update quota.
     */
    public static final int SHORTCUT_SKIP = 2;

    private Context mAppContext;
    private ProviderValue<ILogger> mLogger;
    private ProviderValue<ExecutorService> mExecutorService;
    private ProviderValue<CardDao> mCardDao;
    private ProviderValue<StudyRepository> mStudyRepository;
    private DeckChangeNotifier mDeckChangeNotifier;
    private BehaviorSubject<Optional<Card>> mCardSubject;
    private CompositeDisposable mCompositeDisposable;

    public AppShortcutHandler(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mLogger = provider.lazyGet(ILogger.class);
        mExecutorService = provider.lazyGet(ExecutorService.class);
        mCardDao = provider.lazyGet(CardDao.class);
        mStudyRepository = provider.lazyGet(StudyRepository.class);
        mDeckChangeNotifier = provider.get(DeckChangeNotifier.class);
        mCardSubject = BehaviorSubject.create();
        mCompositeDisposable = new CompositeDisposable();
        init();
    }

    private void init() {
        // pinned shortcut updates react to deck changes, so only listen to
        // those flows on O+ where pinned shortcuts exist (the handler now
        // also manages the dynamic study-due shortcut, which is refreshed
        // by updateStudyDueShortcut callers instead of these flows)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mCompositeDisposable.add(
                    mDeckChangeNotifier.getDeletedDeckFlow().observeOn(AndroidSchedulers.mainThread())
                            .subscribe(this::disablePinnedShortcut)
            );
            mCompositeDisposable.add(
                    mDeckChangeNotifier.getUpdatedDeckFlow().observeOn(AndroidSchedulers.mainThread())
                            .subscribe(this::updatePinnedShortcut)
            );
        }
        // sets the initial dynamic study-due shortcut at process start;
        // dynamic shortcuts persist across process death, so this also
        // repairs a stale label left by a killed process
        mExecutorService.get().execute(() ->
                updateStudyDueShortcut(mStudyRepository.get()
                        .getLimitedDueCounts(System.currentTimeMillis())
                        .totalLimitedCount));
    }

    /**
     * Formats the long label of the dynamic study-due shortcut.
     *
     * @param template the string template, from
     *                 {@code R.string.study_due_cards_with_count}
     * @param count    the number of due/new cards to show
     * @return the formatted label, e.g. "Study due (12)"
     */
    public static String formatStudyDueLongLabel(String template, int count) {
        return String.format(template, count);
    }

    /**
     * Decides whether the dynamic study-due shortcut needs to be added,
     * updated or skipped. Pure helper so the decision is unit-testable
     * without Android classes; skipping an unchanged shortcut preserves the
     * ShortcutManager update quota.
     *
     * @param shortcutExists    true when the shortcut id already exists among
     *                          the dynamic shortcuts
     * @param existingLongLabel the current long label of the existing
     *                          shortcut, ignored when shortcutExists is false
     * @param newLongLabel      the freshly computed long label
     * @return {@link #SHORTCUT_ADD} when the shortcut is absent,
     * {@link #SHORTCUT_UPDATE} when it exists with a different label,
     * {@link #SHORTCUT_SKIP} when it exists with the same label
     */
    public static int decideShortcutUpdate(boolean shortcutExists,
                                           String existingLongLabel, String newLongLabel) {
        if (!shortcutExists) {
            return SHORTCUT_ADD;
        }
        if (!Objects.equals(existingLongLabel, newLongLabel)) {
            return SHORTCUT_UPDATE;
        }
        return SHORTCUT_SKIP;
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    public void createPinnedShortcut(Deck deck) {
        ShortcutManager shortcutManager = mAppContext.getSystemService(ShortcutManager.class);
        if (shortcutManager.isRequestPinShortcutSupported()) {
            shortcutManager.requestPinShortcut(createShortcutInfo(deck), null);
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.N_MR1)
    public ShortcutInfo createShortcutInfo(Deck deck) {
        Intent shortcutIntent = new Intent(mAppContext, CardShowActivity.class);
        shortcutIntent.setAction(Intent.ACTION_CREATE_SHORTCUT);
        shortcutIntent.putExtra(IntentKeys.LONG_DECK_ID, deck.id);
        return new ShortcutInfo.Builder(mAppContext, Shortcuts.ID_SHUFFLE_CARD_WITH_DECK_ID_ + deck.id)
                .setShortLabel(deck.name)
                .setIcon(Icon.createWithResource(mAppContext, R.drawable.ic_shuffle_black))
                .setIntent(shortcutIntent)
                .build();
    }

    public void processShortcut(Intent intent) {
        if (Intent.ACTION_CREATE_SHORTCUT.equals(intent.getAction())) {
            long deckId = intent.getLongExtra(IntentKeys.LONG_DECK_ID, Long.MIN_VALUE);
            if (deckId != Long.MIN_VALUE) {
                dispatchRandomCard(deckId);
            }
        }
    }

    private void disablePinnedShortcut(Deck deck) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ShortcutManager shortcutManager = mAppContext.getSystemService(ShortcutManager.class);
            if (shortcutManager.isRequestPinShortcutSupported()) {
                String message = mAppContext.getString(R.string.deck_was_deleted, deck.name);
                shortcutManager.disableShortcuts(Collections.singletonList(Shortcuts.ID_SHUFFLE_CARD_WITH_DECK_ID_ + deck.id),
                        message);
            }
        }
    }

    private void updatePinnedShortcut(Deck deck) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ShortcutManager shortcutManager = mAppContext.getSystemService(ShortcutManager.class);
            if (shortcutManager.isRequestPinShortcutSupported()) {
                shortcutManager.updateShortcuts(Collections.singletonList(createShortcutInfo(deck)));
            }
        }
    }

    /**
     * Adds or refreshes the dynamic "Study due" launcher shortcut so its
     * label always shows the current number of due/new cards. No-op below
     * API 25 (dynamic shortcuts do not exist). Deliberately defensive: the
     * whole ShortcutManager interaction is wrapped in a catch-all because
     * OEM ShortcutManager implementations can misbehave, and a launcher
     * shortcut must never crash its caller (e.g. the widget worker).
     * <p>
     * When {@link ShortcutManager#isRateLimitingActive()} the update is
     * silently skipped and two failure modes are accepted: if the shortcut
     * is absent it only appears once the quota resets (next app
     * foreground); if it exists with a stale label, the label self-heals on
     * the next refresh (DueCountWidgetWorker run or process start).
     * Unchanged labels are skipped (see
     * {@link #decideShortcutUpdate(boolean, String, String)}) to conserve
     * the quota, and {@link ShortcutManager#addDynamicShortcuts(List)} is
     * used instead of setDynamicShortcuts so any other dynamic shortcuts
     * are not clobbered.
     *
     * @param dueCount the current number of due/new cards within the
     *                 daily study limits
     */
    public synchronized void updateStudyDueShortcut(int dueCount) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            return;
        }
        try {
            ShortcutManager shortcutManager = mAppContext.getSystemService(ShortcutManager.class);
            if (shortcutManager == null) {
                return;
            }
            if (shortcutManager.isRateLimitingActive()) {
                return;
            }
            String newLongLabel =
                    formatStudyDueLongLabel(mAppContext.getString(R.string.study_due_cards_with_count),
                            dueCount);
            String existingLongLabel = null;
            boolean shortcutExists = false;
            List<ShortcutInfo> dynamicShortcuts = shortcutManager.getDynamicShortcuts();
            if (dynamicShortcuts != null) {
                for (ShortcutInfo shortcutInfo : dynamicShortcuts) {
                    if (Shortcuts.ID_STUDY_DUE.equals(shortcutInfo.getId())) {
                        shortcutExists = true;
                        existingLongLabel = shortcutInfo.getLongLabel() != null
                                ? shortcutInfo.getLongLabel().toString() : null;
                        break;
                    }
                }
            }
            int decision = decideShortcutUpdate(shortcutExists, existingLongLabel, newLongLabel);
            switch (decision) {
                case SHORTCUT_ADD:
                    shortcutManager.addDynamicShortcuts(
                            Collections.singletonList(createStudyDueShortcutInfo(dueCount)));
                    break;
                case SHORTCUT_UPDATE:
                    shortcutManager.updateShortcuts(
                            Collections.singletonList(createStudyDueShortcutInfo(dueCount)));
                    break;
                case SHORTCUT_SKIP:
                default:
                    // label unchanged, keep the rate-limit quota
                    break;
            }
        } catch (Throwable throwable) {
            mLogger.get().e(TAG, "Failed to update study due shortcut", throwable);
        }
    }

    /**
     * Builds the dynamic "Study due" launcher shortcut: a "Study Due Cards"
     * short label, a "Study due (n)" long label with the given due/new card
     * count and an intent that starts MainActivity's study-due flow via the
     * custom {@link Shortcuts#ACTION_STUDY_DUE} action (a custom action is
     * required because ACTION_VIEW collides with MainActivity's file-import
     * handling and ACTION_CREATE_SHORTCUT is the pinned shuffle dispatch
     * action).
     */
    @RequiresApi(api = Build.VERSION_CODES.N_MR1)
    private ShortcutInfo createStudyDueShortcutInfo(int dueCount) {
        Intent shortcutIntent = new Intent(mAppContext, MainActivity.class);
        shortcutIntent.setAction(Shortcuts.ACTION_STUDY_DUE);
        shortcutIntent.putExtra(IntentKeys.BOOLEAN_START_DUE_TEST, true);
        return new ShortcutInfo.Builder(mAppContext, Shortcuts.ID_STUDY_DUE)
                .setShortLabel(mAppContext.getString(R.string.study_due_cards))
                .setLongLabel(formatStudyDueLongLabel(
                        mAppContext.getString(R.string.study_due_cards_with_count), dueCount))
                .setIcon(Icon.createWithResource(mAppContext, R.drawable.ic_study_due_black))
                .setIntent(shortcutIntent)
                .build();
    }


    public void dispatchRandomCard(long deckId) {
        mExecutorService.get().execute(() -> {
            List<Card> cardList = mCardDao.get().getCardByDeckId(deckId);
            if (!cardList.isEmpty()) {
                if (cardList.size() > 1) {
                    Collections.shuffle(cardList);
                }
                dispatch(cardList.get(0));
            } else {
                String message = mAppContext.getString(R.string.error_no_card_from_deck);
                mLogger.get().i(TAG, message);
            }
        });
    }

    public void dispatch(Card card) {
        mCardSubject.onNext(Optional.ofNullable(card));
    }

    public Flowable<Optional<Card>> getCardFlow() {
        return Flowable.fromObservable(mCardSubject, BackpressureStrategy.BUFFER);
    }

    // FIXME: there should be some way to create queue with RX,
    //  rather than manually clean subject everytime item is processed
    public void clearEvent() {
        mCardSubject.onNext(Optional.empty());
    }

    @Override
    public void dispose(Context context) {
        mCompositeDisposable.dispose();
        mCompositeDisposable = null;
        mCardSubject.onComplete();
        mCardSubject = null;
    }
}
