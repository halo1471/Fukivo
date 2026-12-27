[**🇹🇷 Türkçe**](README.tr.md) | [**🇬🇧 English**](README.md)

# Fukivo

**Fukivo**, manga, manhwa ve webtoon okumak için geliştirilmiş bir Android okuyucudur. Bölüm sayfalarını WebView üzerinden bir web sitesinden yakalar, cihazda klasörler halinde saklar ve konuşma balonlarının çevirisini orijinal sayfanın üzerine ayrı bir katman olarak çizer. Orijinal görseller hiçbir zaman değiştirilmez.

## Fukivo nedir?

Fukivo; yerel kütüphane, WebView ile yakalama akışı, cihaz içi OCR/çeviri ve isteğe bağlı PC hızlandırma köprüsünü bir araya getirir:

- **Mürekkep & Kâğıt** ve **Obsidian Stüdyo** dahil temalar; açık/koyu ve dinamik palet seçenekleri.
- URL'den bölüm sayfalarını yakalama, klasörlerde düzenleme, sayfaları düzenleme ve bölüm içe/dışa aktarma.
- Metni algılama, tercih edilen çeviri sağlayıcısıyla (OpenAI uyumlu API, Gemini veya yerel LLM) çevirme ve çeviriyi orijinal görselin üzerine ayrı katmanda çizme.
- OCR ve görsel temizleme cihaz içinde çalışır; isteğe bağlı ağ servisleri kullanıcı tarafından yapılandırılır.
- **Mihon uyumlu uzantılar:** Kendi uzantı depo URL'nizi (`index.pb` veya `index.min.json`) **Ayarlar → Uzantı Mağazası** ekranından ekleyebilirsiniz. Varsayılan olarak gömülü depo yoktur.

## Öne Çıkan Özellikler

- **Telefon içi offline/hibrit motor**
  - `ogkalu` baloncuk ve metin tespiti.
  - `Baberu OCR v1.2` + `ML Kit` / `PaddleOCR`.
  - `LaMa Manga ONNX` arka plan onarımı.
  - Orijinal metin rengi algılama ve `RTL` / `LTR` okuma sırası.
  - Ağır ONNX OCR ve LaMa işlerini atlayan **Performans / Pil Modu**.
- **Webtoon SmartStitch** — baskın genişlikte birleştirme, sıfır kesik baloncuk.
- **Koharu PC Bridge** — ev Wi-Fi'sinde PC GPU ile hızlı `detect → recognize → inpaint → translate` hattı.
- **Tek tık Algıla + Çevir** — algılama ve çeviriyi tek işlemde başlatma.
- **Duraklat / Devam et / İptal** — uzun bölüm işlerini kontrol etme.
- **Seri Sözlüğü (Glossary)** — seri boyunca isim ve terim tutarlılığı.
- **Basılı tut → Orijinal** — dokunmayı basılı tutarak orijinal sayfayla karşılaştırma.
- **%100 Türkçe çizgi roman fontları** — Türkçe dizgi için paketlenmiş OFL fontları.
- **Google Drive** yedekleme, ayar ve bölüm içe/dışa aktarma.

## Gizlilik ve güvenlik

- Orijinal sayfa görselleri asla değiştirilmez, üzerine boya uygulanmaz veya yeniden sıkıştırılmaz; çeviri ayrı bir katmanda kalır.
- Varsayılan olarak çeviri servislerine yalnızca OCR metni ve gerekli bağlam gönderilir.
- Görsel gönderimi varsayılan olarak kapalıdır. Açıldığında yalnızca kırpılmış baloncuk görseli gönderilir.
- API anahtarları ve ayarlar DataStore'da saklanır; anahtarlar yedek dosyasına yazılmaz.
- Genel çeviri uçlarında düz `http://` engellenir; yalnızca localhost, RFC1918 özel ağlar, emülatör ve Tailscale/CGNAT adreslerinde kullanılabilir.

## Kurulum Rehberi (Kullanıcılar İçin)

1. GitHub **Releases** sayfasını açın ve `app-release.apk` dosyasını indirin.
   APK yalnızca sürüm eki olarak yayınlanır, depoya asla eklenmez.
