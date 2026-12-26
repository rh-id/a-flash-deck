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
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.anki.model.AnkiImportSummary;
import m.co.rh.id.a_flash_deck.app.provider.command.ImportResult;
import m.co.rh.id.a_flash_deck.base.dao.CardDao;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.model.DeckModel;
import m.co.rh.id.a_flash_deck.base.provider.CardMediaStore;
import m.co.rh.id.a_flash_deck.base.provider.FileHelper;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.a_flash_deck.base.repository.DeckCardRepository;
import m.co.rh.id.a_flash_deck.base.repository.DeckImportResult;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;

/**
 * Synchronous export/import service holding all deck export/import logic
 * (native zip/json, Anki apkg and Anki-style CSV formats, plus the
 * paste-cards preflight). Callers are responsible for running the methods
 * off the main thread, e.g. {@link ExportImportCmd} wraps them in Rx while
 * {@link m.co.rh.id.a_flash_deck.app.provider.coordinator.ExportImportCoordinator}
 * drives them on an executor directly.
 */
public class ExportImportService {
    private static final String TAG = ExportImportService.class.getName();
    private static final String ZIP_CONTENT_DECKS_JSON = "Decks.json";
    private static final String ZIP_CONTENT_IMAGE_QUESTION_DIR = "media/image/question/";
    private static final String ZIP_CONTENT_IMAGE_ANSWER_DIR = "media/image/answer/";
    private static final String ZIP_CONTENT_VOICE_QUESTION_DIR = "media/voice/question/";
    private static final String ZIP_CONTENT_VOICE_ANSWER_DIR = "media/voice/answer/";

    protected Context mAppContext;
    protected AnkiImporter mAnkiImporter;
    protected AnkiExporter mAnkiExporter;
    protected ILogger mLogger;
    protected CardDao mCardDao;
    protected DeckCardRepository mDeckCardRepo;
    protected DeckChangeNotifier mDeckChangeNotifier;
    protected FileHelper mFileHelper;
    protected CardMediaStore mCardMediaStore;

    public ExportImportService(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mLogger = provider.get(ILogger.class);
        mCardDao = provider.get(CardDao.class);
        mDeckCardRepo = provider.get(DeckCardRepository.class);
        mDeckChangeNotifier = provider.get(DeckChangeNotifier.class);
        mFileHelper = provider.get(FileHelper.class);
        mCardMediaStore = provider.get(CardMediaStore.class);
        mAnkiImporter = provider.get(AnkiImporter.class);
        mAnkiExporter = provider.get(AnkiExporter.class);
    }

    public File exportFile(List<Deck> deckList, String format) throws IOException, JSONException {
        if ("anki".equals(format)) {
            return mAnkiExporter.exportApkg(deckList);
        }
        if ("csv".equals(format)) {
            return exportCsvFile(deckList);
        }
        return exportNativeFile(deckList);
    }

    /**
     * Exports the given decks as an Anki-compatible CSV text file
     * (question,answer,reversible per row) with a {@code #separator:Comma}
     * header so Anki and this app's paste-cards import read it back with the
     * right delimiter.
     */
    private File exportCsvFile(List<Deck> deckList) throws IOException {
        if (!deckList.isEmpty()) {
            File csvFile = mFileHelper.createTempFile("Decks.csv");
            try {
                List<Card> allCards = mCardDao.getCardsByDecks(deckList);
                Map<Long, List<Card>> cardsByDeckId = new HashMap<>();
                for (Card card : allCards) {
                    cardsByDeckId.computeIfAbsent(card.deckId, k -> new ArrayList<>()).add(card);
                }
                try (BufferedWriter bufferedWriter = new BufferedWriter(
                        new OutputStreamWriter(
                                new FileOutputStream(csvFile), StandardCharsets.UTF_8))) {
                    bufferedWriter.write("#separator:Comma");
                    bufferedWriter.newLine();
                    bufferedWriter.write("#html:false");
                    bufferedWriter.newLine();
                    bufferedWriter.write("#columns:question,answer,reversible");
                    bufferedWriter.newLine();
                    bufferedWriter.write("question,answer,reversible");
                    bufferedWriter.newLine();
                    for (Deck deck : deckList) {
                        List<Card> cardList = cardsByDeckId.getOrDefault(deck.id, new ArrayList<>());
                        for (Card card : cardList) {
                            bufferedWriter.write(escapeCsvField(card.question));
                            bufferedWriter.write(',');
                            bufferedWriter.write(escapeCsvField(card.answer));
                            bufferedWriter.write(',');
                            bufferedWriter.write(card.isReversibleQA ? "true" : "false");
                            bufferedWriter.newLine();
                        }
                    }
                }
                return csvFile;
            } catch (IOException e) {
                mLogger.d(TAG, e.getMessage(), e);
                if (csvFile.exists()) {
                    csvFile.delete();
                }
                throw new ValidationException(mAppContext.getString(R.string.error_failed_to_create_file));
            }
        } else {
            throw new ValidationException(mAppContext.getString(R.string.error_no_deck_selected));
        }
    }

