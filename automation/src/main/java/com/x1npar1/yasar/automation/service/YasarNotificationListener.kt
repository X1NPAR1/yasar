package com.x1npar1.yasar.automation.service

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class NotificationItem(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val canReply: Boolean,
)

/** Keeps a short in-memory list of recent notifications and can answer them via their RemoteInput action. */
class YasarNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        runCatching { activeNotifications }.getOrNull()?.forEach(::store)
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = store(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        mutableItems.update { list -> list.filterNot { it.key == sbn.key } }
        raw.remove(sbn.key)
    }

    private fun store(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text =
            (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        raw[sbn.key] = sbn
        val item = NotificationItem(sbn.key, sbn.packageName, title, text, sbn.postTime, replyAction(sbn.notification) != null)
        mutableItems.update { list -> (listOf(item) + list.filterNot { it.key == sbn.key }).take(MAX) }
    }

    fun reply(
        key: String,
        message: String,
    ): Boolean {
        val sbn = raw[key] ?: return false
        val action = replyAction(sbn.notification) ?: return false
        val inputs = action.remoteInputs ?: return false
        val intent = Intent()
        val bundle = Bundle()
        inputs.forEach { bundle.putCharSequence(it.resultKey, message) }
        RemoteInput.addResultsToIntent(inputs, intent, bundle)
        return runCatching { action.actionIntent.send(this, 0, intent) }
            .onFailure { YasarLog.w("Notif", "reply failed", it) }
            .isSuccess
    }

    private fun replyAction(n: Notification): Notification.Action? = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

    companion object {
        private const val MAX = 40
        private val raw = mutableMapOf<String, StatusBarNotification>()
        private val mutableItems = MutableStateFlow<List<NotificationItem>>(emptyList())
        val items: StateFlow<List<NotificationItem>> = mutableItems.asStateFlow()

        @Volatile
        var instance: YasarNotificationListener? = null
            private set
    }
}
