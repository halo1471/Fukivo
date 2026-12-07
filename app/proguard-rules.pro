# Keep rules for the extension host (Mihon/Keiyoushi compatible).
-keep class eu.kanade.tachiyomi.** { public protected *; }
-keep class eu.kanade.tachiyomi.source.** { public protected *; }
-keep class eu.kanade.tachiyomi.source.Source$DefaultImpls { public protected *; }
-keep class eu.kanade.tachiyomi.source.CatalogueSource$DefaultImpls { public protected *; }
-keep class eu.kanade.tachiyomi.source.ConfigurableSource$DefaultImpls { public protected *; }
-keep class eu.kanade.tachiyomi.source.UnmeteredSource { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.** { public protected *; }

-keep class okhttp3.** { public protected *; }
-keep class okhttp3.zstd.** { public protected *; }
-keep class okhttp3.brotli.** { public protected *; }
-keep class org.brotli.** { public protected *; }
-keep class com.squareup.zstd.** { public protected *; }
-keep class okio.** { public protected *; }
-keep class okio.okio.** { public protected *; }
-keep class org.jsoup.** { public protected *; }
-keep class rx.** { public protected *; }

-keep class uy.kohesive.injekt.** { public protected *; }
-keep class kotlinx.serialization.** { public protected *; }
-keep class androidx.preference.** { public protected *; }

-keep class app.cash.quickjs.** { public protected *; }
-keep class com.facebook.coral.** { public protected *; }

# Native metotlar JNI ile ada gore baglanir (QuickJS, ONNX Runtime, OpenCV, ML Kit).
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Extension API classes used reflectively.
-keep class eu.kanade.tachiyomi.source.Source { public protected *; }
-keep class eu.kanade.tachiyomi.source.SourceFactory { public protected *; }
-keep class eu.kanade.tachiyomi.source.CatalogueSource { public protected *; }
-keep class eu.kanade.tachiyomi.source.ConfigurableSource { public protected *; }
-keep class eu.kanade.tachiyomi.source.HttpSource { public protected *; }
-keep class eu.kanade.tachiyomi.source.ParsedHttpSource { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.Filter { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.SManga { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.SChapter { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.Page { public protected *; }
-keep class eu.kanade.tachiyomi.source.model.MangasPage { public protected *; }

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.
-dontwarn androidx.annotation.
-dontwarn org.brotli.**
-dontwarn com.squareup.zstd.**
