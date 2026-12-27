package com.fukivo.app.di

import javax.inject.Qualifier

/** Ceviri istekleri icin ayri OkHttp istemcisi (cleartext denetimi ve log kapali). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationHttpClient
