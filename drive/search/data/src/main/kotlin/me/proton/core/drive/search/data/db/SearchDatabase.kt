/*
 * Copyright (c) 2026 Proton AG.
 * This file is part of Proton Core.
 *
 * Proton Core is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Proton Core is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Proton Core.  If not, see <https://www.gnu.org/licenses/>.
 */

package me.proton.core.drive.search.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import me.proton.core.data.room.db.Database
import me.proton.core.data.room.db.migration.DatabaseMigration
import me.proton.core.drive.search.data.db.dao.SearchCrawlFolderDao
import me.proton.core.drive.search.data.db.dao.SearchDownloadedLinkDao
import me.proton.core.drive.search.data.db.dao.SearchEmbeddingDao
import me.proton.core.drive.search.data.db.dao.SearchIndexEntryDao
import me.proton.core.drive.search.data.db.dao.SearchKeyDao

interface SearchDatabase : Database {
    val searchDownloadedLinkDao: SearchDownloadedLinkDao
    val searchIndexEntryDao: SearchIndexEntryDao
    val searchCrawlFolderDao: SearchCrawlFolderDao
    val searchKeyDao: SearchKeyDao
    val searchEmbeddingDao: SearchEmbeddingDao

    companion object {
        val MIGRATION_0 = object : DatabaseMigration {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchDownloadedLinkEntity` (
                    `user_id` TEXT NOT NULL,
                    `share_id` TEXT NOT NULL,
                    `link_id` TEXT NOT NULL,

                    PRIMARY KEY(`user_id`, `share_id`, `link_id`),
                    FOREIGN KEY(`user_id`, `share_id`, `link_id`) REFERENCES `LinkEntity`(`user_id`, `share_id`, `id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_SearchDownloadedLinkEntity_user_id` ON `SearchDownloadedLinkEntity` (`user_id`)
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchIndexEntryEntity` (
                    `user_id` TEXT NOT NULL,
                    `share_id` TEXT NOT NULL,
                    `link_id` TEXT NOT NULL,
                    `fingerprint` TEXT NOT NULL,
                    `name_blob` BLOB,
                    `attempts` INTEGER NOT NULL,

                    PRIMARY KEY(`user_id`, `share_id`, `link_id`),
                    FOREIGN KEY(`user_id`, `share_id`, `link_id`) REFERENCES `LinkEntity`(`user_id`, `share_id`, `id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_SearchIndexEntryEntity_user_id` ON `SearchIndexEntryEntity` (`user_id`)
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchCrawlFolderEntity` (
                    `user_id` TEXT NOT NULL,
                    `share_id` TEXT NOT NULL,
                    `folder_id` TEXT NOT NULL,
                    `next_page` INTEGER NOT NULL,
                    `listed_at` INTEGER,
                    `attempts` INTEGER NOT NULL,
                    `next_attempt_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,

                    PRIMARY KEY(`user_id`, `share_id`, `folder_id`),
                    FOREIGN KEY(`user_id`, `share_id`, `folder_id`) REFERENCES `LinkEntity`(`user_id`, `share_id`, `id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_SearchCrawlFolderEntity_user_id` ON `SearchCrawlFolderEntity` (`user_id`)
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchKeyEntity` (
                    `user_id` TEXT NOT NULL,
                    `wrapped_key` BLOB NOT NULL,
                    `iv` BLOB NOT NULL,

                    PRIMARY KEY(`user_id`),
                    FOREIGN KEY(`user_id`) REFERENCES `AccountEntity`(`userId`)
                    ON UPDATE NO ACTION ON DELETE CASCADE )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_1 = object : DatabaseMigration {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchEmbeddingEntity` (
                    `user_id` TEXT NOT NULL,
                    `share_id` TEXT NOT NULL,
                    `link_id` TEXT NOT NULL,
                    `fingerprint` TEXT NOT NULL,
                    `vector_blob` BLOB NOT NULL,

                    PRIMARY KEY(`user_id`, `share_id`, `link_id`),
                    FOREIGN KEY(`user_id`, `share_id`, `link_id`) REFERENCES `LinkEntity`(`user_id`, `share_id`, `id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_SearchEmbeddingEntity_user_id` ON `SearchEmbeddingEntity` (`user_id`)
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2 = object : DatabaseMigration {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE SearchCrawlFolderEntity ADD COLUMN last_successful_update INTEGER")
                // A failed checkpoint only has the failure time in the old schema.
                database.execSQL(
                    """
                    UPDATE SearchCrawlFolderEntity
                    SET last_successful_update = updated_at
                    WHERE attempts = 0
                    """.trimIndent()
                )
            }
        }
    }
}
