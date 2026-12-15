package com.example.panelceviri.ml.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aşama 13.1+13.2 / Baş Mimar şartı 2: Rec deneme çıkarımı sınıf sayısı
 * sözlük girişi + 2 (blank + boşluk) olmalı (PP-OCRv6: 18.708 + 2 = 18.710).
 * Tutmayan model Paddle modlarını açmaz; açık hata üretir.
 */
class PaddleRecVerificationTest {

    @Test
    fun `beklenen sinif sayisi sozluk arti ikidir`() {
        assertEquals(18_710, PaddleRecVerification.expectedClassCount(18_708))
        assertEquals(5, PaddleRecVerification.expectedClassCount(3))
    }

    @Test
    fun `resmi rec cikti sekli dogrulanir`() {
        val shape = listOf(1, 40, 18_710)
        val result = PaddleRecVerification.evaluate(shape, 18_708)
        assertTrue(result.isSuccess)
        assertEquals(18_710, result.getOrNull())
    }

    @Test
    fun `sinif sayisi uyusmazsa acik hata`() {
        val result = PaddleRecVerification.evaluate(listOf(1, 40, 6_625), 18_708)
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()!!.message.orEmpty()
        assertTrue(message.contains("6625"))
        assertTrue(message.contains("18710"))
        assertTrue(message.contains("aynı kaynaktan"))
    }

    @Test
    fun `cikti sekli okunamazsa hata`() {
        assertTrue(PaddleRecVerification.evaluate(emptyList(), 18_708).isFailure)
        assertTrue(PaddleRecVerification.evaluate(listOf(1, 40), 18_708).isFailure)
        assertTrue(PaddleRecVerification.evaluate(listOf(1, 40, 0), 18_708).isFailure)
    }

    @Test
    fun `farkli sozluk boyutuyla da tutarli`() {
        assertTrue(
            PaddleRecVerification.evaluate(listOf(1, 10, 6_625), 6_623).isSuccess,
        )
        assertTrue(
            PaddleRecVerification.evaluate(listOf(1, 10, 6_624), 6_623).isFailure,
        )
    }

    @Test
    fun `runtime sekli bos metadata yi gecer`() {
        // LDPlayer kanıtı: metadata şekli [] döndü; runtime [1,4,18710] doğru.
        val chosen = PaddleRecVerification.chooseShape(
            runtimeShape = listOf(1, 4, 18_710),
            metadataShape = emptyList(),
        )
        assertEquals(listOf(1, 4, 18_710), chosen)
        assertTrue(PaddleRecVerification.evaluate(chosen, 18_708).isSuccess)
    }

    @Test
    fun `runtime bos ise metadata ya dusulur`() {
        val chosen = PaddleRecVerification.chooseShape(
            runtimeShape = emptyList(),
            metadataShape = listOf(-1, -1, 18_710),
        )
        assertEquals(18_710, chosen[2])
        // Dinamik batch boyutu evaluate'ı etkilemez; sınıf boyutu son elemandır.
        assertTrue(PaddleRecVerification.evaluate(chosen, 18_708).isSuccess)
    }

    @Test
    fun `iki sekil de bos ise bos doner ve hata uretir`() {
        val chosen = PaddleRecVerification.chooseShape(emptyList(), emptyList())
        assertTrue(chosen.isEmpty())
        assertTrue(PaddleRecVerification.evaluate(chosen, 18_708).isFailure)
    }
}
