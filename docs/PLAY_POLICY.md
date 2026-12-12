# Google Play Politikası Notları

YAŞAR şu an **sideload APK** olarak dağıtılıyor. Play Store'a konmak istenirse gereken beyan ve değişiklikler:

## AccessibilityService
- Play, erişilebilirlik API'sini yalnızca engelli kullanıcılara yardım eden veya açıkça izin verilen kullanım alanlarında kabul eder. Genel amaçlı "telefonu benim yerime kullan" ajanı, gözden geçirmede reddedilme riski taşır.
- Gerekenler:
  - Play Console > Uygulama içeriği > **Erişilebilirlik API'si beyanı**: ne yapıldığı, hangi verilerin okunduğu, kullanıcıya nasıl gösterildiği.
  - Uygulama içinde, servis açılmadan önce **belirgin açıklama ve onay** ekranı (izin sihirbazındaki metin bunun temelidir; Play için ayrı bir "Kabul ediyorum" adımı eklenmeli).
  - `isAccessibilityTool` yalnızca birincil amaç engellilik desteğiyse `true` yapılabilir; YAŞAR için bu doğru olmaz.
  - Mağaza girişinde erişilebilirlik kullanımını gösteren kısa video.

## Diğer izinler
| İzin | Play gereksinimi |
|---|---|
| `SEND_SMS`, `CALL_PHONE` | SMS/Arama İzinleri beyan formu; varsayılan SMS/telefon uygulaması olmayan uygulamalarda genelde reddedilir. Play sürümünde kaldırılıp `ACTION_SENDTO`/`ACTION_DIAL` yedeği kullanılmalı (kod zaten bu yedeğe düşüyor). |
| `FOREGROUND_SERVICE_MICROPHONE` | Foreground servis türü beyanı + video: sürekli dinlemenin kullanıcıya görünür bildirimle yapıldığı |
| `QUERY_ALL_PACKAGES` | Kullanılmıyor; `<queries>` ile launcher etkinlikleri sorgulanıyor |
| `SYSTEM_ALERT_WINDOW` | Gerekçe beyanı; isteğe bağlı |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Yalnızca kabul edilen kullanım alanlarında; sesli asistan için gerekçelendirilebilir, ama Play sürümünde kaldırılması daha güvenli |
| `USE_FULL_SCREEN_INTENT` | Android 14+ yalnızca alarm/arama uygulamalarına otomatik verilir; Play sürümünde kaldırılmalı |

## Veri güvenliği formu
- Toplanan: ses (yalnızca uyandıktan sonra, STT sağlayıcısına), ekran içeriği (komut sırasında seçilen LLM sağlayıcısına), kişiler (cihazda).
- Paylaşılan: kullanıcının seçtiği LLM sağlayıcısı (Google Gemini / NVIDIA). Şifreleme: aktarımda TLS.
- Kullanıcı veriyi silebilir: Ayarlar > Gizlilik > Tüm verileri sil.

## Önerilen Play varyantı
Gradle'da `play` flavor: SMS/arama/tam ekran intent izinleri kaldırılır, erişilebilirlik onay adımı eklenir, bankacılık kara listesi kapatılamaz yapılır.
