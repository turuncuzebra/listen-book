# Listen Book 1.6 — İnceleme Notları (31 Aralık 2026)

Sürüm: 1.6 (`versionCode 7`), paket `com.umay.listenbook`, görünen ad **Listen Book**.
Çıktılar: `cikti/Listen-Book-1.6.apk` (test için), `cikti/Listen-Book-1.6.aab` (Play için).

## Yenilikler
- **Yeni ad: Listen Book.** Uygulama adı (launcher + başlık) "Listen Book" / "LISTEN BOOK" oldu.
- **Yeni logo.** Turuncu zemin, siyah kulaklık, açık kitap, kırmızı oynat düğmesi.
  - Adaptive icon (amber gradyan zemin + yeni foreground), tüm mipmap yoğunlukları.
  - Splash ekranı yeni logoyu dairesel maskeyle gösterir.
  - Ana ekran başlığında uygulama içi logo (`ic_logo.png`).
  - **Hareketli logo:** başlıktaki logo hafifçe büyüyüp küçülür ve sağa-sola salınır
    (`logoPulse`, 1.4 sn; ekran durunca durur, `onResume` ile başlar).
- Yeni Play görselleri: 512 simge, 1024x500 öne çıkan görsel, 5 telefon görüntüsü
  (`docs/play/`, `docs/play-gorseller/`, `docs/ekran-gorselleri/`).

## Emülatörde test edilenler (A'dan Z'ye, telefon takılı değil)
Emülatör: Medium_Phone_API_37.0 (1080x2400). Test dosyaları: `kuran.pdf` (699 sayfa), `Deneme-Hikaye.txt`.
- Açılış: splash → ana ekran, logo ve "LISTEN BOOK" başlık, "＋ Dosya ekle", banner reklam.
- Ayarlar: tema Gece → Gündüz, vurgu rengi, ses çipleri, okuma hızı `1x → 1.5x`, ses motoru,
  "Sesi dene" (Edge → Google TTS yedeği), dil çipleri.
- Dosya ekle: DocumentsUI'den `Deneme-Hikaye.txt` içe aktarıldı ("1 sayfa", rafta göründü).
- Kitaplık: arama ("kur" → 1 kitap), sıralama (Eklenme → A→Z → Yazar).
- Uzun bas menüsü: Aç, Dinle, Favorilere ekle, Sola/Sağa taşı, Baştan başla, Yazarı düzenle,
  Kitaplıktan kaldır. "Yazarı düzenle" ile yazar "Cengiz" yazıldı, rafta göründü.
- Favoriler: favoriye eklendi, ★ Favoriler filtresinde 1 kitap listelendi.
- "Kaldığın yer" penceresi: kuran kitabı 2. sayfada kaldığı yerden devam etti.
- Okuyucu (kuran.pdf): 2/699 → Sonraki → 3/699; oynatıcı başladı, durduruldu.
- Kitapta ara: "Allah" → "80 sonuç" listesi; bir sonuca basınca 13. sayfaya gitti ve
  eşleşen cümleden sesli okumayı başlattı.
- Dinle (Deneme-Hikaye): okuma başladı, bitti, ana ekranda "Sayfa 1 / 1 • %100".
- ⋮ menüsü: "Bu sayfanın özeti (AI)" → Gemini ile "Sayfa 1 özeti" geldi.
- ⏺ Kaydet: 1. sayfa WAV olarak kaydedildi (2.5 MB); Kayıtlarım'da listelendi,
  ▶ Dinle çalıştı, Durdur döndü.
- Tema Gündüz ve Gece ana ekran/ayarlar/okuyucu görüntüleri kontrol edildi.
- Test boyunca logcat'te `FATAL EXCEPTION` yok.

## Doğrulanamayanlar / bilinen eksikler
- İki parmakla yakınlaştırma adb tek dokunuşla denenemedi.
- Widget ekleme, kulaklık/ses dinleme testi yapılmadı.
- 10 dilin arayüz çevirisi, formül/kod/tablo okuma iyileştirmesi yapılmadı.
- Gerçek AdMob kimlikleri ve Play Console'a yükleme kullanıcı onayı bekliyor.

## Değişen/eklenen dosyalar
- Yeni: `res/drawable/ic_logo.png`, `res/mipmap-*/ic_launcher.png`, `res/mipmap-*/ic_launcher_foreground.png`,
  `docs/logo/`, `docs/play/`, `docs/play-gorseller/` (güncellendi), `docs/ekran-gorselleri/` (güncellendi).
- Değişen: `app/build.gradle.kts`, `MainActivity.kt`, `activity_main.xml`,
  `bg_launcher_background.xml`, `mipmap-anydpi-v26/ic_launcher.xml`, `strings.xml`.
