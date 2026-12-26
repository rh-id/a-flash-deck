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

package m.co.rh.id.a_flash_deck.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.provider.command.ImportTextCmd;
import m.co.rh.id.a_flash_deck.app.util.provider.TestDatabaseProviderModule;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.alogger.AndroidLogger;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderModule;
import m.co.rh.id.aprovider.ProviderRegistry;

/**
 * Instrumented tests for {@link ImportTextCmd} (paste-cards import), which
 * executes against a real Room database provided by
 * {@link TestDatabaseProviderModule}.
 */
@RunWith(AndroidJUnit4.class)
public class ImportTextCmdTest {
    private static final String DBNAME = ImportTextCmdTest.class.getName() + "-testDb";

    private Provider testProvider;

    @Before
    public void beforeTest() {
        Context appContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        testProvider = Provider.createProvider(appContext, new ProviderModule() {
            @Override
            public void provides(ProviderRegistry providerRegistry, Provider provider) {
                providerRegistry.registerModule(new TestDatabaseProviderModule(DBNAME));
                providerRegistry.register(ExecutorService.class, Executors::newSingleThreadExecutor);
                providerRegistry.register(Handler.class, () -> new Handler(Looper.getMainLooper()));
                providerRegistry.register(ILogger.class, () -> new AndroidLogger(ILogger.VERBOSE));
                providerRegistry.registerAsync(AppSharedPreferences.class,
                        () -> new AppSharedPreferences(provider));
                providerRegistry.registerLazy(DeckChangeNotifier.class, DeckChangeNotifier::new);
            }

            @Override
            public void dispose(Provider provider) {
                // leave blank
            }
        });
    }

    @After
    public void afterTest() {
        Context appContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        testProvider.dispose();
        appContext.deleteDatabase(DBNAME);
    }

    /**
     * Appending to an existing deck keeps the deck, continues the ordinals
     * after the existing cards, links the imported cards to the deck and
     * emits a cardAdded event per imported card.
     */
    @Test
    public void importCards_appendToExistingDeck() {
        ImportTextCmd cmd = new ImportTextCmd(testProvider);
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);

        Deck deck = new Deck();
        deck.name = "Existing Deck";
        deckDao.insertDeck(deck);
        cardDao.insertCard(createCard(deck.id, "q1", "a1"));
        cardDao.insertCard(createCard(deck.id, "q2", "a2"));
        assertEquals(2, cardDao.getCardByDeckId(deck.id).size());

        // subscribe before executing so no notifier event is missed
        DeckChangeNotifier notifier = testProvider.get(DeckChangeNotifier.class);
        List<Card> cardAddedEvents = new ArrayList<>();
        Disposable notifierDisposable = notifier.getAddedCardFlow()
                .subscribe(cardAddedEvents::add);

        List<Card> newCards = new ArrayList<>();
        newCards.add(createCard(null, "imported q1", "imported a1"));
        newCards.add(createCard(null, "imported q2", "imported a2"));
        newCards.add(createCard(null, "imported q3", "imported a3"));

        ImportTextCmd.TextImportResult result =
                cmd.importCards(null, deck.id, newCards).blockingGet();
        notifierDisposable.dispose();

        assertEquals(3, result.cardsImported);
        assertFalse(result.deckCreated);
        assertEquals("Existing Deck", result.deckName);

        List<Card> deckCards = cardDao.getCardByDeckId(deck.id);
        assertEquals(5, deckCards.size());
        for (Card deckCard : deckCards) {
            assertEquals(deck.id, deckCard.deckId);
        }
        // ordinals continue after the two existing cards (0, 1)
        assertEquals(0, deckCards.get(0).ordinal);
        assertEquals(1, deckCards.get(1).ordinal);
        assertEquals(2, deckCards.get(2).ordinal);
        assertEquals(3, deckCards.get(3).ordinal);
        assertEquals(4, deckCards.get(4).ordinal);
        assertEquals("q1", deckCards.get(0).question);
        assertEquals("imported q1", deckCards.get(2).question);
        assertEquals("imported q2", deckCards.get(3).question);
        assertEquals("imported q3", deckCards.get(4).question);

