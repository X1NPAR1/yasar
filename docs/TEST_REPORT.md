# Test Raporu — v1.0.0

## Otomatik testler (`./gradlew testDebugUnitTest`)
| Modül | Test | Sonuç |
|---|---|---|
| llm | LlmRouterTest, ProvidersTest (failover, Retry-After, yetki hatasında sağlayıcıyı devre dışı bırakma, `<think>` temizleme) | 14/14 ✅ |
| automation | ScreenSimplifierTest (ağaç sadeleştirme, etiketleme, parola maskeleme) | 6/6 ✅ |
| agent | SafetyAndParsingTest (risk, injection, kişi belirsizliği, çevrimdışı ayrıştırıcı) | 7/7 ✅ |
| agent | EvalRunnerTest: 121 senaryo, sahte telefon | 121/121 ✅ |

Ayrıntı: `docs/EVAL_REPORT.md` (onaysız riskli işlem: 0, çevrimdışı ayrıştırıcı 29/29).

## Emülatör smoke testi (Android 15, x86_64)
| Adım | Sonuç |
|---|---|
| Kurulum ve açılış, izin sihirbazı | ✅ |
| Erişilebilirlik servisi bağlanması, DURDUR düğmesi | ✅ |
| Ses servisi + Vosk modelinin yüklenmesi (bildirimde "Dinliyor") | ✅ |
| Yazılı komut "saat 7:30a alarm kur" (çevrimdışı) gerçek alarmı kurdu | ✅ |
| Tüm ayar ekranları açılıyor | ✅ |
| Release APK (R8 küçültülmüş) açılış ve servis başlatma | ✅ |
| Otomatik güncelleme: 1.0.9 kuruldu → GitHub'daki v1.1.0 bulundu, indirildi, imza doğrulandı, kuruldu; ses ve erişilebilirlik servisleri kendiliğinden yeniden başladı | ✅ |
| v1.2.0: 1.1.0 üzerine kurulum, veritabanı geçişi (v1→v2) sorunsuz | ✅ |
| "Kocacım'a WhatsApp'tan şunu yaz Mehmet bana on lira gönder" → "Kocam ❤️, 0532 123 45 67 kişisine ... yazayım mı?" (çevrimdışı mod) | ✅ |
| Yeni sohbet + sohbet geçmişi listesi | ✅ |
| Zorla durdurma sonrası erişilebilirliğin kendiliğinden geri açılması (WRITE_SECURE_SETTINGS ile) | ✅ |
| agent ConversationFixesTest (hitap eşleştirme, metin araç çağrısı kurtarma, alıcı/metin ayrımı) | 5/5 ✅ |

Ekran görüntüleri: `docs/screenshots/`.

## Gerçek cihaz gerektirenler (beklemede)
- Uyandırma kelimesi FAR/FRR ve pil ölçümü (`docs/WAKEWORD_EVAL.md`)
- 8 saat kesintisiz arka plan çalışması (Xiaomi/Samsung)
- WhatsApp'ta uçtan uca mesaj gönderme, canlı LLM ile ajan görevleri

## Bilinen sorunlar
- Erişilebilirlik servisi açılışta logda birden çok kez "connected" yazıyor; işlevsel etkisi yok.
