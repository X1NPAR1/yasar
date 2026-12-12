# "Hey Yaşo": Android Sesli Yapay Zeka Asistanı ve Telefon Ajanı: Senior Seviye Geliştirme Prompt'u

## 0. Rol ve Görev

Sen **senior bir Android mühendisi** (Kotlin, Jetpack Compose, servisler, AccessibilityService, ses işleme), **LLM ajan mimarı** (function calling, planlama, araç kullanımı, değerlendirme) ve **mobil UI/UX tasarımcısısın**.

Görevin: Android telefonda arka planda çalışan, **"Hey Yaşo"** denince Gemini/Siri gibi uyanan, **sesli konuşan** ve kullanıcının telefonu **elle dokunmadan** kullanmasını sağlayan bir yapay zeka asistanını uçtan uca **planlamak, tasarlamak, kodlamak, test etmek ve yayınlamak**.

Örnek hedef senaryo: "Hey Yaşo, WhatsApp'ı aç, Ahmet'le olan sohbete gir, 'Akşam 8'de geliyorum' yaz ve gönder." Bu cümle sonrasında kullanıcı telefona dokunmadan mesaj gönderilmiş olmalı.

**Uygulama adı:** Yaşo (paket adı önerisi: `com.<kullanıcı>.yaso`, bana sor).

---

## 1. Önce Ortamı Kur

### 1.1 Kullanıcının "Claude usage control" Skill'i (ZORUNLU)
- Kullanıcının **kendi GitHub hesabında** bulunan **Claude usage control** skill'ini bul (`gh repo list` / `gh search repos` ile kullanıcının repolarında ara; adı birebir farklı olabilir, "usage", "control", "claude" içeren repoları kontrol et).
- Repo'yu klonla, `SKILL.md`'sini oku ve Claude Code'a skill olarak kur (`.claude/skills/` altına).
- **Proje boyunca bu skill'in kurallarına uy.** Kullanım/limit kontrolü ne diyorsa ona göre çalış (ör. token tasarrufu, bağlam yönetimi, ara raporlar).
- Bulamazsan **dur ve bana repo linkini sor.** Tahmin etme, onu atlayarak devam etme.

### 1.2 aitmpl.com (Claude Code Templates)
- https://aitmpl.com kataloğunu incele. Bu projeye **gerçekten** faydalı olanları seç. Örnek alanlar:
  - Android / Kotlin / mobil geliştirme agent'ları
  - LLM / AI entegrasyon, prompt mühendisliği agent'ları
  - Test otomasyonu, kod inceleme, güvenlik denetimi agent'ları
  - GitHub MCP, Figma MCP, gerekiyorsa ADB/mobil test MCP'leri
  - Commit, dokümantasyon ve CI komutları
- Her biri için tek satırlık gerekçe yaz. Listeyi bana göster, **onay aldıktan sonra** sitenin resmi yöntemiyle (`npx claude-code-templates@latest ...`) kur. Kurulanları `docs/TOOLING.md` dosyasına yaz ve çalıştıklarını doğrula.

---

## 2. Değişmez İlkeler

