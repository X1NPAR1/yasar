# Değişiklik Günlüğü

## 1.2.0 — 2026-12-12
- **Sohbetler:** sohbet geçmişi listesi, yeni sohbet (+ düğmesi veya "yeni sohbet" demek), sohbete devam etme ve silme. Yaşar aynı sohbetteki son konuşmaları hatırlar ("ona da yaz", "az önceki" anlaşılır).
- **Rehber:** "Kocacım'a", "anneciğime", "Ali'ye" gibi ekli ve sevgi sözcüklü hitaplar rehberde bulunur ("Kocam ❤️", "Eşim", "Annem"). Onay sorusu numarayı da okur: "Kocam, 0532 123 45 67 kişisine ... yazayım mı?". Birden fazla eşleşmede numaralarla sorar. Rehber izni yoksa bunu söyler.
- **Mesaj ayrıştırma:** "X'e şunu yaz: ..." komutunda alıcı ve metin doğru ayrılır; metindeki isimler alıcı sanılmaz.
- **Ham kod cevapları düzeltildi:** model aracı metin olarak yazarsa (`send_whatsapp(...)`) gerçek işleme çevrilir, asla sesli okunmaz.
- **"Hey Yaşar" daha hızlı:** kısmi sonuçlarla anında uyanma, daha esnek güven eşiği, ek telaffuz varyantları.
- **Erişilebilirlik:** kapalıyken adım adım yardım (Android 13+ "kısıtlanmış ayar" dahil). Uygulama zorla durdurulunca Android bu izni siler; isteğe bağlı `WRITE_SECURE_SETTINGS` izniyle Yaşar onu kendisi geri açar. İzin yoksa WhatsApp sohbeti mesajla açılır ve kullanıcıya Gönder'e basması söylenir.
- **Güncelleme:** GitHub API sınırına takılınca yedek yoldan kontrol eder, hata nedenini gösterir.

## 1.1.0 — 2026-12-12
- **Otomatik güncelleme:** YAŞAR GitHub Releases'ı 6 saatte bir kontrol eder, yeni sürümü indirir, imzasını doğrular ve kurar.
  - İlk güncellemede Android bir kez "bu kaynaktan yüklemeye izin ver" izni ve kurulum onayı ister; sonraki güncellemeler (Android 12+) sorusuz kurulur.
  - Telefonda bir görev sürerken güncelleme beklenir.

## 1.0.0 — 2026-12-12
İlk sürüm.
- "Hey Yaşar" cihaz üstü uyandırma (Vosk), "Yaşar dur" acil durdurma, ekranda DURDUR düğmesi
- Türkçe konuşma tanıma ve sesli yanıt, takip modu, barge-in
- Gemini ve NVIDIA NIM desteği, sürükle-bırak model zinciri, otomatik yedeğe geçiş, kullanım paneli
- Erişilebilirlik servisiyle telefon kontrolü: dokunma, yazma, kaydırma, uygulama açma, Set-of-Mark ekran görüntüsü
- Hızlı araçlar: WhatsApp, SMS, arama, alarm, zamanlayıcı, medya, ayarlar
- Güvenlik: risk sınıfları, onay, bankacılık/2FA kara listesi, prompt injection koruması
- Anahtar olmadan çalışan çevrimdışı komut ayrıştırıcı
- 121 senaryoluk değerlendirme: 121/121 geçti
