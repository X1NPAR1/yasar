package com.x1npar1.yasar.data

import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.secure.SecureKeyStore
import com.x1npar1.yasar.data.settings.SettingsRepository
import com.x1npar1.yasar.data.settings.SettingsSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds abstract fun keyStore(impl: SecureKeyStore): KeyStore

    @Binds abstract fun settings(impl: SettingsRepository): SettingsSource
}
