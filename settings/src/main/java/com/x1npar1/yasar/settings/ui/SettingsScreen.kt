package com.x1npar1.yasar.settings.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.data.db.MacroEntity
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.data.settings.LockedPolicy
import com.x1npar1.yasar.data.settings.Personality
import com.x1npar1.yasar.data.settings.ResponseLength
import com.x1npar1.yasar.data.settings.SttEngine
import com.x1npar1.yasar.settings.SettingsViewModel
import kotlin.math.roundToInt

enum class SettingsPage(val title: String, val subtitle: String) {
    MAIN("Ayarlar", ""),
    ACCOUNTS("Hesaplar ve API", "Gemini / NVIDIA anahtarları, test, sağlayıcı sırası, limitler"),
    CHAIN("Model zinciri", "Sürükle-bırak sıralama, otomatik geçiş"),
    VOICE("Ses", "Uyandırma, kişisel eğitim, konuşma tanıma, ses tonu"),
    BEHAVIOR("Davranış", "Kişilik, cevap uzunluğu, dil, kilitliyken"),
    SAFETY("Güvenlik", "Onaylar, kara liste, acil durdurma"),
    CONTACTS("Kişiler", "Takma adlar: annem, kanka…"),
    MACROS("Makrolar ve rutinler", "\"Günaydın\" deyince…"),
    PRIVACY("Gizlilik", "Geçmiş, saklama süresi, dışa aktar / sil"),
    USAGE("Kullanım paneli", "İstek, token, hata ve model geçişleri"),
    DEVELOPER("Geliştirici", "Log, ajan adımları"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPermissions: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    BackHandler { if (page == SettingsPage.MAIN) onBack() else page = SettingsPage.MAIN }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title) },
                navigationIcon = {
                    IconButton(onClick = { if (page == SettingsPage.MAIN) onBack() else page = SettingsPage.MAIN }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            when (page) {
                SettingsPage.MAIN ->
                    Section("Yaşar") {
                        SettingsPage.entries.drop(1).forEach { p -> NavRow(p.title, p.subtitle) { page = p } }
                        NavRow("İzinler sihirbazı", "Mikrofon, erişilebilirlik, bildirimler, pil…", onOpenPermissions)
                    }
                SettingsPage.ACCOUNTS -> AccountsPage(vm)
                SettingsPage.CHAIN -> Section("Model zinciri", "Üstteki model önce denenir. Kota/limit, 5xx, zaman aşımı veya desteklenmeyen yetenekte bir sonrakine otomatik geçilir; bekleme bitince en üste dönülür.") {
                    val s by vm.settings.collectAsState()
                    ChainEditor(vm, s.chain)
                }
                SettingsPage.VOICE -> VoicePage(vm)
                SettingsPage.BEHAVIOR -> BehaviorPage(vm)
                SettingsPage.SAFETY -> SafetyPage(vm)
                SettingsPage.CONTACTS -> ContactsPage(vm)
                SettingsPage.MACROS -> MacrosPage(vm)
                SettingsPage.PRIVACY -> PrivacyPage(vm)
                SettingsPage.USAGE -> UsagePage(vm)
                SettingsPage.DEVELOPER -> DeveloperPage(vm)
            }
        }
    }
}

@Composable
private fun AccountsPage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    val keys by vm.keyStatus.collectAsState()
    val tests by vm.tests.collectAsState()
    Section("Google Gemini", "aistudio.google.com üzerinden ücretsiz anahtar alınabilir.") {
        KeyField("Gemini API anahtarı", keys.gemini) { vm.setKey(ApiKeyType.GEMINI, it) }
        TestRow(tests[LlmProviderId.GEMINI]) { vm.test(LlmProviderId.GEMINI) }
    }
    Section("NVIDIA NIM", "build.nvidia.com → API key (nvapi-…). OpenAI uyumlu uç nokta kullanılır.") {
        KeyField("NVIDIA API anahtarı", keys.nvidia) { vm.setKey(ApiKeyType.NVIDIA, it) }
        TestRow(tests[LlmProviderId.NVIDIA]) { vm.test(LlmProviderId.NVIDIA) }
    }
    Section("Yönlendirme") {
        ChoiceRow(
            "Sağlayıcı sırası",
            listOf(
                listOf(LlmProviderId.GEMINI, LlmProviderId.NVIDIA) to "Önce Gemini",
                listOf(LlmProviderId.NVIDIA, LlmProviderId.GEMINI) to "Önce NVIDIA",
            ),
            s.providerOrder,
        ) { o -> vm.update { it.copy(providerOrder = o) } }
        SwitchRow("Görev bazlı yönlendirme", s.taskRouting, "Basit sohbet için küçük/hızlı model, ekran otomasyonu için güçlü model") { v -> vm.update { it.copy(taskRouting = v) } }
        SliderRow("Günlük istek limiti", s.dailyRequestLimit.toFloat(), 50f..2000f, 38, { "${it.roundToInt()}" }) { v -> vm.update { it.copy(dailyRequestLimit = v.roundToInt()) } }
    }
}

