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

package m.co.rh.id.a_flash_deck.base.room;

import android.database.Cursor;

import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

public class DbMigration {
    public static Migration[] getAllMigrations() {
        return new Migration[]{MIGRATION_1_2, MIGRATION_2_3,
                MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_13_14,
                MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18,
                MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21};
    }

    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM `android_notification`");
        }
    };

    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM `android_notification`");
        }
    };

    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM android_notification");
        }
    };

    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM android_notification");
        }
    };

    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM android_notification");
        }
    };

    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // cleanup android notification that are not deleted due to bug
            database.execSQL("DELETE FROM android_notification");
        }
    };

    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // remove unused current_state field
            database.execSQL("CREATE TABLE IF NOT EXISTS " +
                    "`test_new` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "`state_file_location` TEXT, " +
                    "`created_date_time` INTEGER)");
            database.execSQL("INSERT INTO test_new SELECT id,state_file_location," +
                    "created_date_time FROM test");
            database.execSQL("DROP TABLE test");
            database.execSQL("ALTER TABLE test_new RENAME TO test");
        }
    };

    public static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // remove unused current_state field
            database.execSQL("ALTER TABLE card ADD COLUMN `question_image` TEXT");
            database.execSQL("ALTER TABLE card ADD COLUMN `answer_image` TEXT");
            database.execSQL("DELETE FROM test");
        }
    };

    public static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE card ADD COLUMN `question_voice` TEXT");
        }
    };

    public static final Migration MIGRATION_10_11 = new Migration(10, 11) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE card ADD COLUMN `answer_voice` TEXT");
            database.execSQL("ALTER TABLE card ADD COLUMN `is_reversible_qa` INTEGER NOT NULL DEFAULT 0");
        }
    };

    public static final Migration MIGRATION_11_12 = new Migration(11, 12) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            Cursor cursor = database.query("PRAGMA table_info('card')");
            boolean columnExists = false;
            while (cursor.moveToNext()) {
                String name = cursor.getString(cursor.getColumnIndexOrThrow("name"));
                if ("isReversed".equals(name)) {
                    columnExists = true;
                    break;
                }
            }
            cursor.close();
            if (!columnExists) {
                database.execSQL("ALTER TABLE card ADD COLUMN `isReversed` INTEGER NOT NULL DEFAULT 0");
            }
        }
    };

    public static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // rename currentCardId to current_card_id for naming consistency.
            // RENAME COLUMN needs SQLite 3.25 (API 29+), minSdk is 23, so
            // rebuild the table instead
            database.execSQL("CREATE TABLE IF NOT EXISTS `_new_notification_timer` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "`name` TEXT, " +
                    "`period_minutes` INTEGER NOT NULL, " +
                    "`selected_deck_ids` TEXT, " +
                    "`displayed_card_ids` TEXT, " +
                    "`current_card_id` INTEGER)");
            database.execSQL("INSERT INTO `_new_notification_timer` " +
                    "(`id`, `name`, `period_minutes`, `selected_deck_ids`, `displayed_card_ids`, `current_card_id`) " +
                    "SELECT `id`, `name`, `period_minutes`, `selected_deck_ids`, `displayed_card_ids`, `currentCardId` " +
                    "FROM `notification_timer`");
            database.execSQL("DROP TABLE `notification_timer`");
            database.execSQL("ALTER TABLE `_new_notification_timer` RENAME TO `notification_timer`");
        }
    };

    public static final Migration MIGRATION_14_15 = new Migration(14, 15) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // create spaced-repetition review state, one row per card; absent row = new card.
            // includes the Anki-style suspended flag, defaulting to not suspended
            database.execSQL("CREATE TABLE IF NOT EXISTS `card_review_state` " +
                    "(`card_id` INTEGER NOT NULL, " +
                    "`due_date_time` INTEGER, " +
                    "`interval_days` REAL NOT NULL, " +
                    "`ease_factor` REAL NOT NULL, " +
                    "`repetitions` INTEGER NOT NULL, " +
                    "`lapses` INTEGER NOT NULL, " +
                    "`last_review_date_time` INTEGER, " +
                    "`suspended` INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY(`card_id`))");
        }
    };

    public static final Migration MIGRATION_15_16 = new Migration(15, 16) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // create append-only review history log, one row per graded review
            database.execSQL("CREATE TABLE IF NOT EXISTS `review_log` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "`card_id` INTEGER, " +
                    "`deck_id` INTEGER, " +
                    "`grade` INTEGER NOT NULL, " +
                    "`created_date_time` INTEGER)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_review_log_card_id` " +
                    "ON `review_log` (`card_id`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_review_log_created_date_time` " +
                    "ON `review_log` (`created_date_time`)");
        }
    };

    public static final Migration MIGRATION_16_17 = new Migration(16, 17) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // add per-answer timing split and reversal flag to the review log
            database.execSQL("ALTER TABLE review_log ADD COLUMN `time_before_reveal_ms` INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE review_log ADD COLUMN `time_after_reveal_ms` INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE review_log ADD COLUMN `reversed` INTEGER NOT NULL DEFAULT 0");
        }
    };

    public static final Migration MIGRATION_17_18 = new Migration(17, 18) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // store the original Anki note guid per imported card so the same
            // .apkg file is not imported twice; guid rows cascade with the
            // card. DDL must match Room's expected schema for AnkiNoteGuid.
            database.execSQL("CREATE TABLE IF NOT EXISTS `anki_note_guid` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "`card_id` INTEGER NOT NULL, " +
                    "`guid` TEXT NOT NULL, " +
                    "FOREIGN KEY(`card_id`) REFERENCES `card`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_anki_note_guid_guid` " +
                    "ON `anki_note_guid` (`guid`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_anki_note_guid_card_id` " +
                    "ON `anki_note_guid` (`card_id`)");
        }
    };

    public static final Migration MIGRATION_18_19 = new Migration(18, 19) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // add the FSRS-6 memory columns (0.0 = uninitialized/new-card
            // sentinel); the existing SM-2 columns keep their role
            database.execSQL("ALTER TABLE card_review_state ADD COLUMN `stability` REAL NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE card_review_state ADD COLUMN `difficulty` REAL NOT NULL DEFAULT 0");
        }
    };

    public static final Migration MIGRATION_19_20 = new Migration(19, 20) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // add the per-deck text-to-speech language (BCP-47 tag,
            // null = system default)
            database.execSQL("ALTER TABLE deck ADD COLUMN `ttsLanguage` TEXT");
        }
    };

    public static final Migration MIGRATION_20_21 = new Migration(20, 21) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // add the per-deck daily study limits (0 = unlimited, so every
            // pre-existing deck keeps its unlimited behavior) and rename the
            // mixed camelCase deck columns to snake_case, in one table
            // recreate. The v20 deck table has no limit columns yet, so the
            // INSERT seeds 0 literals for the new NOT NULL columns.
            // RENAME COLUMN needs SQLite 3.25 (API 30+), minSdk is 23, so
            // rebuilding the table covers both changes at once
            database.execSQL("CREATE TABLE IF NOT EXISTS `deck_new` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "`name` TEXT, " +
                    "`created_date_time` INTEGER, " +
                    "`updated_date_time` INTEGER, " +
                    "`tts_language` TEXT, " +
                    "`new_cards_per_day` INTEGER NOT NULL, " +
                    "`max_reviews_per_day` INTEGER NOT NULL)");
            database.execSQL("INSERT INTO `deck_new` " +
                    "(`id`, `name`, `created_date_time`, `updated_date_time`, " +
                    "`tts_language`, `new_cards_per_day`, `max_reviews_per_day`) " +
                    "SELECT `id`, `name`, `created_date_time`, `updated_date_time`, " +
                    "`ttsLanguage`, 0, 0 " +
                    "FROM `deck`");
            database.execSQL("DROP TABLE `deck`");
            database.execSQL("ALTER TABLE `deck_new` RENAME TO `deck`");
        }
    };
}
