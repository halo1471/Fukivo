package com.example.panelceviri.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.CleanMethod
import com.example.panelceviri.domain.render.RenderPatch

/**
 * Render yaması (alpha WebP) kaydı, Room v9. Yama dosyası `cacheDir/render_patches`
 * altındadır; orijinal sayfa görseli bu kayıtla asla değiştirilmez.
 * `patchKey`: `bubble:<id>` veya `stitch:<groupId>:<pageIndex>`.
 */
@Entity(
    tableName = "render_patches",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("chapterId"),
        Index("pagePath"),
    ],
)
data class RenderPatchEntity(
    @PrimaryKey
    val patchKey: String,
    val chapterId: Long?,
    val pagePath: String,
    val pageIndex: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val innerLeft: Int,
    val innerTop: Int,
    val innerRight: Int,
    val innerBottom: Int,
    val patchFilePath: String,
    val inputHash: String,
    val fontSizeSp: Float,
    val isOverflow: Boolean,
    val cleanMethod: String,
    val updatedAt: Long,
) {
    fun toDomain(): RenderPatch = RenderPatch(
        patchKey = patchKey,
        chapterId = chapterId,
        pagePath = pagePath,
        pageIndex = pageIndex,
        box = BubbleBox(left, top, right, bottom),
        innerBox = BubbleBox(innerLeft, innerTop, innerRight, innerBottom),
        patchFilePath = patchFilePath,
        inputHash = inputHash,
        fontSizeSp = fontSizeSp,
        isOverflow = isOverflow,
        cleanMethod = CleanMethod.fromStorage(cleanMethod),
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(patch: RenderPatch): RenderPatchEntity = RenderPatchEntity(
            patchKey = patch.patchKey,
            chapterId = patch.chapterId,
            pagePath = patch.pagePath,
            pageIndex = patch.pageIndex,
            left = patch.box.left,
            top = patch.box.top,
            right = patch.box.right,
            bottom = patch.box.bottom,
            innerLeft = patch.innerBox.left,
            innerTop = patch.innerBox.top,
            innerRight = patch.innerBox.right,
            innerBottom = patch.innerBox.bottom,
            patchFilePath = patch.patchFilePath,
            inputHash = patch.inputHash,
            fontSizeSp = patch.fontSizeSp,
            isOverflow = patch.isOverflow,
            cleanMethod = patch.cleanMethod.name,
            updatedAt = patch.updatedAt,
        )
    }
}