2. APK'yı Android cihazınıza kurun (istenirse dosya yöneticisi/tarayıcı için kurulum iznini verin).
3. İlk ayarlar:
   - **Ayarlar → AI Modelleri** bölümünden `Baberu OCR` (~122 MB) ve `LaMa` (~197 MB) modellerini indirin.
   - Çeviri motorunu seçin (OpenAI uyumlu API, Gemini veya yerel LLM) ve gerekli ayarları girin.
   - Cihaz değiştirmeden önce **Google Drive yedeklemesini** açın ve ayarlarınızı yedekleyin.
4. İsteğe bağlı — **Koharu PC Bridge**:
   1. PC'nizde Koharu'yu kurun ve başlatın.
   2. Aynı Wi-Fi ağında `pc_bridge/baslat.bat` dosyasını çalıştırın (Python 3 gerekir).
   3. Fukivo **Ayarlar → PC Köprüsü** bölümünde köprüyü etkinleştirin ve PC adresinizi girin (token ayarladıysanız ekleyin).

> Eski debug imzalı bir sürümün üzerine release sürümü kurmak için önce eski uygulamayı kaldırmak gerekir. Kaldırmadan önce ayarlarınızı Google Drive'a yedekleyin.

## Kaynak Koddan Derleme (Geliştiriciler İçin)

Gereksinimler:

- JDK 17 (JDK 17–21 desteklenir; Gradle 8.9, JDK 25 ile çalışmaz)
- Android SDK (`compileSdk` / `targetSdk` 35, `minSdk` 26)
- Gradle wrapper (`gradlew` / `gradlew.bat`)

Debug derleme:

```powershell
.\gradlew.bat :app:assembleDebug
```

Testler ve lint:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
```

Release derleme:

1. `keystore/release.properties.example` dosyasını `keystore/release.properties` olarak kopyalayın.
2. Kendi keystore değerlerinizi girin. Gerçek parolaları ve `keystore/release.properties` dosyasını asla commit etmeyin.
3. Derleyin:

```powershell
.\gradlew.bat :app:assembleRelease
```

`keystore/release.properties` ve release keystore dosyaları `.gitignore` kapsamındadır. Dosya yoksa derleme uyarı verir ve yalnızca yerel denemeler için debug imza anahtarına düşer.

## Lisans & Üçüncü Taraf Atıflar

- Fukivo kaynak kodu **Apache License 2.0** altında lisanslıdır — bkz. [LICENSE](LICENSE).
- Üçüncü taraf bileşenler, uyarlanan kod, AI modelleri ve fontlar [NOTICE](NOTICE) dosyasında listelenir.
- **Mihon / Tachiyomi eklenti uyumluluğu:** Fukivo, eklenti uyumluluğu için Mihon source API ve ağ katmanını uyarlar (Apache-2.0, bkz. [NOTICE](NOTICE)). Fukivo resmi bir Mihon fork'u değildir; Mihon veya Tachiyomi ile bağlantılı değildir.
- **AI modelleri:** ogkalu baloncuk dedektörü, PaddleOCR PP-OCR modelleri, Baberu OCR, LaMa Manga ONNX ve Koharu'dan uyarlanan fikirler Apache-2.0 lisanslıdır (bkz. [NOTICE](NOTICE)).
- **Çalışma zamanı kütüphaneleri:** ONNX Runtime (MIT), OpenCV (Apache-2.0), Jsoup (MIT), OkHttp/Okio ve AndroidX/Compose (Apache-2.0), ML Kit (Google APIs Terms of Service).
- **Fontlar:** Patrick Hand, Comic Relief, Balsamiq Sans ve Itim **SIL Open Font License 1.1** altındadır; lisans metinleri `app/src/main/assets/font/*_OFL.txt` altındadır.

## Ekran Görüntüleri

Temiz ekran görüntüleri buraya sonradan eklenebilir. Lütfen bu depoya telifli manga, manhwa veya webtoon sayfaları yüklemeyin.

| Kütüphane | Okuyucu | Çeviri katmanı |
| --- | --- | --- |
| _Ekran görüntüsü ekle_ | _Ekran görüntüsü ekle_ | _Ekran görüntüsü ekle_ |
