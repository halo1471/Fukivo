# PanelCeviri

PanelCeviri, Android üzerinde manga/manhwa bölümlerini WebView ile yakalayan,
sayfaları klasörler halinde saklayan ve OCR sonrası metinleri seçilen çeviri
servisiyle (OpenAI uyumlu API, Gemini veya yerel LLM) çeviren bir okuyucudur.

## Temel akış

1. Kullanıcı bir bölüm adresi girer; WebView sayfayı açar.
2. Bölüm sayfaları algılanır ve cihazdaki bölüm klasörüne kaydedilir.
3. Sayfalar kütüphanede düzenlenebilir, bölümler içe/dışa aktarılabilir.
4. OCR ile baloncuk metinleri çıkarılır ve seçilen servise gönderilir.
5. Çeviri, orijinal görselin üzerine ayrı bir katman olarak çizilir.

## Gizlilik ve veri güvenliği

- Orijinal sayfa görselleri hiçbir zaman değiştirilmez; çeviri ayrı katmanda tutulur.
- Varsayılan olarak servislere yalnızca OCR metni ve gerekli bağlam gider.
- Görsel gönderimi varsayılan olarak kapalıdır; açılsa bile yalnızca kırpılmış
  baloncuk görseli gönderilir.
- API anahtarları ve ayarlar DataStore'da tutulur; anahtarlar yedek dosyasına yazılmaz.
- Çeviri uçlarında genel internete `http://` çıkışı engellenir; düz HTTP yalnızca
  localhost, RFC1918 özel ağları, emülatör ve Tailscale/CGNAT adreslerinde kullanılabilir.

## Gereksinimler

- JDK 17–21 (JDK 25 ile Gradle 8.9 çalışmaz)
- Android SDK (`compileSdk` / `targetSdk` 35, `minSdk` 26)
- Gradle wrapper (`gradlew` / `gradlew.bat`)

## Komutlar

```powershell
# Derleme
.\gradlew.bat assembleDebug

# Birim testleri
.\gradlew.bat testDebugUnitTest

# Lint
.\gradlew.bat lintDebug
```

Bu makinede JDK ve Gradle önbelleği D: sürücüsündedir:

```powershell
$env:JAVA_HOME = "D:\Appdata\Opencode Tools\jdk21"
$env:GRADLE_USER_HOME = "D:\AndroidDev\gradle-home"
```

## Teknik temel

- Dil: Kotlin
- UI: Jetpack Compose + Material 3
- Paket: `com.example.panelceviri`
- Katmanlar: `data/`, `domain/`, `ml/`, `ui/`
- Derleme: Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21

Üçüncü taraf bileşenler ve lisansları için [NOTICE](NOTICE) dosyasına bakın.
