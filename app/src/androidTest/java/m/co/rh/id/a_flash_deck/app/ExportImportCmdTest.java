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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.provider.command.ExportImportCmd;
import m.co.rh.id.a_flash_deck.app.provider.component.AnkiApkgTestBuilder;
import m.co.rh.id.a_flash_deck.app.provider.component.AnkiExporter;
import m.co.rh.id.a_flash_deck.app.provider.component.AnkiImporter;
import m.co.rh.id.a_flash_deck.app.provider.component.ExportImportService;
import m.co.rh.id.a_flash_deck.app.util.provider.TestDatabaseProviderModule;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.model.DeckModel;
import m.co.rh.id.a_flash_deck.base.provider.CardMediaStore;
import m.co.rh.id.a_flash_deck.base.provider.FileHelper;
import m.co.rh.id.a_flash_deck.base.provider.ImageHelper;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.a_flash_deck.base.repository.DeckCardRepository;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser;
import m.co.rh.id.alogger.AndroidLogger;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderModule;
import m.co.rh.id.aprovider.ProviderRegistry;

/**
 * Instrumented test, which will execute on an Android device.
 *
 * @see <a href="http://d.android.com/tools/testing">Testing documentation</a>
 */
@RunWith(AndroidJUnit4.class)
public class ExportImportCmdTest {
    private static final String DBNAME = ExportImportCmdTest.class.getName() + "-testDb";

    private Provider testProvider;

