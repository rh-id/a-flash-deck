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

package m.co.rh.id.a_flash_deck.base;

import android.database.Cursor;

import androidx.room.Room;
import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

import m.co.rh.id.a_flash_deck.base.room.AppDatabase;
import m.co.rh.id.a_flash_deck.base.room.DbMigration;

@RunWith(AndroidJUnit4.class)
public class DbMigrationTest {
    private static final String TEST_DB = DbMigrationTest.class.getName()
            + "-migration-test";
    private static final String TEST_DB_14_15 = DbMigrationTest.class.getName()
            + "-migration-test-14-15";
    private static final String TEST_DB_15_16 = DbMigrationTest.class.getName()
            + "-migration-test-15-16";
    private static final String TEST_DB_16_17 = DbMigrationTest.class.getName()
            + "-migration-test-16-17";
    private static final String TEST_DB_17_18 = DbMigrationTest.class.getName()
            + "-migration-test-17-18";
    private static final String TEST_DB_18_19 = DbMigrationTest.class.getName()
            + "-migration-test-18-19";
    private static final String TEST_DB_19_20 = DbMigrationTest.class.getName()
            + "-migration-test-19-20";
    private static final String TEST_DB_20_21 = DbMigrationTest.class.getName()
            + "-migration-test-20-21";

    @Rule
    public MigrationTestHelper helper;

    public DbMigrationTest() {
        helper = new MigrationTestHelper(InstrumentationRegistry.getInstrumentation(),
                AppDatabase.class.getCanonicalName(),
                new FrameworkSQLiteOpenHelperFactory());
    }

    @Test
    public void migrateAll() throws IOException {
        // Create earliest version of the database.
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB, 1);
        db.close();

