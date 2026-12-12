# YAŞAR Mimarisi

YAŞAR, "Hey Yaşar" ile uyanan, Türkçe konuşan ve telefonu erişilebilirlik servisi üzerinden kullanan bir Android asistanıdır. Bu belge modülleri, veri akışını ve güvenlik sınırlarını anlatır. Kararların gerekçeleri `docs/ADR/` altındadır.

## Modüller

```
app ──► settings ──► voice ──► agent ──► llm ──► data ──► core
                                   └──► automation ─┘
```

| Modül | Sorumluluk | Önemli sınıflar |
|---|---|---|
| `core` | Ortak modeller, gizli bilgi maskeleyen log, tema, ses küresi animasyonu, acil durdurma | `RiskLevel`, `SecretMasker`, `YasarLog`, `EmergencyStop`, `VoiceOrb`, `YasarTheme` |
| `data` | Room (mesajlar, görev günlüğü, makrolar, takma adlar, bellek, kullanım), DataStore ayarları, Keystore ile şifreli anahtar deposu | `YasarDatabase`, `SettingsRepository`, `SecureKeyStore` |
| `llm` | Sağlayıcı soyutlaması, Gemini ve NVIDIA NIM istemcileri, model zinciri ve otomatik geçiş | `LlmProvider`, `GeminiProvider`, `NvidiaNimProvider`, `LlmRouter`, `ModelCapabilities` |
| `automation` | AccessibilityService, ekran ağacı sadeleştirici, eylem yürütücü, bildirim dinleyici, uygulama beceri paketleri | `YasarAccessibilityService`, `ScreenSimplifier`, `AccessibilityDeviceController`, `SkillPacks` |
| `agent` | Ajan döngüsü, araçlar, güvenlik politikası, prompt injection koruması, çevrimdışı anlayıcı, sistem prompt'u | `AgentLoop`, `ToolRegistry`, `SafetyPolicy`, `InjectionGuard`, `OfflineIntentParser` |
| `voice` | Foreground servis, Vosk ile uyandırma kelimesi, STT, TTS, oturum yönetimi, barge-in | `YasarVoiceService`, `VoskWakeWordEngine`, `WakePhraseMatcher`, `VoiceSession` |
| `settings` | Tüm ayar ekranları, model zinciri düzenleyici, kullanım paneli | `SettingsScreen`, `ChainEditor`, `UsagePage` |
| `app` | Giriş noktası, navigasyon, ana ekran, izin sihirbazı, uyanma paneli | `MainActivity`, `AssistantActivity`, `PermissionsScreen` |

## Ses hattı

```
Mikrofon (foreground service, type=microphone)
  → VoskWakeWordEngine: kısıtlı gramer ["hey yaşar", …, "[unk]"], tamamen cihazda
  → WAKE: ton + titreşim + AssistantActivity (alttan açılan panel, kilit ekranında da)
  → SpeechInput (Android SpeechRecognizer, tr-TR, kısmi sonuçlar, platform VAD'ı)
  → AgentLoop (LLM + araçlar)
  → SpeechOutput (Android TTS, cümle cümle, iptal edilebilir)
       ↳ konuşurken Vosk "dur/iptal/hey yaşar" için dinler (barge-in)
  → takip modu: N saniye uyandırma kelimesi olmadan dinlemeye devam
```

Mikrofonu aynı anda tek bileşen kullanır: `MicArbiter` arayüzü Vosk'u STT için durdurur, TTS sırasında barge-in gramerine geçirir ve oturum bitince uyandırma moduna döndürür.

## Ajan döngüsü (Gözlem → Plan → Eylem → Doğrulama)

1. Komut + bağlam (saat, ön plandaki uygulama, sadeleştirilmiş ekran, son konuşmalar) ile istek oluşturulur.
2. `LlmRouter` en güçlü uygun modeli seçer; model araç çağrısı döndürür.
3. Her çağrı için: `tool.prepare()` → eksik bilgi varsa `Clarify` (kullanıcıya sorulur) → `SafetyPolicy.decide()` → gerekirse sesli/ekranlı onay → çalıştırma.
4. Eylemden sonra ekran yeniden okunur ve sonuca eklenir; model beklenen durumu doğrular. `send_whatsapp` gibi araçlar doğrulamayı kendisi yapar (mesaj sohbette göründü mü).
5. Aynı eylem tekrar ederse model uyarılır; adım sınırına gelinirse dürüstçe durulur.
6. `finish` ile kısa sesli özet verilir.

