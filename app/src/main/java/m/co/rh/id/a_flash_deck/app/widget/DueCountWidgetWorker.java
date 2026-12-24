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

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.material.color.DynamicColors;

import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.MainActivity;
import m.co.rh.id.a_flash_deck.app.provider.component.AppShortcutHandler;
import m.co.rh.id.a_flash_deck.base.BaseApplication;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.constants.IntentKeys;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.model.DeckDueCount;
import m.co.rh.id.a_flash_deck.base.model.LimitedDueCounts;
import m.co.rh.id.a_flash_deck.base.repository.StudyRepository;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;

/**
 * The single writer of the due-count home-screen widget. Always enqueued as
 * the unique work {@link WidgetUpdateScheduler#UNIQUE_WORK_NAME_UPDATE} with
 * REPLACE policy, so only one instance runs at a time. Queries the due/new
 * counts plus deck names, builds the RemoteViews (with colors resolved for
 * the in-app theme override, since RemoteViews have no Activity theme) and
 * updates every placed instance of {@link DueCountWidgetProvider}. Also
 * refreshes the dynamic "Study due" launcher shortcut label (even when no
 * widget is placed; DateTimeChangeReceiver's DATE_CHANGED broadcast keeps it
 * fresh across midnight via updateAll()).
 */
public class DueCountWidgetWorker extends Worker {
    public static final String TAG = DueCountWidgetWorker.class.getName();

    /**
     * Number of fixed deck rows in the widget layout.
     */
    private static final int MAX_DECK_ROWS = 3;
    /**
     * requestCode of the totals-row tap PendingIntent. Deck rows use
     * {@code (int) deckId} instead: Android dedupes PendingIntents by
     * requestCode + Intent.filterEquals (extras are ignored), and Room deck
     * ids start at 1, so the two requestCode spaces never collide.
     */
    private static final int REQUEST_CODE_GLOBAL_TAP = 0;
    /**
     * Height budget constants for the max-visible-rows computation
     * (header stats bar / bottom caption / one deck row), matching the
     * layout's padding and text sizes.
     */
    private static final int HEADER_HEIGHT_DP = 48;
    private static final int CAPTION_HEIGHT_DP = 24;
    private static final int ROW_HEIGHT_DP = 36;

    private static final int DOT_DUE_ID = R.id.widget_dot_due;
    private static final int DOT_NEW_ID = R.id.widget_dot_new;
    private static final int HEADER_SEPARATOR_ID = R.id.widget_separator_header;
    private static final int[] DECK_ROW_IDS = {
            R.id.widget_deck_row_1, R.id.widget_deck_row_2, R.id.widget_deck_row_3};
    private static final int[] DECK_NAME_IDS = {
            R.id.widget_deck_name_1, R.id.widget_deck_name_2, R.id.widget_deck_name_3};
    private static final int[] DECK_COUNT_IDS = {
            R.id.widget_deck_count_1, R.id.widget_deck_count_2, R.id.widget_deck_count_3};
    private static final int[] ROW_SEPARATOR_IDS = {
            R.id.widget_row_separator_1, R.id.widget_row_separator_2, R.id.widget_row_separator_3};

