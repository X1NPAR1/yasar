package com.x1npar1.yasar.automation.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import com.x1npar1.yasar.automation.AppInfo
import com.x1npar1.yasar.automation.DeviceAction
import com.x1npar1.yasar.automation.DeviceController
import com.x1npar1.yasar.automation.GlobalAction
import com.x1npar1.yasar.automation.ScrollDirection
import com.x1npar1.yasar.automation.screen.ScreenSimplifier
import com.x1npar1.yasar.automation.screen.ScreenState
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.core.model.Outcome
import com.x1npar1.yasar.data.settings.SettingsSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccessibilityDeviceController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settings: SettingsSource,
    ) : DeviceController {
        private val simplifier = ScreenSimplifier()
        private var lastScreen: ScreenState? = null

        private val service get() = YasarAccessibilityService.instance.value

        override val isReady: Boolean get() = service != null

        private fun requireService() = service ?: error("Erişilebilirlik servisi kapalı. Ayarlar > Erişilebilirlik > Yaşar'ı aç.")

        override suspend fun screen(): ScreenState =
            withContext(Dispatchers.Main) {
                val svc = requireService()
                val (tree, pkg) = svc.snapshotTree()
                val dm = context.resources.displayMetrics
                simplifier.simplify(tree, pkg, dm.widthPixels, dm.heightPixels, settings.current().blacklistedPackages)
                    .also { lastScreen = it }
            }

        override suspend fun screenshotForModel(marked: Boolean): String? {
            val state = lastScreen ?: screen()
            if (state.sensitive && settings.current().blockScreenshotsInSensitiveApps) {
                YasarLog.i("Device", "screenshot blocked on sensitive screen")
                return null
            }
            val bmp = withContext(Dispatchers.Main) { requireService().capture() } ?: return null
            return withContext(Dispatchers.Default) {
                val scaled = scale(bmp, MODEL_IMAGE_WIDTH)
                if (marked) drawMarks(scaled, state, scaled.width.toFloat() / bmp.width)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }

        override suspend fun saveScreenshot(): Outcome<String> =
            withContext(Dispatchers.Main) {
                val ok = requireService().performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                if (ok) Outcome.Ok("Ekran görüntüsü galeriye kaydedildi") else Outcome.Err("Ekran görüntüsü alınamadı")
            }

        override suspend fun perform(action: DeviceAction): Outcome<String> =
            withContext(Dispatchers.Main) {
                val svc = requireService()
                val result =
                    when (action) {
                        is DeviceAction.Tap -> clickElement(svc, action.elementId, long = false)
                        is DeviceAction.LongPress -> clickElement(svc, action.elementId, long = true)
                        is DeviceAction.TapXY -> boolOutcome(svc.tap(action.x, action.y), "(${action.x},${action.y}) dokunuldu")
                        is DeviceAction.TypeText -> typeText(svc, action)
                        is DeviceAction.Scroll -> scroll(svc, action)
                        is DeviceAction.Swipe -> boolOutcome(svc.swipe(action.x1, action.y1, action.x2, action.y2, action.durationMs), "kaydırıldı")
                        is DeviceAction.Global -> boolOutcome(svc.performGlobalAction(globalId(action.action)), "${action.action} yapıldı")
                        DeviceAction.PressEnter -> pressEnter(svc)
                    }
                delay(SETTLE_MS)
                result
            }

        private suspend fun clickElement(
            svc: YasarAccessibilityService,
            id: Int,
            long: Boolean,
        ): Outcome<String> {
            val el = lastScreen?.element(id) ?: return Outcome.Err("Öğe [$id] ekranda yok; ekranı tekrar oku")
            val node = svc.nodeAt(el.path)
            val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
            // Prefer the semantic action on the node or its nearest clickable ancestor; fall back to a gesture.
            var target = node
            while (target != null && !(if (long) target.isLongClickable else target.isClickable)) target = target.parent
            if (target?.performAction(act) == true) return Outcome.Ok("[$id] ${el.label.take(30)} ${if (long) "uzun basıldı" else "tıklandı"}")
            return boolOutcome(svc.tap(el.bounds.centerX, el.bounds.centerY, long), "[$id] dokunuldu")
        }

        private suspend fun typeText(
            svc: YasarAccessibilityService,
            a: DeviceAction.TypeText,
        ): Outcome<String> {
            val node =
                a.elementId?.let { id -> lastScreen?.element(id)?.let { svc.nodeAt(it.path) } }
                    ?: svc.focusedInput()
                    ?: return Outcome.Err("Yazılacak alan bulunamadı")
            if (node.isPassword) return Outcome.Err("Şifre alanlarına yazmam engellendi")
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val text = if (a.append) (node.text?.toString().orEmpty() + a.text) else a.text
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            return boolOutcome(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "yazıldı: \"${a.text.take(40)}\"")
        }

        private suspend fun scroll(
            svc: YasarAccessibilityService,
            a: DeviceAction.Scroll,
        ): Outcome<String> {
            val node = a.elementId?.let { id -> lastScreen?.element(id)?.let { svc.nodeAt(it.path) } }
            val actionId =
                when (a.direction) {
                    ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
            if (node?.performAction(actionId) == true) return Outcome.Ok("kaydırıldı ${a.direction}")
            val dm = context.resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val ok =
                when (a.direction) {
                    ScrollDirection.DOWN -> svc.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 350)
                    ScrollDirection.UP -> svc.swipe(w / 2, h / 4, w / 2, h * 3 / 4, 350)
                    ScrollDirection.LEFT -> svc.swipe(w / 4, h / 2, w * 3 / 4, h / 2, 300)
                    ScrollDirection.RIGHT -> svc.swipe(w * 3 / 4, h / 2, w / 4, h / 2, 300)
                }
            return boolOutcome(ok, "kaydırıldı ${a.direction}")
        }

        private fun pressEnter(svc: YasarAccessibilityService): Outcome<String> {
            val node = svc.focusedInput() ?: return Outcome.Err("Odaklı giriş alanı yok")
            val ok = node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            return boolOutcome(ok, "Enter")
        }

        private fun boolOutcome(
            ok: Boolean,
            msg: String,
        ): Outcome<String> = if (ok) Outcome.Ok(msg) else Outcome.Err("Eylem başarısız: $msg")

        private fun globalId(a: GlobalAction) =
            when (a) {
                GlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
                GlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
                GlobalAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
                GlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                GlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                GlobalAction.LOCK_SCREEN -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
            }

        override fun installedApps(): List<AppInfo> {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return pm.queryIntentActivities(intent, 0)
                .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .distinctBy { it.packageName }
        }

        override suspend fun openApp(packageName: String): Outcome<String> {
            val launch =
                context.packageManager.getLaunchIntentForPackage(packageName)
                    ?: return Outcome.Err("$packageName açılamıyor")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            context.startActivity(launch)
            delay(APP_LAUNCH_MS)
            return Outcome.Ok("$packageName açıldı")
        }

        private fun scale(
            src: Bitmap,
            width: Int,
        ): Bitmap {
            if (src.width <= width) return src.copy(Bitmap.Config.ARGB_8888, true)
            val h = (src.height * (width.toFloat() / src.width)).toInt()
            return Bitmap.createScaledBitmap(src, width, h, true)
        }

        /** Set-of-Mark: numbered boxes matching element ids so a vision model can answer "tap 7". */
        private fun drawMarks(
            bmp: Bitmap,
            state: ScreenState,
            k: Float,
        ) {
            val c = Canvas(bmp)
            val box =
                Paint().apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = Color.MAGENTA
                }
            val tag = Paint().apply { color = Color.MAGENTA }
            val txt =
                Paint().apply {
                    color = Color.WHITE
                    textSize = 18f
                    isFakeBoldText = true
                }
            state.elements.filter { it.clickable || it.editable || it.scrollable }.forEach { e ->
                val l = e.bounds.left * k
                val t = e.bounds.top * k
                c.drawRect(l, t, e.bounds.right * k, e.bounds.bottom * k, box)
                val label = e.id.toString()
                c.drawRect(l, t, l + txt.measureText(label) + 8, t + 22, tag)
                c.drawText(label, l + 4, t + 18, txt)
            }
        }

        private companion object {
            const val MODEL_IMAGE_WIDTH = 720
            const val SETTLE_MS = 450L
            const val APP_LAUNCH_MS = 1500L
        }
    }
