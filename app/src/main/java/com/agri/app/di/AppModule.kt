package com.agri.app.di

import android.content.Context
import androidx.room.Room
import com.agri.app.core.KeyVault
import com.agri.app.data.AgriDao
import com.agri.app.data.AgriDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context, vault: KeyVault): AgriDatabase {
        System.loadLibrary("sqlcipher")
        val factory = SupportOpenHelperFactory(vault.getOrCreateDbPassphrase())
        return Room.databaseBuilder(context, AgriDatabase::class.java, "agri.db")
            .openHelperFactory(factory)
            .build()
    }

    @Provides
    @Singleton
    fun provideDao(db: AgriDatabase): AgriDao = db.dao()
}
