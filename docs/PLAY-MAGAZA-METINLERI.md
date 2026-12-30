# Kitap Dinle — Play Console Mağaza Metinleri

Uygulama: **Kitap Dinle** · Paket: `com.umay.listenbook` · Sürüm 1.4 (versionCode 5)
Kategori önerisi: Kitaplar ve Referans (alternatif: Eğitim)
Gizlilik politikası URL'si (GitHub Pages açıldıktan sonra):
`https://turuncuzebra.github.io/listen-book/gizlilik.html`

## 1. Uygulama adı (en fazla 30 karakter)
```
Kitap Dinle: Sesli PDF Oku
```

## 2. Kısa açıklama (en fazla 80 karakter)
```
PDF kitaplarını dinle: sesli okuma, okunan cümleyi takip et, raf, kilit ekranı, gece/gündüz.
```

## 3. Tam açıklama (en fazla 4000 karakter)
```
Kitap Dinle, PDF kitaplarını okumak ve dinlemek için sade, hızlı bir okuyucudur. Kitaplarını rafa koyarsın; okumaya kaldığın yerden devam edersin, istersen uygulama kitabı senin için sesli okur. Kitaplıkta Dinle kitabı sesli okur, Oku ise kitabı açar ve sayfaları gösterir.

SESLİ OKUMA
• Okuyucuda ▶ Sesli oku, ■ Durdur, ⏺ Kaydet düğmeleri
• Okunan cümle, sayfanın altında koyu turuncu satır olarak büyük yazıyla görünür
• Sonraki cümleler arka planda hazırlanır; okuma kesintisiz sürer
• Cihaz sesiyle çevrimdışı okuma (internet gerekmez)
• İnternet varsa ücretsiz doğal ses (Kadın, Erkek, Çok dilli, Arapça)
• 0.75x – 2.0x okuma hızı
• Kaldığın sayfadan ve kaldığın cümleden devam etme
• İstediğin sayfaya git, oradan dinlemeye başla
• Ses sonraki sayfaya geçince ekran da otomatik ilerler

KİLİT EKRANI VE WIDGET
• Kilit ekranı ve bildirimde önceki sayfa, oynat/duraklat, sonraki sayfa, kitaplık ve durdur
• Kulaklık play/pause tuşu desteklenir
• Ana ekran için 4x1 widget: kitap adı, sayfa/yüzde, oynat/duraklat
• Ekran kapalıyken okuma devam eder

KİTAPLIK VE RAF
• Tek raf: kitaplar neon çizgili, derinlikli rafın içinde yan yana
• “Okumaya devam et” kartı: kapak, yüzde, sayfa ve Dinle/Oku düğmeleri
• Kapak üzerinde yuvarlak okuma yüzdesi
• Tümü ve ★ Favoriler filtresi
• Kitapları sola/sağa taşıyarak sıralama, favorilere ekleme, baştan başlatma, silme
• PDF ekleme ve otomatik kapak

KİŞİSELLEŞTİRME
• Gece (lacivert) ve Gündüz teması
• 4 neon vurgu rengi: Turuncu, Yeşil, Elektrik Mavisi, Altın
• Kayıtlarım: kaydettiğin sayfa seslerini dinle veya sil

OKUMA
• Sayfa kaydırıcısı, önceki/sonraki, iki parmakla yakınlaştırma
• Kitaplar telefonda kalır; PDF dosyaları yüklenmez
• Çevrimdışı çalışır; internet yalnız reklam ve doğal ses için kullanılır

REKLAM
• Alt kısımda sabit banner
• En fazla 10 dakikada bir geçiş reklamı
• İstersen ödüllü reklam izleyerek 30 dakika reklamsız oku

Gizlilik politikası: https://turuncuzebra.github.io/listen-book/gizlilik.html
```

## 4. Görseller
- Uygulama simgesi: 512x512 PNG (mevcut `ic_launcher` kaynağından üretilecek)
- Öne çıkan görsel: 1024x500 PNG
- Telefon ekran görüntüleri (en az 2, önerilen 4-5):
  `docs/ekran-gorselleri/lb_main.jpg`, `lb_reader.jpg`, `lb_settings.jpg`,
  `lb_main_light.jpg`, `lb_recordings.jpg`
- 7 inç / 10 inç tablet görselleri: isteğe bağlı

## 5. Play Console form cevapları
- **Reklam içeriyor mu?** Evet (Google AdMob).
- **Uygulama erişimi:** Tüm işlevler ücretsiz, kısıt yok.
- **Hedef kitle:** 13+ (çocuklara yönelik değil).
- **İçerik derecelendirmesi:** Anket doldur; şiddet/cinsellik/dil yok, kullanıcı içeriği yok.
  Beklenen: Herkes (PEGI 3 / ESRB Everyone) veya 13+.
- **Veri güvenliği:**
  - Toplanan/ paylaşılan veri: Reklam kimliği (AdMob reklamları için), uygulama içi
    etkileşim/performans verisi (AdMob). Uygulama sunucusu yoktur.
  - Veriler şifreli iletimde: Evet (Google SDK'ları HTTPS kullanır).
  - Silme talebi: Uygulama içinde kitap silme ve uygulamayı kaldırma.
  - Bağımsız güvenlik incelemesi: Hayır.
- **Hükümet uygulaması mı?** Hayır. **Finansal ürün mü?** Hayır. **Sağlık uygulaması mı?** Hayır.
- **Hassas izinler:** Yok (mikrofon, konum, kamera, kişiler, SMS, depolama istenmez).
- **Uygulama erişimi için test hesabı:** Gerekmez.

## 6. Kapalı test
- Play Console → Test ve yayınlama → Kapalı test → Yeni test kullanıcı listesi.
- Test kullanıcısı e-postaları: `docs/KAPALI-TEST-KULLANICILARI.md`.
- Test bağlantısı (uygulama Play'e yüklenip kapalı test yayına alınınca):
  `https://play.google.com/store/apps/details?id=com.umay.listenbook`
  (Test için: `https://play.google.com/apps/testing/com.umay.listenbook`)
- Kişisel geliştirici hesapları için üretim erişimi: **12 test kullanıcısı** ile kapalı test
  ve **14 kesintisiz gün** şartı vardır. Kullanıcılar uygulamayı silmemeli, birkaç kez açmalı.
