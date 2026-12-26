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

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;

import androidx.appcompat.app.AppCompatDelegate;

import java.util.Calendar;
import java.util.Date;
import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.subjects.BehaviorSubject;
import m.co.rh.id.a_flash_deck.base.util.FsrsParams;
import m.co.rh.id.a_flash_deck.base.util.SchedulerMode;
import m.co.rh.id.a_flash_deck.base.util.TestMode;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderValue;

public class AppSharedPreferences {
    private static final String SHARED_PREFERENCES_NAME = "AppSharedPreferences";
    private ProviderValue<ExecutorService> mExecutorService;
    private ProviderValue<Handler> mHandler;
    private SharedPreferences mSharedPreferences;

    private int mSelectedTheme;
    private String mSelectedThemeKey;

    /** Default: Material You dynamic colors are enabled (when supported by the device). */
    public static final boolean DEFAULT_DYNAMIC_COLORS_ENABLED = true;

    private boolean mDynamicColorsEnabled;
    private String mDynamicColorsEnabledKey;

    private Date mNotificationStartTime;
    private String mNotificationStartTimeKey;

    private Date mNotificationEndTime;
    private String mNotificationEndTimeKey;

    private boolean mIsNotificationPermissionRequested;
    private String mIsNotificationPermissionRequestedKey;

    /** Default scheduler mode: classic SM-2-lite. */
    public static final int DEFAULT_SCHEDULER_MODE = SchedulerMode.SM2;

    private int mSchedulerMode;
    private String mSchedulerModeKey;

    private double mDesiredRetention;
    private String mDesiredRetentionKey;

    /** Default: text-to-speech playback is enabled. */
    public static final boolean DEFAULT_TTS_ENABLED = true;

    private boolean mTtsEnabled;
    private String mTtsEnabledKey;
    // live change notifications for ttsEnabled, seeded with the default and
    // re-seeded with the stored value in initValue()
    private final BehaviorSubject<Boolean> mTtsEnabledSubject =
            BehaviorSubject.createDefault(DEFAULT_TTS_ENABLED);

    /** Default: text-to-speech autoplay is disabled. */
    public static final boolean DEFAULT_TTS_AUTOPLAY_ENABLED = false;

    private boolean mTtsAutoplayEnabled;
    private String mTtsAutoplayEnabledKey;

    /** Default test mode: classic self-graded. */
    public static final int DEFAULT_LAST_TEST_MODE = TestMode.SELF_GRADE;

    private int mLastTestMode;
    private String mLastTestModeKey;

    /**
     * Default daily new-card limit pre-filled for newly created decks,
     * 0 = unlimited.
     */
    public static final int DEFAULT_NEW_CARDS_PER_DAY = 20;

    /**
     * Default daily review limit pre-filled for newly created decks,
     * 0 = unlimited.
     */
    public static final int DEFAULT_MAX_REVIEWS_PER_DAY = 200;

    private int mNewCardsPerDay;
    private String mNewCardsPerDayKey;

    private int mMaxReviewsPerDay;
    private String mMaxReviewsPerDayKey;

    /**
     * "Open links in" mode: open links in the device default browser via a raw
     * {@code ACTION_VIEW} intent. This is the default so existing users keep
     * the exact behavior they always had.
     */
    public static final int MODE_DEFAULT_BROWSER = 0;
    /**
     * "Open links in" mode: open links in a Custom Tabs session of a browser
     * that declares Custom Tabs support. When no such browser is installed the
     * launcher falls back to {@link #MODE_DEFAULT_BROWSER} at click time (see
     * app/util/OpenLinkPolicy).
     */
    public static final int MODE_CUSTOM_TABS = 1;

    /** Default "Open links in" mode: the device default browser. */
    public static final int DEFAULT_OPEN_LINKS_MODE = MODE_DEFAULT_BROWSER;

    private int mOpenLinksMode;
    private String mOpenLinksModeKey;

    public AppSharedPreferences(Provider provider) {
        mExecutorService = provider.lazyGet(ExecutorService.class);
        mHandler = provider.lazyGet(Handler.class);
        mSharedPreferences = provider.getContext().getSharedPreferences(
                SHARED_PREFERENCES_NAME, Context.MODE_PRIVATE);
        initValue();
    }

