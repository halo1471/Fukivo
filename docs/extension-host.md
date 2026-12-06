# Uzanti host'u (Mihon / Keiyoushi uyumlulugu)

Bu belge, PanelCeviri'nin Mihon/Tachiyomi (Keiyoushi) uzanti APK'larini nasil
yukledigini ve referans surumlerini kaydeder. Amac uydurma deger kullanmamak:
asagidaki her surum ve davranis, belirtilen commit'lerden dogrulanmistir.

## Referanslar

| Bilesen | Dogrulanan deger |
| --- | --- |
| Mihon | `mihonapp/mihon` @ `200ec95c0f7ef7316244fb7c1b61ea9a0ef99ed2` (2026-12-06, main) |
| Desteklenen extension-lib | `ExtensionLoader.SUPPORTED_LIB_VERSIONS = listOf(1.6)` |
| extensions-lib | `keiyoushi/extensions-lib` surum 1.6, commit `42255ee5fa96d9425697b7c143587483207308d1` |
| Magaza URL'si | `https://github.com/keiyoushi/extensions/raw/repo/index.pb` (Keiyoushi resmi dokumani) |
| Magaza alternatifi | `index.min.json` yalnizca eski/ozel depolar icin; resmi depo artik `index.pb` yayinliyor |

Mihon'da `LIB_VERSION_MIN/MAX` sabitleri **artik yok**; yerine
`SUPPORTED_LIB_VERSIONS` listesi kullaniliyor. Bu proje de ayni kurali uygular:
yalnizca **1.6** desteklenir.

## Host bagimliliklari

| Bagimlilik | Surum | Kaynak |
| --- | --- | --- |
| OkHttp | 5.5.1 | Mihon `gradle/libs.versions.toml` |
| Okio | 3.18.2 (OkHttp ile gelir) | Mihon |
| Injekt | 1.16.1 | Mihon |
| Jsoup | 1.24.1 | Mihon |
| RxJava | 1.3.8 | Mihon |
| androidx.preference | 1.2.1 | Mihon |
| QuickJS Android | `547f5b1597` | Mihon |
| kotlinx.serialization | 1.7.3 | **bilincli sapma** (bkz. Riskler) |
| kotlinx.coroutines | 1.10.2 (tum modullerde sabit) | **bilincli sapma** |

`abiFilters`: `arm64-v8a`, `armeabi-v7a`, `x86_64`.

## Birebir kopyalanan kaynaklar

`:source-api` modulu ve `:core-common` ag katmani Mihon'dan alinmistir.
Dosyalarin gercekten birebir oldugunu dogrulamak icin:

```powershell
powershell -ExecutionPolicy Bypass -File tools/verify-source-api.ps1
```

Script, sabit commit'ten dosyalari indirir ve SHA-256 karsilastirmasi yapar.
`source-api/build.gradle.kts` bilincli olarak bu projeye uyarlanmistir; diger
tum dosyalar ayni olmalidir.

## Guven modeli (imza)

* Guven anahtari **imza sertifikasi SHA-256** ozetidir (kucuk harf hex).
  APK dosya ozeti guven icin kullanilmaz; yalnizca indirme butunlugu icindir.
* Mihon `ExtensionLoader.getSignatures` semantigi uygulanir:
  API 28+ icin `signingInfo` (coklu imzada `apkContentsSigners`, tek imzada
  `signingCertificateHistory`), altinda `PackageInfo.signatures`.
* Guvenilir imzalar DataStore'da `trusted_signature_sha256` anahtarinda tutulur.
* Magaza `signingKey` degeri kaydedilir; eslesen imzalar otomatik guvenilir sayilir
  (Mihon'daki `store.signingKey in signatures` davranisi).
* Eslesmeyen imzada "Guven ve Yukle" dugmesi parmak izini gosterir.

## Yukleme

1. `QUERY_ALL_PACKAGES` izniyle `tachiyomi.extension` feature'i tasiyan paketler taranir.
2. Metadata okunur: `tachiyomix.extensionLib`, `tachiyomix.name`,
   `tachiyomix.contentWarning`, `tachiyomi.extension.class` / `.factory`.
3. Lib surumu **metin olarak** `(major, minor)` tam sayilarina ayrilir; `Float`
   karsilastirmasi yapilmaz. Metadata yoksa surum tahmin edilmez.
4. Siniflar `PathClassLoader(apkPath, uygulama.classLoader)` ile yuklenir.

## Kurulum / guncelleme notu (onemli)

APK **sabit bir debug anahtariyla** imzalanir: `keystore/panelceviri-debug.jks`
(alias `panelceviri-debug`, parola `android`). Bu bir debug anahtaridir, sir
degildir; makine/format degisse de imza ayni kalir ve guncelleme kurulabilir.

Daha once **baska bir debug anahtariyla** imzalanmis bir surum telefonda
kuruluysa Android guncellemeyi reddeder. Bu durumda eski surum **bir kez**
kaldirilmalidir:

```powershell
D:\Appdata\Opencode Tools\android-sdk\platform-tools\adb.exe uninstall com.example.panelceviri
```

Ardindan `app\build\outputs\apk\debug\app-debug.apk` kurulabilir.

## Bilincli sapmalar ve riskler

* **Kotlin 2.0.21 / serialization 1.7.3:** Proje toolchain'i AGENTS.md'de sabittir.
  extensions-lib 1.6 ise serialization 1.11.0 ile derlenir. `@Serializable` kullanan
  bir kaynakta calisma zamaninda `NoSuchMethodError` riski vardir; bu adimda
  toolchain degistirilmemistir.
* **CompressionInterceptor:** Mihon'da boyle bir sinif yoktur (tum depoda arandi).
  Gzip'i OkHttp kendisi cozer; bu nedenle eklenmedi.
* **1.4 destegi:** Mihon'la uyum icin kaldirildi; yalnizca 1.6 kabul edilir.
* **`index.min.json`:** Resmi Keiyoushi deposu artik `index.pb` yayinliyor;
  `index.min.json` yalnizca "Outdated App" stub'lari donduruyor.
