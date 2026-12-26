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

import android.content.Context;

import java.util.List;
import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.a_flash_deck.base.repository.DeckCardRepository;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;

/**
 * Command to import cards parsed from delimited text into either a newly
 * created deck or an existing deck.
 */
public class ImportTextCmd {
    protected Context mAppContext;
    protected ExecutorService mExecutorService;
    protected ILogger mLogger;
    protected DeckDao mDeckDao;
    protected DeckCardRepository mDeckCardRepo;
    protected DeckChangeNotifier mDeckChangeNotifier;
    protected AppSharedPreferences mAppSharedPreferences;

    public ImportTextCmd(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mExecutorService = provider.get(ExecutorService.class);
        mLogger = provider.get(ILogger.class);
        mDeckDao = provider.get(DeckDao.class);
        mDeckCardRepo = provider.get(DeckCardRepository.class);
        mDeckChangeNotifier = provider.get(DeckChangeNotifier.class);
        mAppSharedPreferences = provider.get(AppSharedPreferences.class);
    }

    /**
     * Imports the given cards either into a newly created deck (when
     * newDeckName is provided) or into an existing deck (when existingDeckId
     * is provided). Exactly one of both must be given.
     *
     * @throws ValidationException when the deck target is ambiguous/missing
     *                             or there are no cards to import
     */
    public Single<TextImportResult> importCards(String newDeckName, Long existingDeckId, List<Card> cards) {
        return Single.fromCallable(() -> {
                    validate(newDeckName, existingDeckId, cards);
                    if (existingDeckId != null) {
                        int cardsImported = mDeckCardRepo.appendCardsToDeck(existingDeckId, cards);
                        Deck deck = mDeckDao.getDeckById(existingDeckId);
                        notifyCardsAdded(cards);
                        return new TextImportResult(deck == null ? "" : deck.name, false, cardsImported);
                    }
                    Deck deck = new Deck();
                    deck.name = newDeckName.trim();
                    // pre-fill the daily study limits of the new deck from the
                    // global defaults, mirroring DeckDetailSVDialog
                    deck.newCardsPerDay = mAppSharedPreferences.getNewCardsPerDay();
                    deck.maxReviewsPerDay = mAppSharedPreferences.getMaxReviewsPerDay();
                    mDeckCardRepo.createDeckWithCards(deck, cards);
                    mDeckChangeNotifier.deckAdded(deck);
                    notifyCardsAdded(cards);
                    return new TextImportResult(deck.name, true, countNonNullCards(cards));
                })
                .subscribeOn(Schedulers.from(mExecutorService));
    }

    private void validate(String newDeckName, Long existingDeckId, List<Card> cards) {
        boolean hasNewDeckName = newDeckName != null && !newDeckName.trim().isEmpty();
        boolean hasExistingDeckId = existingDeckId != null;
        if (hasNewDeckName == hasExistingDeckId) {
            // both or neither provided
            throw new ValidationException(mAppContext.getString(R.string.error_paste_deck_target));
        }
        if (cards == null || cards.isEmpty()) {
            throw new ValidationException(mAppContext.getString(R.string.error_paste_no_cards));
        }
    }

    /**
     * Notify subscribers (e.g. deck list, due-count widget) that cards have
     * been imported, mirroring notifyImportedDecks in ExportImportCmd.
     * Must be called after the import transaction has committed.
     */
    private void notifyCardsAdded(List<Card> cards) {
        for (Card card : cards) {
            if (card != null) {
                mDeckChangeNotifier.cardAdded(card);
            }
        }
    }

    private static int countNonNullCards(List<Card> cards) {
        int count = 0;
        for (Card card : cards) {
            if (card != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Result of a text import operation: the target deck name, whether the
     * deck was newly created and how many cards were imported.
     */
    public static class TextImportResult {
        public final String deckName;
        public final boolean deckCreated;
        public final int cardsImported;

        public TextImportResult(String deckName, boolean deckCreated, int cardsImported) {
            this.deckName = deckName;
            this.deckCreated = deckCreated;
            this.cardsImported = cardsImported;
        }

        /**
         * Builds the user visible summary message.
         */
        public String buildSummaryMessage(Context context) {
            return context.getString(R.string.import_text_summary_result,
                    cardsImported, deckName);
        }
    }
}