    @Before
    public void beforeTest() {
        Context appContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        testProvider = Provider.createProvider(appContext, new ProviderModule() {
            @Override
            public void provides(ProviderRegistry providerRegistry, Provider provider) {
                providerRegistry.registerModule(new TestDatabaseProviderModule(DBNAME));
                providerRegistry.register(ExecutorService.class, Executors::newSingleThreadExecutor);
                providerRegistry.register(ILogger.class, () -> new AndroidLogger(ILogger.VERBOSE));
                providerRegistry.registerLazy(DeckChangeNotifier.class, DeckChangeNotifier::new);
                providerRegistry.registerLazy(FileHelper.class, () -> new FileHelper(provider));
                providerRegistry.registerLazy(ImageHelper.class, () -> new ImageHelper(provider));
                providerRegistry.registerLazy(CardMediaStore.class, () -> new CardMediaStore(provider));
                providerRegistry.registerLazy(AnkiImporter.class, () -> new AnkiImporter(provider));
                providerRegistry.registerLazy(AnkiExporter.class, () -> new AnkiExporter(provider));
                providerRegistry.registerLazy(ExportImportService.class, () -> new ExportImportService(provider));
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

    @Test
    public void exportImportFile() {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        // prepare data
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);
        DeckCardRepository deckCardRepo = testProvider.get(DeckCardRepository.class);
        Date date = new Date();
        Deck deck = new Deck();
        deck.id = 1L;
        deck.name = "test deck";
        deck.createdDateTime = date;
        deck.updatedDateTime = date;
        Card card = new Card();
        card.id = 1L;
        card.deckId = 1L;
        card.ordinal = 1;
        card.question = "this is question";
        card.answer = "this is answer";
        Card card2 = new Card();
        card2.id = 2L;
        card2.deckId = 1L;
        card2.ordinal = 2;
        card2.question = "this is question 2";
        card2.answer = "this is answer 2";
        deckDao.insertDeck(deck);
        cardDao.insertCard(card);
        cardDao.insertCard(card2);

        File exportedFile = cmd.exportFile(Collections.singletonList(deck)).blockingGet();
        assertTrue(exportedFile.exists());

        // delete record after export
        deckCardRepo.deleteDeck(deck);

        List<DeckModel> deckModelList = cmd.importFile(exportedFile).blockingGet().decks;

        assertEquals(1, deckModelList.size());
        Deck deckResult = deckModelList.get(0).getDeck();
        assertNotNull(deckResult);
        assertNotEquals(deck.id, deckResult.id);
        assertEquals(deck.name, deckResult.name);
        assertEquals(deck.createdDateTime, deckResult.createdDateTime);
        assertEquals(deck.updatedDateTime, deckResult.updatedDateTime);
        ArrayList<Card> cardArrayListResult = deckModelList.get(0).getCardList();
        assertEquals(2, cardArrayListResult.size());
        Card resultCard = cardArrayListResult.get(0);
        Card resultCard2 = cardArrayListResult.get(1);
        assertNotEquals(card.id, resultCard.id);
        assertNotEquals(card.deckId, deckResult.id);
        assertEquals(card.ordinal, resultCard.ordinal);
        assertEquals(card.question, resultCard.question);
        assertEquals(card.answer, resultCard.answer);
        assertNotEquals(card.id, resultCard2.id);
        assertNotEquals(card2.deckId, deckResult.id);
        assertEquals(card2.ordinal, resultCard2.ordinal);
        assertEquals(card2.question, resultCard2.question);
        assertEquals(card2.answer, resultCard2.answer);

        // check database
        List<Deck> deckList = deckDao.getAllDecks();
        assertEquals(1, deckList.size());
        Deck dbDeck = deckList.get(0);
        assertNotEquals(deck.id, dbDeck.id);
        assertEquals(deck.name, dbDeck.name);
        assertEquals(deck.createdDateTime, dbDeck.createdDateTime);
        assertEquals(deck.updatedDateTime, dbDeck.updatedDateTime);

        List<Card> cardList = cardDao.getCardByDeckId(dbDeck.id);
        assertEquals(2, cardList.size());
        Card dbCard = cardList.get(0);
        Card dbCard2 = cardList.get(1);
        assertNotEquals(card.id, dbCard.id);
        assertNotEquals(card.deckId, dbDeck.id);
        assertEquals(card.ordinal, dbCard.ordinal);
        assertEquals(card.question, dbCard.question);
        assertEquals(card.answer, dbCard.answer);
        assertNotEquals(card2.id, dbCard2.id);
        assertNotEquals(card2.deckId, dbDeck.id);
        assertEquals(card2.ordinal, dbCard2.ordinal);
        assertEquals(card2.question, dbCard2.question);
        assertEquals(card2.answer, dbCard2.answer);
    }

    @Test
    public void exportImportFile_withMedia() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        CardMediaStore cardMediaStore = testProvider.get(CardMediaStore.class);

        File tempQImage = File.createTempFile("test_q_img_", ".jpg");
        File tempAImage = File.createTempFile("test_a_img_", ".jpg");
        File tempQVoice = null;
        File tempAVoice = null;
        try {
            Bitmap bitmapQ = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            try (FileOutputStream fos = new FileOutputStream(tempQImage)) {
                bitmapQ.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            }
            bitmapQ.recycle();

            Bitmap bitmapA = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            try (FileOutputStream fos = new FileOutputStream(tempAImage)) {
                bitmapA.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            }
            bitmapA.recycle();

            tempQVoice = File.createTempFile("test_q_voice_", ".3gp");
            try (FileOutputStream fos = new FileOutputStream(tempQVoice)) {
                fos.write("test question audio content".getBytes());
            }

            tempAVoice = File.createTempFile("test_a_voice_", ".3gp");
            try (FileOutputStream fos = new FileOutputStream(tempAVoice)) {
                fos.write("test answer audio content".getBytes());
            }

            cardMediaStore.createCardQuestionImage(tempQImage, "test_q_img.jpg");
            cardMediaStore.createCardAnswerImage(tempAImage, "test_a_img.jpg");
            cardMediaStore.createCardQuestionVoice(tempQVoice, "test_q_voice.3gp");
            cardMediaStore.createCardAnswerVoice(tempAVoice, "test_a_voice.3gp");

            DeckDao deckDao = testProvider.get(DeckDao.class);
            CardDao cardDao = testProvider.get(CardDao.class);
            DeckCardRepository deckCardRepo = testProvider.get(DeckCardRepository.class);
            Date date = new Date();
            Deck deck = new Deck();
            deck.name = "test deck";
            deck.createdDateTime = date;
            deck.updatedDateTime = date;

            deckDao.insertDeck(deck);

            Card card = new Card();
            card.deckId = deck.id;
            card.ordinal = 1;
            card.question = "question";
            card.answer = "answer";
            card.questionImage = "test_q_img.jpg";
            card.answerImage = "test_a_img.jpg";
            card.questionVoice = "test_q_voice.3gp";
            card.answerVoice = "test_a_voice.3gp";

            cardDao.insertCard(card);

            File exportedFile = cmd.exportFile(Collections.singletonList(deck)).blockingGet();
            assertTrue(exportedFile.exists());

            long qImgSize = cardMediaStore.getCardQuestionImage("test_q_img.jpg").length();
            long aImgSize = cardMediaStore.getCardAnswerImage("test_a_img.jpg").length();
            long qVoiceSize = cardMediaStore.getCardQuestionVoice("test_q_voice.3gp").length();
            long aVoiceSize = cardMediaStore.getCardAnswerVoice("test_a_voice.3gp").length();
            assertTrue(qImgSize > 0);
            assertTrue(aImgSize > 0);
            assertTrue(qVoiceSize > 0);
            assertTrue(aVoiceSize > 0);

            cardMediaStore.deleteCardQuestionImage("test_q_img.jpg");
            cardMediaStore.deleteCardAnswerImage("test_a_img.jpg");
            cardMediaStore.deleteCardQuestionVoice("test_q_voice.3gp");
            cardMediaStore.deleteCardAnswerVoice("test_a_voice.3gp");
            deckCardRepo.deleteDeck(deck);

            assertFalse(cardMediaStore.getCardQuestionImage("test_q_img.jpg").exists());
            assertFalse(cardMediaStore.getCardAnswerImage("test_a_img.jpg").exists());
            assertFalse(cardMediaStore.getCardQuestionVoice("test_q_voice.3gp").exists());
            assertFalse(cardMediaStore.getCardAnswerVoice("test_a_voice.3gp").exists());

            List<DeckModel> deckModelList = cmd.importFile(exportedFile).blockingGet().decks;

            assertEquals(1, deckModelList.size());
            Deck deckResult = deckModelList.get(0).getDeck();
            assertNotNull(deckResult);
            assertNotNull(deckResult.id);
            assertEquals(deck.name, deckResult.name);
            assertEquals(deck.createdDateTime, deckResult.createdDateTime);
            assertEquals(deck.updatedDateTime, deckResult.updatedDateTime);
            ArrayList<Card> cardArrayListResult = deckModelList.get(0).getCardList();
            assertEquals(1, cardArrayListResult.size());
            Card resultCard = cardArrayListResult.get(0);
            assertNotNull(resultCard.id);
            assertEquals(card.question, resultCard.question);
            assertEquals(card.answer, resultCard.answer);
            assertEquals(card.questionImage, resultCard.questionImage);
            assertEquals(card.answerImage, resultCard.answerImage);
            assertEquals(card.questionVoice, resultCard.questionVoice);
            assertEquals(card.answerVoice, resultCard.answerVoice);

            assertTrue(cardMediaStore.getCardQuestionImage("test_q_img.jpg").exists());
            assertEquals(qImgSize, cardMediaStore.getCardQuestionImage("test_q_img.jpg").length());
            assertTrue(cardMediaStore.getCardAnswerImage("test_a_img.jpg").exists());
            assertEquals(aImgSize, cardMediaStore.getCardAnswerImage("test_a_img.jpg").length());
            assertTrue(cardMediaStore.getCardQuestionVoice("test_q_voice.3gp").exists());
            assertArrayEquals(readFileBytes(tempQVoice), readFileBytes(cardMediaStore.getCardQuestionVoice("test_q_voice.3gp")));
            assertTrue(cardMediaStore.getCardQuestionImageThumbnail("test_q_img.jpg").exists());
            assertTrue(cardMediaStore.getCardAnswerImageThumbnail("test_a_img.jpg").exists());
            assertTrue(cardMediaStore.getCardAnswerVoice("test_a_voice.3gp").exists());
            assertArrayEquals(readFileBytes(tempAVoice), readFileBytes(cardMediaStore.getCardAnswerVoice("test_a_voice.3gp")));

            List<Deck> dbDeckList = deckDao.getAllDecks();
            assertEquals(1, dbDeckList.size());
            assertEquals(deckResult.id, dbDeckList.get(0).id);
            List<Card> dbCardList = cardDao.getCardByDeckId(deckResult.id);
            assertEquals(1, dbCardList.size());
            assertEquals(card.questionImage, dbCardList.get(0).questionImage);
            assertEquals(card.answerImage, dbCardList.get(0).answerImage);
            assertEquals(card.questionVoice, dbCardList.get(0).questionVoice);
            assertEquals(card.answerVoice, dbCardList.get(0).answerVoice);
        } finally {
            cardMediaStore.deleteCardQuestionImage("test_q_img.jpg");
            cardMediaStore.deleteCardAnswerImage("test_a_img.jpg");
            cardMediaStore.deleteCardQuestionVoice("test_q_voice.3gp");
            cardMediaStore.deleteCardAnswerVoice("test_a_voice.3gp");
            tempQImage.delete();
            tempAImage.delete();
            if (tempQVoice != null) {
                tempQVoice.delete();
            }
            if (tempAVoice != null) {
                tempAVoice.delete();
            }
        }
    }

    /**
     * Tests that APKG export then import through ExportImportCmd persists data to the Room database.
     *
     * <p>This test verifies that:</p>
     * <ul>
     *   <li>APKG export using exportFileAnki() works correctly</li>
     *   <li>Import using importFile() persists decks and cards to the database</li>
     *   <li>Deck and card data is correctly retrieved from the database after import</li>
     *   <li>New IDs are assigned during import (IDs differ from originals)</li>
     * </ul>
     */
    @Test
    public void exportImportFile_apkgFormat_persistsToDatabase() {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        // prepare data
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);
        DeckCardRepository deckCardRepo = testProvider.get(DeckCardRepository.class);
        Date date = new Date();
        Deck deck = new Deck();
        deck.id = 1L;
        deck.name = "test deck";
        deck.createdDateTime = date;
        deck.updatedDateTime = date;
        Card card = new Card();
        card.id = 1L;
        card.deckId = 1L;
        card.ordinal = 1;
        card.question = "this is question";
        card.answer = "this is answer";
        Card card2 = new Card();
        card2.id = 2L;
        card2.deckId = 1L;
        card2.ordinal = 2;
        card2.question = "this is question 2";
        card2.answer = "this is answer 2";
        deckDao.insertDeck(deck);
        cardDao.insertCard(card);
        cardDao.insertCard(card2);

        File exportedFile = cmd.exportFileAnki(Collections.singletonList(deck)).blockingGet();
        assertTrue(exportedFile.exists());

        // delete record after export
        deckCardRepo.deleteDeck(deck);

        List<DeckModel> deckModelList = cmd.importFile(exportedFile).blockingGet().decks;

        assertEquals(1, deckModelList.size());
        Deck deckResult = deckModelList.get(0).getDeck();
        assertNotNull(deckResult);
        assertNotEquals(deck.id, deckResult.id);
        assertEquals(deck.name, deckResult.name);
        ArrayList<Card> cardArrayListResult = deckModelList.get(0).getCardList();
        assertEquals(2, cardArrayListResult.size());
        Card resultCard = cardArrayListResult.get(0);
        Card resultCard2 = cardArrayListResult.get(1);
        assertNotEquals(card.id, resultCard.id);
        assertEquals(card.ordinal, resultCard.ordinal);
        assertEquals(card.question, resultCard.question);
        assertEquals(card.answer, resultCard.answer);
        assertNotEquals(card.id, resultCard2.id);
        assertEquals(card2.ordinal, resultCard2.ordinal);
        assertEquals(card2.question, resultCard2.question);
        assertEquals(card2.answer, resultCard2.answer);

        // check database
        List<Deck> deckList = deckDao.getAllDecks();
        assertEquals(1, deckList.size());
        Deck dbDeck = deckList.get(0);
        assertNotEquals(deck.id, dbDeck.id);
        assertEquals(deck.name, dbDeck.name);

        List<Card> cardList = cardDao.getCardByDeckId(dbDeck.id);
        assertEquals(2, cardList.size());
        Card dbCard = cardList.get(0);
        Card dbCard2 = cardList.get(1);
        assertNotEquals(card.id, dbCard.id);
        assertNotEquals(card.deckId, dbDeck.id);
        assertEquals(card.ordinal, dbCard.ordinal);
        assertEquals(card.question, dbCard.question);
        assertEquals(card.answer, dbCard.answer);
        assertNotEquals(card2.id, dbCard2.id);
        assertNotEquals(card2.deckId, dbDeck.id);
        assertEquals(card2.ordinal, dbCard2.ordinal);
        assertEquals(card2.question, dbCard2.question);
        assertEquals(card2.answer, dbCard2.answer);
    }

    /**
     * Tests that exporting and importing a deck with zero cards doesn't crash.
     *
     * <p>This test verifies that:</p>
     * <ul>
     *   <li>Native format export works with an empty deck (no cards)</li>
     *   <li>Import of an empty deck succeeds without errors</li>
     *   <li>The imported deck has zero cards as expected</li>
     *   <li>The deck is correctly persisted to the database</li>
     * </ul>
     */
    @Test
    public void exportImportFile_emptyDeck() {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        // prepare data
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);
        DeckCardRepository deckCardRepo = testProvider.get(DeckCardRepository.class);
        Date date = new Date();
        Deck deck = new Deck();
        deck.id = 1L;
        deck.name = "test deck";
        deck.createdDateTime = date;
        deck.updatedDateTime = date;
        deckDao.insertDeck(deck);

        // export native format (empty card list is allowed)
        File exportedFile = cmd.exportFile(Collections.singletonList(deck)).blockingGet();
        assertTrue(exportedFile.exists());

        // delete record after export
        deckCardRepo.deleteDeck(deck);

        // import
        List<DeckModel> deckModelList = cmd.importFile(exportedFile).blockingGet().decks;

        assertEquals(1, deckModelList.size());
        Deck deckResult = deckModelList.get(0).getDeck();
        assertNotNull(deckResult);
        assertNotEquals(deck.id, deckResult.id);
        assertEquals(deck.name, deckResult.name);
        assertEquals(deck.createdDateTime, deckResult.createdDateTime);
        assertEquals(deck.updatedDateTime, deckResult.updatedDateTime);
        ArrayList<Card> cardArrayListResult = deckModelList.get(0).getCardList();
        assertEquals(0, cardArrayListResult.size());

        // check database
        List<Deck> deckList = deckDao.getAllDecks();
        assertEquals(1, deckList.size());
        Deck dbDeck = deckList.get(0);
        assertNotEquals(deck.id, dbDeck.id);
        assertEquals(deck.name, dbDeck.name);
        assertEquals(deck.createdDateTime, dbDeck.createdDateTime);
        assertEquals(deck.updatedDateTime, dbDeck.updatedDateTime);

        List<Card> cardList = cardDao.getCardByDeckId(dbDeck.id);
        assertEquals(0, cardList.size());
    }

