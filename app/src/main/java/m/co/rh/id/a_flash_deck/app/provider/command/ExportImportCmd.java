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

package m.co.rh.id.a_flash_deck.app.provider.command;

import android.net.Uri;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import m.co.rh.id.a_flash_deck.app.provider.component.ExportImportService;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.aprovider.Provider;

/**
 * Thin reactive facade over {@link ExportImportService}: every method just
 * wraps the service's synchronous logic in a {@link Single} running on the
 * shared executor. All actual export/import behavior lives in the service.
 */
public class ExportImportCmd {

    protected ExportImportService mExportImportService;
    protected ExecutorService mExecutorService;

    public ExportImportCmd(Provider provider) {
        mExportImportService = provider.get(ExportImportService.class);
        mExecutorService = provider.get(ExecutorService.class);
    }

    public Single<File> exportFile(List<Deck> deckList) {
        return exportFile(deckList, "native");
    }

    public Single<File> exportFileAnki(List<Deck> deckList) {
        return exportFile(deckList, "anki");
    }

    public Single<File> exportFile(List<Deck> deckList, String format) {
        return Single.fromCallable(() -> mExportImportService.exportFile(deckList, format))
                .subscribeOn(Schedulers.from(mExecutorService));
    }

    public Single<ImportResult> importFile(File file) {
        return Single.fromCallable(() -> mExportImportService.importFile(file))
                .subscribeOn(Schedulers.from(mExecutorService));
    }

    public Single<ImportResult> importFile(Uri uri) {
        return Single.fromCallable(() -> mExportImportService.importFile(uri))
                .subscribeOn(Schedulers.from(mExecutorService));
    }

    public String resolveFileName(Uri uri) {
        return mExportImportService.resolveFileName(uri);
    }

    public Single<ExportImportService.PastePrefill> preparePasteImport(Uri uri, String fileName) {
        return Single.fromCallable(() -> mExportImportService.preparePasteImport(uri, fileName))
                .subscribeOn(Schedulers.from(mExecutorService));
    }
}
