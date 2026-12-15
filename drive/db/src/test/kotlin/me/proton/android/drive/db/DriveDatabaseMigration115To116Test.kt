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

package me.proton.android.drive.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DriveDatabaseMigration115To116Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DriveDatabase::class.java,
    )

    @Test
    fun migratesSuccessfulCheckpointsWithoutTreatingFailuresAsSuccesses() {
        helper.createDatabase(NAME, 115).use { db ->
            db.execSQL("INSERT INTO AccountEntity (userId, state) VALUES ('user', 'Ready')")
            db.execSQL(
                """
                INSERT INTO ShareEntity (
                    id, user_id, volume_id, volume_type, flags, link_id, locked, key, passphrase,
                    passphrase_signature, type, creator_email
                ) VALUES ('share', 'user', 'volume', 1, 0, 'partial', 0, '', '', '', 1, '')
                """.trimIndent()
            )
            for (folder in listOf("partial", "failed")) {
                db.execSQL(
                    """
                    INSERT INTO LinkEntity (
                        id, share_id, user_id, type, name, hash, state, size, mime_type, attributes,
                        permissions, node_key, node_passphrase, node_passphrase_signature, signature_address,
                        creation_time, last_modified, is_shared, number_of_accesses
                    ) VALUES (?, 'share', 'user', 1, '', '', 0, 0, '', 0, 0, '', '', '', '', 0, 0, 0, 0)
                    """.trimIndent(),
                    arrayOf(folder),
                )
            }
            db.execSQL(
                """
                INSERT INTO SearchCrawlFolderEntity (
                    user_id, share_id, folder_id, next_page, attempts, next_attempt_at, updated_at
                ) VALUES ('user', 'share', 'partial', 1, 0, 0, 50), ('user', 'share', 'failed', 1, 1, 120, 60)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(NAME, 116, true, DriveDatabaseMigrations.MIGRATION_115_116).use { db ->
            db.query(
                "SELECT folder_id, last_successful_update FROM SearchCrawlFolderEntity ORDER BY folder_id"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("failed", cursor.getString(0))
                assertTrue(cursor.isNull(1))
                assertTrue(cursor.moveToNext())
                assertEquals("partial", cursor.getString(0))
                assertEquals(50L, cursor.getLong(1))
            }
        }
    }

    private companion object {
        const val NAME = "migration-test"
    }
}