    public DueCountWidgetWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        Provider provider = BaseApplication.of(appContext).getProvider();
        ILogger logger = provider.get(ILogger.class);
        try {
            AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(appContext);
            ComponentName componentName = new ComponentName(appContext, DueCountWidgetProvider.class);
            int[] widgetIds = appWidgetManager.getAppWidgetIds(componentName);

            StudyRepository studyRepository = provider.get(StudyRepository.class);
            long now = System.currentTimeMillis();
            // limited counts: the widget shows the same numbers a study
            // session started right now would actually contain
            LimitedDueCounts limitedDueCounts = studyRepository.getLimitedDueCounts(now);
            int totalDueOrNew = limitedDueCounts.totalLimitedCount;

            // refresh the dynamic "Study due" launcher shortcut even when no
            // widget is placed; wrapped in its own try/catch so a shortcut
            // failure never fails the widget work
            try {
                provider.get(AppShortcutHandler.class)
                        .updateStudyDueShortcut(totalDueOrNew);
            } catch (Throwable throwable) {
                logger.e(TAG, "Failed to update study due shortcut", throwable);
            }

            if (widgetIds.length == 0) {
                // no widget placed, nothing to update
                logger.d(TAG, "No due count widget placed, skipping update");
                return Result.success();
            }

            AppSharedPreferences appSharedPreferences = provider.get(AppSharedPreferences.class);
            DeckDao deckDao = provider.get(DeckDao.class);

            // separate "new" figure: true selectable new count capped by the
            // remaining total new allowance
            int totalNew = Math.min(limitedDueCounts.trueNewSelectableCount,
                    limitedDueCounts.remainingNewAllowance);
            int totalDue = Math.max(0, totalDueOrNew - totalNew);

            List<DeckDueCount> deckCounts = limitedDueCounts.deckLimitedCounts;
            Map<Long, String> deckNames = new LinkedHashMap<>();
            for (Deck deck : deckDao.getAllDecks()) {
                deckNames.put(deck.id, deck.name);
            }
            for (DeckDueCount deckDueCount : deckCounts) {
                deckDueCount.deckName = deckNames.get(deckDueCount.deckId);
            }
            // top decks first, tie-break by deck id for a stable order
            Collections.sort(deckCounts, (o1, o2) -> {
                int byCount = Integer.compare(o2.count, o1.count);
                return byCount != 0 ? byCount : Long.compare(o1.deckId, o2.deckId);
            });

            // per-instance RemoteViews: the collapsed state depends on each
            // instance's own height (instances can be resized independently)
            for (int appWidgetId : widgetIds) {
                int minHeightDp = appWidgetManager.getAppWidgetOptions(appWidgetId)
                        .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
                boolean compactHeight = isCompactHeight(minHeightDp);
                int maxVisibleRows = compactHeight
                        ? 0 : computeMaxVisibleRows(minHeightDp);
                RemoteViews remoteViews = buildRemoteViews(appContext, appSharedPreferences,
                        totalDue, totalNew, deckCounts, now, compactHeight, maxVisibleRows);
                appWidgetManager.updateAppWidget(appWidgetId, remoteViews);
            }
        } catch (Throwable throwable) {
            logger.e(TAG, "Failed to update due count widget", throwable);
            return Result.retry();
        }
        return Result.success();
    }

    /**
     * Builds the widget RemoteViews. All colors are resolved programmatically
     * (from a configuration context carrying the in-app night mode override
     * and, on Android 12+, from the Material You system palette) because
     * RemoteViews are inflated by the launcher with the launcher's own
     * configuration and would otherwise ignore the in-app theme setting.
     */
    private RemoteViews buildRemoteViews(Context appContext, AppSharedPreferences appSharedPreferences,
                                         int totalDue, int totalNew,
                                         List<DeckDueCount> deckCounts, long updatedAt,
                                         boolean compactHeight, int maxVisibleRows) {
        Context themedContext = createThemedContext(appContext, appSharedPreferences.getSelectedTheme());
        // night bits of the themed configuration = the in-app theme override
        // (MODE_NIGHT_FOLLOW_SYSTEM passes the system night mode through)
        boolean isDark = (themedContext.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        WidgetPalette palette = resolveWidgetPalette(themedContext, appSharedPreferences, isDark);

        RemoteViews remoteViews = new RemoteViews(appContext.getPackageName(), R.layout.widget_due_counts);
        // RemoteViews resource references resolve at INFLATION time in the
        // host (launcher) context, which follows the SYSTEM night mode and
        // can never follow the in-app theme override - while the colors set
        // below are explicit values resolved for the in-app override. Mixing
        // the daynight-aware drawable with those colors produced white-on-
        // white widgets when in-app dark and system light disagreed, so ALL
        // light/dark drawables (background, stat dots, count badges) are
        // picked here BY ID (build-time decision in our process, only the
        // resolution of that single drawable then happens in the host).
        if (palette.systemPalette) {
            // Material You path: flat system-palette color. Android 12+
            // launchers clip widget corners, so the rounded drawable is not
            // needed and the tinted container reads correctly.
            remoteViews.setInt(R.id.widget_root, "setBackgroundColor", palette.background);
        } else if (isDark) {
            remoteViews.setInt(R.id.widget_root, "setBackgroundResource",
                    R.drawable.widget_background_dark);
        } else {
            remoteViews.setInt(R.id.widget_root, "setBackgroundResource",
                    R.drawable.widget_background_light);
        }

        // header stats bar: colored dots (ID-selected) + numbers + labels
        remoteViews.setInt(DOT_DUE_ID, "setBackgroundResource", isDark
                ? R.drawable.widget_dot_due_dark : R.drawable.widget_dot_due_light);
        remoteViews.setInt(DOT_NEW_ID, "setBackgroundResource", isDark
                ? R.drawable.widget_dot_new_dark : R.drawable.widget_dot_new_light);
        remoteViews.setTextViewText(R.id.widget_total_due_value, String.valueOf(totalDue));
        remoteViews.setTextViewText(R.id.widget_total_new_value, String.valueOf(totalNew));
        remoteViews.setTextColor(R.id.widget_total_due_value, palette.primaryText);
        remoteViews.setTextColor(R.id.widget_total_new_value, palette.primaryText);
        remoteViews.setTextColor(R.id.widget_due_label, palette.secondaryText);
        remoteViews.setTextColor(R.id.widget_new_label, palette.secondaryText);
        remoteViews.setInt(HEADER_SEPARATOR_ID, "setBackgroundColor", palette.separatorColor);

        // totals row tap: study all due cards of all decks
        Intent totalsIntent = new Intent(appContext, MainActivity.class);
        totalsIntent.putExtra(IntentKeys.BOOLEAN_START_DUE_TEST, true);
        PendingIntent totalsPendingIntent = PendingIntent.getActivity(appContext,
                REQUEST_CODE_GLOBAL_TAP, totalsIntent, PendingIntent.FLAG_IMMUTABLE);
        remoteViews.setOnClickPendingIntent(R.id.widget_totals_row, totalsPendingIntent);

        // rows and empty state. Empty (no due/new at all): header stays
        // (0/0), rows+separators hidden, message centered in the leftover
        // space. Compact: rows+separators+empty hidden (header + caption
        // only). Otherwise rows show up to maxVisibleRows so the widget
        // never clips mid-row.
        boolean isEmpty = !compactHeight && totalDue + totalNew == 0;
        if (isEmpty) {
            remoteViews.setViewVisibility(R.id.widget_empty_text, View.VISIBLE);
        } else {
            remoteViews.setViewVisibility(R.id.widget_empty_text, View.GONE);
        }
        remoteViews.setTextColor(R.id.widget_empty_text, palette.secondaryText);
        for (int row = 0; row < MAX_DECK_ROWS; row++) {
            int rowId = DECK_ROW_IDS[row];
            boolean rowVisible = !compactHeight && !isEmpty
                    && row < deckCounts.size() && row < maxVisibleRows;
            if (rowVisible) {
                DeckDueCount deckDueCount = deckCounts.get(row);
                remoteViews.setViewVisibility(rowId, View.VISIBLE);
                remoteViews.setTextViewText(DECK_NAME_IDS[row],
                        deckDueCount.deckName != null ? deckDueCount.deckName : "");
                remoteViews.setTextViewText(DECK_COUNT_IDS[row], String.valueOf(deckDueCount.count));
                remoteViews.setTextColor(DECK_NAME_IDS[row], palette.primaryText);
                // pill badge: fixed teal accent in ALL modes incl. Material
                // You (semantic brand accent), ID-selected light/dark pair
                remoteViews.setTextColor(DECK_COUNT_IDS[row], palette.badgeTextColor);
                remoteViews.setInt(DECK_COUNT_IDS[row], "setBackgroundResource", isDark
                        ? R.drawable.widget_badge_dark : R.drawable.widget_badge_light);
                // deck row tap: study that deck's due cards. Same intent class
                // as the totals tap (filterEquals deliberately collides), the
                // deck id as requestCode provides the uniqueness.
                Intent deckIntent = new Intent(appContext, MainActivity.class);
                deckIntent.putExtra(IntentKeys.LONG_DECK_ID, deckDueCount.deckId);
                PendingIntent deckPendingIntent = PendingIntent.getActivity(appContext,
                        (int) deckDueCount.deckId, deckIntent, PendingIntent.FLAG_IMMUTABLE);
                remoteViews.setOnClickPendingIntent(rowId, deckPendingIntent);
                // between-row separator: GONE when the row above is hidden
                remoteViews.setInt(ROW_SEPARATOR_IDS[row], "setBackgroundColor",
                        palette.separatorColor);
                remoteViews.setViewVisibility(ROW_SEPARATOR_IDS[row], View.VISIBLE);
            } else {
                remoteViews.setViewVisibility(rowId, View.GONE);
                remoteViews.setViewVisibility(ROW_SEPARATOR_IDS[row], View.GONE);
            }
        }

        remoteViews.setTextColor(R.id.widget_updated_caption, palette.secondaryText);
        remoteViews.setTextViewText(R.id.widget_updated_caption,
                themedContext.getString(R.string.widget_updated_at, formatTime(themedContext, updatedAt)));
        return remoteViews;
    }

    /**
     * Returns a configuration context whose night mode reflects the in-app
     * theme override: MODE_NIGHT_NO/YES force the day/night resource variants,
     * MODE_NIGHT_FOLLOW_SYSTEM keeps the system-derived bits of the base
     * configuration. daynight_* color resources resolve accordingly.
     */
    private Context createThemedContext(Context base, int appTheme) {
        Configuration configuration = new Configuration(base.getResources().getConfiguration());
        int nightBits = configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (appTheme == AppCompatDelegate.MODE_NIGHT_NO) {
            nightBits = Configuration.UI_MODE_NIGHT_NO;
        } else if (appTheme == AppCompatDelegate.MODE_NIGHT_YES) {
            nightBits = Configuration.UI_MODE_NIGHT_YES;
        }
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightBits;
        return base.createConfigurationContext(configuration);
    }

    /**
     * Resolves the widget palette. Material You (device + user setting; both
     * gates imply Android 12+ so the android system_* palette resources are
     * guaranteed to exist) governs ONLY the background surface; everything
     * else uses the fixed light/dark foreground palette (plain constants in
     * app colors.xml, resolved in the themed context for the in-app override)
     * with the count badge/dots as the fixed teal brand accent in ALL modes
     * incl. Material You.
     */
    private WidgetPalette resolveWidgetPalette(Context themedContext, AppSharedPreferences appSharedPreferences,
                                               boolean isDark) {
        WidgetPalette palette = new WidgetPalette();
        if (appSharedPreferences.isDynamicColorsEnabled()
                && DynamicColors.isDynamicColorAvailable()) {
            palette.systemPalette = true;
            palette.background = themedContext.getColor(isDark
                    ? android.R.color.system_accent1_700
                    : android.R.color.system_accent1_100);
        }
        if (isDark) {
            palette.primaryText = themedContext.getColor(R.color.widget_text_primary_dark);
            palette.secondaryText = themedContext.getColor(R.color.widget_text_secondary_dark);
            palette.separatorColor = themedContext.getColor(R.color.widget_separator_dark);
            palette.badgeTextColor = themedContext.getColor(R.color.widget_badge_text_dark);
        } else {
            palette.primaryText = themedContext.getColor(R.color.widget_text_primary_light);
            palette.secondaryText = themedContext.getColor(R.color.widget_text_secondary_light);
            palette.separatorColor = themedContext.getColor(R.color.widget_separator_light);
            palette.badgeTextColor = themedContext.getColor(R.color.widget_badge_text_light);
        }
        return palette;
    }

    /**
     * True when the widget is resized to about a single cell high. Uses the
     * launcher cell-height guideline d(n) = 70n - 30 dp: one cell is 40dp,
     * two cells 110dp, so below 73dp (the midpoint) only the header stats
     * bar and the caption fit. Missing options (0) are treated as the
     * default multi-cell layout.
     */
    private boolean isCompactHeight(int minHeightDp) {
        return minHeightDp > 0 && minHeightDp < 73;
    }

    /**
     * Rows that fit between the header stats bar and the bottom caption:
     * floor((minHeightDp - headerDp - captionDp) / rowDp), clamped to
     * [0, {@link #MAX_DECK_ROWS}], so the deck list never clips mid-row.
     * Missing options (0) are treated as the default full list.
     */
    private int computeMaxVisibleRows(int minHeightDp) {
        if (minHeightDp <= 0) {
            return MAX_DECK_ROWS;
        }
        int rows = (minHeightDp - HEADER_HEIGHT_DP - CAPTION_HEIGHT_DP) / ROW_HEIGHT_DP;
        return Math.max(0, Math.min(rows, MAX_DECK_ROWS));
    }

    private String formatTime(Context themedContext, long timestamp) {
        // honors the system 12/24h setting of the themed configuration
        return DateFormat.getTimeFormat(themedContext)
                .format(new Date(timestamp));
    }

    /**
     * Resolved colors of the widget, set programmatically on the RemoteViews.
     * {@code systemPalette} marks the Material You branch: the background is
     * applied as a flat system-palette color instead of the ID-selected
     * rounded drawable (safe because Android 12+ launchers clip widget
     * corners). The foreground colors are the fixed light/dark palette in
     * all modes; the teal accent lives in the ID-selected badge/dot
     * drawables plus {@code badgeTextColor}.
     */
    private static class WidgetPalette {
        private boolean systemPalette;
        private int background;
        private int primaryText;
        private int secondaryText;
        private int separatorColor;
        private int badgeTextColor;
    }
}
