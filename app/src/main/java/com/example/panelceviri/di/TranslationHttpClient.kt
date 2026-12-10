package com.example.panelceviri.di

import javax.inject.Qualifier

/** Ceviri istekleri icin ayri OkHttp istemcisi (cleartext denetimi ve log kapali). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationHttpClient
