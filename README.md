# Listen Book — Sesli PDF Okuyucu (Android)

Listen Book (eski adı Kitap Dinle), sade bir PDF okuyucudur: kitaplarını rafa koyar,
sayfaları gezersin ve **sesli okutursun**. Türkçe, çevrimdışı kullanılabilir, reklamlı ücretsiz sürüm.

- Paket adı: `com.umay.listenbook` (Play ve GitHub repo adı değişmedi)
- Dil: Kotlin (Android, ViewBinding), minSdk 26, targetSdk 36
- Sürüm: 1.6 (`versionCode 7`) — görünen ad **Listen Book**
- Logo: turuncu zemin, siyah kulaklık, açık kitap, kırmızı oynat düğmesi (`docs/logo/`)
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

## 1.6 yenilikleri (31 Aralık 2026)

- **Yeni ad: Listen Book.** Uygulama adı (launcher + başlık) "Listen Book" / "LISTEN BOOK".
- **Yeni logo.** Adaptive icon, splash, tüm mipmap yoğunlukları ve ana ekran başlığındaki uygulama içi logo.
- **Hareketli logo.** Başlıktaki logo hafifçe büyüyüp salınır (`logoPulse`), ekran durunca durur.
- **Play görselleri.** 512 simge, 1024x500 öne çıkan görsel, 5 telefon ekran görüntüsü (`docs/play/`).
- **Emülatörde A'dan Z'ye test** (telefon takılı değil) ve düzeltmeler; ayrıntı: `docs/SURUM-1.6-DEGISIKLIKLERI.md`.
- Çıktılar: `cikti/Listen-Book-1.6.apk`, `cikti/Listen-Book-1.6.aab`.

## 1.5 yenilikleri (30 Aralık 2026)

- **10 dilde okuma**: Ayarlar → Dil / Okuma dili (Otomatik + Türkçe, English, العربية, Русский, 中文, 日本語, Español, Français, Deutsch, Português). Doğal ses o dilin neural sesini, cihaz sesi o dilin Android sesini kullanır. Türkçe metinde ı, ö, ü, ş, ç, ğ doğru okunur (çok dilli ses artık metnin dilini seçer).
- **Gerçek yüzde**: Yüzde artık son açılan sayfaya göre değil, sonuna kadar dinlenen sayfa sayısına göre hesaplanır (400. sayfaya atlamak yüzdeyi şişirmez).
- **Kelime vurgulama (karaoke)**: Okunan cümlede söylenen kelimeler açık turuncu, o an okunan kelime sarı + beyaz zeminle vurgulanır.
- **Okuma sayacı + ekolayzır görseli**: Okuyucuda `toplam / canlı` sayaç (örn. `18dk / 3dk 54sn`), okuma başlayınca işler, duraklatınca durur. Yanında konuşma boyunca hareket eden renkli ekolayzır çubukları.
- **Ekolayzır**: Ayarlar → Ekolayzır (aç/kapat + Bas/Orta/Tiz). 3 bantlı `android.media.audiofx.Equalizer` ile çalan sese anında uygulanır (UMAY PDF Reader ile aynı yöntem).
- **Yapay zekâ (Gemini)**: Ayarlar → Gemini API anahtarı (kullanıcının ücretsiz anahtarı varsayılan tanımlı). Okuyucu ⋮ menüsünde **Bu sayfanın özeti (AI)** ve **Kitap özeti (AI)** (model: `gemini-3.5-flash-lite`).
- **Arama ve sıralama**: Raf üstünde kitap/yazar arama kutusu; Sıra düğmesi Eklenme → A→Z → Yazar. Uzun bas menüsünde **Yazarı düzenle**. Raf kartında yazar adı.
- **Raf kartı**: Kapak + ad + yazar tek çerçeveli blok gibi görünür.
- **Parlayan çerçeve**: "Okumaya devam et" ve raf kartında çevrede dönen ışıklı çerçeve; iki kartın fon rengi farklı (eflatun/sıcak vs mavi).
- **Başlık / buton**: Üst başlık tek kutu "KİTAP DİNLE"; ekle butonu "＋ Dosya ekle".
- **Ayarlar**: Kartların fon tonları farklı ve çerçeveli; en altta sürüm numarası `BuildConfig.VERSION_NAME`'den gelir (1.5).
- **"Sesi dene"**: Artık gerçekten seçili motoru, sesi ve dili kullanır (Edge ise ağdan sentezleyip çalar, cihaz sesi ise cihaz TTS'ini seçili dille konuşturur).
- **Otomatik ön hazırlık**: Dosya eklenince ilk sayfa arka planda sese hazırlanır; dinlenen sayfalar önbellekten (`cache/tts`) tekrar kullanılır.
- **Logo**: 10 konsept arasından öneri **04 BOOKLIGHT** (kitap + ampul, turuncu vurgu); uygulama ikonu henüz değiştirilmedi.

### Henüz yapılmayanlar
- Arayüz metinlerinin 10 dile çevrilmesi (şimdilik dil seçimi okuma sesini/locale'i belirler; arayüz metinleri Türkçe).
- Formül/kod/tablo/grafik içeren sayfalar için özel okuma iyileştirmeleri (şimdilik düz metin okunur).
- Gerçek AdMob kimlikleri, Play Console yüklemesi, test maili gönderimi.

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
(depoya eklenmez). Gemini API anahtarı da depoya yazılmaz: `local.properties` içine
`gemini.apiKey=...` (veya `LISTENBOOK_GEMINI_KEY` ortam değişkeni) eklenir; uygulamada
Ayarlar → Yapay zekâ alanına kullanıcı kendi anahtarını da girebilir. Çıktılar `cikti/` klasöründe: `Listen-Book-1.6.apk`,
`Listen-Book-1.6.aab`.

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
