# ADR 0005: Arka planda çalışma ve dağıtım

**Durum:** Kabul edildi · 2026-12-12

## Bağlam
Android 14+ (targetSdk 34+), `BOOT_COMPLETED` alıcısından `microphone` tipinde foreground servis başlatmayı ve arka plandan activity açmayı kısıtlar.

## Karar
- **Yeniden başlatma:** sistem açılışta erişilebilirlik servislerini kendisi bağlar; `YasarAccessibilityService.onServiceConnected` → ses servisini başlatır. `BootReceiver` eski sürümler içindir; başlatma reddedilirse "başlatmak için dokun" bildirimi gösterilir.
- **Panel açma:** sistem tarafından bağlı bir AccessibilityService'i olan uygulamalar arka plandan activity başlatabilir (BAL istisnası). Yedek olarak "diğer uygulamaların üzerinde göster" izni istenir.
- **Durdur butonu:** `TYPE_ACCESSIBILITY_OVERLAY` penceresi; ek izin gerekmez.
- **Dağıtım:** sideload APK (GitHub Releases, private repo). Play Store gereksinimleri `docs/PLAY_POLICY.md`.

## Sonuçlar
Erişilebilirlik kapalıyken, Android 14+ cihazda yeniden başlatmadan sonra kullanıcının bir kez uygulamayı açması gerekir.
