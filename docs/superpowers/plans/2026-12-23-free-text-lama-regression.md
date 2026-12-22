# FREE_TEXT LaMa Mask Regression Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Preserve full-box FREE_TEXT cleanup, route white-outlined free text to LaMa, invalidate old render patches, and verify with regression tests.

**Architecture:** Keep mask generation global and testable through pure helpers. Do not let halo absorption remove any bit from a full-box FREE_TEXT mask. Detect bright neutral outlines adjacent to the existing text mask and include that signal in FREE_TEXT LaMa eligibility.

**Tech Stack:** Kotlin, Android project unit tests, Gradle, adb.

**Spec:** User-provided task in conversation dated 2026-12-23.

## Global Constraints

- Work on `ui/modern-m3`, sequentially, with one main agent.
- Do not write to `C:`; do not change Room schema.
- Keep both fixes global; no page-, series-, or phrase-specific rules.
- Preserve original page images; write only separate render overlays.
- Run `./gradlew testDebugUnitTest`, `./gradlew :app:assembleDebug`, and `git diff --check`.
- Install using `adb install -r`; never uninstall or clear application data.
- Do not commit existing unrelated `AGENTS.md`, `.diagnostic_work/`, or `docs/durum-ozeti.md` changes.

## Review Focus

- Full-box FREE_TEXT masks: a later mask step must never clear their pixels. Test has `hasBubbleRegion=true` and a wall overlapping the box.
- White-outlined text on bright flat backgrounds: neutral white pixels must trigger FREE_TEXT LaMa eligibility only when they neighbor text-mask pixels. Test positive outline and negative distant white pixels.
- Existing non-free-text halo expansion: retain wall protection and the existing artwork/method gate.
- Cache invalidation: assert `VERSION_STAMP` contains `clean=v31`.
- Live-device evidence: current database contains no detected bubble or render-patch rows; do not report unavailable method/hash/box values as observed.

---

### Task 1: Protect full-box FREE_TEXT masks from halo post-processing

**Files:**
- Modify: `app/src/main/java/com/example/panelceviri/ml/render/OpenCvInpainter.kt`
- Test: `app/src/test/java/com/example/panelceviri/ml/render/OpenCvInpainterTest.kt`

**Interfaces:**
- Consumes: `shouldMaskFullFreeTextBox(...)`, `freeForm`, `lamaWillRun`, `core.artworkRatio`, and `core.method`.
- Produces: a pure final-mask helper that returns the full-box mask unchanged before any call to `absorbWhiteHaloIntoMask`; the caller returns that mask directly to the LaMa path.

- [x] **Step 1: Write failing tests**
  - Test that a FREE_TEXT/SFX full-box mask with `hasBubbleRegion=true` remains fully masked even when every pixel is marked as a wall.
  - Test that ordinary outline absorption still preserves wall pixels.
- [x] **Step 2: Run `OpenCvInpainterTest` and confirm the new full-box regression test fails.**
- [x] **Step 3: Add a pure post-processing helper whose `fullBoxFreeText` branch returns the finalized full-box mask before invoking `absorbWhiteHaloIntoMask`.**
  - In `buildAiMask`, return the full-box mask directly to the inpaint path; do not pass `core.wallMask` or absorb halo pixels afterward.
  - Preserve wall-protected absorption for non-full-box masks.
- [x] **Step 4: Run `OpenCvInpainterTest` and confirm pass.**

### Task 2: Route open artwork overlays to LaMa before the single-color shortcut

**Files:**
- Modify: `app/src/main/java/com/example/panelceviri/ml/render/InpaintPixelCore.kt`
- Modify: `app/src/main/java/com/example/panelceviri/ml/render/OpenCvInpainter.kt`
- Test: `app/src/test/java/com/example/panelceviri/ml/render/InpaintPixelCoreTest.kt`
- Test: `app/src/test/java/com/example/panelceviri/ml/render/OpenCvInpainterTest.kt`

**Interfaces:**
- Consumes: `core.enclosedRegion`, `core.artworkRatio`, `core.method`, and bubble type.
- Produces: open artwork overlays with `!core.enclosedRegion && core.artworkRatio >= 0.15f` select `TELEA` at core resolution and enter LaMa eligibility; closed regions and artwork ratios below `0.15f` retain existing SOLID decisions.

- [x] **Step 1: Add failing core test.**
  - Use a synthetic 100-pixel box with `nearRatio >= 0.68f`, `artworkRatio >= 0.15f`, `isBubbleType=true`, and `enclosedRegion=false`; assert `resolveMethod` returns `TELEA` rather than `SOLID`.
  - Use paired controls: `enclosedRegion=true` and `artworkRatio < 0.15f` retain `SOLID`.
- [x] **Step 2: Run targeted `InpaintPixelCoreTest` and confirm the open-artwork test fails.**
- [x] **Step 3: Route the open-artwork condition to `TELEA` before the `SINGLE_COLOR_NEAR_RATIO` shortcut.**
- [x] **Step 4: Add failing inpainter eligibility tests for open artwork and closed/low-artwork controls.**
- [x] **Step 5: Run targeted `OpenCvInpainterTest` and confirm failure.**
- [x] **Step 6: Include `!core.enclosedRegion && core.artworkRatio >= 0.15f` in AI eligibility and halo absorption eligibility, for BUBBLE and free-form boxes.**
  - Keep the full-box FREE_TEXT early return ahead of halo absorption.
- [x] **Step 7: Run both targeted render test classes and confirm pass.**

### Task 3: Invalidate old render patches and verify release artifacts

**Files:**
- Modify: `app/src/main/java/com/example/panelceviri/data/render/RenderPatchCacheManager.kt`
- Test: `app/src/test/java/com/example/panelceviri/ml/render/OpenCvInpainterTest.kt` or the existing render-cache version test.

**Interfaces:**
- Consumes: completed mask/eligibility changes.
- Produces: `VERSION_STAMP` with `clean=v31`.

- [x] **Step 1: Add/update a failing cache-version assertion for `clean=v31`.**
- [x] **Step 2: Run its targeted test and confirm failure.**
- [x] **Step 3: Bump only the clean component to `clean=v31`; retain other stamp components.**
- [x] **Step 4: Run `./gradlew testDebugUnitTest`, `./gradlew :app:assembleDebug`, and `git diff --check`.**
  - Expected: all unit tests pass, debug APK assembles, diff check is clean.
- [x] **Step 5: Commit only task files with one focused Conventional Commit.**
- [x] **Step 6: Install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`; confirm `Success`.**

## Evidence Limit

The live emulator database was queried on 2026-12-23: it has 4 chapters and 168 pages, but 0 rows in `detected_bubbles` and 0 rows in `render_patches`. The older saved DB snapshot also has no target-page detections or render patches. Therefore the plan must not claim current device `cleanMethod`, `box`, `innerBox`, or `inputHash` values. The exact v30 code-level regression candidate is that halo absorption re-applies `core.wallMask` after `finalizeAiMask` has returned a full-box FREE_TEXT mask, which can turn full-box mask pixels false.
