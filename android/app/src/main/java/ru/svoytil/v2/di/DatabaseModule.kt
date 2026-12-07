package ru.svoytil.v2.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ru.svoytil.v2.data.local.db.AppDatabase
import ru.svoytil.v2.data.local.db.dao.CalendarDao
import ru.svoytil.v2.data.local.db.dao.ContactDao
import ru.svoytil.v2.data.local.db.dao.ContentDao
import ru.svoytil.v2.data.local.db.dao.ConversationDao
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.dao.SyncDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            // TODO (риск-оценка, 06 §11): опционально SQLCipher для шифрования всей БД в покое.
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideCalendarDao(db: AppDatabase): CalendarDao = db.calendarDao()

    @Provides
    fun provideContentDao(db: AppDatabase): ContentDao = db.contentDao()

    @Provides
    fun provideContactDao(db: AppDatabase): ContactDao = db.contactDao()

    @Provides
    fun provideConversationDao(db: AppDatabase): ConversationDao = db.conversationDao()

    @Provides
    fun provideMiscDao(db: AppDatabase): MiscDao = db.miscDao()

    @Provides
    fun provideSyncDao(db: AppDatabase): SyncDao = db.syncDao()
}