@Composable
private fun KeyField(
    label: String,
    isSet: Boolean,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    Column {
        Text(if (isSet) "✓ Kayıtlı (şifreli, Android Keystore)" else "Ayarlanmadı", style = MaterialTheme.typography.bodySmall, color = if (isSet) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.trim() },
                label = { Text(label) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                onSave(text)
                text = ""
            }, enabled = text.length > 10) { Text("Kaydet") }
        }
        if (isSet) TextButton(onClick = { onSave("") }) { Text("Anahtarı sil") }
    }
}

@Composable
private fun TestRow(
    state: com.x1npar1.yasar.settings.TestState?,
    onTest: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onTest, enabled = state?.running != true) { Text(if (state?.running == true) "Test ediliyor…" else "Bağlantıyı test et") }
    }
    state?.message?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = if (state.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun VoicePage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    val training by vm.training.collectAsState()
    Section("Uyandırma", "\"Hey Yaşar\" tamamen cihazda algılanır; uyanmadan hiçbir ses buluta gitmez.") {
        SwitchRow("\"Hey Yaşar\" ile uyan", s.wakeEnabled) { v -> vm.update { it.copy(wakeEnabled = v) } }
        SliderRow("Hassasiyet", s.wakeSensitivity, 0.1f..1f, 8, { "%${(it * 100).roundToInt()}" }) { v -> vm.update { it.copy(wakeSensitivity = v) } }
        Text("Yüksek hassasiyet: daha kolay uyanır, yanlış uyanma artabilir.", style = MaterialTheme.typography.bodySmall)
        Text("Dinlenen ifadeler: ${s.wakeVariants.joinToString()}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.trainWakeWord() }) { Text("Sesimle eğit (3 kez)") }
            TextButton(onClick = { vm.update { it.copy(wakeVariants = com.x1npar1.yasar.data.settings.YasarSettings.DEFAULT_WAKE_VARIANTS) } }) { Text("Sıfırla") }
        }
        training?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        SwitchRow("Uyanma sesi", s.wakeSound) { v -> vm.update { it.copy(wakeSound = v) } }
        SwitchRow("Titreşim", s.wakeVibrate) { v -> vm.update { it.copy(wakeVibrate = v) } }
        SwitchRow("Kilit ekranında göster", s.showOnLockScreen) { v -> vm.update { it.copy(showOnLockScreen = v) } }
        SwitchRow("Uygulama kapatılınca dinlemeyi durdur", s.stopWhenAppClosed) { v -> vm.update { it.copy(stopWhenAppClosed = v) } }
    }
    Section("Konuşma") {
        ChoiceRow("Konuşma tanıma", listOf(SttEngine.ANDROID to "Android", SttEngine.ANDROID_OFFLINE to "Cihaz üstü"), s.sttEngine) { v -> vm.update { it.copy(sttEngine = v) } }
        SwitchRow("Konuşurken araya girebileyim", s.bargeIn) { v -> vm.update { it.copy(bargeIn = v) } }
        SliderRow("Sustuktan sonra bekleme", s.endSilenceSeconds.toFloat(), 1f..10f, 8, { "${it.roundToInt()} sn" }) { v -> vm.update { it.copy(endSilenceSeconds = v.roundToInt()) } }
        SliderRow("Takip modu", s.followUpSeconds.toFloat(), 0f..10f, 9, { if (it < 1) "kapalı" else "${it.roundToInt()} sn" }) { v -> vm.update { it.copy(followUpSeconds = v.roundToInt()) } }
        SliderRow("Konuşma hızı", s.ttsRate, 0.6f..1.6f, 9, { "%.1fx".format(it) }) { v -> vm.update { it.copy(ttsRate = v) } }
        SliderRow("Ses tonu", s.ttsPitch, 0.6f..1.6f, 9, { "%.1f".format(it) }) { v -> vm.update { it.copy(ttsPitch = v) } }
    }
}

