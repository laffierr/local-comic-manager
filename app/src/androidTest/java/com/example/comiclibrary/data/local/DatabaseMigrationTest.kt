package com.example.comiclibrary.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun everyRecordedSchemaUpgradesWithoutLosingUserRecords() = runBlocking {
        for (version in 2..8) {
            val name = "migration-test-$version.db"
            val file = context.getDatabasePath(name)
            file.parentFile!!.mkdirs()
            context.deleteDatabase(name)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                createSchema(db, version)
                seedRecords(db, version)
                db.version = version
            }
            val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*DatabaseMigrations.ALL).build()
            try {
                // 打开真实 Room 数据库，也会验证字段、索引和外键是否匹配最新版。
                migrated.openHelper.writableDatabase
                assertEquals("保留标签", migrated.tagDao().observeAllTags().first().single().name)
                val author = migrated.localComicDao().observeById(10).first()!!
                assertEquals("作者", author.name)
                assertEquals("原始描述", author.description)
                if (version >= 4) {
                    val comic = migrated.subfolderDao().findByUri("comic")!!
                    assertEquals(20L, comic.id)
                    assertEquals(42, comic.pageCount)
                    assertEquals(if (version == 8) 9 else null, comic.rating)
                }
                if (version >= 7) {
                    assertEquals(1, migrated.tagDao().observeTagsForSubfolder("comic").first().size)
                }
                migrated.openHelper.writableDatabase.query("SELECT title FROM comics WHERE id = 1").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("旧漫画", it.getString(0))
                }
                if (version == 2) {
                    migrated.openHelper.writableDatabase.query("SELECT COUNT(*) FROM comic_collection_cross_ref").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(1, it.getInt(0))
                    }
                }
            } finally {
                migrated.close()
                context.deleteDatabase(name)
            }
        }
    }

    @Test
    fun unknownVersionFailsWithoutErasingTheDatabase() {
        val name = "migration-unsupported-test.db"
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE valuable_records (value TEXT)")
            it.execSQL("INSERT INTO valuable_records VALUES ('keep')")
            it.version = 1
        }
        val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*DatabaseMigrations.ALL).build()
        try {
            try {
                room.openHelper.writableDatabase
                fail("未知版本不允许破坏性升级")
            } catch (expected: IllegalStateException) {
                assertTrue(expected.message.orEmpty().contains("Migration"))
            }
        } finally {
            room.close()
        }
        try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT value FROM valuable_records", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("keep", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun createSchema(db: SQLiteDatabase, version: Int) {
        val asset = "com.example.comiclibrary.data.local.AppDatabase/$version.json"
        val schema = instrumentation.context.assets.open(asset).bufferedReader().use { JSONObject(it.readText()) }
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.getJSONArray("indices")
            for (item in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(item).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
    }

    private fun seedRecords(db: SQLiteDatabase, version: Int) {
        db.execSQL("INSERT INTO tags (id, name) VALUES (1, '保留标签')")
        db.execSQL("INSERT INTO comics VALUES (1, '旧漫画', 'old-comic', NULL, 10, 1, NULL, 0)")
        db.execSQL("INSERT INTO comic_tag_cross_ref VALUES (1, 1)")
        if (version == 2) {
            db.execSQL("INSERT INTO collections VALUES (10, '作者', '原始描述', 1)")
            db.execSQL("INSERT INTO comic_collection_cross_ref VALUES (1, 10)")
            return
        }
        if (version < 5) db.execSQL("INSERT INTO local_comics VALUES (10, '作者', '原始描述', 'author', 1)")
        else db.execSQL("INSERT INTO local_comics VALUES (10, '作者', '原始描述', 'author', 'COLLECTION', 1)")
        if (version >= 4) {
            db.execSQL("INSERT INTO subfolders (id, localComicId, name, folderUri, coverUri, pageCount) VALUES (20, 10, '漫画', 'comic', NULL, 42)")
        }
        if (version >= 6) db.execSQL("INSERT INTO local_comic_tag_cross_ref VALUES (10, 1)")
        if (version >= 7) db.execSQL("INSERT INTO subfolder_tag_cross_ref VALUES ('comic', 1)")
        if (version == 8) db.execSQL("UPDATE subfolders SET rating = 9, manuallyAssigned = 1")
    }
}