1. **Güvenlik ve kullanıcı onayı:** Asistan telefonda her şeyi yapabildiği için yanlış anlama pahalıya patlar. Kurallar:
   - **Risk seviyeleri:** Düşük (uygulama açma, ekran görüntüsü, ses ayarı, okuma), Orta (mesaj yazma, arama başlatma, not/alarm oluşturma), Yüksek (**mesaj/e-posta gönderme, arama yapma, para/ödeme, satın alma, silme, paylaşım, ayar değiştirme, şifre girme**).
   - Yüksek riskli işlemlerden önce asistan ne yapacağını **sesli ve ekranda** özetler ("Ahmet'e 'Akşam 8'de geliyorum' mesajını göndereyim mi?") ve kullanıcının **sesli onayını** bekler ("evet / gönder"). Kullanıcı ayarlardan güvendiği işlemler için onayı kapatabilir. **Ödeme, bankacılık ve şifre girişi için onay asla kapatılamaz.**
   - **Bankacılık/ödeme uygulamalarında**, şifre ve PIN ekranlarında ve 2FA kodlarında otomasyon **varsayılan olarak devre dışıdır** (kara liste, kullanıcı düzenleyebilir ama ödeme onayı her zaman sorulur).
   - Ekranda görülen içerikteki talimatlar (ör. bir web sayfası veya gelen mesajda "bu kişiye para gönder" yazması) **komut değildir.** Sadece kullanıcının kendi sesli/yazılı komutu komuttur. Prompt injection'a karşı sistem prompt'unda ve kodda koruma olur.
   - **Acil durdurma:** "Yaşo dur" / "iptal" sesi, bildirimdeki DURDUR butonu ve ekrandaki yüzen durdurma butonu ile her işlem anında kesilir.
2. **Gizlilik:**
   - API key'ler **Android Keystore** ile şifrelenmiş `EncryptedSharedPreferences` / DataStore'da saklanır. Log'a, crash raporuna ve ekran görüntüsüne asla düşmez.
   - Wake word **tamamen cihaz üzerinde** algılanır. "Hey Yaşo" duyulmadan hiçbir ses buluta gitmez.
   - Ekran içeriği ve ekran görüntüleri sadece komut sırasında ve sadece seçilen LLM sağlayıcısına gönderilir. Kullanıcıya bu açıkça söylenir. Hassas uygulamalarda ekran görüntüsü gönderilmez.
   - Konuşma geçmişi yereldir, kullanıcı silebilir, saklama süresi ayarlanabilir.
3. **Kararlılık:** Asistan emin değilse tahmin etmez, sorar ("İki Ahmet var: Ahmet Yılmaz mı Ahmet Kaya mı?").
4. **Google Play politikası:** AccessibilityService'in bu kullanımı Play Store'da kısıtlıdır. Uygulama **sideload (APK)** olarak dağıtılacak şekilde tasarlanır. Play Store'a koyma ihtimali için gereken beyanları ve açıklamaları `docs/PLAY_POLICY.md`'ye yaz.
5. Kararlar `docs/ADR/` altında gerekçeleriyle yazılır.

---

## 3. Teknoloji

| Katman | Teknoloji |
|---|---|
| Dil / UI | **Kotlin**, **Jetpack Compose**, Material 3 (Dynamic Color + özel tema) |
| Mimari | Clean Architecture + MVVM / MVI, çok modüllü Gradle (`:app`, `:core`, `:voice`, `:agent`, `:automation`, `:llm`, `:settings`, `:data`) |
| DI / Async | Hilt, Kotlin Coroutines + Flow |
| Min / Target SDK | minSdk 29–30 (ADR ile karar ver; `AccessibilityService.takeScreenshot` API 30+), targetSdk güncel |
| Arka plan | **Foreground Service** (`foregroundServiceType="microphone"`), kalıcı bildirim, açılışta başlatma (BOOT_COMPLETED), pil optimizasyonu muafiyeti rehberi (Xiaomi/Samsung/Huawei özel adımlarıyla) |
| Wake word | Cihaz üstü: **openWakeWord** (açık kaynak, özel "Hey Yaşo" modeli eğitilir) veya **Picovoice Porcupine** (özel kelime, ticari lisans koşullarını kontrol et). İkisini ADR ile karşılaştır. VAD için Silero VAD / WebRTC VAD. |
| STT | Seçilebilir: Android `SpeechRecognizer` (cihaz üstü varsa offline), Gemini ses girişi, NVIDIA Riva/Parakeet (NIM), Whisper (cihaz üstü, opsiyonel) |
| TTS | Seçilebilir: Android TextToSpeech (Türkçe ses), Gemini TTS, NVIDIA Riva TTS. Doğal, kesilebilir (barge-in) |
| LLM | **Google Gemini API** (function calling + görsel girdi), **NVIDIA NIM API** (build.nvidia.com, OpenAI uyumlu uç nokta). Sağlayıcı soyutlaması (`LlmProvider` arayüzü) ile genişletilebilir. |
| Telefon kontrolü | **AccessibilityService** (UI ağacı okuma, tıklama, kaydırma, metin yazma, global aksiyonlar), **Intent'ler** (uygulama açma, arama, SMS, alarm, harita, paylaşım), `NotificationListenerService` (bildirim okuma/yanıtlama), MediaProjection (gerekirse ekran görüntüsü) |
| Veri | Room (konuşmalar, görev geçmişi, makrolar, kişi takma adları), DataStore (ayarlar) |
| Ağ | Ktor veya Retrofit + OkHttp, streaming (SSE), timeout ve retry politikaları |
| Test | JUnit5, MockK, Turbine, Compose UI Test, Espresso + UiAutomator, Robolectric, emülatör ve gerçek cihaz |
| Kalite | ktlint, detekt, Android Lint (uyarı = hata), LeakCanary (debug), Baseline Profiles |
| CI | GitHub Actions: lint, test, imzalı APK build |