@Composable
private fun BehaviorPage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    Section("Kişilik") {
        ChoiceRow("Üslup", listOf(Personality.FRIENDLY to "Samimi", Personality.FORMAL to "Resmi"), s.personality) { v -> vm.update { it.copy(personality = v) } }
        ChoiceRow("Cevap uzunluğu", listOf(ResponseLength.SHORT to "Kısa", ResponseLength.NORMAL to "Normal", ResponseLength.DETAILED to "Detaylı"), s.responseLength) { v -> vm.update { it.copy(responseLength = v) } }
        ChoiceRow("Dil", listOf("tr" to "Türkçe", "en" to "English"), s.language) { v -> vm.update { it.copy(language = v) } }
    }
    Section("Telefon kilitliyken") {
        ChoiceRow(
            "Davranış",
            listOf(LockedPolicy.ASK_UNLOCK to "Kilidi aç de", LockedPolicy.LOW_RISK_ONLY to "Sadece düşük risk", LockedPolicy.DISABLED to "Kapalı"),
            s.lockedPolicy,
        ) { v -> vm.update { it.copy(lockedPolicy = v) } }
        SliderRow("En fazla ajan adımı", s.maxAgentSteps.toFloat(), 5f..40f, 6, { "${it.roundToInt()}" }) { v -> vm.update { it.copy(maxAgentSteps = v.roundToInt()) } }
    }
}

private val trustable =
    listOf(
        "send_whatsapp" to "WhatsApp mesajı gönderme",
        "send_sms" to "SMS gönderme",
        "call_contact" to "Arama yapma",
        "reply_notification" to "Bildirime cevap",
        "tap" to "Gönder/Sil gibi düğmelere basma",
    )

@Composable
private fun SafetyPage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    Section("Onay gerektiren işlemler", "Kapatırsan o işlem sorulmadan yapılır. Ödeme, bankacılık ve şifre girişi için onay ASLA kapatılamaz. Ekrandan okunan (senin söylemediğin) alıcı/içerik için her zaman onay istenir.") {
        trustable.forEach { (tool, label) ->
            SwitchRow("$label için onay iste", tool !in s.trustedTools) { ask ->
                vm.update { it.copy(trustedTools = if (ask) it.trustedTools - tool else it.trustedTools + tool) }
            }
        }
        SwitchRow("Ödeme / satın alma / şifre", true, "Her zaman onay", enabled = false) {}
    }
    Section("Kara liste (otomasyon kapalı uygulamalar)", "Bankacılık, ödeme, kripto, şifre yöneticisi ve 2FA uygulamaları varsayılan olarak listede.") {
        var pkg by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(pkg, { pkg = it.trim() }, label = { Text("Paket adı (com.ornek.app)") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                vm.update { it.copy(blacklistedPackages = it.blacklistedPackages + pkg) }
                pkg = ""
            }, enabled = pkg.contains('.')) { Text("Ekle") }
        }
        s.blacklistedPackages.sorted().forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = { vm.update { it.copy(blacklistedPackages = it.blacklistedPackages - p) } }) { Icon(Icons.Default.Delete, "Kaldır") }
            }
        }
        SwitchRow("Hassas ekranlarda görüntü gönderme", s.blockScreenshotsInSensitiveApps) { v -> vm.update { it.copy(blockScreenshotsInSensitiveApps = v) } }
    }
    Section("Acil durdurma", "Bu kelimeler, bildirimdeki DURDUR ve ekrandaki kırmızı buton her işlemi anında keser.") {
        var words by remember(s.stopWords) { mutableStateOf(s.stopWords.joinToString(", ")) }
        OutlinedTextField(words, { words = it }, label = { Text("Durdurma kelimeleri") }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { vm.update { it.copy(stopWords = words.split(',').map { w -> w.trim().lowercase() }.filter { w -> w.isNotEmpty() }) } }) { Text("Kaydet") }
    }
}