    /**
     * Tests that importing a ZIP whose Decks.json entry is pretty-printed
     * (multi-line) JSON works. Regression test for GitHub issue #36 where
     * only the first line of the entry was parsed.
     */
    @Test
    public void importFile_prettyPrintedDecksJsonZip() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempZip = createDecksZip(buildPrettyDecksJson());
        try {
            List<DeckModel> deckModelList = cmd.importFile(tempZip).blockingGet().decks;
            assertSingleTestDeckImported(deckModelList);
        } finally {
            tempZip.delete();
        }
    }

    /**
     * Tests that importing a plain (non-ZIP) .json file containing
     * pretty-printed (multi-line) JSON works, same as the ZIP entry case.
     */
    @Test
    public void importFile_prettyPrintedJsonFile() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempJson = File.createTempFile("test_deck_import_", ".json");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempJson)) {
                fos.write(buildPrettyDecksJson().getBytes(StandardCharsets.UTF_8));
            }
            List<DeckModel> deckModelList = cmd.importFile(tempJson).blockingGet().decks;
            assertSingleTestDeckImported(deckModelList);
        } finally {
            tempJson.delete();
        }
    }

    /**
     * Tests that a single-line JSON file (the format the app itself exports)
     * still imports correctly after full-stream parsing was introduced.
     */
    @Test
    public void importFile_singleLineJsonFile() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempJson = File.createTempFile("test_deck_import_", ".json");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempJson)) {
                fos.write(buildSingleLineDecksJson().getBytes(StandardCharsets.UTF_8));
            }
            List<DeckModel> deckModelList = cmd.importFile(tempJson).blockingGet().decks;
            assertSingleTestDeckImported(deckModelList);
        } finally {
            tempJson.delete();
        }
    }

    /**
     * Tests that a leading UTF-8 BOM is stripped before parsing, desktop
     * editors may save the file with one.
     */
    @Test
    public void importFile_jsonWithUtf8Bom() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempJson = File.createTempFile("test_deck_import_", ".json");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempJson)) {
                fos.write(('\uFEFF' + buildSingleLineDecksJson()).getBytes(StandardCharsets.UTF_8));
            }
            List<DeckModel> deckModelList = cmd.importFile(tempJson).blockingGet().decks;
            assertSingleTestDeckImported(deckModelList);
        } finally {
            tempJson.delete();
        }
    }

    /**
     * Regression test: importing via a Uri (the ACTION_VIEW / SAF flow first
     * copies the content to a temp file whose name decides the importer)
     * must keep the .apkg extension so the file routes to the Anki importer.
     * Previously the temp copy was always named "Deck-Import" and .apkg
     * files were silently handled by the native JSON/zip importer, importing
     * nothing with no user-visible feedback.
     */
    @Test
    public void importFile_uriWithApkgExtension_routesToAnkiImporter() throws Exception {
        Context appContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExportImportCmd cmd = new ExportImportCmd(testProvider);

        File tempDir = new File(appContext.getCacheDir(), "uri_import_test_" + System.currentTimeMillis());
        tempDir.mkdirs();
        File apkgFile = AnkiApkgTestBuilder.genuine(tempDir)
                .addNotetype(100, "Basic", 0, new String[]{"Front", "Back"}, 1)
                .addDeck(200, "Uri Deck")
                .addNote(300, 100, "Uri Q", "Uri A")
                .addCard(400, 300, 200, 0)
                .build(new File(tempDir, "picked_file.apkg"), "collection.anki21");
        try {
            List<DeckModel> imported = cmd.importFile(Uri.fromFile(apkgFile)).blockingGet().decks;
            assertEquals(1, imported.size());
            assertEquals("Uri Deck", imported.get(0).getDeck().name);
            assertEquals(1, imported.get(0).getCardList().size());
        } finally {
            deleteDirectory(tempDir);
        }
    }

    /**
     * Tests the CSV export format round-trip: a deck whose cards contain
     * commas and double quotes exports as Anki-style CSV (#separator:Comma
     * header) that the app's own DelimitedTextParser parses back into the
     * same cards, including the reversible flags.
     */
    @Test
    public void exportCsvFile_roundTrip() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        DeckDao deckDao = testProvider.get(DeckDao.class);
        CardDao cardDao = testProvider.get(CardDao.class);
        Deck deck = new Deck();
        deck.name = "csv deck";
        deckDao.insertDeck(deck);
        Card card = new Card();
        card.deckId = deck.id;
        card.question = "has, comma and \"quote\"";
        card.answer = "plain answer";
        card.isReversibleQA = true;
        cardDao.insertCard(card);
        Card card2 = new Card();
        card2.deckId = deck.id;
        card2.question = "simple question";
        card2.answer = "also, with comma";
        cardDao.insertCard(card2);

        File csvFile = cmd.exportFile(Collections.singletonList(deck), "csv").blockingGet();
        try {
            assertTrue(csvFile.exists());
            String text = DelimitedTextParser.readFile(csvFile);
            // Anki-style header lines come first so Anki Desktop can import directly
            String[] lines = text.split("\r?\n");
            assertEquals("#separator:Comma", lines[0]);
            assertEquals("#html:false", lines[1]);
            assertEquals("#columns:question,answer,reversible", lines[2]);
            assertEquals("question,answer,reversible", lines[3]);

            // the app's own paste-cards parser restores the exact cards
            DelimitedTextParser.ParseResult parseResult =
                    new DelimitedTextParser().parse(text, ',', true);
            assertEquals(0, parseResult.problemCount);
            assertEquals(2, parseResult.rows.size());
            DelimitedTextParser.Row resultRow = parseResult.rows.get(0);
            assertEquals(card.question, resultRow.question);
            assertEquals(card.answer, resultRow.answer);
            assertTrue(resultRow.reversible);
            DelimitedTextParser.Row resultRow2 = parseResult.rows.get(1);
            assertEquals(card2.question, resultRow2.question);
            assertEquals(card2.answer, resultRow2.answer);
            assertFalse(resultRow2.reversible);
        } finally {
            csvFile.delete();
        }
    }

    /**
     * Tests that an Anki Desktop plain-text export (leading #separator: and
     * #html: lines plus a header row) prepared through preparePasteImport is
     * detected as having a header row, keeps the comma as the delimiter and
     * parses back into its two card rows via DelimitedTextParser.
     */
    @Test
    public void preparePasteImport_ankiPlainTextExport() throws Exception {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempTxt = File.createTempFile("anki_export_", ".txt");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempTxt)) {
                fos.write(("#separator:Comma\n" +
                        "#html:false\n" +
                        "question,answer\n" +
                        "What is 1+1?,2\n" +
                        "capital of France,Paris\n").getBytes(StandardCharsets.UTF_8));
            }
            ExportImportService.PastePrefill prefill =
                    cmd.preparePasteImport(Uri.fromFile(tempTxt), tempTxt.getName())
                            .blockingGet();
            try {
                assertTrue(prefill.headerDetected);
                assertNotNull(prefill.tempFile);
                assertTrue(prefill.suggestedDeckName.startsWith("anki_export_"));

                String text = DelimitedTextParser.readFile(prefill.tempFile);
                // comma is the file's delimiter (named by the #separator: line
                // and also the most frequent one)
                assertEquals(',',
                        DelimitedTextParser.suggestDelimiter(text, prefill.tempFile.getName()));
                DelimitedTextParser.ParseResult parseResult =
                        new DelimitedTextParser().parse(text, ',', true);
                assertEquals(0, parseResult.problemCount);
                assertEquals(2, parseResult.rows.size());
                assertEquals("What is 1+1?", parseResult.rows.get(0).question);
                assertEquals("2", parseResult.rows.get(0).answer);
                assertEquals("capital of France", parseResult.rows.get(1).question);
                assertEquals("Paris", parseResult.rows.get(1).answer);
            } finally {
                prefill.tempFile.delete();
            }
        } finally {
            tempTxt.delete();
        }
    }

    /**
     * Tests the zip magic guard in preparePasteImport: a .csv file whose
     * content actually starts with the PK zip magic bytes (e.g. a renamed
     * .apkg/.zip) must fail with the invalid text file error instead of
     * reaching the paste-cards page.
     */
    @Test
    public void preparePasteImport_zipContent_rejected() throws Exception {
        Context appContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        File tempCsv = File.createTempFile("renamed_zip_", ".csv");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempCsv)) {
                fos.write(new byte[]{'P', 'K', 0x03, 0x04, 0x14, 0x00, 0x00, 0x00});
            }
            try {
                cmd.preparePasteImport(Uri.fromFile(tempCsv), tempCsv.getName())
                        .blockingGet();
                fail("Expected ValidationException");
            } catch (ValidationException validationException) {
                assertEquals(appContext.getString(R.string.error_invalid_text_file),
                        validationException.getMessage());
            }
        } finally {
            tempCsv.delete();
        }
    }

    /**
     * Tests the resolveFileName fallback sanitization: when the display name
     * query fails (unknown provider authority) and the uri's last path
     * segment contains encoded slashes (e.g. the decoded segment of an
     * externalstorage document uri is "primary:Download/anki_export.txt"),
     * only the plain file name may be returned so the temp copy never tries
     * to create intermediate directories.
     */
    @Test
    public void resolveFileName_lastSegmentWithSlashes_sanitized() {
        ExportImportCmd cmd = new ExportImportCmd(testProvider);
        Uri slashUri = new Uri.Builder()
                .scheme("content")
                .authority("m.co.rh.id.a_flash_deck.test.no_such_provider")
                .appendEncodedPath("primary%3ADownload%2Fanki_export.txt")
                .build();
        assertEquals("anki_export.txt", cmd.resolveFileName(slashUri));
    }

    private void deleteDirectory(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else {
                    file.delete();
                }
            }
        }
        dir.delete();
    }

    /**
     * Hand-authored Decks.json content, pretty-printed with 2-space indentation.
     */
    private String buildPrettyDecksJson() {
        return "[\n" +
                "  {\n" +
                "    \"serialVersionUID\": -8121772616636312403,\n" +
                "    \"deck\": {\n" +
                "      \"id\": 1,\n" +
                "      \"name\": \"test deck\",\n" +
                "      \"createdDateTime\": \"1789240551008\",\n" +
                "      \"updatedDateTime\": \"1789240551008\"\n" +
                "    },\n" +
                "    \"cardList\": [\n" +
                "      {\n" +
                "        \"id\": 1,\n" +
                "        \"deckId\": 1,\n" +
                "        \"ordinal\": 0,\n" +
                "        \"question\": \"this is question\",\n" +
                "        \"questionImage\": \"\",\n" +
                "        \"questionVoice\": \"\",\n" +
                "        \"answer\": \"this is answer\",\n" +
                "        \"answerImage\": \"\",\n" +
                "        \"answerVoice\": \"\",\n" +
                "        \"isReversibleQA\": false,\n" +
                "        \"isReversed\": false\n" +
                "      }\n" +
                "    ]\n" +
                "  }\n" +
                "]";
    }

    private String buildSingleLineDecksJson() {
        return "[{\"serialVersionUID\":-8121772616636312403,\"deck\":{\"id\":1,\"name\":\"test deck\",\"createdDateTime\":\"1789240551008\",\"updatedDateTime\":\"1789240551008\"},\"cardList\":[{\"id\":1,\"deckId\":1,\"ordinal\":0,\"question\":\"this is question\",\"questionImage\":\"\",\"questionVoice\":\"\",\"answer\":\"this is answer\",\"answerImage\":\"\",\"answerVoice\":\"\",\"isReversibleQA\":false,\"isReversed\":false}]}]";
    }

    private File createDecksZip(String decksJsonContent) throws Exception {
        File zipFile = File.createTempFile("test_deck_import_", ".zip");
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zipOutputStream.putNextEntry(new ZipEntry("Decks.json"));
            zipOutputStream.write(decksJsonContent.getBytes(StandardCharsets.UTF_8));
            zipOutputStream.closeEntry();
        }
        return zipFile;
    }

    private void assertSingleTestDeckImported(List<DeckModel> deckModelList) {
        assertEquals(1, deckModelList.size());
        Deck deckResult = deckModelList.get(0).getDeck();
        assertNotNull(deckResult);
        assertEquals("test deck", deckResult.name);
        ArrayList<Card> cardArrayListResult = deckModelList.get(0).getCardList();
        assertEquals(1, cardArrayListResult.size());
        Card resultCard = cardArrayListResult.get(0);
        assertEquals(0, resultCard.ordinal);
        assertEquals("this is question", resultCard.question);
        assertEquals("this is answer", resultCard.answer);
    }

    private byte[] readFileBytes(File file) throws Exception {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = fis.read(buf)) != -1) {
                baos.write(buf, 0, len);
            }
            return baos.toByteArray();
        }
    }
}