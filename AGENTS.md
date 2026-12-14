# AGENTS.md

## Uygulama

**PanelCeviri**, URL üzerinden WebView ile manhwa bölümü yakalayan bir Android okuyucusudur.
Yakalanan sayfalar klasörlere kaydedilir, düzenlenir, içe/dışa aktarılır ve istenen yapay zeka
servisiyle (OpenAI uyumlu API, Gemini veya yerel LLM) çevrilir.

Temel akış:

1. Kullanıcı bir bölüm URL'si girer; WebView sayfayı açar.
2. Bölüm sayfaları algılanır ve cihazdaki bölüm klasörüne kaydedilir.
3. Sayfalar kütüphanede düzenlenir; bölüm içe/dışa aktarılabilir.
4. OCR ile baloncuk metinleri çıkarılır, seçilen çeviri servisine gönderilir.
5. Çeviri, orijinal görselin üzerine ayrı bir katman olarak çizilir.

## Değişmez kurallar

- **Orijinal görsel asla değiştirilmez.** Kaynak sayfa dosyasına yazılmaz, üzerine boya
  uygulanmaz, yeniden sıkıştırılarak kaydedilmez. Çeviri her zaman ayrı bir katman olarak
  (overlay) çizilir; dışa aktarma da bu katmanı ayrı tutar.
- **Varsayılan olarak servise yalnızca metin gider.** OCR'dan çıkan metin ve gerekli bağlam
  dışında hiçbir görsel, sayfa veya ekran görüntüsü gönderilmez.
- **Görsel gönderimi varsayılan olarak kapalıdır.** Yalnızca kullanıcı Ayarlar'dan açıkça
  etkinleştirirse ve yalnızca **kırpılmış baloncuk** görseli gönderilir. Tam sayfa, tam ekran
  veya orijinal bölüm görseli hiçbir koşulda gönderilmez.
- **Ağır işler ana iş parçacığında çalışmaz.** OCR, görüntü işleme, ONNX çıkarımı, dosya
  okuma/yazma ve ağ işlemleri `Dispatchers.Default` veya `Dispatchers.IO` üzerinde yürütülür.
  Compose UI yalnızca hazır durumu tüketir.
- **Her adım sonunda proje derlenebilir olmalıdır.** Bir değişiklikten sonra en az
  `./gradlew assembleDebug` çalıştırılmalı ve hata bırakılmamalıdır; yarım kalan API'ler
  derlemeyi kıramaz.

## Teknik temel

| Alan | Değer |
| --- | --- |
| Dil | Kotlin |
| UI | Jetpack Compose + Material 3 |
| Paket | `com.example.panelceviri` |
| minSdk | 26 |
| compileSdk / targetSdk | 35 |
| Java / Kotlin hedefi | 17 |
| Derleme | Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21 |
| JDK | 17–21 (JDK 25 ile Gradle 8.9 çalışmaz) |

## Katmanlar

Kod `app/src/main/java/com/example/panelceviri/` altında katmanlı paket yapısındadır:

```
data/     Room, DataStore, dosya sistemi, ağ istemcileri, depolar
domain/   Modeller, iş kuralları, use case'ler
ml/       ML Kit OCR, OpenCV görüntü işleme, ONNX Runtime, çeviri sağlayıcıları
ui/       Compose ekranları, tema, navigasyon, ViewModel'ler
```

Katman bağımlılık yönü: `ui -> domain <- data`, `ui -> ml -> domain`.
`domain` Android framework'üne ve dış servislere bağımlı olmamalıdır.

## Kullanılan bağımlılıklar

- Room (yerel veritabanı)
- OkHttp (HTTP istemcisi)
- kotlinx.serialization (JSON)
- Coil (görsel yükleme)
- Hilt (DI)
- DataStore (tercihler)
- ONNX Runtime Android (yerel model çıkarımı)
- ML Kit text recognition: Latin, Korece, Japonca, Çince
- OpenCV Android (baloncuk tespiti / görüntü işleme)
- Navigation Compose

Sürümler `gradle/libs.versions.toml` içinde tek noktadan yönetilir.

## Navigasyon

Alt gezinme çubuğunda üç hedef vardır:

- `library` — Kütüphane
- `capture` — Yakala
- `settings` — Ayarlar

Rotalar `ui/navigation/PanelCeviriDestination.kt` içinde tanımlıdır. Yeni ekranlar
`NavHost`'a bu enum üzerinden eklenmelidir.

## Komutlar

```powershell
# Derleme
.\gradlew assembleDebug

# Birim testleri
.\gradlew testDebugUnitTest

# Lint
.\gradlew lintDebug

# Temiz derleme
.\gradlew clean assembleDebug
```

Bu makinede JDK 21 ve Gradle önbelleği D: sürücüsünde tutulur:

```powershell
$env:JAVA_HOME = "D:\AndroidDev\tools\jdk21\jdk-21.0.13.1+2"
$env:GRADLE_USER_HOME = "D:\AndroidDev\gradle-home"
```

## Geliştirme kuralları

- Yeni özellikler her zaman küçük, derlenebilir adımlarla eklenir.
- UI durumu immutable veri sınıflarıyla temsil edilir; ViewModel'ler `StateFlow` yayınlar.
- Dosya adları ve sınıflar mevcut yapıya uygun, açıklayıcı ve tutarlı olmalıdır.
- Kaynak sayfa dosyaları salt okunur kabul edilir; çeviri verisi ayrı dosya/katmanda saklanır.
- Servis anahtarları ve kullanıcı ayarları yalnızca DataStore'da tutulur; kaynak koda gömülmez.
- Görsel gönderimi ayarı açık değilse hiçbir ağ isteğine görsel eklenmez.
- Her commit'ten önce derleme doğrulanır.



## Otonom AI Studio Köprüsü (Browser MCP)
Kullanıcı otonom modu başlattığında sen Uygulayıcı Geliştirici, açık olan Google AI Studio sekmesi ise Baş Mimar rolündedir.

1. Plan, teşhis, hata veya mimari onay gerektiğinde kullanıcıya değil, Browser MCP ile açık olan Google AI Studio sekmesindeki mesaj kutusuna yazıp gönder.
2. Mesaj gönderdikten sonra AI Studio'nun cevabı tamamen bitene kadar bekle (5-10 sn aralıklarla kontrol et; "Stop" butonu kaybolup yeni yanıt sabitlenene kadar bekle).
3. AI Studio'nun onay ve ek şartlarına göre uygula; her adımda assembleDebug, testDebugUnitTest ve git diff --check çalıştır, docs/durum-ozeti.md hariç tek commit at.
4. Sıkı güvenlik sınırları (asla ihlal etme):
   - adb uninstall, git push, git reset --hard ve Room fallbackToDestructiveMigration ASLA yapma.
   - Çalıştırılamayan cihaz testlerini "geçti" yazma.
5. Durma koşulları:
   - AI Studio yanıtında "KULLANICI TESTİ BEKLENİYOR" ifadesi geçerse HEMEN DUR ve kullanıcıya telefonda neyi kontrol edeceğini özetle.
   - AI Studio yanıtında "TÜM PLAN TAMAMLANDI" ifadesi geçerse HEMEN DUR ve final özetini kullanıcıya sun.
