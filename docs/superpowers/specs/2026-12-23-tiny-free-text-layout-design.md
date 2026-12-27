# Tiny Frame-Free FREE_TEXT Layout Design

## Intent

Make only too-small or overflowing, frame-free `FREE_TEXT` translations more readable. Leave `BUBBLE`, `SFX`, readable FREE_TEXT, cleaning, and source images unchanged.

## Goals

- First run existing `typesetter.layout` with original box.
- Retry once with a maximum 1.30x centered box only when `effectiveType == FREE_TEXT`, `!hasBubbleRegion`, and first result has `fontSizeSp < 9.5f * pageScale` or `isOverflow`.
- Accept retry only when size improves by more than 5% and no overflow remains.
- Clamp expanded box to crop/page bounds and keep at least 6 px from non-overlapping same-page neighbors.
- Keep expanded `innerBox` and `clipRect` in returned render data.
- Invalidate previous layout patches with `layout=v14`.

## Non-goals and anti-goals

- Never expand `BUBBLE` or `SFX` boxes.
- Never resize already-readable FREE_TEXT.
- Never move or rewrite source images, change Room schema, or add page/series exceptions.
- Do not alter existing behavior when expansion fails to improve fit.

## Approaches

1. **Conditional second layout pass (chosen):** Run original layout, then retry eligible FREE_TEXT with bounded expanded geometry. This preserves normal output and lets acceptance depend on actual font-size/overflow improvement.
2. **Always enlarge small FREE_TEXT input:** Rejected because already-readable text could change and layout might shrink BUBBLE/SFX by mistake.
3. **Crop-only boundaries:** Rejected as primary neighbor handling because existing `DetectedBubbleDao.getByPage()` supplies same-page boxes. Crop/page clamping remains fallback when DAO read fails.

## Design

Add pure JVM-testable `expandTinyFreeTextBox(box, cropRect, pageWidth, pageHeight, neighborBoxes, scaleFactor = 1.30f)`. It expands around the original center, clamps to the intersection of crop and page bounds, ignores the source box and pre-existing overlaps, and stops expansion at least 6 px before each non-overlapping neighbor.

`RenderPatchGenerator` obtains same-page bubble boxes with `DetectedBubbleDao.getByPage()`. A shared retry helper receives the normal `TypesetResult` and `TypesetInput`. It performs no second layout for other types or readable results. If retry is justified, it runs exactly once and accepts only `new.fontSizeSp > old.fontSizeSp * 1.05f && !new.isOverflow`.

Use this path in both `generateInternal()` and `tryDiskPatch()`. When retry is accepted, return its `TypesetResult` and update the in-memory/persisted patch geometry and size so `innerBox` and overlay `clipRect` agree. Preserve manual font choices; cached automatic size must not block the retry from finding a larger fit.

## Constraints and verification

- Work on `ui/modern-m3`, one main agent, sequentially.
- No writes to `C:`; no Room schema changes.
- Full suite: `./gradlew testDebugUnitTest` and `./gradlew :app:assembleDebug`.
- Install using `adb install -r`; do not uninstall or clear application data.
- Add tests for BUBBLE unchanged, readable FREE_TEXT unchanged, bounded neighbor-safe expansion, and the 169x67 text case.
