# ADR 0001: minSdk 30, targetSdk 35

**Durum:** Kabul edildi · 2026-12-12

## Bağlam
Ajan, görsel katman için `AccessibilityService.takeScreenshot` kullanıyor; bu API 30'da geldi. API 29'da ekran görüntüsü için MediaProjection gerekir: her oturumda kullanıcı izni ve ayrı bir foreground servis.

## Karar
minSdk = 30 (Android 11), targetSdk = compileSdk = 35.

## Sonuçlar
- Tek bir ekran görüntüsü yolu; MediaProjection izin akışı yok.
- `SpeechRecognizer.createOnDeviceSpeechRecognizer` (31+) çalışma zamanında kontrol edilir.
- Android 10 cihazlar desteklenmez (2026 itibarıyla aktif cihazların küçük bir kısmı).
- targetSdk 35 nedeniyle mikrofon foreground servisi Android 14+ kısıtlarına tabidir; bkz. ADR 0005.