    /**
     * Encodes one CSV field per RFC-4180: a field is wrapped in double quotes
     * iff it contains a comma, a double quote, a carriage return or a line
     * break; an embedded double quote is escaped by doubling it.
     */
    private static String escapeCsvField(String field) {
        if (field == null) {
            return "";
        }
        boolean needsQuote = field.indexOf(',') >= 0
                || field.indexOf('"') >= 0
                || field.indexOf('\n') >= 0
                || field.indexOf('\r') >= 0;
        if (!needsQuote) {
            return field;
        }
        return '"' + field.replace("\"", "\"\"") + '"';
    }

    private File exportNativeFile(List<Deck> deckList) throws IOException, JSONException {
        if (!deckList.isEmpty()) {
            File zipFile = mFileHelper.createTempFile("Decks.zip");
            try {
                List<Card> allCards = mCardDao.getCardsByDecks(deckList);
                Map<Long, List<Card>> cardsByDeckId = new HashMap<>();
                for (Card card : allCards) {
                    cardsByDeckId.computeIfAbsent(card.deckId, k -> new ArrayList<>()).add(card);
                }

                try (ZipOutputStream zipOutputStream = new ZipOutputStream(new FileOutputStream(zipFile))) {
                    ZipEntry jsonZipEntry = new ZipEntry(ZIP_CONTENT_DECKS_JSON);
                    zipOutputStream.putNextEntry(jsonZipEntry);

                    zipOutputStream.write("[".getBytes(StandardCharsets.UTF_8));
                    boolean firstDeck = true;
                    for (Deck deck : deckList) {
                        if (!firstDeck) {
                            zipOutputStream.write(",".getBytes(StandardCharsets.UTF_8));
                        }
                        firstDeck = false;
                        List<Card> cardList = cardsByDeckId.getOrDefault(deck.id, new ArrayList<>());
                        DeckModel deckModel = new DeckModel(deck, cardList);
                        zipOutputStream.write(deckModel.toJson().toString().getBytes(StandardCharsets.UTF_8));
                    }
                    zipOutputStream.write("]".getBytes(StandardCharsets.UTF_8));
                    zipOutputStream.closeEntry();

                    for (Card card : allCards) {
                        if (card.questionImage != null) {
                            File questionImage = mCardMediaStore.getCardQuestionImage(card.questionImage);
                            if (questionImage != null && questionImage.exists() && questionImage.canRead()) {
                                ZipEntry questionImageZip = new ZipEntry(ZIP_CONTENT_IMAGE_QUESTION_DIR + card.questionImage);
                                zipOutputStream.putNextEntry(questionImageZip);
                                try (FileInputStream fis = new FileInputStream(questionImage)) {
                                    mFileHelper.copyStream(fis, zipOutputStream);
                                }
                                zipOutputStream.closeEntry();
                            }
                        }
                        if (card.answerImage != null) {
                            File answerImage = mCardMediaStore.getCardAnswerImage(card.answerImage);
                            if (answerImage != null && answerImage.exists() && answerImage.canRead()) {
                                ZipEntry answerImageZip = new ZipEntry(ZIP_CONTENT_IMAGE_ANSWER_DIR + card.answerImage);
                                zipOutputStream.putNextEntry(answerImageZip);
                                try (FileInputStream fis = new FileInputStream(answerImage)) {
                                    mFileHelper.copyStream(fis, zipOutputStream);
                                }
                                zipOutputStream.closeEntry();
                            }
                        }
                        if (card.questionVoice != null) {
                            File file = mCardMediaStore.getCardQuestionVoice(card.questionVoice);
                            if (file != null && file.exists() && file.canRead()) {
                                ZipEntry zipEntry = new ZipEntry(ZIP_CONTENT_VOICE_QUESTION_DIR + card.questionVoice);
                                zipOutputStream.putNextEntry(zipEntry);
                                try (FileInputStream fis = new FileInputStream(file)) {
                                    mFileHelper.copyStream(fis, zipOutputStream);
                                }
                                zipOutputStream.closeEntry();
                            }
                        }
                        if (card.answerVoice != null) {
                            File file = mCardMediaStore.getCardAnswerVoice(card.answerVoice);
                            if (file != null && file.exists() && file.canRead()) {
                                ZipEntry zipEntry = new ZipEntry(ZIP_CONTENT_VOICE_ANSWER_DIR + card.answerVoice);
                                zipOutputStream.putNextEntry(zipEntry);
                                try (FileInputStream fis = new FileInputStream(file)) {
                                    mFileHelper.copyStream(fis, zipOutputStream);
                                }
                                zipOutputStream.closeEntry();
                            }
                        }
                    }
                }
                return zipFile;
            } catch (IOException e) {
                mLogger.d(TAG, e.getMessage(), e);
                if (zipFile.exists()) {
                    zipFile.delete();
                }
                throw new ValidationException(mAppContext.getString(R.string.error_failed_to_create_file));
            }
        } else {
            throw new ValidationException(mAppContext.getString(R.string.error_no_deck_selected));
        }
    }

