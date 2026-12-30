# Kitap Dinle (Listen Book) — Play Store PDF Okuyucuları Analizi ve Eksikler (29 Aralık 2026)

Not: Mağaza sıralaması canlı sorgulanamadı (web araması o an kapalıydı); aşağıdaki
değerlendirme Play Store'da en çok kullanılan PDF okuyucuların bilinen özellikleri ve
kullanıcı yorumlarındaki yaygın şikâyetlere dayanır.

## 1. Öne çıkan rakipler ve güçlü yönleri

| Uygulama | Öne çıkan | Yaygın şikâyet / zayıf nokta |
|---|---|---|
| **ReadEra** | Ücretsiz, reklamsız, hızlı; EPUB/PDF/DOCX; raf; gece modu; TTS | TTS sesi robotik, kilit ekranı denetimi zayıf, reklamsız model sınırlı özellik |
| **Librera Reader** | Çok biçimli, ince ayar, TTS, tema renkleri | Arayüz kalabalık, öğrenme eğrisi yüksek |
| **Moon+ Reader** | Zengin tema, TTS, eşitleme, istatistik | Ücretsiz sürümde reklam, PDF desteği EPUB kadar iyi değil |
| **Xodo PDF** | Not, çizim, bulut, birleştirme | Hesap/bulut zorunluluğu hissi, ücretsiz sürümde kısıtlar |
| **Adobe Acrobat Reader** | Güvenilir PDF, form/doldurma, tarama | Ağır, reklam/abonelik baskısı, TTS yok |
| **Foxit PDF Reader** | Hızlı, düzenleme | TTS yok, özellikler ücretli |
| **PDF Reader (Kdan)** | Dönüştürme, imza | Reklam yoğun, abonelik |
| **EBookDroid** | Açık kaynak, çok biçimli | Arayüz eski, bakım yavaş |
| **Lithium** | Sade EPUB okuyucu | PDF yok |
| **Google Play Books** | Bulut, eşitleme, doğal ses | PDF'te sınırlı raf, TTS ücretli/ülkeye bağlı |

## 2. Kitap Dinle'nin rakiplere göre daha iyi olduğu noktalar
- **Sadece işine yarayan iki ekran**: kitaplık + okuyucu. Menü ve özellik kalabalığı yok.
- **Ücretsiz doğal ses**: Edge neural sesleri API anahtarı istemez; internet yoksa
  cihaz TTS'ine kendiliğinden düşer. Rakiplerin çoğunda doğal ses ücretli/abonelikli.
- **Kilit ekranı + bildirim + widget**: önceki/next sayfa, oynat/duraklat, kitaplık, durdur;
  kulaklık media tuşu. Birçok ücretsiz okuyucuda yok.
- **Kaydet (rec)**: sayfayı WAV olarak kaydetme ve Kayıtlarım'dan dinleme.
- **Gerçek raf görünümü** ve kapak üzerinde yuvarlak yüzde.
- **Tema özgürlüğü**: lacivert metalik gece + gündüz, 4 neon vurgu rengi.
- **Tam çevrimdışı okuma**: PDF, kitaplık, kayıt ve cihaz sesi internetsiz çalışır.
- **Reklam dengesi**: sabit banner + 10 dk'da bir geçiş + ödüllü ile 30 dk reklamsız.

## 3. Eksikler ve sonraki adımlar (öncelik sırasıyla)
1. **Taranmış PDF (OCR)**: metin katmanı olmayan sayfalar sesli okunamaz; şu an kullanıcı
   uyarılıyor. Sonraki sürümde ML Kit / PaddleOCR ile isteğe bağlı OCR eklenebilir.
2. **PDF sayfasını koyulaştırma (gece modu)**: mevcut tema arayüzü koyulaştırıyor, PDF
   sayfasının kendisini değil. En çok istenen okuyucu özelliklerinden biri.
3. **Arama ve yer imi**: kitap içi metin arama, yer imi ve not ekleme yok.
4. **Uyku zamanlayıcısı**: “30 dk sonra durdur” gibi bir zamanlayıcı eklenmedi.
5. **Kütüphane içi arama**: 6-10 kitapta gerek yok; kitap sayısı artınca eklenmeli.
6. **Bulut yedek / eşitleme**: bilinçli olarak yok (sadelik + gizlilik).
7. **İleri/geri atlama**: cümle bazında 10 sn geri/ileri yok.
8. **Gerçek AdMob kimlikleri**: şu an Google test reklamları; gelir için değiştirilmeli.
9. **Tarama/çeviri/AI**: rakiplerde olan ama sade ürün felsefesine aykırı özellikler;
   ayrı uygulama (eski UMAY PDF Okuyucu) bu ihtiyacı karşılıyor.

## 4. Bu sürümde kapatılan istekler
- Kitaplıktaki “Kitaplığım” başlığı kaldırıldı; en üstte “Okumaya devam et” kartı
  (kapak, yüzde halkası, sayfa, Dinle/Duraklat + Oku).
- Tek raf + gerçek raf çizgisi + kitap kapağında yuvarlak yüzde.
- Silme, sola/sağa taşıma, favoriler filtresi.
- Sesli okuma: oynat/duraklat/durdur/kaydet, sesten bağımsız durdurma, kaldığı yerden
  devam, istenen sayfadan başlama, hız, ses türü, ücretsiz doğal ses + çevrimdışı motor.
- Kilit ekranı/bildirim denetimleri + ana ekran widget'ı.
- Sabit banner tüm ekranlarda; ödüllü reklam 30 dk reklamsız; 10 dk geçiş reklamı.
- Gece/gündüz + 4 neon vurgu rengi; internetsiz okuma.
