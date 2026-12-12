# ADR 0004: Ajan stratejisi

**Durum:** Kabul edildi · 2026-12-12

## Karar
1. **Tek döngü, function calling:** ReAct benzeri gözlem → araç → gözlem. Ayrı bir "planlayıcı" modeli yok; plan modelin kendi araç dizisidir. Daha az gecikme ve token.
2. **Hızlı yol araçları önce:** `send_whatsapp`, `call_contact`, `set_alarm` gibi intent tabanlı araçlar UI otomasyonundan önce sunulur. WhatsApp için `wa.me/<numara>?text=` derin bağlantısı sohbeti mesajla açar; araç gönder düğmesine basar ve mesajın sohbette göründüğünü doğrular.
3. **Güvenlik kodda:** risk sınıflandırma, onay, hassas ekran reddi, kilit politikası ve injection yükseltmesi `SafetyPolicy`/`AgentLoop` içinde. Sistem prompt'u yardımcıdır, güvence değildir.
4. **Belirsizlik bir araç sonucudur:** `Prepared.Clarify` kullanıcıya sorulur, cevap aynı argümana yazılıp araç tekrar hazırlanır; model tahmin etmek zorunda kalmaz.
5. **Değerlendirme iki katmanlı:** pipeline modu (LLM'siz, deterministik, CI'da) ve canlı mod (gerçek zincir, anahtar varsa).

## Sonuçlar
- Model yanlış bir şey "isterse" bile onaysız yüksek riskli işlem yapılamaz (eval: 0).
- Uygulamaya özel beceriler `automation/src/main/assets/skills/*.json` olarak sürümlenir; uygulama güncellenip id'ler değişirse ajan genel otomasyona düşer.