    public ImportResult importFile(File file) throws Exception {
        if (file.getName().toLowerCase().endsWith(".apkg")) {
            ImportResult result = mAnkiImporter.importApkg(file);
            if (!result.payloads.isEmpty()) {
                DeckImportResult importResult =
                        mDeckCardRepo.importDeckPayloads(result.payloads);
                // the importer already skipped known duplicates,
                // fold in any remaining transaction-time skips so
                // the summary reflects what is actually in the DB
                result.summary.duplicateNotesSkipped += importResult.duplicateCardsSkipped;
                result.summary.cardsImported = importResult.cardsImported;
                result.summary.decksImported = importResult.decksCreated;
                notifyImportedDecks(importResult.createdDeckModels);
            }
            return result;
        }
        List<DeckModel> deckModelList = importNativeFile(file);
        AnkiImportSummary summary = new AnkiImportSummary();
        summary.decksImported = deckModelList.size();
        for (DeckModel deckModel : deckModelList) {
            summary.cardsImported += deckModel.getCardList().size();
        }
        // native imports have no anki specific content, only show
        // the summary dialog when warnings exist
        return ImportResult.withoutGuids(deckModelList, summary, summary.hasWarnings());
    }

    /**
     * Imports a file picked through SAF or opened via ACTION_VIEW: copies the
     * uri to a temp file first (the SAF grant may die before the import
     * reads it), then routes to the Anki or native importer based on the
     * resolved file extension.
     */
    public ImportResult importFile(Uri uri) throws Exception {
        String fileName = resolveFileName(uri);
        File tempFile = mFileHelper.createTempFile(fileName, uri);
        return importFile(tempFile);
    }

