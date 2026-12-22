# Tiny FREE_TEXT Expansion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Improve only tiny or overflowing frame-free FREE_TEXT layout without changing BUBBLE, SFX, or already-readable FREE_TEXT output.

**Architecture:** Run normal typesetting first, then make one bounded expansion retry only for eligible FREE_TEXT. Use same-page detections from `DetectedBubbleDao`; preserve selected geometry through `innerBox`, `clipRect`, and disk-cache rows.

**Tech Stack:** Kotlin, Room DAO, existing typesetter, Gradle unit tests.

**Spec:** `docs/superpowers/specs/2026-12-23-tiny-free-text-layout-design.md` and user request dated 2026-12-23.

## Global Constraints

- Work on `ui/modern-m3`, one main agent, sequentially.
- Never expand `BUBBLE` or `SFX`.
- Do not touch readable FREE_TEXT (`fontSizeSp >= 9.5f * pageScale`) unless overflowing.
- Expand by at most `scaleFactor = 1.30f`; leave at least 6 px before non-overlapping same-page neighbors.
- Clamp to `cropRect` and `[0..pageWidth, 0..pageHeight]`.
- Do not change Room schema or source images. Do not write to `C:`.
- Bump cache layout stamp to `layout=v14`.
- Run `./gradlew testDebugUnitTest`, `./gradlew :app:assembleDebug`, and `git diff --check`.
- Commit feature files only; install with `adb install -r` without clearing app data.

## Review Focus

- Page/crop-edge boxes remain bounded.
- Pre-existing overlaps do not move or shrink original box.
- Nearby neighbors keep 6 px clearance.
- Readable FREE_TEXT, BUBBLE, and SFX do not get a second layout pass.
- Rejected or overflowing retry preserves original typeset, `innerBox`, and `clipRect`.

---

### Task 1: Pure safe box expansion

**Files:** Modify `app/src/main/java/com/example/panelceviri/data/render/RenderPatchGenerator.kt`; create `app/src/test/java/com/example/panelceviri/data/render/RenderPatchGeneratorLayoutTest.kt`.

**Interface:** `internal fun expandTinyFreeTextBox(box: BubbleBox, cropRect: BubbleBox, pageWidth: Int, pageHeight: Int, neighborBoxes: List<BubbleBox>, scaleFactor: Float = 1.30f): BubbleBox`.

- [x] Test centered <=30% expansion, crop/page clamps, 6 px neighbor gap, and ignored self/intersecting neighbors.
- [x] Run new tests; confirm failures.
- [x] Implement pure helper in `RenderPatchGenerator.kt`.
- [x] Run helper tests; expect pass.

### Task 2: Guarded retry in generation and disk paths

**Files:** Modify `RenderPatchGenerator.kt`; `RenderPatchGeneratorDiskTest.kt`; create or extend tests in `RenderPatchGeneratorLayoutTest.kt` and `TypesetLayoutEngineTest.kt`.

**Interface:** Shared suspend helper consumes original `TypesetInput`, normal `TypesetResult`, bubble, crop/page bounds, neighbors, and auto-grow permission. It retries once only for `effectiveType == FREE_TEXT && !hasBubbleRegion && (fontSizeSp < 9.5f * pageScale || isOverflow)`. Accept only `new.fontSizeSp > old.fontSizeSp * 1.05f && !new.isOverflow`.

- [x] Test BUBBLE/SFX and readable FREE_TEXT retain first result with no second layout call.
- [x] Test 169x67 text gains readable size, no overflow, and no neighbor collision; rejected retry keeps original result.
- [x] Add `DetectedBubbleDao` to generator; query `getByPage`, exclude self and current overlaps, and fall back to empty neighbor list on non-cancellation query failure.
- [x] Call shared retry after normal layout in `generateInternal()` and `tryDiskPatch()` only; preserve expanded `innerBox` and `clipRect`, and persist changed disk patch geometry/size.
- [x] Keep user-manual font fixed; allow cached automatic size to grow on retry.
- [x] Run targeted generator/typeset tests; expect pass.

### Task 3: Cache invalidation, full verification, install

**Files:** Modify `RenderPatchCacheManager.kt`; test `RenderPatchCacheManagerTest.kt`.

- [x] Assert previous `layout=v13` default hash differs from current default hash.
- [x] Bump only layout stamp to `layout=v14`.
- [x] Run targeted cache test; expect pass.
- [x] Run full unit suite, debug assemble, and diff check; expect zero test failures and successful build.
- [x] Commit only feature files in one commit.
- [x] Install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`; confirm `Success`.