Token tasarrufu: yalnızca son ekran tam gönderilir, eskileri işaretle değiştirilir; tek seferde en fazla bir görsel bağlamda tutulur.

## Ekranı anlama

- **Birincil:** erişilebilirlik ağacı → `ScreenSimplifier`: görünmeyenleri atar, satır içindeki metinleri tıklanabilir ebeveyne birleştirir, en fazla 120 numaralı öğe çıkarır. Şifre alanlarının metni hiç okunmaz.
- **İkincil:** `look_at_screen` → `takeScreenshot` (API 30+), 720 px genişliğe ölçekleme, numaralı kutular (Set-of-Mark), görsel destekli modele gönderim. Hassas ekranlarda görüntü gönderilmez.
- Ekran okuma, YAŞAR'ın kendi panelini değil alttaki uygulama penceresini hedefler (`targetRoot()`).

## LLM yönlendirme ve otomatik geçiş

- Sağlayıcı sırası (Gemini → NVIDIA veya tersi) ve kullanıcı sıralı model zinciri.
- Model listeleri API'den çekilir; yetenekler (araç, görsel, bağlam) model kimliğinden çıkarılır ve kullanıcı düzeltebilir. Hiçbir model adı sabit kodlanmamıştır.
- Hata → sonraki uygun model: 429/kota, 5xx, zaman aşımı, ağ, desteklenmeyen yetenek. `Retry-After` varsa ona uyulur, yoksa 30 sn'den başlayan üstel bekleme (en fazla 15 dk). 401/403 tüm sağlayıcıyı 10 dk dışarıda bırakır.
- Her istek zincirin tepesinden başlar; bekleme biten model otomatik olarak geri döner.
- Görsel gereken adımda yalnızca görsel destekli, araç gereken adımda yalnızca function calling destekleyen modeller denenir.
- Hepsi tükenirse `OfflineIntentParser` ile sınırlı mod: uygulama açma, arama, alarm, zamanlayıcı, fener, medya, ses, ekran görüntüsü.

## Güvenlik sınırları

| Katman | Nerede | Ne yapar |
|---|---|---|
| Risk sınıfları | araçlar + `SafetyPolicy.riskOfLabel` | Gönder/sil/paylaş YÜKSEK; öde/satın al/havale KRİTİK |
| Onay | `SafetyPolicy.decide` | YÜKSEK güvenilmemişse onay; KRİTİK her zaman onay; kullanıcının söylemediği alıcı/içerik her zaman onay |
| Hassas ekran | `ScreenSimplifier` + politika | Kara listedeki uygulama veya şifre alanı varken UI araçları reddedilir |
| Injection | `InjectionGuard` + sistem prompt'u | Ekran/bildirim içeriği `<UNTRUSTED>` içinde; talimat benzeri içerik görüldükten sonra görev boyunca her riskli işlem onay ister |
| Kilit | `KeyguardManager` | Kilitliyken yalnızca düşük riskli işlemler |
| Acil durdurma | `EmergencyStop` | Ses ("Yaşar dur"), bildirim DURDUR, ekrandaki kırmızı buton → ajan coroutine'i ve TTS anında iptal |
| Gizlilik | `SecureKeyStore`, `SecretMasker`, `data_extraction_rules.xml` | Anahtarlar AES-256-GCM/Keystore, loglarda maskeli, yedeklere dahil değil |

## Test ve değerlendirme

- Birim testleri: failover/cooldown, sağlayıcı ayrıştırma (MockWebServer), ekran sadeleştirici, Türkçe bulanık eşleme, risk sınıflandırma, injection koruması, kişi belirsizliği, çevrimdışı anlayıcı, evet/hayır ayrıştırma, uyandırma eşleştirici.
- `EvalRunnerTest`: 121 senaryo, gerçek `AgentLoop` + araçlar + politika sahte telefonda; canlı modda gerçek model zinciri. Rapor: `docs/EVAL_REPORT.md`.
