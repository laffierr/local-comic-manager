package com.example.comiclibrary.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.comiclibrary.data.local.AppDatabase
import com.example.comiclibrary.data.local.dao.ComicDao
import com.example.comiclibrary.data.local.dao.LocalComicDao
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.data.local.dao.TagDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(context, AppDatabase::class.java, "comic_library.db")
            .addMigrations(object : Migration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE subfolders ADD COLUMN rating INTEGER")
                    db.execSQL("ALTER TABLE subfolders ADD COLUMN manuallyAssigned INTEGER NOT NULL DEFAULT 0")
                }
            })
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideComicDao(db: AppDatabase): ComicDao = db.comicDao()
    @Provides
    fun provideLocalComicDao(db: AppDatabase): LocalComicDao = db.localComicDao()
    @Provides
    fun provideSubfolderDao(db: AppDatabase): SubfolderDao = db.subfolderDao()
    @Provides
    fun provideTagDao(db: AppDatabase): TagDao = db.tagDao()
}
