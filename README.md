# Kitap Dinle — Sesli PDF Okuyucu (Android)

Kitap Dinle (eski adı Listen Book), sade bir PDF okuyucudur: kitaplarını rafa koyar,
sayfaları gezersin ve **sesli okutursun**. Türkçe, çevrimdışı kullanılabilir, reklamlı ücretsiz sürüm.

- Paket adı: `com.umay.listenbook` (Play ve GitHub repo adı değişmedi)
- Dil: Kotlin (Android, ViewBinding), minSdk 26, targetSdk 36
- Sürüm: 1.4 (`versionCode 5`)
- Eski UMAY PDF Okuyucu (`com.umay.pdfreader`) ile aynı anda kurulabilir; ayrı uygulamadır.

## Özellikler

### Kitaplık
- Tek raf: kitaplar gerçek bir raf çizgisi üzerinde yan yana durur.
- En üstte **Okumaya devam et** kartı: kapak, yüzde halkası, sayfa bilgisi,
  **Dinle / Duraklat** ve **Oku** düğmeleri.
- Kitap kapağında dairesel okuma yüzdesi (`%0–%100`).
- Filtre: **Tümü** ve **★ Favoriler**.
- Uzun bas menüsü: aç, dinle, favori, sola/sağa taşı (sıralama), baştan başla, kaldır.
- PDF, TXT ve EPUB ekleme; PDF kapak üretimi, metin kitaplarında harf kapak.
- İlerleme, raf sırası, yer imleri ve notlar cihazda saklanır.
- Kitap silinince dosyası, yer imleri/notları ve kayıtları da silinir.

### Okuyucu
- PDF sayfası, iki parmakla yakınlaştırma, sayfa kaydırıcısı, önceki/sonraki.
- Alt denetim çubuğu: **▶/⏸ Sesli oku-Duraklat**, **■ Durdur**, **⏺ Kaydet**, hız göstergesi.
- Sesli okuma sayfayla senkron: ses sonraki sayfaya geçince ekran da geçer.
- **Okunan cümle çubuğu**: okunan cümle, sayfanın altında koyu turuncu zeminli,
  beyaz büyük yazılı bir satır olarak görünür.
- İstenen sayfadan başlama: okuyucuda sayfaya git ve Sesli oku'ya bas; kaldığın cümleden devam eder.
- **Oku / Dinle farkı**: kitaplıkta **Oku** kitabı açar (sayfaları görürsün), **Dinle** sesli okumayı başlatır.
- **Kaydet**: sayfanın sesini WAV dosyasına kaydeder; **Kayıtlarım** ekranından dinlenir/silinir.
- Zoom, kaydırma, boş/bozuk sayfa uyarıları.
- TXT/EPUB kitapları sayfalara bölünmüş metin olarak okunur; yazı boyutu büyütülüp küçültülebilir.
- **Kitapta ara**: sonuç listesinden seçince o sayfaya gider ve eşleşen cümleden sesli okur.
- **Yer imi (☆) ve notlar (⋮)**: sayfayı paylaş, notları/yer imlerini gör, sayfaya git, paylaş veya sil.
- **Uyku zamanlayıcısı (⏱)**: 15/30/45/60 dakika sonra okumayı durdurur.
- **Toplu seslendirme**: bu sayfa, sonraki 5 sayfa, bu sayfadan sona kadar veya tüm kitap tek WAV dosyasına kaydedilir.

### Sesli okuma
- **Cihaz sesi (çevrimdışı)**: Android TextToSpeech (Google TTS), internet gerekmez.
- **Doğal ses (çevrimiçi, ücretsiz API)**: Microsoft Edge neural sesleri
  (Emel, Ahmet, Emma multilingual, Arapça Zariyah/Hamed). API anahtarı gerekmez.
- **Otomatik**: internet varsa doğal ses, yoksa ya da hata olursa cihaz sesine düşer.
- Kadın / Erkek / Çok dilli / Arapça ses; 0.75x–2.0x hız.
- Cümle parçalarına bölme (PDFBox-Android metin çıkarımı; TXT/EPUB için metin dosyası), kaldığı cümleden devam.
- **Arapça satırları atla** (Arapça ağırlıklı satırlar okunmaz) ve **kitap bitince sıradaki kitaba otomatik geçiş** (Ayarlar).
- **Telaffuz sözlüğü**: Ayarlar'da "yanlış yazım=okunuş" satırları; seslendirmede ve kayıtta uygulanır.
- **Okuma istatistiği**: bugün/toplam dinleme süresi, dinlenen sayfa, günlük seri.
- **Ön hazırlık**: doğal ses için sonraki cümleler ve sonraki sayfanın ilk cümleleri arka planda
  sese çevrilir, `cache/tts/` altında saklanır; okuma sırasında bekleme olmaz.