    /**
     * Imports a native zip (Decks.json + media) or plain Decks.json file.
     */
    private List<DeckModel> importNativeFile(File file) throws Exception {
        try (ZipFile zipFile = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> zipEntryEnumeration = zipFile.entries();
            List<DeckModel> deckModelList = new ArrayList<>();
            while (zipEntryEnumeration.hasMoreElements()) {
                ZipEntry zipEntry = zipEntryEnumeration.nextElement();
                // process deck json
                if (zipEntry.getName().equals(ZIP_CONTENT_DECKS_JSON)) {
                    InputStream is = zipFile.getInputStream(zipEntry);
                    List<DeckModel> deckModelsFromJson = getDeckModelsFromJson(is);
                    deckModelList.addAll(deckModelsFromJson);
                }
                if (zipEntry.getName().startsWith(ZIP_CONTENT_IMAGE_QUESTION_DIR)) {
                    String fileName = zipEntry.getName().substring(ZIP_CONTENT_IMAGE_QUESTION_DIR.length());
                    File imageTempFile = mFileHelper.createImageTempFile();
                    try (BufferedInputStream bis = new BufferedInputStream(zipFile.getInputStream(zipEntry));
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(imageTempFile))) {
                        mFileHelper.copyStream(bis, bos);
                    }
                    mCardMediaStore.createCardQuestionImage(imageTempFile, fileName);
                    mCardMediaStore.createCardQuestionImageThumbnail(Uri.fromFile(imageTempFile), fileName);
                }
                if (zipEntry.getName().startsWith(ZIP_CONTENT_IMAGE_ANSWER_DIR)) {
                    String fileName = zipEntry.getName().substring(ZIP_CONTENT_IMAGE_ANSWER_DIR.length());
                    File imageTempFile = mFileHelper.createImageTempFile();
                    try (BufferedInputStream bis = new BufferedInputStream(zipFile.getInputStream(zipEntry));
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(imageTempFile))) {
                        mFileHelper.copyStream(bis, bos);
                    }
                    mCardMediaStore.createCardAnswerImage(imageTempFile, fileName);
                    mCardMediaStore.createCardAnswerImageThumbnail(Uri.fromFile(imageTempFile), fileName);
                }
                if (zipEntry.getName().startsWith(ZIP_CONTENT_VOICE_QUESTION_DIR)) {
                    String fileName = zipEntry.getName().substring(ZIP_CONTENT_VOICE_QUESTION_DIR.length());
                    File tempFile = mFileHelper.createTempFile(fileName);
                    try (BufferedInputStream bis = new BufferedInputStream(zipFile.getInputStream(zipEntry));
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(tempFile))) {
                        mFileHelper.copyStream(bis, bos);
                    }
                    mCardMediaStore.createCardQuestionVoice(tempFile, fileName);
                }
                if (zipEntry.getName().startsWith(ZIP_CONTENT_VOICE_ANSWER_DIR)) {
                    String fileName = zipEntry.getName().substring(ZIP_CONTENT_VOICE_ANSWER_DIR.length());
                    File tempFile = mFileHelper.createTempFile(fileName);
                    try (BufferedInputStream bis = new BufferedInputStream(zipFile.getInputStream(zipEntry));
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(tempFile))) {
                        mFileHelper.copyStream(bis, bos);
                    }
                    mCardMediaStore.createCardAnswerVoice(tempFile, fileName);
                }
            }

            if (!deckModelList.isEmpty()) {
                mDeckCardRepo.importDecks(deckModelList);
                notifyImportedDecks(deckModelList);
            }
            return deckModelList;
        } catch (ZipException e) {
            mLogger.d(TAG, "Not a zip file try json");
            // to support old file format Decks.json instead of zip
            try (FileInputStream fis = new FileInputStream(file)) {
                List<DeckModel> deckModelList = getDeckModelsFromJson(fis);
                if (!deckModelList.isEmpty()) {
                    mDeckCardRepo.importDecks(deckModelList);
                    notifyImportedDecks(deckModelList);
                }
                return deckModelList;
            } catch (Exception exception) {
                mLogger.d(TAG, exception.getMessage(), e);
                throw new ValidationException(mAppContext.getString(R.string.error_failed_to_parse_file));
            }
        } catch (FileNotFoundException e) {
            mLogger.d(TAG, e.getMessage(), e);
            throw new ValidationException(mAppContext.getString(R.string.error_failed_to_open_file));
        } catch (Exception e) {
            mLogger.d(TAG, e.getMessage(), e);
            throw new ValidationException(mAppContext.getString(R.string.error_failed_to_parse_file));
        }
    }

    /**
     * Notify subscribers (e.g. home study due button, deck list) that
     * decks and cards have been imported, mirroring the AI deck generation
     * worker behavior in BaseGenerateDeckWorker.
     * Must be called after {@link DeckCardRepository#importDecks} has committed.
     */
    private void notifyImportedDecks(List<DeckModel> deckModels) {
        for (DeckModel deckModel : deckModels) {
            Deck deck = deckModel.getDeck();
            mDeckChangeNotifier.deckAdded(deck);
            List<Card> cardList = deckModel.getCardList();
            if (cardList != null) {
                for (Card card : cardList) {
                    mDeckChangeNotifier.cardAdded(card);
                }
            }
        }
    }

    @NonNull
    private List<DeckModel> getDeckModelsFromJson(InputStream is) throws IOException, JSONException {
        try (BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            // read the whole stream, hand-authored files can contain pretty-printed (multi-line) JSON
            StringBuilder stringBuilder = new StringBuilder();
            String line;
            while ((line = bufferedReader.readLine()) != null) {
                stringBuilder.append(line).append('\n');
            }
            String jsonString = stringBuilder.toString();
            // strip UTF-8 BOM if present, desktop editors may save the file with one
            if (jsonString.startsWith("\uFEFF")) {
                jsonString = jsonString.substring(1);
            }
            JSONArray jsonArray = new JSONArray(jsonString);
            int size = jsonArray.length();
            List<DeckModel> deckModelsFromJson = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                JSONObject jsonObject = jsonArray.getJSONObject(i);
                DeckModel deckModel = new DeckModel();
                deckModel.fromJson(jsonObject);
                deckModelsFromJson.add(deckModel);
            }
            return deckModelsFromJson;
        }
    }

    /**
     * Prepares the paste-cards flow for a delimited-text file picked through
     * SAF (or opened via ACTION_VIEW): copies the uri to a temp file (the
     * SAF grant may die before the page reads it), rejects files whose
     * content is actually a zip (renamed .apkg/.zip passing the extension
     * check) via the {@code PK} zip magic bytes, then detects the delimiter
     * and whether the first data row looks like a header row.
     *
     * @param uri      source uri to copy
     * @param fileName resolved display name (decides .tsv default delimiter)
     * @return the prefill payload for {@code PasteCardsPage.Args.forFile}
     */
    public PastePrefill preparePasteImport(Uri uri, String fileName) throws IOException {
        File tempFile = mFileHelper.createTempFile(fileName, uri);
        try (InputStream inputStream = new BufferedInputStream(
                new FileInputStream(tempFile))) {
            int firstByte = inputStream.read();
            int secondByte = inputStream.read();
            if (firstByte == 'P' && secondByte == 'K') {
                throw new ValidationException(
                        mAppContext.getString(R.string.error_invalid_text_file));
            }
        }
        String text;
        try {
            text = DelimitedTextParser.readFile(tempFile);
        } catch (IOException e) {
            // readFile rejects inputs over ~5M chars with a plain
            // IOException; surface it as a validation error so the
            // user gets a dialog instead of silence
            mLogger.d(TAG, e.getMessage(), e);
            throw new ValidationException(
                    mAppContext.getString(R.string.error_file_too_large));
        }
        String dataText = DelimitedTextParser.stripAnkiHeaderLines(text);
        char delimiter = DelimitedTextParser.suggestDelimiter(text, fileName);
        boolean headerDetected = DelimitedTextParser.looksLikeHeader(
                firstLineOf(dataText), delimiter);
        return new PastePrefill(tempFile,
                stripExtension(fileName), headerDetected);
    }

    private static String firstLineOf(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int nl = text.indexOf('\n');
        int cr = text.indexOf('\r');
        int end;
        if (nl < 0 && cr < 0) {
            end = text.length();
        } else if (nl < 0) {
            end = cr;
        } else if (cr < 0) {
            end = nl;
        } else {
            end = Math.min(nl, cr);
        }
        return text.substring(0, end);
    }

    private static String stripExtension(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex > 0) {
            return fileName.substring(0, dotIndex);
        }
        return fileName;
    }

    /**
     * Prefill payload for the paste-cards page built by
     * {@link #preparePasteImport(Uri, String)}.
     */
    public static class PastePrefill {
        public final File tempFile;
        public final String suggestedDeckName;
        public final boolean headerDetected;

        public PastePrefill(File tempFile, String suggestedDeckName, boolean headerDetected) {
            this.tempFile = tempFile;
            this.suggestedDeckName = suggestedDeckName;
            this.headerDetected = headerDetected;
        }
    }

    /**
     * Derives a file name (with extension) for the temp copy of the given
     * uri. The extension decides which importer handles the file (.apkg vs
     * native JSON/zip): a fixed name like "Deck-Import" silently misroutes
     * real .apkg files to the native importer. Reads
     * {@link OpenableColumns#DISPLAY_NAME} (provided by SAF pickers,
     * MediaStore and FileProvider), falling back to the uri's last path
     * segment when it carries an extension. Both sources are sanitized: the
     * name must stay a plain file name (no path separators) or the temp file
     * creation would look for a non-existent intermediate directory
     * (hierarchical uris like externalstorage documents carry the whole
     * relative path, e.g. "primary:Download/anki_export.txt", in the last
     * segment).
     */
    public String resolveFileName(Uri uri) {
        try (Cursor cursor = mAppContext.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    String name = sanitizeFileName(cursor.getString(nameIndex));
                    if (name != null && !name.isEmpty()) {
                        return name;
                    }
                }
            }
        } catch (Exception e) {
            mLogger.d(TAG, "Could not query display name for uri: " + uri);
        }
        String lastSegment = sanitizeFileName(uri.getLastPathSegment());
        if (lastSegment != null && !lastSegment.isEmpty() && lastSegment.contains(".")) {
            return lastSegment;
        }
        return "Deck-Import";
    }

    /**
     * Strips anything up to the last path separator ('/' or '\\') from the
     * given name so it stays a plain file name, never a relative path.
     */
    private static String sanitizeFileName(String name) {
        if (name == null) {
            return null;
        }
        int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (cut >= 0) {
            name = name.substring(cut + 1);
        }
        return name;
    }
}
