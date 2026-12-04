package com.example.panelceviri.domain.model

/**
 * Kütüphanedeki bir klasör. [parentId] null ise klasör kök seviyededir.
 */
data class Folder(
    val id: Long,
    val parentId: Long?,
    val name: String,
    val createdAt: Long,
)