        assertEquals(3, cardAddedEvents.size());
        assertEquals("imported q1", cardAddedEvents.get(0).question);
        assertEquals("imported q2", cardAddedEvents.get(1).question);
        assertEquals("imported q3", cardAddedEvents.get(2).question);
    }

    /**
     * Importing into a new deck creates the deck with the given name,
     * pre-fills its daily study limits from the app settings and emits a
     * deckAdded event followed by a cardAdded event per imported card.
     */
    @Test
    public void importCards_createNewDeck() {
        ImportTextCmd cmd = new ImportTextCmd(testProvider);
        AppSharedPreferences preferences = testProvider.get(AppSharedPreferences.class);
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);

        DeckChangeNotifier notifier = testProvider.get(DeckChangeNotifier.class);
        List<Deck> deckAddedEvents = new ArrayList<>();
        List<Card> cardAddedEvents = new ArrayList<>();
        Disposable deckDisposable = notifier.getAddedDeckFlow()
                .subscribe(deckAddedEvents::add);
        Disposable cardDisposable = notifier.getAddedCardFlow()
                .subscribe(cardAddedEvents::add);

        List<Card> newCards = new ArrayList<>();
        newCards.add(createCard(null, "fresh q1", "fresh a1"));
        newCards.add(createCard(null, "fresh q2", "fresh a2"));

        ImportTextCmd.TextImportResult result =
                cmd.importCards("Fresh", null, newCards).blockingGet();
        deckDisposable.dispose();
        cardDisposable.dispose();

        assertTrue(result.deckCreated);
        assertEquals("Fresh", result.deckName);
        assertEquals(2, result.cardsImported);

        List<Deck> deckList = deckDao.getAllDecks();
        assertEquals(1, deckList.size());
        Deck freshDeck = deckList.get(0);
        assertNotNull(freshDeck.id);
        assertEquals("Fresh", freshDeck.name);
        // daily study limits mirror the global defaults (DeckDetailSVDialog)
        assertEquals(preferences.getNewCardsPerDay(), freshDeck.newCardsPerDay);
        assertEquals(preferences.getMaxReviewsPerDay(), freshDeck.maxReviewsPerDay);

        List<Card> deckCards = cardDao.getCardByDeckId(freshDeck.id);
        assertEquals(2, deckCards.size());
        assertEquals(0, deckCards.get(0).ordinal);
        assertEquals(1, deckCards.get(1).ordinal);
        assertEquals("fresh q1", deckCards.get(0).question);
        assertEquals("fresh q2", deckCards.get(1).question);

        assertEquals(1, deckAddedEvents.size());
        assertEquals("Fresh", deckAddedEvents.get(0).name);
        assertEquals(2, cardAddedEvents.size());
        assertEquals("fresh q1", cardAddedEvents.get(0).question);
        assertEquals("fresh q2", cardAddedEvents.get(1).question);
    }

    /**
     * Providing both a new deck name and an existing deck id is ambiguous
     * and must fail with a ValidationException.
     */
    @Test
    public void importCards_bothDeckTargets_fail() {
        assertValidationException(
                buildCardsSingle("Fresh", 1L, 1),
                R.string.error_paste_deck_target);
    }

    /**
     * Providing neither a new deck name nor an existing deck id must fail
     * with a ValidationException.
     */
    @Test
    public void importCards_noDeckTarget_fail() {
        assertValidationException(
                buildCardsSingle(null, null, 1),
                R.string.error_paste_deck_target);
    }

    /**
     * An empty card list (with a valid deck target) must fail with a
     * ValidationException.
     */
    @Test
    public void importCards_emptyCardList_fail() {
        assertValidationException(
                buildCardsSingle("Fresh", null, 0),
                R.string.error_paste_no_cards);
    }

    /**
     * Builds a valid Single for importCards with the given target and the
     * given number of cards.
     */
    private Single<ImportTextCmd.TextImportResult> buildCardsSingle(
            String newDeckName, Long existingDeckId, int cardCount) {
        ImportTextCmd cmd = new ImportTextCmd(testProvider);
        List<Card> cards = new ArrayList<>();
        for (int i = 1; i <= cardCount; i++) {
            cards.add(createCard(null, "q" + i, "a" + i));
        }
        return cmd.importCards(newDeckName, existingDeckId, cards);
    }

    private void assertValidationException(
            Single<ImportTextCmd.TextImportResult> single, int expectedMessageRes) {
        Context appContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        try {
            single.blockingGet();
            fail("Expected ValidationException");
        } catch (ValidationException validationException) {
            assertEquals(appContext.getString(expectedMessageRes),
                    validationException.getMessage());
        }
    }

    private Card createCard(Long deckId, String question, String answer) {
        Card card = new Card();
        card.deckId = deckId;
        card.question = question;
        card.answer = answer;
        return card;
    }
}
