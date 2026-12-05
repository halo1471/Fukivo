package com.example.panelceviri.domain.model

/** Bir bölümdeki tek bir sayfa. [index] Page tablosundaki 1 tabanlı sıradır. */
data class Page(
    val id: Long,
    val chapterId: Long,
    val index: Int,
    val originalPath: String,
    val width: Int,
    val height: Int,
)
