package com.example.panelceviri.di

import com.example.panelceviri.extension.HostEnvironment
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import eu.kanade.tachiyomi.network.NetworkHelper
import javax.inject.Singleton
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
object ExtensionModule {

    @Provides
    @Singleton
    fun provideHostNetworkHelper(): NetworkHelper = HostEnvironment.networkHelper

    @Provides
    @Singleton
    fun provideHostJson(): Json = HostEnvironment.json
}
