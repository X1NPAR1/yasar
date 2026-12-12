# Uyandırma Kelimesi Değerlendirmesi

Motor: Vosk `vosk-model-small-tr-0.3` + kısıtlı gramer (bkz. ADR 0002).

## Yöntem
1. **Pozitif set:** 5 konuşmacı × 20 "Hey Yaşar" (sessiz oda, TV açık, sokak, araba, 2 m mesafe) → FRR.
2. **Negatif set:** 8 saat Türkçe podcast/TV + gündelik konuşma (içinde "Yaşar" adı geçen konuşmalar dahil) → FAR/saat.
3. **Pil:** ekran kapalı, uyandırma açık, 8 saat; Ayarlar > Pil ve `dumpsys batterystats` ile.
4. Hassasiyet 0.3 / 0.5 / 0.7 için tekrarlanır.

## Sonuçlar
| Ölçüm | Hedef | Emülatör | Gerçek cihaz |
|---|---|---|---|
| Model yükleme | — | ✅ yüklendi, dinliyor | beklemede |
| "yaşar" sözlükte | var | ✅ masaüstü Vosk ile doğrulandı | — |
| FRR | < %5 | ölçülemez (emülatörde mikrofon yok) | **beklemede** |
| FAR | < 1/saat | ölçülemez | **beklemede** |
| Pil (boşta) | %2–4/saat | ölçülemez | **beklemede** |

Gerçek cihaz ölçümleri kullanıcı tarafından yapılmalıdır; yukarıdaki yöntemle doldurulabilir. Yanlış uyanma fazlaysa Ayarlar > Ses > Hassasiyet düşürülür veya "Sesimi öğret" kullanılır.
