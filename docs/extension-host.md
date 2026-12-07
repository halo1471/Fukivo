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
| kotlinx.serialization | 1.9.0 | **bilincli sapma** (bkz. Riskler) |
| kotlinx.coroutines | 1.11.0 (tum modullerde sabit) | Mihon `gradle/libs.versions.toml` |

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

## Cloudflare dogrulamasi

Uzanti istekleri Mihon'un `NetworkHelper` istemcisini kullanir. `CloudflareInterceptor`
yalnizca **`cf-mitigated: challenge`** basligi olan 403/503 yanitlarinda devreye girer
(`Server` varsa Cloudflare olmalidir). Duz 403/503, 404 veya basarili yanitlara
karismaz; bu davranis `core-common` birim testiyle dogrulanir
(`CloudflareInterceptorTest`).

Akis:

1. Challenge yaniti alinir, eski `cf_clearance` silinir.
2. Gorunur `CloudflareActivity` acilir; **dogrulamayi kullanici elle yapar**
   (gerekirse "Verify you are human" kutusuna dokunur).
3. `cf_clearance` **yeni bir degerle** yazildiginda dogrulama basarili sayilir.
   Cerez `CookieManager` uzerinden OkHttp'nin `AndroidCookieJar`'i ile ortaktir.
4. Istek bir kez yeniden denenir. Yanit hala challenge ise anlasilir hata verilir.

Sinirlar (bilincli):

* Otomatik cozumleme, Turnstile ile etkilesim, otomatik tiklama ve JS koprusu
  **yoktur**; koruma atlatilmaya calisilmaz.
* Cerez degeri hicbir yerde loglanmaz, ekranda gosterilmez ve Intent ile tasinmaz.
  Tanilama yalnizca "var/yok" ve "degisti mi" bilgisini verir.
* Geri tusu veya "Iptal", bekleyen istegi aninda sonlandirir.
* Site WebView'i yine reddederse (ornegin etkilesimli dogrulama tamamlanamazsa)
  uygulama nedeni belirten bir hata gosterir; bu durum uygulama tarafinda
  asilamaz.

"HTTP Tanilama" ekrani, `CloudflareInterceptor`'i olmayan `diagnosticClient` ile
gercek kodu okur; boylece tanilama sirasinda dogrulama ekrani acilmaz. Gosterilen
alanlar: HTTP kodu, `Server`, `cf-mitigated`, OkHttp ve WebView User-Agent'lari,
ikisinin esit olup olmadigi ve `cf_clearance` varligi.

## Bilinen sorunlar

* **ManhwaRead** (Keiyoushi `src/en/manhwaread`, `https://manhwaread.com`, ayna
  `https://manhwaread.org`): **Cloudflare dogrulamasi alinsa da istek HTTP 403 donuyor.**
  * Kullanici bildirimi: WebView'de dogrulama tamamlanip `cf_clearance` alindigi
    halde yeniden denenen istek yine `403` donuyor; uygulama "site istegi yine
    reddetti (HTTP 403)" hatasini gosteriyor.
  * Bu makineden yapilan HTTP yoklamasi (dogrulama olmadan): her iki adreste de
    `HTTP 403`, `Server: cloudflare`, `cf-mitigated: challenge`, govde
    "Just a moment...".
  * Yorum: Site, host'un WebView dogrulamasini kabul etmiyor. Koruma atlatilmadan
    uygulama tarafinda cozulemez; otomatik cozumleme ve Turnstile etkilesimi
    bilincli olarak yoktur (bkz. "Cloudflare dogrulamasi").
  * Denenebilecekler: "Tarayicida dogrula" ile sayfayi acip dogrulamayi elle
    tamamlamak ve testi yeniden calistirmak. Yine `403` olursa site bu
    cihazi/WebView'i reddediyor demektir.

## Dogrulanmis calisan kaynaklar

* **Comix** ve **Asura Scans**: Kullanici bildirdi: "Test: Populer" calistirildiginda
  populer basliklar geliyor. Bu iki kaynak icin bilinen bir sorun yok.
* **ManhwaRead** bu listeye dahil degildir; bkz. "Bilinen sorunlar".

## Bilincli sapmalar ve riskler

* **serialization 1.9.0 siniri (bilinen risk):** Mihon guncel katalogu
  `kotlinx-serialization 1.13.0` kullanir; ancak 1.13.0 siniflari `mv=[2,4,0]`
  metadata'siyla derlenmistir ve projedeki Kotlin 2.2.20 bunu okuyamaz. Bu nedenle
  Kotlin 2.2.20 ile okunabilen en yeni surum olan **1.9.0** (`mv=[2,2,0]`) secildi.
  `@Serializable` kullanan bir kaynak, 1.9.0'da bulunmayan yeni bir serialization
  API'sine cagri yapiyorsa calisma zamaninda `NoSuchMethodError` riski devam eder.
  Serialization 1.13.0'a gecis ancak Kotlin 2.4+ ile birlikte yapilmalidir.
* **`cancel$default` / coroutines 1.11.0:** Mihon eklentileri `Job.cancel$default`
  metodunu `Job` uzerinde statik olarak bekler. 1.10.2'de bu metot yalnizca
  `Job$DefaultImpls` icindedir; 1.11.0'da hem `Job` hem `Job$DefaultImpls` uzerinde
  bulunur. Bu yuzden coroutines 1.11.0'a gecildi; 1.10.2'ye donulmemelidir.
* **CompressionInterceptor:** OkHttp 5.5.1 ile birlikte
  `CompressionInterceptor(Zstd, Brotli, Gzip)` olarak eklendi (Mihon sirasi).
  `okhttp-brotli`, `okhttp-zstd`, `okhttp-dnsoverhttps` ve `logging-interceptor`
  host'ta saglanir; eksik olduklarinda eklentiler `NoClassDefFoundError` verir.
* **Cloudflare interceptor (yerellestirilmis):** Mihon dosyasi dogrulamayi
  `core-common` icinde gorunmez bir WebView ile yapar; bu projede kullaniciya
  gorunen `CloudflareActivity` kullanilir. Tespit kurali, eski cerezin
  silinmesi, taze deger sarti ve tek yeniden deneme Mihon ile aynidir.
* **1.4 destegi:** Mihon'la uyum icin kaldirildi; yalnizca 1.6 kabul edilir.
* **`index.min.json`:** Resmi Keiyoushi deposu artik `index.pb` yayinliyor;
  `index.min.json` yalnizca "Outdated App" stub'lari donduruyor.
