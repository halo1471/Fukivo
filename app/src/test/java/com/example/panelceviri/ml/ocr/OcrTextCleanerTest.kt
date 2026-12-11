package com.example.panelceviri.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrTextCleanerTest {

    @Test
    fun `TS varyantlari IT'S olur`() {
        assertEquals("IT'S late", OcrTextCleaner.clean("/TS late"))
        assertEquals("IT'S late", OcrTextCleaner.clean("|TS late"))
        assertEquals("IT'S late", OcrTextCleaner.clean("/T'S late"))
        assertEquals("it's late", OcrTextCleaner.clean("/ts late"))
    }

    @Test
    fun `gercek harf rakam bilesimleri korunur ve ayrik tokenlar birlesir`() {
        assertEquals("3D model", OcrTextCleaner.clean("3D model"))
        assertEquals("3D model", OcrTextCleaner.clean("3 D model"))
        assertEquals("4K screen", OcrTextCleaner.clean("4 K screen"))
        assertEquals("A1 model", OcrTextCleaner.clean("A 1 model"))
        assertEquals("R2D2 arrived", OcrTextCleaner.clean("R 2 D 2 arrived"))
        assertEquals("COVID19 spread", OcrTextCleaner.clean("COVID 19 spread"))
        assertEquals("COVID19 spread", OcrTextCleaner.clean("COVID19 spread"))
        assertEquals("5TH floor", OcrTextCleaner.clean("5 TH floor"))
        assertEquals("1ST prize", OcrTextCleaner.clean("1 ST prize"))
    }

    @Test
    fun `cumle basi artefaktlari temizlenir gercek 7 korunur`() {
        assertEquals("Hello world", OcrTextCleaner.clean("7 Hello world"))
        assertEquals("Hello world", OcrTextCleaner.clean("| Hello world"))
        assertEquals("Hello world", OcrTextCleaner.clean("/ Hello world"))
        assertEquals("7 days later", OcrTextCleaner.clean("7 days later"))
    }

    @Test
    fun `bos ve null metin bos dondurur`() {
        assertEquals("", OcrTextCleaner.clean(null))
        assertEquals("", OcrTextCleaner.clean("   "))
    }
}