    private void initValue() {
        mSelectedThemeKey = SHARED_PREFERENCES_NAME
                + ".selectedTheme";
        mNotificationStartTimeKey = SHARED_PREFERENCES_NAME
                + ".notificationStartTime";
        mNotificationEndTimeKey = SHARED_PREFERENCES_NAME
                + ".notificationEndTime";

        int selectedTheme = mSharedPreferences.getInt(
                mSelectedThemeKey,
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        setSelectedTheme(selectedTheme);

        mDynamicColorsEnabledKey = SHARED_PREFERENCES_NAME
                + ".dynamicColorsEnabled";
        boolean dynamicColorsEnabled = mSharedPreferences.getBoolean(
                mDynamicColorsEnabledKey,
                DEFAULT_DYNAMIC_COLORS_ENABLED);
        dynamicColorsEnabled(dynamicColorsEnabled);

        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 6);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        long notificationStartTime = mSharedPreferences.getLong(mNotificationStartTimeKey,
                calendar.getTime().getTime());
        notificationStartTime(notificationStartTime);

        calendar.set(Calendar.HOUR_OF_DAY, 21);
        long notificationEndTime = mSharedPreferences.getLong(mNotificationEndTimeKey,
                calendar.getTime().getTime());
        notificationEndTime(notificationEndTime);

        mIsNotificationPermissionRequestedKey = SHARED_PREFERENCES_NAME
                + ".isNotificationPermissionRequested";
        boolean isNotificationPermissionRequested = mSharedPreferences.getBoolean(
                mIsNotificationPermissionRequestedKey,
                false);
        isNotificationPermissionRequested(isNotificationPermissionRequested);

        mSchedulerModeKey = SHARED_PREFERENCES_NAME
                + ".schedulerMode";
        int schedulerMode = mSharedPreferences.getInt(
                mSchedulerModeKey,
                DEFAULT_SCHEDULER_MODE);
        schedulerMode(schedulerMode);

        mDesiredRetentionKey = SHARED_PREFERENCES_NAME
                + ".desiredRetention";
        double desiredRetention = Double.longBitsToDouble(
                mSharedPreferences.getLong(mDesiredRetentionKey,
                        Double.doubleToLongBits(
                                FsrsParams.DEFAULT_DESIRED_RETENTION)));
        desiredRetention(desiredRetention);

        mTtsEnabledKey = SHARED_PREFERENCES_NAME
                + ".ttsEnabled";
        boolean ttsEnabled = mSharedPreferences.getBoolean(
                mTtsEnabledKey,
                DEFAULT_TTS_ENABLED);
        ttsEnabled(ttsEnabled);
        mTtsEnabledSubject.onNext(ttsEnabled);

        mTtsAutoplayEnabledKey = SHARED_PREFERENCES_NAME
                + ".ttsAutoplayEnabled";
        boolean ttsAutoplayEnabled = mSharedPreferences.getBoolean(
                mTtsAutoplayEnabledKey,
                DEFAULT_TTS_AUTOPLAY_ENABLED);
        ttsAutoplayEnabled(ttsAutoplayEnabled);

        mLastTestModeKey = SHARED_PREFERENCES_NAME
                + ".lastTestMode";
        int lastTestMode = mSharedPreferences.getInt(
                mLastTestModeKey,
                DEFAULT_LAST_TEST_MODE);
        lastTestMode(lastTestMode);

        mNewCardsPerDayKey = SHARED_PREFERENCES_NAME
                + ".newCardsPerDay";
        int newCardsPerDay = mSharedPreferences.getInt(
                mNewCardsPerDayKey,
                DEFAULT_NEW_CARDS_PER_DAY);
        newCardsPerDay(newCardsPerDay);

        mMaxReviewsPerDayKey = SHARED_PREFERENCES_NAME
                + ".maxReviewsPerDay";
        int maxReviewsPerDay = mSharedPreferences.getInt(
                mMaxReviewsPerDayKey,
                DEFAULT_MAX_REVIEWS_PER_DAY);
        maxReviewsPerDay(maxReviewsPerDay);

        mOpenLinksModeKey = SHARED_PREFERENCES_NAME
                + ".openLinksMode";
        int openLinksMode = mSharedPreferences.getInt(
                mOpenLinksModeKey,
                DEFAULT_OPEN_LINKS_MODE);
        openLinksMode(openLinksMode);
    }

    private void selectedTheme(int setting) {
        mSelectedTheme = setting;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mSelectedThemeKey, setting)
                        .commit());
    }

    public void setSelectedTheme(int setting) {
        selectedTheme(setting);
        mHandler.get().post(() ->
                AppCompatDelegate.setDefaultNightMode(setting));
    }

    public int getSelectedTheme() {
        return mSelectedTheme;
    }

    private void dynamicColorsEnabled(boolean enabled) {
        mDynamicColorsEnabled = enabled;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putBoolean(mDynamicColorsEnabledKey, enabled)
                        .commit());
    }

    public void setDynamicColorsEnabled(boolean enabled) {
        dynamicColorsEnabled(enabled);
    }

    public boolean isDynamicColorsEnabled() {
        return mDynamicColorsEnabled;
    }

    private void notificationStartTime(long timeUtc) {
        mNotificationStartTime = new Date(timeUtc);
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putLong(mNotificationStartTimeKey,
                        mNotificationStartTime.getTime())
                        .commit());
    }

    public void setNotificationStartTime(long timeUtc) {
        notificationStartTime(timeUtc);
    }

    public void setNotificationStartTime(int hourOfDay, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        setNotificationStartTime(calendar.getTimeInMillis());
    }

    public Date getNotificationStartTime() {
        return mNotificationStartTime;
    }

    public int getNotificationStartTimeHourOfDay() {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(mNotificationStartTime);
        return calendar.get(Calendar.HOUR_OF_DAY);
    }

    public int getNotificationStartTimeMinute() {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(mNotificationStartTime);
        return calendar.get(Calendar.MINUTE);
    }

    public int getNotificationEndTimeHourOfDay() {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(mNotificationEndTime);
        return calendar.get(Calendar.HOUR_OF_DAY);
    }

    public int getNotificationEndTimeMinute() {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(mNotificationEndTime);
        return calendar.get(Calendar.MINUTE);
    }

    private void notificationEndTime(long timeUtc) {
        mNotificationEndTime = new Date(timeUtc);
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putLong(mNotificationEndTimeKey,
                        mNotificationEndTime.getTime())
                        .commit());
    }

    public void setNotificationEndTime(long timeUtc) {
        notificationEndTime(timeUtc);
    }

    public void setNotificationEndTime(int hourOfDay, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        setNotificationEndTime(calendar.getTimeInMillis());
    }

    public Date getNotificationEndTime() {
        return mNotificationEndTime;
    }

    private void isNotificationPermissionRequested(boolean requested) {
        mIsNotificationPermissionRequested = requested;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putBoolean(mIsNotificationPermissionRequestedKey, requested)
                        .commit());
    }

    public void setNotificationPermissionRequested(boolean requested) {
        isNotificationPermissionRequested(requested);
    }

    public boolean isNotificationPermissionRequested() {
        return mIsNotificationPermissionRequested;
    }

    private void schedulerMode(int mode) {
        // normalize any value outside SchedulerMode.SM2/FSRS (e.g. a
        // corrupt stored value) to the default SM-2 mode
        int normalizedMode = mode != SchedulerMode.SM2
                && mode != SchedulerMode.FSRS
                ? SchedulerMode.SM2 : mode;
        mSchedulerMode = normalizedMode;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mSchedulerModeKey, normalizedMode)
                        .commit());
    }

    public void setSchedulerMode(int mode) {
        schedulerMode(mode);
    }

    /**
     * @return the active scheduler mode, always
     * SchedulerMode.SM2 or SchedulerMode.FSRS
     */
    public int getSchedulerMode() {
        return mSchedulerMode;
    }

    private void desiredRetention(double retention) {
        mDesiredRetention = FsrsParams.clampDesiredRetention(retention);
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putLong(mDesiredRetentionKey,
                        Double.doubleToLongBits(mDesiredRetention))
                        .commit());
    }

    public void setDesiredRetention(double retention) {
        desiredRetention(retention);
    }

    /**
     * @return the FSRS desired retention, always clamped to
     * [FsrsParams.DESIRED_RETENTION_MIN, FsrsParams.DESIRED_RETENTION_MAX]
     */
    public double getDesiredRetention() {
        return mDesiredRetention;
    }

    private void ttsEnabled(boolean enabled) {
        mTtsEnabled = enabled;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putBoolean(mTtsEnabledKey, enabled)
                        .commit());
    }

    public void setTtsEnabled(boolean enabled) {
        ttsEnabled(enabled);
        mTtsEnabledSubject.onNext(enabled);
    }

    public boolean isTtsEnabled() {
        return mTtsEnabled;
    }

    /**
     * Emits the current ttsEnabled value on subscribe and on every
     * {@link #setTtsEnabled(boolean)} change
     */
    public BehaviorSubject<Boolean> getTtsEnabledSubject() {
        return mTtsEnabledSubject;
    }

    private void ttsAutoplayEnabled(boolean enabled) {
        mTtsAutoplayEnabled = enabled;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putBoolean(mTtsAutoplayEnabledKey, enabled)
                        .commit());
    }

    public void setTtsAutoplayEnabled(boolean enabled) {
        ttsAutoplayEnabled(enabled);
    }

    public boolean isTtsAutoplayEnabled() {
        return mTtsAutoplayEnabled;
    }

    private void lastTestMode(int mode) {
        // normalize any value outside TestMode.SELF_GRADE/MULTIPLE_CHOICE
        // (e.g. a corrupt stored value) to the default self-grade mode
        int normalizedMode = TestMode.normalize(mode);
        mLastTestMode = normalizedMode;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mLastTestModeKey, normalizedMode)
                        .commit());
    }

    public void setLastTestMode(int mode) {
        lastTestMode(mode);
    }

    /**
     * @return the last used test mode, always
     * TestMode.SELF_GRADE or TestMode.MULTIPLE_CHOICE
     */
    public int getLastTestMode() {
        return TestMode.normalize(mLastTestMode);
    }

    private void newCardsPerDay(int limit) {
        // normalize any negative value (e.g. a corrupt stored value) to
        // unlimited
        int normalizedLimit = Math.max(0, limit);
        mNewCardsPerDay = normalizedLimit;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mNewCardsPerDayKey, normalizedLimit)
                        .commit());
    }

    public void setNewCardsPerDay(int limit) {
        newCardsPerDay(limit);
    }

    /**
     * @return the global default daily new-card limit pre-filled for newly
     * created decks, always >= 0 (0 = unlimited)
     */
    public int getNewCardsPerDay() {
        return mNewCardsPerDay;
    }

    private void maxReviewsPerDay(int limit) {
        // normalize any negative value (e.g. a corrupt stored value) to
        // unlimited
        int normalizedLimit = Math.max(0, limit);
        mMaxReviewsPerDay = normalizedLimit;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mMaxReviewsPerDayKey, normalizedLimit)
                        .commit());
    }

    public void setMaxReviewsPerDay(int limit) {
        maxReviewsPerDay(limit);
    }

    /**
     * @return the global default daily review limit pre-filled for newly
     * created decks, always >= 0 (0 = unlimited)
     */
    public int getMaxReviewsPerDay() {
        return mMaxReviewsPerDay;
    }

    private void openLinksMode(int mode) {
        // normalize any value outside MODE_DEFAULT_BROWSER/MODE_CUSTOM_TABS
        // (e.g. a corrupt stored value) to the default-browser mode
        int normalizedMode = mode != MODE_DEFAULT_BROWSER
                && mode != MODE_CUSTOM_TABS
                ? MODE_DEFAULT_BROWSER : mode;
        mOpenLinksMode = normalizedMode;
        mExecutorService.get().execute(() ->
                mSharedPreferences.edit().putInt(mOpenLinksModeKey, normalizedMode)
                        .commit());
    }

    public void setOpenLinksMode(int mode) {
        openLinksMode(mode);
    }

    /**
     * @return the "Open links in" mode, always
     * MODE_DEFAULT_BROWSER or MODE_CUSTOM_TABS
     */
    public int getOpenLinksMode() {
        return mOpenLinksMode;
    }
}