- Kulaklık çıkarılınca duraklatma, ses odağı yönetimi, uyku modunda okuma (wakelock).
- **Kilit ekranı / bildirim denetimleri**: MediaSession ile önceki sayfa, oynat/duraklat,
  sonraki sayfa, Kitaplık, Durdur. Kulaklık play/pause tuşu çalışır.
- **Ana ekran widget'ı (4x1)**: son kitap, sayfa/yüzde ve oynat/duraklat.

### Görünüm
- Lacivert metalik zemin, cam kartlar, neon vurgu.
- **Gece / Gündüz** teması ve 4 vurgu rengi: Neon Turuncu, Neon Yeşil,
  Elektrik Mavisi, Şampanya Altını. Ayarlar → Görünüm.
- Tema seçimi anında tüm ekranlara uygulanır.

### Reklamlar
- **Banner** kitaplık, okuyucu, ayarlar ve kayıtlar ekranlarının altında sabittir.
- Geçiş reklamı en fazla 10 dakikada bir, kitaplığa dönüşte.
- Ödüllü reklam izleyince 30 dakika reklamsız (banner gizlenir).
- Şimdilik Google'ın resmî **test** reklam kimlikleri kullanılır. Gerçek AdMob
  kimlikleri `local.properties` veya ortam değişkeniyle verilir:
  `admob.appId`, `admob.banner`, `admob.interstitial`, `admob.rewarded`
  (`LISTENBOOK_ADMOB_*`) ve yeniden derlenir.

### Çevrimdışı kullanım
- Kitaplık, PDF okuma, kayıtlar, yerleşik sesle okuma tamamen çevrimdışı çalışır.
- İnternet yalnız reklam ve doğal ses için kullanılır.

## Ekran görüntüleri

`docs/ekran-gorselleri/` klasöründe: ana ekran (gece), okuyucu, ayarlar, gündüz teması,
kayıtlar.

## Kurulum ve derleme

```bash
# Debug APK
JAVA_HOME=... ./gradlew assembleDebug
# Release APK + Play AAB (imzalı)
./gradlew assembleRelease bundleRelease
```

İmza: `app/keystore.properties` ve `app/GUNCELLEME_ANAHTARLARI/umay-release.jks`
(depoya eklenmez). Çıktılar `cikti/` klasöründe: `Kitap-Dinle-1.4.apk`,
`Kitap-Dinle-1.4.aab`.

## Proje yapısı

```
app/src/main/java/com/umay/pdfreader/
├── MainActivity.kt          Kitaplık, raf, okumaya devam et kartı
├── ReaderActivity.kt        PDF okuyucu + ses denetimleri + kaydet
├── SettingsActivity.kt      Tema, ses, hız, motor, reklam
├── RecordingsActivity.kt    Kaydedilen sayfa sesleri
├── ReadService.kt           Ön plan okuma servisi + MediaSession
├── ListenBookApp.kt         PDFBox ve AdMob başlangıcı
├── ads/                     AdController, BannerAd
├── data/                    Book, LibraryStore, PdfTools, PdfText/TextChunker
├── tts/                     TtsManager, EdgeTts, EdgeToken, PageRecorder, ReadState
├── ui/                      Theme, ProgressRingView, ZoomPageView, BookAdapter
└── widget/                  ListenWidgetProvider
```

## Notlar

- Doğal ses, Microsoft Edge'in herkese açık Read Aloud uç noktasını kullanan
  resmî olmayan ama ücretsiz bir yoldur; çalışmazsa otomatik olarak cihaz sesine düşer.
- Taranmış (metin katmanı olmayan) PDF sayfaları sesli okunamaz; uygulama kullanıcıyı uyarır.
- Bazı taranmış PDF'lerin metin katmanı (OCR) hatalı kelimeler içerebilir; uygulama PDF'te
  yazılı metni okur. Bu kelimeler uygulamadan değil PDF'in kendi metninden gelir.
- Gizlilik: `docs/GIZLILIK-POLITIKASI.md` (GitHub Pages: `docs/gizlilik.html`).
- Play yükleme notları: `docs/PLAY-MAGAZA-METINLERI.md`, `docs/PLAY-YUKLEME-ADIMLARI.md`.