@Composable
private fun ContactsPage(vm: SettingsViewModel) {
    val aliases by vm.aliases.collectAsState()
    var alias by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    Section("Takma adlar", "\"Anneme mesaj at\" dediğinde kimi kastettiğini bilmem için.") {
        OutlinedTextField(alias, { alias = it }, label = { Text("Takma ad (annem)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(contact, { contact = it }, label = { Text("Rehberdeki adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(phone, { phone = it }, label = { Text("Numara (opsiyonel)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            vm.saveAlias(alias, contact, phone)
            alias = ""
            contact = ""
            phone = ""
        }, enabled = alias.isNotBlank() && contact.isNotBlank()) { Text("Ekle") }
        HorizontalDivider()
        aliases.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${a.alias} → ${a.contactName}${a.phone?.let { " ($it)" } ?: ""}", Modifier.weight(1f))
                IconButton(onClick = { vm.deleteAlias(a.alias) }) { Icon(Icons.Default.Delete, "Sil") }
            }
        }
    }
}

@Composable
private fun MacrosPage(vm: SettingsViewModel) {
    val macros by vm.macros.collectAsState()
    var trigger by remember { mutableStateOf("") }
    var instr by remember { mutableStateOf("") }
    Section("Yeni rutin", "Tetikleyiciyi söylediğinde Yaşar talimatları sırayla uygular. Yüksek riskli adımlar yine onay ister.") {
        OutlinedTextField(trigger, { trigger = it }, label = { Text("Tetikleyici (günaydın)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(instr, { instr = it }, label = { Text("Talimatlar (hava durumunu söyle, bildirimlerimi özetle)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            vm.saveMacro(MacroEntity(trigger = trigger.trim(), instructions = instr.trim()))
            trigger = ""
            instr = ""
        }, enabled = trigger.isNotBlank() && instr.isNotBlank()) { Text("Kaydet") }
    }
    Section("Rutinler") {
        if (macros.isEmpty()) Text("Henüz rutin yok.")
        macros.forEach { m ->
            Column {
                SwitchRow("\"${m.trigger}\"", m.enabled, m.instructions) { v -> vm.saveMacro(m.copy(enabled = v)) }
                TextButton(onClick = { vm.deleteMacro(m.id) }) { Text("Sil") }
            }
        }
    }
}

@Composable
private fun PrivacyPage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    val memory by vm.memory.collectAsState()
    val ctx = LocalContext.current
    var confirmWipe by remember { mutableStateOf(false) }
    Section("Veriler cihazında", "Konuşma geçmişi, makrolar ve hatıralar yalnızca bu telefonda saklanır. Ekran içeriği sadece komut sırasında ve sadece seçtiğin yapay zeka sağlayıcısına gider.") {
        SwitchRow("Konuşma geçmişini sakla", s.keepHistory) { v -> vm.update { it.copy(keepHistory = v) } }
        SliderRow("Saklama süresi", s.historyRetentionDays.toFloat(), 1f..365f, 0, { "${it.roundToInt()} gün" }) { v -> vm.update { it.copy(historyRetentionDays = v.roundToInt()) } }
        OutlinedButton(onClick = { vm.clearHistory() }) { Text("Geçmişi sil") }
        OutlinedButton(onClick = { ctx.startActivity(android.content.Intent.createChooser(vm.exportIntent(), "Dışa aktar")) }) { Text("Verilerimi dışa aktar (anahtarlar hariç)") }
        Button(onClick = { confirmWipe = true }) { Text("Tüm verileri ve anahtarları sil") }
    }
    Section("Hatırladıklarım") {
        if (memory.isEmpty()) Text("Kayıtlı bilgi yok.")
        memory.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.fact, Modifier.weight(1f))
                IconButton(onClick = { vm.deleteMemory(m.id) }) { Icon(Icons.Default.Delete, "Sil") }
            }
        }
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Her şey silinsin mi?") },
            text = { Text("Geçmiş, hatıralar, kullanım verileri, ayarlar ve API anahtarları silinecek. Geri alınamaz.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.wipeEverything()
                    confirmWipe = false
                }) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun DeveloperPage(vm: SettingsViewModel) {
    val s by vm.settings.collectAsState()
    val log by YasarLog.buffer.collectAsState()
    Section("Geliştirici") {
        SwitchRow("Ayrıntılı log", s.debugLog) { v ->
            YasarLog.debugEnabled = v
            vm.update { it.copy(debugLog = v) }
        }
        SwitchRow("Ajan adımlarını ekranda göster", s.showAgentSteps) { v -> vm.update { it.copy(showAgentSteps = v) } }
        Text("Eval seti: evals/scenarios.yaml — bilgisayarda ./gradlew :agent:testDebugUnitTest ile koşulur (docs/EVAL_REPORT.md).", style = MaterialTheme.typography.bodySmall)
    }
    Section("Log (anahtarlar maskeli)") {
        log.takeLast(120).reversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
