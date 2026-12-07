package ru.svoytil.v2.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ru.svoytil.v2.data.repository.AuthRepositoryImpl
import ru.svoytil.v2.data.repository.CalendarRepositoryImpl
import ru.svoytil.v2.data.repository.ContactRepositoryImpl
import ru.svoytil.v2.data.repository.ContentRepositoryImpl
import ru.svoytil.v2.data.repository.ConversationRepositoryImpl
import ru.svoytil.v2.data.repository.FileRepositoryImpl
import ru.svoytil.v2.data.repository.FeatureRepositoryImpl
import ru.svoytil.v2.data.repository.MemoryRepositoryImpl
import ru.svoytil.v2.data.repository.SecretRepositoryImpl
import ru.svoytil.v2.data.repository.SettingsRepositoryImpl
import ru.svoytil.v2.data.repository.SyncRepositoryImpl
import ru.svoytil.v2.data.repository.UpdateRepositoryImpl
import ru.svoytil.v2.domain.repository.AuthRepository
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.domain.repository.ConversationRepository
import ru.svoytil.v2.domain.repository.FileRepository
import ru.svoytil.v2.domain.repository.FeatureRepository
import ru.svoytil.v2.domain.repository.MemoryRepository
import ru.svoytil.v2.domain.repository.SecretRepository
import ru.svoytil.v2.domain.repository.SettingsRepository
import ru.svoytil.v2.domain.repository.SyncRepository
import ru.svoytil.v2.domain.repository.UpdateRepository
import javax.inject.Singleton

/** Инверсия зависимостей: порты домена ← реализации data-слоя. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindContactRepository(impl: ContactRepositoryImpl): ContactRepository

    @Binds
    @Singleton
    abstract fun bindCalendarRepository(impl: CalendarRepositoryImpl): CalendarRepository

    @Binds
    @Singleton
    abstract fun bindContentRepository(impl: ContentRepositoryImpl): ContentRepository

    @Binds
    @Singleton
    abstract fun bindSecretRepository(impl: SecretRepositoryImpl): SecretRepository

    @Binds
    @Singleton
    abstract fun bindFileRepository(impl: FileRepositoryImpl): FileRepository

    @Binds
    @Singleton
    abstract fun bindConversationRepository(impl: ConversationRepositoryImpl): ConversationRepository

    @Binds
    @Singleton
    abstract fun bindMemoryRepository(impl: MemoryRepositoryImpl): MemoryRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindUpdateRepository(impl: UpdateRepositoryImpl): UpdateRepository

    @Binds
    @Singleton
    abstract fun bindSyncRepository(impl: SyncRepositoryImpl): SyncRepository

    @Binds
    @Singleton
    abstract fun bindFeatureRepository(impl: FeatureRepositoryImpl): FeatureRepository
}
