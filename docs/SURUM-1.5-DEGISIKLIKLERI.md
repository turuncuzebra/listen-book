# Kitap Dinle 1.5 — İnceleme Notları (30 Aralık 2026)

Sürüm: 1.5 (`versionCode 6`), paket `com.umay.listenbook`.
Çıktılar: `cikti/Kitap-Dinle-1.5.apk` (test için telefona kuruldu), `cikti/Kitap-Dinle-1.5.aab` (Play için).

## Telefonda test edilenler
- Ana ekran: başlık "KİTAP DİNLE" tek kutu, "＋ Dosya ekle", iki kartta parlayan çerçeve + farklı fon, arama/sıralama, banner görünür.
- Ayarlar: dil çipleri, ekolayzır (aç/kapat + 3 kaydırıcı), Gemini API anahtarı, farklı tonlu çerçeveli kartlar, sürüm "1.5".
- "Sesi dene": Edge ile ses üretilip çalındı (AudioTrack çıkışı logda görüldü), çökme yok.
- Okuyucu: sesli okuma başladı; ekolayzır çubukları hareket etti, cümle içinde kelime vurgusu görüldü, sayaç `0dk / 9sn` → `0dk / 34sn` ilerledi, duraklatınca `0dk / 34sn` sabit kaldı.
- Gemini: "Bu sayfanın özeti (AI)" → "Sayfa 1 özeti" penceresi 5 maddelik Türkçe özetle geldi.
- Dosya eklenince `ReadService.prepare(book.id, 0)` çağrılıyor.

## Doğrulanamayanlar / bilinen eksikler
- 10 dilin sesleri tek tek dinlenerek kontrol edilmedi (kulaklık/ses testi yapılmadı).
- Arayüz metinleri Türkçe; dil seçimi okuma sesini belirler.
- Formül/kod/tablo/grafik sayfaları için özel okuma yok.
- Widget ekleme, gerçek AdMob kimlikleri, Play yüklemesi ve test maili gönderimi yapılmadı.
- Türkçe noktalı harfler (ı, ö, ü, ş, ç, ğ) için metin hattında karakter silen bir kod yoktu; sorunun kaynağı "Çok dilli" sesin (Emma) Türkçe metni İngilizce okumasıydı. Artık çok dilli ses metnin yazı sistemine göre Türkçe sesi (Emel/Ahmet) seçiyor.

## Değişen/eklenen dosyalar
- Yeni: `data/GeminiClient.kt`, `ui/GlowBorderDrawable.kt`, `ui/EqualizerView.kt`
- Değişen: `MainActivity.kt`, `ReaderActivity.kt`, `SettingsActivity.kt`, `ReadService.kt`, `data/Book.kt`, `data/LibraryStore.kt`, `data/ReadingStats.kt`, `tts/EdgeTts.kt`, `tts/TtsManager.kt`, `ui/BookAdapter.kt`, ilgili layout ve `strings.xml`, `app/build.gradle.kts`
