# YAŞAR Kullanım Kılavuzu

## Kurulum
1. GitHub Releases'tan `yasar-v1.0.0-release.apk` dosyasını telefona indirin.
2. Dosyaya dokunun; "Bilinmeyen kaynaklardan yükleme" izni isterse verin.
   Bilgisayardan: `adb install yasar-v1.0.0-release.apk`
3. Android 11 veya üstü gerekir.

## İlk açılış
İzin sihirbazı sırayla şunları ister:
- **Mikrofon** (uyandırma kelimesi için)
- **Bildirimler** (dinleme bildirimi)
- **Erişilebilirlik servisi**: Ayarlar > Erişilebilirlik > YAŞAR > Aç. Telefonu sizin yerinize kullanmak için gereklidir.
- **Rehber, telefon, SMS** (isteğe bağlı: arama ve mesaj)
- **Pil optimizasyonu muafiyeti**: Xiaomi, Samsung, Huawei gibi cihazlarda arka planda kapanmaması için. Sihirbaz üreticinize özel ayar sayfasını açar.

## API anahtarı
Ayarlar > Hesaplar'a Gemini (aistudio.google.com) ve/veya NVIDIA (build.nvidia.com) anahtarınızı girin. Anahtarlar cihazda şifreli saklanır. Anahtar yoksa basit komutlar (alarm, arama, uygulama açma) çevrimdışı çalışır.

## Kullanım
- **"Hey Yaşar"** deyin, bip sesinden sonra komutunuzu söyleyin.
- Örnekler:
  - "Annemi ara"
  - "Ahmet'e WhatsApp'tan akşam geliyorum yaz"
  - "Yarın sabah 7'ye alarm kur"
  - "YouTube'u aç, lofi müzik ara"
  - "Wi-Fi ayarlarını aç"
- **Durdurmak için:** "Yaşar dur" deyin ya da ekrandaki kırmızı DURDUR düğmesine basın.
- Mesaj gönderme, arama, satın alma gibi riskli işlemlerden önce YAŞAR sizden **sesli onay** ister. Ödeme ve şifre onayı kapatılamaz.

## Ayarlar
- **Ses:** uyandırma varyantları, hassasiyet, "Sesimi öğret", konuşma hızı
- **Modeller:** model zinciri, sürükleyerek sıralanır; biri hata verirse sıradakine geçilir
- **Güvenlik:** kara listedeki uygulamalar (bankacılık, 2FA) asla otomatik kontrol edilmez
- **Kullanım:** sağlayıcı ve model bazında istek ve token sayıları
- **Gizlilik:** tüm verileri sil

## Uyandırma
"Hey Yaşar", "Yaşo" veya "Hey Yaşo" deyin. Üst çubuktaki nokta yeşilse ("Dinliyor") Yaşar sizi duyuyor. Kırmızı ("Duyamıyor") ise Android mikrofonu arka planda kapatmıştır: uyarı satırındaki "Düzelt"e dokunun.
Ekran kapalıyken de dinler; konuşma yokken tanıyıcı çalışmaz, bu yüzden pil tüketimi düşüktür.

## Canlı mod
Yazı kutusunun yanındaki dalga simgesine dokunun: tam ekran sesli sohbet açılır. Kapatmak için kırmızı düğme.

## Sohbetler
Son mesajdan 30 dakikadan fazla geçtiyse yeni bir sohbet başlar; daha kısa sürede dönerseniz kaldığınız yerden devam eder. Sol üstteki menüden eski sohbetleri arayabilir, açabilir veya uzun basıp silebilirsiniz.
- Üstteki **+** yeni sohbet açar ("yeni sohbet" demek de olur); saat simgesi eski sohbetleri listeler. Birine dokunarak devam edebilir, çöp kutusuyla silebilirsin.
- Yaşar aynı sohbetteki son konuşmaları hatırlar.

## Rehber ve hitaplar
"Kocacım'a yaz", "anneciğimi ara" gibi hitaplar rehberdeki "Kocam", "Eşim", "Annem" kayıtlarıyla eşleşir. Yaşar göndermeden önce kişiyi ve numarasını okuyup onay ister. Rehber izni gerekir.

## Erişilebilirlik kapanıyorsa
Uygulamayı "zorla durdur"mak veya RAM temizleyiciler Android'in erişilebilirlik iznini kapatmasına yol açar. Kalıcı çözüm için bilgisayardan bir kez:
```
adb shell pm grant com.x1npar1.yasar android.permission.WRITE_SECURE_SETTINGS
```
Bundan sonra Yaşar her açılışta izni kendisi geri açar. Android 13+ izin açılmıyorsa: Ayarlar > Uygulamalar > YAŞAR > ⋮ > "Kısıtlanmış ayarlara izin ver".

## Otomatik güncelleme
YAŞAR yeni sürümleri GitHub'dan kendisi kontrol eder (6 saatte bir) ve kurar. Ana ekranda bir güncelleme kartı görünür.
- İlk seferde **İzin ver** düğmesine basın ve "Bu kaynaktan yüklemeye izin ver"i açın. Android bir kez kurulum onayı ister.
- Sonraki güncellemeler Android 12 ve üstünde sorulmadan kurulur.
- Yalnızca aynı anahtarla imzalanmış APK'lar kurulur; başka bir dosya reddedilir.

## Sorun giderme
| Sorun | Çözüm |
|---|---|
| Uyanmıyor | Bildirimde "Dinliyor" yazıyor mu? Hassasiyeti artırın, "Sesimi öğret"i kullanın |
| Sık yanlış uyanıyor | Hassasiyeti düşürün |
| Bir süre sonra çalışmıyor | Pil optimizasyonunu kapatın, uygulamayı son uygulamalarda kilitleyin |
| "Model hatası" | Ayarlar > Hesaplar'da anahtarı test edin; zincire ikinci bir model ekleyin |
