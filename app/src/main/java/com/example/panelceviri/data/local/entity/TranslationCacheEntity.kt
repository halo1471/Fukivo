package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Sayfa bazlı çeviri önbelleği (Room v10).
 *
 * [cacheKey] = SHA-256(sayfa hash'i + hedef dil + motor/model anahtarı + sürüm
 * damgası). Aynı sayfa aynı motor/model ile ikinci kez çevrilmek istendiğinde
 * motora hiç çağrı yapılmaz; [translatedJson] baloncuk kimliği -> çeviri
 * eşlemesini taşır. Kaynak sayfa görseli bu tabloya asla yazılmaz.
 */
@Entity(
    tableName = "translation_cache",
    indices = [Index("pageHash")],
)
data class TranslationCacheEntity(
    @PrimaryKey
    val cacheKey: String,
    val pageHash: String,
    val targetLang: String,
    val modelKey: String,
    val translatedJson: String,
    val createdAt: Long,
    val updatedAt: Long,
)
