# Keep rules for the extension host (Mihon/Tachiyomi compatible).
# Extension APKs call these classes directly, so R8 must not rename or remove members.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class eu.kanade.tachiyomi.** { *; }
-keep class okhttp3.** { *; }
-keep class org.brotli.** { *; }
-keep class com.squareup.zstd.** { *; }
-keep class okio.** { *; }
-keep class org.jsoup.** { *; }
-keep class rx.** { *; }
-keep class io.reactivex.** { *; }
-keep class uy.kohesive.injekt.** { *; }
-keep class androidx.preference.** { *; }
-keep class app.cash.quickjs.** { *; }
-keep class com.facebook.coral.** { *; }
-keep class com.squareup.duktape.** { *; }
-keep class com.google.gson.** { *; }
-keep class org.json.** { *; }

-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod, Exceptions
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    *** Companion;
}

# ONNX Runtime, OpenCV and ML Kit are reached through JNI/reflection.
# JNI looks up package-private and private members too (for example the
# TensorInfo constructor used by OrtSession.getInputInfo), so keep everything.
-keep class ai.onnxruntime.** { *; }
-keep class org.opencv.** { *; }
-keep class com.google.mlkit.** { *; }

# Room entities, DAOs and database implementations are generated/reflected at runtime.
-keep class androidx.room.** { public protected *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep @androidx.room.Database class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Hilt generated entry points and components.
-keep class dagger.hilt.** { public protected *; }
-keep class javax.inject.** { public protected *; }
-keep class com.fukivo.app.Hilt_* { *; }
-keep class com.fukivo.app.FukivoApplication { *; }

# Render pipeline and Koharu bridge DTOs/serializers.
-keep class com.fukivo.app.data.render.** { public protected *; }
-keep class com.fukivo.app.data.analysis.KoharuBridgeClient** { *; }

# Native metotlar JNI ile ada gore baglanir (QuickJS, ONNX Runtime, OpenCV, ML Kit).
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.
-dontwarn androidx.annotation.
-dontwarn org.brotli.**
-dontwarn com.squareup.zstd.**
-dontwarn com.squareup.duktape.**
-dontwarn com.google.gson.**
-dontwarn org.json.**
