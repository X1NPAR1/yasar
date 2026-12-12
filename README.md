# YAŞAR — "Hey Yaşar" Türkçe Sesli Asistan

"Hey Yaşar" dediğinizde uyanan, Türkçe konuşan ve telefonunuzu sizin yerinize kullanan Android asistanı. Mesaj gönderir, arar, alarm kurar, uygulamaları açar ve ekranda gezinir. Riskli her işlemden önce sizden onay ister.

| Ana ekran | Asistan paneli | Ayarlar | Model zinciri |
|---|---|---|---|
| ![](docs/screenshots/02_home.png) | ![](docs/screenshots/03_assistant_panel.png) | ![](docs/screenshots/05_settings.png) | ![](docs/screenshots/10_chain.png) |

## Özellikler
- Cihaz üstü uyandırma kelimesi (Vosk; ses buluta yalnızca uyandıktan sonra gider)
- Gemini ve NVIDIA NIM, otomatik yedek modele geçiş
- Erişilebilirlik servisiyle tam telefon kontrolü, "Yaşar dur" ile acil durdurma
- Onay katmanı, bankacılık/2FA kara listesi, prompt injection koruması
- Anahtar olmadan da çalışan çevrimdışı komutlar

## Kurulum
[Releases](../../releases) sayfasından APK'yı indirip kurun. Ayrıntılar: [Kullanım Kılavuzu](docs/USER_GUIDE.md).

## Geliştirme
```
./gradlew testDebugUnitTest assembleDebug
```
Android 11+ (minSdk 30), Kotlin, Compose, Hilt, Room. Modüller: `core data llm automation agent voice settings app`.

## Belgeler
[Mimari](docs/ARCHITECTURE.md) · [ADR](docs/ADR) · [Değerlendirme](docs/EVAL_REPORT.md) · [Test raporu](docs/TEST_REPORT.md) · [Uyandırma kelimesi](docs/WAKEWORD_EVAL.md) · [Play politikası](docs/PLAY_POLICY.md) · [Araçlar](docs/TOOLING.md) · [Değişiklikler](CHANGELOG.md)
