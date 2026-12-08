package com.example.comiclibrary.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 仅执行有历史 schema 可验证的迁移；未知版本拒绝升级，避免清空用户记录。 */
object DatabaseMigrations {
    // v2 的原合集及关联表保留为历史数据，新增的本地目录记录不删除旧关系。
    val ALL: Array<Migration> = arrayOf(
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `local_comics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)""")
                db.execSQL("""CREATE UNIQUE INDEX IF NOT EXISTS `index_local_comics_name` ON `local_comics` (`name`)""")
                db.execSQL("""INSERT INTO local_comics (id, name, description, folderUri, createdAtMillis) SELECT id, name, description, '', createdAtMillis FROM collections""")
            }
        },
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `subfolders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localComicId` INTEGER NOT NULL, `name` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `coverUri` TEXT, `pageCount` INTEGER NOT NULL, FOREIGN KEY(`localComicId`) REFERENCES `local_comics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_subfolders_localComicId` ON `subfolders` (`localComicId`)""")
            }
        },
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""ALTER TABLE local_comics ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'MANUAL'""")
            }
        },
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `local_comic_tag_cross_ref` (`localComicId` INTEGER NOT NULL, `tagId` INTEGER NOT NULL, PRIMARY KEY(`localComicId`, `tagId`), FOREIGN KEY(`localComicId`) REFERENCES `local_comics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_local_comic_tag_cross_ref_localComicId` ON `local_comic_tag_cross_ref` (`localComicId`)""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_local_comic_tag_cross_ref_tagId` ON `local_comic_tag_cross_ref` (`tagId`)""")
            }
        },
        object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `subfolder_tag_cross_ref` (`folderUri` TEXT NOT NULL, `tagId` INTEGER NOT NULL, PRIMARY KEY(`folderUri`, `tagId`), FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_subfolder_tag_cross_ref_folderUri` ON `subfolder_tag_cross_ref` (`folderUri`)""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_subfolder_tag_cross_ref_tagId` ON `subfolder_tag_cross_ref` (`tagId`)""")
            }
        },
        object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""ALTER TABLE subfolders ADD COLUMN rating INTEGER""")
                db.execSQL("""ALTER TABLE subfolders ADD COLUMN manuallyAssigned INTEGER NOT NULL DEFAULT 0""")
            }
        }
    )
}