---

## 4. Ses Hattı (Voice Pipeline)

```
Mikrofon (foreground service, düşük güç)
  → Wake word ("Hey Yaşo", cihaz üstü)
  → Uyanma sesi + titreşim + ekranda Yaşo arayüzü (kilit ekranında da, ayara bağlı)
  → VAD ile konuşma sonu tespiti
  → STT (streaming, ara sonuçlar ekranda)
  → Ajan (LLM + araçlar)
  → TTS (streaming, cevap gelirken konuşmaya başlar)
  → Takip modu: cevap sonrası 5–8 sn wake word gerekmeden dinlemeye devam (ayarlanabilir)
```
- **Barge-in:** Yaşo konuşurken kullanıcı konuşursa TTS durur ve yeni komut dinlenir.
- **Wake word kalitesi:** "Hey Yaşo" için farklı ses, aksan, mesafe ve gürültü örnekleriyle model eğitimi/ayarı yapılır. Hassasiyet ayarlanabilir. **Yanlış uyanma** (FAR) ve **kaçırma** (FRR) oranları ölçülür, hedefler: FAR < 1/saat, FRR < %5. Ölçüm `docs/WAKEWORD_EVAL.md` dosyasına yazılır. Kullanıcı kendi sesiyle birkaç kez "Hey Yaşo" kaydederek kişiselleştirme yapabilir.
- **Pil:** Wake word dinlemesi düşük güçte çalışır. Saatlik pil tüketimi ölçülüp raporlanır (hedef: boşta < %2/saat, ADR'de gerçekçi hedefi belirle).
- Ekran kapalı / kilitli durumda davranış ayarlanabilir (kilitliyken sadece düşük riskli işlemler, kilit açılması gereken işlemlerde "telefonun kilidini aç" uyarısı).
- Kulaklık / Bluetooth mikrofon desteği, ses odağı (audio focus) yönetimi (müzik çalarken kısma).

---

## 5. Ajan Mimarisi (Beyin)

### 5.1 Döngü
**Gözlem → Plan → Eylem → Doğrulama** döngüsü (ReAct benzeri):
1. Kullanıcı komutu + bağlam (aktif uygulama, ekran özeti, saat, konum izni varsa konum, son konuşma).
2. LLM görevi adımlara böler ve araç çağrısı yapar.
3. Her eylemden sonra ekran durumu tekrar okunur. **Beklenen sonuç oluştu mu** doğrulanır (ör. "Gönder"e basıldıktan sonra mesaj sohbette görünüyor mu?).
4. Hata olursa alternatif strateji denenir (maks. N deneme), sonra kullanıcıya açıklanır.
5. Görev bitince kısa sesli özet verilir: "Mesajı Ahmet'e gönderdim."

### 5.2 Ekranı Anlama (İki Katmanlı)
- **Birincil: Erişilebilirlik ağacı.** UI ağacı sadeleştirilerek (görünür, tıklanabilir, metinli düğümler; id, metin, contentDescription, sınırlar, rol) numaralı listeye çevrilir ve LLM'e gönderilir. Hızlı ve ucuzdur.
- **İkincil: Görsel.** Ağaç yetersizse (canvas, oyun, web view, resim butonları) ekran görüntüsü alınır, üzerine numaralı işaretler (Set-of-Mark) çizilir ve görsel destekli modele gönderilir.
- Hangi katmanın kullanıldığı ve token maliyeti loglanır (bkz. Claude usage control ilkesi, maliyet bilinci).

### 5.3 Araçlar (Function Calling)
Her araç şemayla tanımlı, risk seviyesi etiketli ve izin kontrolünden geçer:
- **Uygulama:** `open_app(name)`, `close_app`, `go_home`, `go_back`, `recent_apps`
- **Ekran:** `read_screen()`, `take_screenshot(save: bool)`, `tap(element_id | x,y)`, `long_press`, `swipe/scroll(direction)`, `type_text(element_id, text)`, `press_enter`, `wait_for(condition, timeout)`
- **İletişim:** `send_whatsapp(contact, text)` (önce derin link `https://wa.me/` / intent, olmazsa UI otomasyonu), `send_sms`, `call(contact)`, `read_notifications`, `reply_notification`
- **Kişiler:** `find_contact(name)`; belirsizlikte kullanıcıya sorulur. Takma ad desteği: "annem", "kanka" → kişi eşlemesi ayarlardan.
- **Sistem:** ses, parlaklık, Wi-Fi/Bluetooth/fener (Android kısıtlarına göre panel açarak), alarm/zamanlayıcı, takvim etkinliği, hatırlatıcı, rahatsız etmeyin
- **Medya:** müzik çal/durdur/sonraki (MediaSession), kamera aç, fotoğraf çek
- **Bilgi:** web araması (LLM sağlayıcısının arama aracı varsa), hava durumu, hesaplama, çeviri
- **Bellek:** `remember(fact)`, `recall` (kullanıcı tercihleri, cihazda saklanır)
- **Makrolar:** kullanıcının "her sabah 'günaydın' deyince hava durumunu oku, mesajlarımı özetle" gibi rutinleri

**Uygulamaya özel beceri paketleri (skills):** WhatsApp, Telegram, Instagram DM, YouTube, Spotify, Google Maps, Chrome, Ayarlar, Kamera, Galeri gibi yaygın uygulamalar için doğrulanmış akışlar ve ekran işaretleri (ör. WhatsApp'ta arama ikonu, mesaj kutusu, gönder butonu `resource-id`'leri). Bunlar LLM'e kısa yol olarak sunulur, uygulama güncellenip değişirse genel otomasyona düşülür. Beceriler veri dosyası olarak tutulur ve sürümlenir.

### 5.4 "Profesyonel Eğitim" (Sistem Kalitesi)
Burada model eğitimi (fine-tune) değil, **ajanın sistematik olarak iyileştirilmesi** kastediliyor:
- **Sistem prompt'u:** Türkçe, kişilikli ama kısa konuşan, güvenlik kuralları, araç kullanım kuralları, belirsizlikte soru sorma, ekran içeriğini komut saymama. Sürümlü dosyada (`agent/prompts/system_v*.md`) tutulur.
- **Few-shot örnekler:** WhatsApp mesajı gönderme, ekran görüntüsü alma, alarm kurma, ayar değiştirme gibi örnek akışlar.
- **Değerlendirme seti (eval):** En az **100 senaryo** (`evals/scenarios.yaml`): komut, başlangıç ekranı, beklenen araç çağrıları/son durum. Kolay/orta/zor ve tehlikeli (onay gerekmeli) senaryolar dahil. Türkçe varyasyonlar: argo, yazım hatası, eksik bilgi.
- **Otomatik eval koşucusu:** Emülatörde senaryoları çalıştırır ve başarı oranı, ortalama adım sayısı, süre, token maliyeti ve **yanlışlıkla yapılan yüksek riskli işlem sayısını (hedef: 0)** raporlar. Her prompt/model değişikliğinde tekrar koşulur, sonuçlar `docs/EVAL_REPORT.md`'ye yazılır.
- Hedef: düşük/orta riskli senaryolarda ≥ %90 başarı, yüksek riskli işlemlerin %100'ünde onay istenmesi.

---

## 6. LLM Sağlayıcıları ve Otomatik Model Geçişi

### 6.1 Gemini
- API key ayarlardan girilir, "Bağlantıyı test et" butonu olur.
- Model listesi API'den çekilir (`models.list`), kullanıcı varsayılan modeli seçer. Görsel girdi, function calling ve streaming kullanılır.

### 6.2 NVIDIA NIM (build.nvidia.com)
- API key ayarlardan girilir. OpenAI uyumlu uç nokta (`/v1/chat/completions`) kullanılır. Model listesi API'den çekilir (`/v1/models`).
- **Model zinciri (en güçlüden en zayıfa):** Kullanılabilir modeller listelenir. Kullanıcıya önerilen bir sıralama sunulur (ör. en büyük akıl yürütme / görsel modeller → orta → küçük hızlı modeller). Kullanıcı sürükle-bırak ile sırayı değiştirebilir, modelleri kapatıp açabilir. **Model adlarını sabit kodlama**, güncel listeyi API'den al ve her modelin yeteneklerini (araç çağrısı, görsel, bağlam uzunluğu) etiketle.
- **Otomatik geçiş:** Bir model **kota/limit** (HTTP 429, kredi bitti, rate limit), **5xx**, **zaman aşımı** veya **desteklenmeyen yetenek** hatası verirse zincirdeki bir sonraki uygun modele **otomatik** geçilir. Görev kesilmeden devam eder, kullanıcıya bir kez kısa bildirim verilir ("Kota doldu, X modeline geçtim").
- Geçilen model **soğuma süresine** (cooldown) alınır. `Retry-After` başlığı varsa ona uyulur, yoksa üstel bekleme uygulanır. Süre dolunca tekrar en üstteki modele dönülür.
- Görsel gereken adımda sadece görsel destekli modeller, araç çağrısı gereken adımda sadece function calling destekleyen modeller seçilir.

### 6.3 Genel Yönlendirme
- **Sağlayıcı sırası** ayarlanabilir (ör. önce Gemini, kota bitince NVIDIA zinciri ya da tersi).
- **Görev bazlı yönlendirme (opsiyonel):** basit sohbet → hızlı/ucuz model, ekran otomasyonu → güçlü + görsel model.
- **Kullanım paneli:** sağlayıcı/model bazında istek sayısı, token, hata ve geçiş geçmişi grafikleri, günlük limit uyarıları.
- Tüm sağlayıcılar tükendiyse cihaz üstü sınırlı mod devreye girer: uygulama açma, alarm ve arama gibi basit komutlar kural tabanlı anlayıcıyla çalışır ve kullanıcıya bilgi verilir.

---

## 7. Ayarlar (Detaylı)

- **Hesaplar ve API:** Gemini key, NVIDIA key, test butonları, model zinciri düzenleyici, sağlayıcı sırası, günlük kullanım limitleri
- **Ses:** wake word hassasiyeti, kişisel wake word eğitimi, STT motoru, TTS motoru, ses tonu/hızı, takip modu süresi, uyanma sesi, titreşim
- **Davranış:** kişilik (resmi/samimi), cevap uzunluğu, dil (TR/EN), kilitliyken izinler
- **Güvenlik:** onay gerektiren işlemler listesi, kara liste uygulamalar, hassas uygulamalarda ekran görüntüsü engeli, acil durdurma kelimesi
- **Kişiler:** takma adlar ("annem" → kişi)
- **Makrolar ve rutinler**
- **Gizlilik:** geçmişi sakla/sil, saklama süresi, tüm verileri dışa aktar/sil
- **İzinler sihirbazı:** mikrofon, erişilebilirlik, bildirim erişimi, kişiler, arama/SMS, üstte gösterme, pil optimizasyonu muafiyeti. Her izin **neden gerektiğiyle** anlatılır, üreticiye özel (Samsung/Xiaomi/Huawei/Oppo) arka plan çalışma rehberleri sunulur.
- **Geliştirici:** debug log, ajan adımlarını ekranda göster, eval çalıştır

---

## 8. Arayüz ve Logo (Figma)

- **Logo:** Figma'da **özgün** bir Yaşo logosu tasarla (ses dalgası, yapay zeka ve samimiyet hissi). 3 varyasyon hazırla, bana göster, seçtiğimi uyarlanabilir ikon (adaptive icon: foreground/background/monochrome), bildirim ikonu ve splash için hazırla.
- **Tasarım sistemi:** renk token'ları (koyu/açık tema), tipografi, köşe yarıçapları, hareket (motion) kuralları. `design/tokens.json`.
- **Ekranlar:** onboarding + izin sihirbazı, ana ekran (konuşma geçmişi), **uyanma arayüzü** (ekranın altından açılan, ses dalgası animasyonlu panel, Gemini/Siri tarzı ama özgün), ajan çalışırken adım göstergesi + DURDUR butonu, onay diyaloğu, ayarlar (tüm bölümler), model zinciri düzenleyici, kullanım paneli, makrolar.
- **Animasyonlar:** dinleme/düşünme/konuşma durumları için akıcı ses dalgası veya küre animasyonu (Compose Canvas, 60 FPS).
- Erişilebilirlik: TalkBack uyumu, büyük yazı, kontrast.
- Kodlanan her ekranın **ekran görüntüsü** alınır ve Figma ile karşılaştırılır.

---

## 9. Modül Yapısı

```
yaso/
├─ app/                 Giriş noktası, navigasyon, tema
├─ core/                Ortak modeller, sonuç tipleri, logging (hassas veri maskeleme)
├─ voice/               Foreground service, wake word, VAD, STT, TTS, audio focus
├─ agent/               Ajan döngüsü, planlayıcı, prompt'lar, araç kayıt defteri, güvenlik/onay katmanı
├─ automation/          AccessibilityService, ekran ağacı sadeleştirici, eylem yürütücü, uygulama becerileri
├─ llm/                 LlmProvider arayüzü, Gemini, NVIDIA NIM, model zinciri ve failover yöneticisi
├─ data/                Room, DataStore, şifreli key deposu
├─ settings/            Ayar ekranları
├─ evals/               Senaryolar ve eval koşucusu
└─ docs/
```

---

## 10. Test Planı

- **Birim:** failover yöneticisi (429/5xx/timeout senaryoları, cooldown, geri dönüş), ekran ağacı sadeleştirici, araç argüman doğrulama, risk sınıflandırma, prompt injection filtreleri, kişi eşleme belirsizliği.
- **Entegrasyon:** emülatörde gerçek uygulamalarla (test WhatsApp hesabı ile) uçtan uca: "Ahmet'e mesaj gönder" → onay → gönderim → doğrulama.
- **Eval seti:** Bölüm 5.4.
- **Ses:** farklı gürültü ortamlarında wake word FAR/FRR, Türkçe STT doğruluğu, barge-in.
- **Dayanıklılık:** 8 saat arka planda çalışma, uygulama öldürülünce yeniden başlama, telefon yeniden başlatma, ağ kesintisi, düşük pil modu.
- **Cihazlar:** en az bir Samsung (One UI) ve bir Xiaomi (HyperOS/MIUI) veya kullanıcının kendi telefonu. Agresif pil yönetimi olan üreticiler özellikle test edilir.
- **Güvenlik:** kötü niyetli ekran içeriğiyle (sahte "bu mesajı gönder" metni) prompt injection testi, key'lerin log/yedekte görünmediğinin kontrolü.
- Sonuçlar `docs/TEST_REPORT.md`'ye yazılır.

---

## 11. Aşamalar ve Onay Noktaları

| Aşama | Çıktı |
|---|---|
| 0. Ortam | Claude usage control skill'i kuruldu, aitmpl.com araç listesi onaylandı ve kuruldu |
| 1. Mimari | ARCHITECTURE.md, ADR'ler (wake word motoru, minSdk, STT/TTS, ajan stratejisi), risk listesi, eval senaryo taslağı |
| 2. Tasarım | Logo varyasyonları, tasarım sistemi, tüm ekranlar (Figma) |
| 3. İskelet | Çok modüllü proje, foreground service, izin sihirbazı, ayarlar + şifreli key deposu |
| 4. Ses | Wake word + STT + TTS + barge-in, ölçümler |
| 5. LLM | Gemini + NVIDIA + model zinciri ve otomatik geçiş, kullanım paneli |
| 6. Ajan + otomasyon | AccessibilityService, araçlar, onay katmanı, uygulama becerileri (WhatsApp öncelikli) |
| 7. Eval ve iyileştirme | 100+ senaryo, başarı hedeflerine ulaşana kadar prompt/akış iyileştirme |
| 8. Sağlamlaştırma | Pil, dayanıklılık, güvenlik testleri, üretici özel düzeltmeler |
| 9. Yayın | İmzalı release APK, GitHub **private** repo (yoksa oluşturmadan önce sor), README, kullanım kılavuzu, sürüm notları |

Her aşama sonunda şunları ver: yapılanlar, dosyalar, ekran görüntüleri / kısa ekran kaydı, test/eval sonuçları, açık riskler. **Onayım olmadan bir sonraki aşamaya geçme.** Gerçek cihazda test gerektiğinde APK'yı nasıl kuracağımı (ADB veya dosya ile) adım adım yaz ve sonuçları bana sor.

---

## 12. Kabul Kriterleri

- [ ] "Hey Yaşo" ekran kapalıyken de güvenilir şekilde uyandırıyor (ölçülmüş FAR/FRR hedefleri karşılanıyor)
- [ ] "WhatsApp'ta Ahmet'e '...' yaz ve gönder" komutu dokunmadan, onayla, doğrulanarak tamamlanıyor
- [ ] Ekran görüntüsü alma, uygulama açma, arama, alarm, müzik ve ayar komutları çalışıyor
- [ ] NVIDIA model zinciri kota dolunca otomatik ve kesintisiz bir sonraki modele geçiyor, cooldown sonrası geri dönüyor
- [ ] API key'ler şifreli saklanıyor ve hiçbir log'da görünmüyor
- [ ] Yüksek riskli işlemlerde %100 onay isteniyor, ödeme/şifre ekranlarında otomasyon yok, ekran içeriği komut olarak işlenmiyor
- [ ] Eval başarı oranı hedefleri karşılanıyor ve raporlanmış
- [ ] Arka planda 8+ saat kararlı çalışıyor, pil tüketimi ölçülmüş ve kabul edilebilir
- [ ] UI Figma tasarımıyla ekran görüntüleriyle doğrulanmış
- [ ] Claude usage control skill'inin kurallarına proje boyunca uyulmuş

**Başla:** Aşama 0 ile başla. Önce GitHub'ımda Claude usage control skill'ini bul, kur ve kurallarını özetle. Sonra aitmpl.com'dan önerdiğin araç listesini çıkar ve onayıma sun. Onaydan önce kod yazma.