        // Open latest version of the database. Room will validate the schema
        // once all migrations execute.
        AppDatabase appDb = Room.databaseBuilder(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                AppDatabase.class,
                TEST_DB)
                .addMigrations(DbMigration.getAllMigrations()).build();
        appDb.getOpenHelper().getWritableDatabase();
        appDb.close();
    }

    @Test
    public void migrate14To15() throws IOException {
        // Create the v14 database (card_review_state does not exist yet,
        // so there is nothing to insert pre-migration).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_14_15, 14);
        db.close();

        // Run MIGRATION_14_15 and validate the resulting schema against v15.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_14_15, 15, true, DbMigration.MIGRATION_14_15);

        // Insert a row omitting the suspended column; it must default
        // to not suspended.
        migratedDb.execSQL("INSERT INTO card_review_state " +
                "(card_id, due_date_time, interval_days, ease_factor, " +
                "repetitions, lapses, last_review_date_time) " +
                "VALUES (1, 100, 1.0, 2.5, 1, 0, 100)");
        Cursor cursor = migratedDb.query(
                "SELECT suspended FROM card_review_state WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(0, cursor.getInt(
                cursor.getColumnIndexOrThrow("suspended")));
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate15To16() throws IOException {
        // Create the v15 database with an existing card and its review state
        // (the review_log table does not exist yet).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_15_16, 15);
        db.execSQL("INSERT INTO deck (name, created_date_time, updated_date_time) " +
                "VALUES ('deck1', 100, 100)");
        db.execSQL("INSERT INTO card (deck_id, ordinal, question, answer, " +
                "is_reversible_qa) VALUES (1, 0, 'q', 'a', 0)");
        db.execSQL("INSERT INTO card_review_state (card_id, due_date_time, " +
                "interval_days, ease_factor, repetitions, lapses, " +
                "last_review_date_time, suspended) " +
                "VALUES (1, 100, 1.0, 2.5, 1, 0, 100, 0)");
        db.close();

        // Run MIGRATION_15_16 and validate the resulting schema against v16.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_15_16, 16, true, DbMigration.MIGRATION_15_16);

        // The review log starts empty (honest empty start, no backfill) and
        // the pre-existing rows are untouched.
        Cursor cursor = migratedDb.query("SELECT COUNT(*) FROM review_log");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(0, cursor.getInt(0));
        cursor.close();
        cursor = migratedDb.query(
                "SELECT due_date_time FROM card_review_state WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(100, cursor.getLong(
                cursor.getColumnIndexOrThrow("due_date_time")));
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate16To17() throws IOException {
        // Create the v16 database with an existing review log entry (the
        // timing split and reversed columns do not exist yet).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_16_17, 16);
        db.execSQL("INSERT INTO deck (name, created_date_time, updated_date_time) " +
                "VALUES ('deck1', 100, 100)");
        db.execSQL("INSERT INTO card (deck_id, ordinal, question, answer, " +
                "is_reversible_qa) VALUES (1, 0, 'q', 'a', 0)");
        db.execSQL("INSERT INTO review_log (card_id, deck_id, grade, " +
                "created_date_time) VALUES (1, 1, 3, 100)");
        db.close();

        // Run MIGRATION_16_17 and validate the resulting schema against v17.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_16_17, 17, true, DbMigration.MIGRATION_16_17);

        // The new columns default to 0 for pre-existing rows.
        Cursor cursor = migratedDb.query(
                "SELECT time_before_reveal_ms, time_after_reveal_ms, reversed " +
                        "FROM review_log WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(0, cursor.getLong(
                cursor.getColumnIndexOrThrow("time_before_reveal_ms")));
        Assert.assertEquals(0, cursor.getLong(
                cursor.getColumnIndexOrThrow("time_after_reveal_ms")));
        Assert.assertEquals(0, cursor.getInt(
                cursor.getColumnIndexOrThrow("reversed")));
        cursor.close();

        // The new columns accept values.
        migratedDb.execSQL("UPDATE review_log SET time_before_reveal_ms = 1500, " +
                "time_after_reveal_ms = 2500, reversed = 1 WHERE card_id = 1");
        cursor = migratedDb.query(
                "SELECT time_before_reveal_ms, time_after_reveal_ms, reversed " +
                        "FROM review_log WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(1500, cursor.getLong(
                cursor.getColumnIndexOrThrow("time_before_reveal_ms")));
        Assert.assertEquals(2500, cursor.getLong(
                cursor.getColumnIndexOrThrow("time_after_reveal_ms")));
        Assert.assertEquals(1, cursor.getInt(
                cursor.getColumnIndexOrThrow("reversed")));
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate17To18() throws IOException {
        // Create the v17 database with an existing card (the anki_note_guid
        // table does not exist yet).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_17_18, 17);
        db.execSQL("INSERT INTO deck (name, created_date_time, updated_date_time) " +
                "VALUES ('deck1', 100, 100)");
        db.execSQL("INSERT INTO card (deck_id, ordinal, question, answer, " +
                "is_reversible_qa) VALUES (1, 0, 'q', 'a', 0)");
        db.close();

        // Run MIGRATION_17_18 and validate the resulting schema against v18
        // (table, both indices and the CASCADE foreign key).
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_17_18, 18, true, DbMigration.MIGRATION_17_18);

        // The guid table starts empty and accepts rows referencing the card.
        migratedDb.execSQL("PRAGMA foreign_keys = ON");
        migratedDb.execSQL("INSERT INTO anki_note_guid (card_id, guid) " +
                "VALUES (1, 'test-guid')");
        Cursor cursor = migratedDb.query(
                "SELECT guid FROM anki_note_guid WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals("test-guid", cursor.getString(0));
        cursor.close();

        // The guid row cascades when the referenced card is deleted.
        migratedDb.execSQL("DELETE FROM card WHERE id = 1");
        cursor = migratedDb.query("SELECT COUNT(*) FROM anki_note_guid");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(0, cursor.getInt(0));
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate18To19() throws IOException {
        // Create the v18 database with an existing review state (the FSRS
        // stability and difficulty columns do not exist yet).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_18_19, 18);
        db.execSQL("INSERT INTO card_review_state (card_id, due_date_time, " +
                "interval_days, ease_factor, repetitions, lapses, " +
                "last_review_date_time, suspended) " +
                "VALUES (1, 100, 30.0, 2.5, 5, 1, 100, 0)");
        db.close();

        // Run MIGRATION_18_19 and validate the resulting schema against v19.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_18_19, 19, true, DbMigration.MIGRATION_18_19);

        // The new columns default to 0 (uninitialized/new-card sentinel)
        // for pre-existing rows.
        Cursor cursor = migratedDb.query(
                "SELECT stability, difficulty FROM card_review_state " +
                        "WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(0.0, cursor.getDouble(
                cursor.getColumnIndexOrThrow("stability")), 0.0);
        Assert.assertEquals(0.0, cursor.getDouble(
                cursor.getColumnIndexOrThrow("difficulty")), 0.0);
        cursor.close();

        // The new columns accept values.
        migratedDb.execSQL("UPDATE card_review_state SET stability = 12.5, " +
                "difficulty = 5.5 WHERE card_id = 1");
        cursor = migratedDb.query(
                "SELECT stability, difficulty FROM card_review_state " +
                        "WHERE card_id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(12.5, cursor.getDouble(
                cursor.getColumnIndexOrThrow("stability")), 0.0);
        Assert.assertEquals(5.5, cursor.getDouble(
                cursor.getColumnIndexOrThrow("difficulty")), 0.0);
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate19To20() throws IOException {
        // Create the v19 database with an existing deck (the ttsLanguage
        // column does not exist yet).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_19_20, 19);
        db.execSQL("INSERT INTO deck (name, created_date_time, updated_date_time) " +
                "VALUES ('deck1', 100, 100)");
        db.close();

        // Run MIGRATION_19_20 and validate the resulting schema against v20.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_19_20, 20, true, DbMigration.MIGRATION_19_20);

        // The new column is null for pre-existing rows (system default).
        Cursor cursor = migratedDb.query(
                "SELECT ttsLanguage FROM deck WHERE id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertNull(cursor.getString(
                cursor.getColumnIndexOrThrow("ttsLanguage")));
        cursor.close();

        // The new column accepts values.
        migratedDb.execSQL("UPDATE deck SET ttsLanguage = 'fr-FR' WHERE id = 1");
        cursor = migratedDb.query(
                "SELECT ttsLanguage FROM deck WHERE id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals("fr-FR", cursor.getString(
                cursor.getColumnIndexOrThrow("ttsLanguage")));
        cursor.close();
        migratedDb.close();
    }

    @Test
    public void migrate20To21() throws IOException {
        // Create the v20 database with an existing deck (the daily limit
        // columns do not exist yet, ttsLanguage is still camelCase).
        SupportSQLiteDatabase db = helper.createDatabase(TEST_DB_20_21, 20);
        db.execSQL("INSERT INTO deck (name, created_date_time, updated_date_time, " +
                "ttsLanguage) VALUES ('deck1', 100, 100, 'en')");
        db.close();

        // Run MIGRATION_20_21 and validate the resulting schema against v21.
        SupportSQLiteDatabase migratedDb = helper.runMigrationsAndValidate(
                TEST_DB_20_21, 21, true, DbMigration.MIGRATION_20_21);

        // The renamed tts_language column carries the seeded value over
        // (data preservation across the rename) and both new limit columns
        // read back 0 (unlimited) for pre-existing rows — the
        // data-preservation contract of this migration.
        Cursor cursor = migratedDb.query(
                "SELECT tts_language, new_cards_per_day, max_reviews_per_day " +
                        "FROM deck WHERE id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals("en", cursor.getString(
                cursor.getColumnIndexOrThrow("tts_language")));
        Assert.assertEquals(0, cursor.getInt(
                cursor.getColumnIndexOrThrow("new_cards_per_day")));
        Assert.assertEquals(0, cursor.getInt(
                cursor.getColumnIndexOrThrow("max_reviews_per_day")));
        cursor.close();

        // The new columns accept values.
        migratedDb.execSQL("UPDATE deck SET new_cards_per_day = 20, " +
                "max_reviews_per_day = 200 WHERE id = 1");
        cursor = migratedDb.query(
                "SELECT tts_language, new_cards_per_day, max_reviews_per_day " +
                        "FROM deck WHERE id = 1");
        Assert.assertTrue(cursor.moveToFirst());
        Assert.assertEquals(20, cursor.getInt(
                cursor.getColumnIndexOrThrow("new_cards_per_day")));
        Assert.assertEquals(200, cursor.getInt(
                cursor.getColumnIndexOrThrow("max_reviews_per_day")));
        cursor.close();
        migratedDb.close();
    }
}