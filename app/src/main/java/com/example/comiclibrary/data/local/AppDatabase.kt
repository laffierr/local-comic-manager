package com.example.comiclibrary.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.comiclibrary.data.local.dao.ComicDao
import com.example.comiclibrary.data.local.dao.LocalComicDao
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.data.local.dao.TagDao
import com.example.comiclibrary.data.local.entity.ComicEntity
import com.example.comiclibrary.data.local.entity.ComicTagCrossRef
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.LocalComicTagCrossRef
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import com.example.comiclibrary.data.local.entity.TagEntity

@Database(
    entities = [
        ComicEntity::class,
        LocalComicEntity::class,
        SubfolderEntity::class,
        TagEntity::class,
        ComicTagCrossRef::class,
        LocalComicTagCrossRef::class,
        SubfolderTagCrossRef::class
    ],
    version = 8,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun comicDao(): ComicDao
    abstract fun localComicDao(): LocalComicDao
    abstract fun subfolderDao(): SubfolderDao
    abstract fun tagDao(): TagDao
}
