# Kitap Dinle — Play Console'a Yükleme Adımları

Hazır dosya: `cikti/Kitap-Dinle-1.3.aab` (imzalı, `jarsigner` doğrulandı, versionCode 4).
İmza anahtarı: `app/GUNCELLEME_ANAHTARLARI/umay-release.jks` + `app/keystore.properties`
(depoda yok, kaybetme).

## Durum (29 Aralık 2026)
- Play Developer API erişimi var (`umay-play-verify@...` servis hesabı
  `com.umay.pdfreader` ve `com.cengiz.canlitv` uygulamalarını görebiliyor).
- `com.umay.listenbook` Play hesabında **henüz yok** (API 404 döndürüyor). Play API ile
  yeni uygulama oluşturulamaz; ilk kez Play Console ekranından oluşturulmalıdır.
- Uygulama oluşturulduktan sonra ilk AAB yüklemesi, kapalı test sürümü ve test kullanıcı
  listesi Play Developer API ya da Play Console üzerinden yapılabilir.

## 1. Play Console'da uygulamayı oluştur
1. https://play.google.com/console → **Uygulamalar → Uygulama oluştur**.
2. Alanlar:
   - Uygulama adı: `Kitap Dinle: Sesli PDF Oku`
   - Varsayılan dil: Türkçe
   - Uygulama türü: Uygulama
   - Ücretsiz
3. Beyanlar:
   - Reklam içeriyor: **Evet**
   - Uygulama erişimi: **Tüm işlevler ücretsiz**
4. **Uygulama oluştur**'a bas. Paket adı ilk AAB yüklenince `com.umay.listenbook` olur.

## 2. Mağaza kaydı
- **Ana mağaza girişi → Mağaza ayarları**:
  - Mağaza metinleri: `docs/PLAY-MAGAZA-METINLERI.md`
  - Uygulama simgesi 512x512, öne çıkan görsel 1024x500, en az 2 telefon görseli
    (`docs/ekran-gorselleri/`).
  - Kategori: Kitaplar ve Referans (ya da Eğitim)
  - Gizlilik politikası URL'si: GitHub Pages açıldıktan sonra
    `https://turuncuzebra.github.io/listen-book/gizlilik.html`
    (dosya: `docs/gizlilik.html`).

## 3. Zorunlu formlar (Uygulama içeriği)
- **Veri güvenliği:** `docs/PLAY-MAGAZA-METINLERI.md` → 5. bölüm.
- **İçerik derecelendirmesi:** anket doldur (şiddet/cinsellik/dil yok, kullanıcı içeriği yok).
- **Hedef kitle:** 13+.
- **Reklamlar:** Evet.
- **Hükümet / finans / sağlık:** Hayır.

## 4. İlk AAB ve kapalı test
1. **Test ve yayınlama → Kapalı test → Yeni sürüm**.
2. `cikti/Kitap-Dinle-1.3.aab` dosyasını yükle. Play App Signing'i kabul et.
3. Sürüm notları:
   ```
   Kitap Dinle 1.3: okunan cümle koyu turuncu satırda büyük yazıyla görünür; sonraki cümleler
   arka planda hazırlanır; uzun okumada durma hatası düzeltildi; kaldığın cümleden devam;
   biten kitapta “Dinle” kitabı baştan başlatır; “Durdur” sonrası durum doğru gösterilir;
   rafın üstünde neon çizgi ve derinlikli raf arka fonu; uygulamanın adı Kitap Dinle oldu.
   ```
4. Test kullanıcıları: `docs/KAPALI-TEST-KULLANICILARI.md` listesini yapıştır.
5. İncelemeye gönder → yayına al (kapalı test).

## 5. Test bağlantısı ve duyuru
- Test bağlantısı:
  `https://play.google.com/apps/testing/com.umay.listenbook`
- Mail metni: `docs/test-mail-metni.txt` (bağlantı yayına alınınca içine yazılır).
- 12 test kullanıcısı + 14 gün sonra **Üretim → Üretime geç** başvurusu.

## 6. Gerçek reklam geliri (sonradan)
1. https://admob.google.com → Uygulama ekle → Android → Kitap Dinle.
2. Uygulama kimliği ve banner / geçiş / ödüllü reklam birimleri oluştur.
3. `app/local.properties` (veya ortam değişkenleri) içine yaz:
   ```
   admob.appId=ca-app-pub-XXXX~YYYY
   admob.banner=ca-app-pub-XXXX/1111
   admob.interstitial=ca-app-pub-XXXX/2222
   admob.rewarded=ca-app-pub-XXXX/3333
   ```
4. `./gradlew bundleRelease` ile yeni AAB üret. Şimdiki AAB Google test reklamlarını içerir.
5. Play Console → Uygulama içeriği → **Reklam kimliği** beyanı ve AdMob'un
   `app-ads.txt` gereksinimleri varsa tamamla.
6. Uygulama içinde reklamlar Google test reklamı olarak görünür; canlıya çıkmadan önce
   gerçek kimliklerle derle.

## Doğrulama komutları
```bash
jarsigner -verify cikti/Kitap-Dinle-1.3.aab
aapt dump badging cikti/Kitap-Dinle-1.3.apk | head -5
```
Beklenen: `package: name='com.umay.listenbook' versionCode='4' versionName='1.3-kitapdinle'`.
