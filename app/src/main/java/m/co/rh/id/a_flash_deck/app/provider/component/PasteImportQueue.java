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

import co.rh.id.lib.rx3_utils.subject.QueueSubject;
import io.reactivex.rxjava3.core.BackpressureStrategy;
import io.reactivex.rxjava3.core.Flowable;
import m.co.rh.id.aprovider.ProviderDisposable;

/**
 * Holds deferred paste-cards import requests opened via ACTION_VIEW while the
 * navigator is still on the splash route. The event is queued until HomePage
 * subscribes (same QueueSubject pattern as WidgetUpdateScheduler's widget
 * taps), so a cold-start open survives the 1s splash replace which would
 * otherwise destroy the pushed page.
 */
public class PasteImportQueue implements ProviderDisposable {
    private final QueueSubject<PasteFileEvent> mPasteFileSubject;

    public PasteImportQueue() {
        mPasteFileSubject = new QueueSubject<>();
    }

    /**
     * Queues a prepared paste-cards file entry (temp copy already validated).
     * Delivered to HomePage once it subscribes; direct delivery when it
     * already has.
     */
    public void pushPasteFile(PasteFileEvent pasteFileEvent) {
        mPasteFileSubject.onNext(pasteFileEvent);
    }

    /**
     * Flow of prepared paste-cards file entries consumed by HomePage.
     */
    public Flowable<PasteFileEvent> getPasteFileEventFlow() {
        return Flowable.fromObservable(mPasteFileSubject, BackpressureStrategy.BUFFER);
    }

    @Override
    public void dispose(Context context) {
        mPasteFileSubject.onComplete();
    }

    /**
     * A delimited-text file opened via ACTION_VIEW and already copied to a
     * validated temp file. Carries the prefill data needed to build
     * {@code PasteCardsPage.Args}.
     */
    public static class PasteFileEvent {
        public final String tempFilePath;
        public final String suggestedDeckName;
        public final boolean headerDetected;

        public PasteFileEvent(String tempFilePath, String suggestedDeckName,
                              boolean headerDetected) {
            this.tempFilePath = tempFilePath;
            this.suggestedDeckName = suggestedDeckName;
            this.headerDetected = headerDetected;
        }
    }
}
