package com.fukivo.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards R8 keep rules for JNI/reflection-heavy libraries.
 *
 * ONNX Runtime JNI constructs package-private classes such as TensorInfo via
 * NewObject; keeping only public/protected members let R8 strip that
 * constructor and crashed the release app with "mid == null" in
 * OrtSession.getInputInfo.
 */
class ProguardKeepRulesTest {

    private val rules: String by lazy {
        val file = listOf(File("proguard-rules.pro"), File("app/proguard-rules.pro"))
            .firstOrNull { it.isFile }
            ?: error("proguard-rules.pro not found")
        file.readText()
            .lineSequence()
            .filterNot { it.trimStart().startsWith("#") }
            .joinToString("\n")
    }

    private fun assertKeepsAllMembers(pkg: String) {
        assertTrue(
            "Expected '-keep class $pkg { *; }' in proguard-rules.pro",
            rules.contains(Regex("-keep\\s+class\\s+${Regex.escape(pkg)}\\s*\\{\\s*\\*;\\s*}")),
        )
        assertFalse(
            "JNI package $pkg must not be limited to public/protected members",
            rules.contains("class $pkg { public protected *; }"),
        )
    }

    @Test
    fun `onnx runtime keeps all members including package private constructors`() {
        assertKeepsAllMembers("ai.onnxruntime.**")
    }

    @Test
    fun `opencv keeps all members for JNI field and method lookups`() {
        assertKeepsAllMembers("org.opencv.**")
    }

    @Test
    fun `ml kit keeps all members`() {
        assertKeepsAllMembers("com.google.mlkit.**")
    }

    @Test
    fun `kotlinx serialization dto keep rules exist`() {
        assertTrue(rules.contains("**\$\$serializer"))
        assertTrue(rules.contains("kotlinx.serialization.KSerializer serializer(...)"))
        assertTrue(rules.contains("KoharuBridgeClient** { *; }"))
    }

    @Test
    fun `room entities daos and database are kept`() {
        assertTrue(rules.contains("@androidx.room.Entity class * { *; }"))
        assertTrue(rules.contains("@androidx.room.Dao class * { *; }"))
        assertTrue(rules.contains("@androidx.room.Database class * { *; }"))
    }

    @Test
    fun `native methods and hilt entry points are kept`() {
        assertTrue(rules.contains("native <methods>;"))
        assertTrue(rules.contains("dagger.hilt.** { public protected *; }"))
    }

    @Test
    fun `kotlin stdlib and coroutines keep all members`() {
        assertKeepsAllMembers("kotlin.**")
        assertKeepsAllMembers("kotlinx.coroutines.**")
    }

    @Test
    fun `extension runtime libraries keep all members`() {
        listOf(
            "kotlinx.serialization.**",
            "eu.kanade.tachiyomi.**",
            "okhttp3.**",
            "okio.**",
            "org.jsoup.**",
            "io.reactivex.**",
            "rx.**",
            "androidx.preference.**",
            "app.cash.quickjs.**",
            "com.squareup.duktape.**",
            "com.google.gson.**",
            "org.json.**",
        ).forEach(::assertKeepsAllMembers)
    }

    @Test
    fun `keep attributes preserve reflection metadata and exceptions`() {
        val keepAttributes = rules.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("-keepattributes") }
            ?: error("Missing -keepattributes in proguard-rules.pro")
        listOf("Signature", "*Annotation*", "InnerClasses", "EnclosingMethod", "Exceptions")
            .forEach { attribute ->
                assertTrue(
                    "Missing keep attribute $attribute in: $keepAttributes",
                    keepAttributes.contains(attribute),
                )
            }
    }

    @Test
    fun `main assets contain no bundled apk`() {
        val assets = listOf(File("app/src/main/assets"), File("src/main/assets"))
            .firstOrNull { it.isDirectory }
            ?: error("app/src/main/assets not found")
        val apkFiles = assets.walkTopDown()
            .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            .map { it.path }
            .toList()
        assertTrue("Bundled extension APK not allowed: $apkFiles", apkFiles.isEmpty())
    }
}
