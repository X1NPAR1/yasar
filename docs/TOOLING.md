# Geliştirme Araçları

| Araç | Kaynak | Neden |
|---|---|---|
| `usage-guard` skill | `X1NPAR1/claude-usage-guard` → `.claude/skills/usage-guard` | Her aşamada Claude kullanımını kontrol eder; %98'de durur, sıfırlanınca devam eder |
| `mobile-developer` agent | aitmpl.com | Android/Compose, arka plan servisleri ve yayın adımlarında ikinci görüş |
| `prompt-engineer` agent | aitmpl.com | Ajan sistem prompt'unun (`agent/src/main/assets/prompts/system_v1.md`) gözden geçirilmesi |
| `security-auditor` agent | aitmpl.com | Anahtar saklama, erişilebilirlik ve prompt injection yüzeyinin denetimi (salt okunur) |
| `code-reviewer` agent | aitmpl.com | Sürüm öncesi genel kod incelemesi |

Kurulum: `npx claude-code-templates@latest --agent <ad> --yes`. Figma bağlantısı yetkili olmadığından tasarım token'ları ve logo `design/` altında kodla üretildi.

## Derleme notu (Windows)
Proje yolu ASCII olmayan karakter (`ş`) içeriyorsa birim testleri sınıf yükleyemez. Çözüm: `subst Y: "F:\yaşo"` ve Gradle'ı `Y:\` üzerinden çalıştırmak.
