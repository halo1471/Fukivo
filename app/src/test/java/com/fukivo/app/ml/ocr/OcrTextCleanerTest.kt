package com.fukivo.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrTextCleanerTest {

    @Test
    fun `kirpilmis onek tekrar satiri tekillestirilir`() {
        val raw = "WS Building, 15 Fl, Bongeuns\nWS Building, 15 Fl, Bongeunsa-"
        assertEquals("WS Building, 15 Fl, Bongeunsa-", OcrTextCleaner.clean(raw))
    }

    @Test
    fun `ardisik tekrarlanan coklu satir blogu tekillestirilir`() {
        val raw = listOf(
            "OH, YOU'RE HER NEW",
            "SISTER-IN-LAW!",
            "OH, YOU'RE HER NEW",
            "SISTER-IN-LAW!",
            "DEVAM",
        ).joinToString("\n")
        assertEquals(
            "OH, YOU'RE HER NEW\nSISTER-IN-LAW!\nDEVAM",
            OcrTextCleaner.clean(raw),
        )
    }

    @Test
    fun `satirlara yayilan tekrar onek tek satira iner`() {
        val raw = listOf(
            "çay çay çay çay çay",
            "çay çay çay çay",
            "çay çay çay çay çay",
            "çay çay çay çay",
        ).joinToString("\n")
        // Önek tekilleştirmesi satırları tek satıra indirir; kalan kısa koşu korunur.
        assertEquals("çay çay çay çay çay", OcrTextCleaner.clean(raw))
    }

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
    fun `karisik token homoglifleri onarilir saf sayilar korunur`() {
        assertEquals("IS", OcrTextCleaner.clean("I5"))
        assertEquals("SHE", OcrTextCleaner.clean("5HE"))
        assertEquals("TRAITOR", OcrTextCleaner.clean("TRAIT0R"))
        // Saf sayılara kör dönüşüm yok.
        assertEquals("YOU BE 60 SURE", OcrTextCleaner.clean("YOU BE 60 SURE"))
        assertEquals("60 years later", OcrTextCleaner.clean("60 years later"))
        // Koruma listesi aynen kalır.
        assertEquals("3D", OcrTextCleaner.clean("3D"))
        assertEquals("4K", OcrTextCleaner.clean("4K"))
        assertEquals("A1", OcrTextCleaner.clean("A1"))
        assertEquals("R2D2", OcrTextCleaner.clean("R2D2"))
        assertEquals("COVID19", OcrTextCleaner.clean("COVID19"))
        assertEquals("5TH", OcrTextCleaner.clean("5TH"))
        assertEquals("1ST", OcrTextCleaner.clean("1ST"))
    }

    @Test
    fun `rakam gurultusu suphesi dogru satirlari yakalar`() {
        val page10 = "BUTHOW.. HoW CAN\nYoU BE 60 SURE THAT\nTRAITOR I5 ME!?"
        assertEquals(true, OcrTextCleaner.hasSuspiciousDigitNoise(page10))
        assertEquals(true, OcrTextCleaner.hasSuspiciousDigitNoise("YOU BE 60 SURE"))
        assertEquals(false, OcrTextCleaner.hasSuspiciousDigitNoise("3D model"))
        assertEquals(false, OcrTextCleaner.hasSuspiciousDigitNoise("60 years later"))
        assertEquals(false, OcrTextCleaner.hasSuspiciousDigitNoise("COVID19 spread"))
        assertEquals(false, OcrTextCleaner.hasSuspiciousDigitNoise(null))
    }

    @Test
    fun `cumle basi artefaktlari temizlenir gercek 7 korunur`() {
        assertEquals("Hello world", OcrTextCleaner.clean("7 Hello world"))
        assertEquals("Hello world", OcrTextCleaner.clean("| Hello world"))
        assertEquals("Hello world", OcrTextCleaner.clean("/ Hello world"))
        assertEquals("7 days later", OcrTextCleaner.clean("7 days later"))
    }

    @Test
    fun `ardisik ayni satirlar tekillestirilir dilim kesisimi tekrarini kaldirir`() {
        assertEquals(
            "HAHA, YEAH.",
            OcrTextCleaner.clean("HAHA, YEAH.\nHAHA, YEAH."),
        )
        assertEquals(
            "Neyse...\nBaska satir",
            OcrTextCleaner.clean("Neyse...\nNeyse...\nBaska satir"),
        )
        // Aynı satır tekrarı ardışık değilse korunur (bilinçli tekrar).
        assertEquals(
            "Git!\nSimdi.\nGit!",
            OcrTextCleaner.clean("Git!\nSimdi.\nGit!"),
        )
    }

    @Test
    fun `uzun ayni token kosusu tekil tokene iner`() {
        assertEquals("cay,", OcrTextCleaner.clean("cay, cay, cay, cay, cay, cay, cay, cay"))
        // Kısa tekrarlar (kekeleme) korunur.
        assertEquals("hayir hayir", OcrTextCleaner.clean("hayir hayir"))
    }

    @Test
    fun `iletisim baskisi satirlari baskin baloncuk metninde elenir`() {
        val raw = "010-XXXX-XXXX\nswoo1022@wshotel.co.kr\nSHE IS THE CEO...!"
        assertEquals("SHE IS THE CEO...!", OcrTextCleaner.clean(raw))
        // Tek başına iletişim bilgisi korunur (baloncuk metni kalmazsa eleme yok).
        assertEquals(
            "swoo1022@wshotel.co.kr",
            OcrTextCleaner.clean("swoo1022@wshotel.co.kr"),
        )
    }

    @Test
    fun `filigran alan adi satiri baloncuk metninden elenir`() {
        assertEquals(
            "SHE IS THE CEO...!",
            OcrTextCleaner.clean("Athreascans.com\nSHE IS THE CEO...!"),
        )
        assertEquals("", OcrTextCleaner.clean("Athreascans.com"))
        assertEquals("", OcrTextCleaner.clean("www.example.net"))
        assertEquals(
            "Hey, go to my site!",
            OcrTextCleaner.clean("Hey, go to my site!"),
        )
    }

    @Test
    fun `bos ve null metin bos dondurur`() {
        assertEquals("", OcrTextCleaner.clean(null))
        assertEquals("", OcrTextCleaner.clean("   "))
    }
}
