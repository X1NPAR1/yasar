# ADR 0003: STT ve TTS

**Durum:** Kabul edildi · 2026-12-12

## Karar
- **STT:** Android `SpeechRecognizer` (tr-TR). Ayarlardan "Cihaz üstü" seçilirse `createOnDeviceSpeechRecognizer` (API 31+, Türkçe paket yüklüyse). Konuşma sonu tespiti (VAD) platformun kendi sessizlik algılamasıdır (1,5 sn).
- **TTS:** Android `TextToSpeech` (tr-TR), `USAGE_ASSISTANT` ses odağı, cümle cümle sıraya alma. İptal edilebilir: barge-in ve acil durdurma anında keser.

## Gerekçe
Ücretsiz, anahtar gerektirmiyor, gecikme düşük ve Türkçe kalitesi iyi. Gemini ses girişi / NVIDIA Riva / Whisper `SttEngine` ve `TtsEngine` enum'larıyla ayar modeline yer açılarak ertelendi; ilk sürümde ek API maliyeti ve gizlilik yüzeyi istemedik.

## Sonuçlar
- Google uygulaması veya uyumlu bir konuşma tanıma servisi olmayan cihazlarda (bazı Huawei) STT çalışmaz; izin sihirbazı bunu kontrol etmeli (sonraki sürüm).
- Barge-in, TTS sırasında Vosk'un "dur / iptal / hey yaşar" duymasıyla yapılır; serbest konuşmayla kesme yoktur (yankı riskine karşı bilinçli tercih).
