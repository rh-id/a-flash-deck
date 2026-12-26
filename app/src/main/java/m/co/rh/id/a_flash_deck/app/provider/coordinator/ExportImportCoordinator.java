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

package m.co.rh.id.a_flash_deck.app.provider.coordinator;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.List;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.provider.command.ImportResult;
import m.co.rh.id.a_flash_deck.app.provider.component.ExportImportService;
import m.co.rh.id.a_flash_deck.app.ui.page.DeckSelectPage;
import m.co.rh.id.a_flash_deck.app.ui.page.PasteCardsPage;
import m.co.rh.id.a_flash_deck.base.constants.Routes;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser;
import m.co.rh.id.a_flash_deck.base.util.UiUtils;
import m.co.rh.id.anavigator.component.INavigator;
import m.co.rh.id.aprovider.Provider;

/**
 * Coordinator for export/import workflows.
 * Rx-free: background work runs on the shared ExecutorService, UI actions
 * are posted back through the main-looper Handler (see
 * {@link BaseCoordinator#submit(Callable)}). Plain Java class (NOT a
 * StatefulView). Registered in
 * StatefulViewProviderModule so each page provider gets its own instance
 * that is disposed together with the page.
 */
public class ExportImportCoordinator extends BaseCoordinator {
    private static final String TAG = ExportImportCoordinator.class.getName();

    public static final int REQUEST_CODE_IMPORT_DECK = 1;

    private final ExportImportService mExportImportService;

    public ExportImportCoordinator(Provider provider) {
        super(provider);
        mExportImportService = provider.get(ExportImportService.class);
    }

    /**
     * Starts the export flow with deck selection (native zip/json format).
     */
    public void exportFlow(INavigator navigator, boolean exportAnki) {
        navigator.push(Routes.DECK_SELECT_PAGE, DeckSelectPage.Args.multiSelectMode(),
                (navigator1, navRoute, activity, currentView) -> {
                    DeckSelectPage.Result result = DeckSelectPage.Result.of(navRoute);
                    if (result != null) {
                        runExport(navigator1, result.getSelectedDeck(),
                                exportAnki ? "anki" : "native",
                                exportAnki ? "Anki file exported: " : "File exported: ",
                                "*/*");
                    }
                });
    }

    /**
     * Starts the CSV export flow. Deck selection is single-select: the CSV
     * format has no per-deck grouping, so a multi-select would silently merge
     * unrelated decks into one file.
     */
    public void exportCsvFlow(INavigator navigator) {
        navigator.push(Routes.DECK_SELECT_PAGE, DeckSelectPage.Args.selectMode(),
                (navigator1, navRoute, activity, currentView) -> {
                    DeckSelectPage.Result result = DeckSelectPage.Result.of(navRoute);
                    if (result != null) {
                        runExport(navigator1, result.getSelectedDeck(), "csv",
                                "Csv file exported: ", "text/csv");
                    }
                });
    }

    /**
     * Shared export body: runs the export on the executor, shows validation
     * errors as a dialog, logs unexpected errors and shares the produced
     * file, all on the main thread.
     */
    private void runExport(INavigator navigator, List<Deck> deckList, String format,
                           String logPrefix, String mime) {
        submit(() -> {
            Runnable mainAction;
            try {
                File file = mExportImportService.exportFile(deckList, format);
                mainAction = () -> {
                    mLogger.d(TAG, logPrefix + file.getAbsolutePath());
                    UiUtils.shareFile(mAppContext, file, file.getName(), mime);
                };
            } catch (Exception e) {
                mainAction = () -> handleExportError(navigator, e);
            }
            return mainAction;
        });
    }

    /**
     * Starts the import flow by opening file chooser. The mime list covers
     * the native zip/json formats plus the delimited-text formats routed to
     * the paste-cards page.
     */
    public void importFlow(Activity activity) {
        String chooserMessage = activity.getString(R.string.title_import_deck);
        Intent intent = new Intent();
        intent.setAction(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        String[] mimeTypes = {"application/zip", "application/octet-stream", "application/vnd.anki.apkg",
                "text/csv", "text/comma-separated-values", "text/tab-separated-values", "text/plain"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        intent = Intent.createChooser(intent, chooserMessage);
        activity.startActivityForResult(intent, REQUEST_CODE_IMPORT_DECK);
    }

    /**
     * Handles the import result from file chooser. Delimited-text files
     * (.csv/.tsv/.txt) are routed to the paste-cards page, everything else
     * goes through the native/anki importer unchanged. Both the file name
     * resolution and the actual import/prefill run on the executor, only the
     * page push / dialog lands on main.
     */
    public void onImportResult(INavigator navigator, Uri data) {
        submit(() -> {
            Runnable mainAction;
            try {
                String fileName = mExportImportService.resolveFileName(data);
                if (DelimitedTextParser.isDelimitedTextFileName(fileName)) {
                    mainAction = preparePasteImportAction(navigator, data, fileName);
                } else {
                    mainAction = importNativeFileAction(navigator, data);
                }
            } catch (Exception e) {
                mainAction = () -> handleImportError(navigator, e);
            }
            return mainAction;
        });
    }

    /**
     * Copies the picked delimited-text file to a validated temp file (zip
     * magic guard + delimiter/header detection) and returns the main-thread
     * action that pushes the paste-cards page.
     */
    private Runnable preparePasteImportAction(INavigator navigator, Uri uri, String fileName)
            throws IOException {
        ExportImportService.PastePrefill prefill =
                mExportImportService.preparePasteImport(uri, fileName);
        return () -> navigator.push(Routes.PASTE_CARDS_PAGE,
                PasteCardsPage.Args.forFile(prefill.tempFile,
                        prefill.suggestedDeckName,
                        prefill.headerDetected));
    }

    /**
     * Imports the file through the native/anki importer and returns the
     * main-thread action that logs the success and optionally shows the
     * summary dialog.
     */
    private Runnable importNativeFileAction(INavigator navigator, Uri data)
            throws Exception {
        ImportResult result = mExportImportService.importFile(data);
        return () -> {
            mLogger.i(TAG, getString(R.string.success_import_file, result.decks.size()));
            if (result.showSummaryDialog) {
                String title = getString(R.string.title_import_summary);
                navigator.push(Routes.COMMON_MESSAGE_DIALOG,
                        mCommonNavConfig.args_commonMessageDialog(title,
                                result.buildSummaryMessage(mAppContext)));
            }
        };
    }

    /**
     * Shows validation errors as a dialog (same pattern as the import flow),
     * unexpected errors are only logged.
     */
    private void handleExportError(INavigator navigator, Throwable throwable) {
        Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
        if (cause instanceof ValidationException) {
            showErrorDialog(navigator, cause.getMessage());
        } else {
            mLogger.e(TAG, throwable.getMessage(), throwable);
        }
    }

    /**
     * Shows validation errors as a dialog (same pattern as the export flow),
     * unexpected errors are only logged.
     */
    private void handleImportError(INavigator navigator, Throwable throwable) {
        Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
        if (cause instanceof ValidationException) {
            showErrorDialog(navigator, cause.getMessage());
        } else {
            mLogger.e(TAG, getString(R.string.error_failed_to_open_file), throwable);
        }
    }

    @Override
    public void dispose(Context context) {
        super.dispose(context);
    }
}
