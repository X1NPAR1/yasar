# ADR 0002: Uyandırma kelimesi motoru: Vosk kısıtlı gramer

**Durum:** Kabul edildi · 2026-12-12

## Bağlam
"Hey Yaşar" tamamen cihazda algılanmalı (prompt §2.2), FAR < 1/saat ve FRR < %5 hedeflenmeli, kullanıcı kendi sesiyle kişiselleştirebilmeli ve uygulama APK olarak ücretsiz dağıtılabilmeli.

## Seçenekler

| Seçenek | Artı | Eksi |
|---|---|---|
| **openWakeWord** (özel model) | Açık kaynak, küçük, düşük güç | "Hey Yaşar" için binlerce sentetik/gerçek Türkçe örnekle eğitim gerekir; bu ortamda eğitim verisi ve GPU yok. Android'de ONNX/TFLite boru hattını elle yazmak gerekiyor |
| **Picovoice Porcupine** | Olgun, çok düşük güç, özel kelime konsolu | Ticari lisans; ücretsiz katman AccessKey ve kullanıcı/cihaz sınırı gerektiriyor; Türkçe özel kelime için konsol eğitimi kullanıcının hesabına bağlı |
| **Vosk (Kaldi) + kısıtlı gramer** | Apache-2.0, Türkçe hazır model (vosk-model-small-tr-0.3, 32 MB), tamamen çevrimdışı, gramer çalışma anında değişebilir (barge-in için "dur" eklenebilir), kişiselleştirme kolay | Özel KWS modellerinden daha fazla CPU tüketir; model büyüklüğü APK'yı ~35 MB büyütür |

## Karar
Vosk, gramer = uyandırma varyantları + durdurma kelimeleri + `[unk]`. Türkçe modelin sözlüğünde "yaşar" bulunduğu doğrulandı (masaüstünde Vosk ile test; "yaşo" yoktu, uygulamanın adı da bu yüzden kullanıcı kararıyla YAŞAR oldu).

- Varsayılan varyantlar: `hey yaşar`, `hey yaşa`, `hey yaşam`, `ey yaşar`. Tek başına "yaşar" bilerek yok (aynı adlı bir kişiden söz edilince yanlış uyanmasın).
- Hassasiyet: kelime güven eşiği `0.95 − 0.55 × hassasiyet`; hassasiyet ≥ 0.7 iken kısmi sonuçlar da kabul edilir (daha hızlı, daha çok yanlış uyanma).
- Kişiselleştirme: kullanıcı 3 kez "Hey Yaşar" der; tanıyıcının bu sesten duyduğu 2-3 kelimelik ifadeler grammar'a eklenir.

## Sonuçlar
- Ses buluta yalnızca uyandıktan sonra gider.
- Pil tüketimi gerçek cihazda ölçülmeli (bkz. `docs/WAKEWORD_EVAL.md`); gerçekçi hedef boşta saatte %2-4. Hedef tutmazsa Porcupine için `WakeWordEngine` arayüzü arkasında ikinci bir uygulama eklenebilir.
