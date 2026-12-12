# Değişiklik Günlüğü

## 2.1.0 — 2026-12-13
**Arka planda gerçekten duyan, ChatGPT sesli modu gibi konuşan YAŞAR.**
- **"Hey Yaşar" artık ıskalamıyor:** kısa "hey/ey" kelimesi tanıyıcıda düşük puan alıyordu (ölçüldü: 0,37) ve gerçek seslenmeler reddediliyordu. Artık yalnızca "Yaşar/Yaşo" kısmının net olması yetiyor.
- **Arka planda ve ekran kapalıyken çalışır:** komut, uyandırma kelimesini duyan aynı mikrofondan dinleniyor, böylece Android'in arka plan mikrofon engeline takılmıyor. "Hey Yaşar"dan hemen sonra söylenenler de kaybolmuyor.
  - Emülatörde test edildi: uygulama arka plandayken "Hey Yaşar … yarın sabah yedide alarm kur" dendi, alarm kuruldu.
- **Uygulamayı kapatınca dinleme durur, pil yemez:** son uygulamalardan kaydırıp kapatınca dinleme biter (ayarlardan değiştirilebilir). Bildirime "Kapat" düğmesi eklendi.
- **"Dinle"ye basmak gerekmiyor:** uygulama açılınca kendiliğinden dinlemeye başlıyor.
- **Sustuktan sonra bekleme:** varsayılan 3 saniye, Ayarlar > Konuşma'dan 1-10 saniye arası seçilebilir. Düşünmek için duraklayıp devam edebilirsin, cümle birleştirilir.
- **Araya girme:** Yaşar konuşurken sen konuşmaya başlarsan susar ve seni dinler. "Yaşar dur" her şeyi durdurur.
- **Kişi eşleştirme düzeltildi:**
  - "Mervişime" diyince "Mervişimmm" kaydını buluyor. "Servis", "Derviş" ya da "Erdal" gibi alakasız kişileri önermiyor.
  - "Merve" yalnızca Merve'yi buluyor.
  - "Hangisi?" sorusuna verilen "birinci" cevabı artık yalnızca sayılan seçeneklerden seçiyor. Önceden başka birine mesaj gidebiliyordu.
  - Seçilen kişi hatırlanıyor, bir dahakine sorulmuyor.
- **Uzun mesajlar:** tarif gibi uzun bir mesaj onaylanırken baştan sona okunmuyor, kısaca söyleniyor. Mesajın tamamı ekranda kaydırılabilir şekilde görünüyor.
- **YouTube:** "YouTube'dan X aç" videoyu YouTube uygulamasında doğrudan açıp oynatıyor.
- **Hafıza:** "unutma" dediğin bilgiler her sohbette hatırlanıyor.
- **Daha az soru:** gereksiz "bu kişi mi?" soruları kaldırıldı. Uygulama içindeki işler, istenen şey açılana kadar sürdürülüyor.

## 2.0.0 — 2026-12-13
**Baştan tasarlanan, Gemini/ChatGPT tarzı YAŞAR.**
- **Yeni arayüz:** sohbet ekranı (mesaj balonları, biçimli yanıtlar, akan cevap, işlem kartları, satır içi onay kartı), yandan açılan sohbet listesi (arama, Bugün/Dün/Son 7 gün grupları, uzun basınca silme), selamlama ve öneri kartlı boş ekran, tek satırlık sorun uyarısı.
- **Canlı mod:** tam ekran sesli sohbet (Gemini Live gibi).
- **Yeni uyandırma paneli:** başka uygulamadayken alttan açılan kompakt kart, cevabı okunacak kadar ekranda tutar, "Sohbette devam et".
- **"Hey Yaşar", "Yaşo", "Hey Yaşo"** ile uyanır.
- **Uyanmama hatası düzeltildi:** dinleme servisi her başlatmada mikrofonu yeniden açıp kendi kendini sağırlaştırıyordu; artık tek kayıt kaynağı var. Uygulama açıldığında mikrofon izni ön planda alınır; Android mikrofonu arka planda kapatırsa bunu algılar ve tek dokunuşla düzeltir.
- **Kendiliğinden açılma azaltıldı:** yalnızca tamamlanmış ifadeler, kelime bazında güven eşiği; uzun bir cümlenin içinde geçen "Yaşar" uyandırmaz; 2 sn bekleme.
- **Pil:** akıllı dinleme. Tanıyıcı sadece konuşma sesi varken çalışır, sessizlikte işlemci neredeyse boşta.
- **Hız:** net telefon komutları (mesaj, arama, alarm, zamanlayıcı, fener, ses, medya) yapay zekaya gitmeden anında işlenir; sorulara cevap akarak gelir ve cümle cümle seslendirilir; Gemini Flash'ta "düşünme" kapalı; rehber önbelleği.
- **Sorulara daha iyi cevap:** bilgi/sohbet sorularında doğrudan, biçimli yanıt; bilmediğini uydurmaz.
- **Sohbet kuralı:** son mesajdan 30 dakika geçtiyse yeni sohbet, daha kısa sürede açılırsa kalınan yerden devam.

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
