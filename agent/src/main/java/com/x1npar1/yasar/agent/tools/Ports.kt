package com.x1npar1.yasar.agent.tools

import com.x1npar1.yasar.automation.service.NotificationItem
import com.x1npar1.yasar.core.model.Outcome

data class Contact(val name: String, val phone: String)

sealed interface ContactMatch {
    /** [sure] is false for loose (prefix/typo) matches; those are confirmed with the number read out. */
    data class Unique(val contact: Contact, val sure: Boolean = true) : ContactMatch

    data class Ambiguous(val options: List<Contact>) : ContactMatch

    data object NotFound : ContactMatch

    /** READ_CONTACTS is not granted, so nothing could be searched. */
    data object NoPermission : ContactMatch
}

interface ContactResolver {
    suspend fun resolve(query: String): ContactMatch

    /** Remembers that the user's word [query] meant [contact]. */
    suspend fun learn(
        query: String,
        contact: Contact,
    ) {}
}

interface MemoryStore {
    suspend fun remember(fact: String)

    suspend fun recall(): List<String>
}

enum class MediaCommand { PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS }

enum class SettingsPanel { WIFI, BLUETOOTH, INTERNET, VOLUME, NFC, LOCATION, DISPLAY, SOUND, BATTERY, APP_SETTINGS, DND }

/** Intent-based actions that do not need UI automation (fast, reliable, verifiable by return value). */
interface SystemActions {
    fun call(phone: String): Outcome<String>

    fun sendSms(
        phone: String,
        text: String,
    ): Outcome<String>

    fun openWhatsAppChat(
        phone: String,
        text: String,
    ): Outcome<String>

    fun setAlarm(
        hour: Int,
        minute: Int,
        label: String?,
        days: List<Int>,
    ): Outcome<String>

    fun setTimer(
        seconds: Int,
        label: String?,
    ): Outcome<String>

    fun addCalendarEvent(
        title: String,
        startMillis: Long,
        durationMin: Int,
    ): Outcome<String>

    fun openUrl(url: String): Outcome<String>

    fun navigate(destination: String): Outcome<String>

    fun media(cmd: MediaCommand): Outcome<String>

    fun setVolume(percent: Int): Outcome<String>

    fun flashlight(on: Boolean): Outcome<String>

    fun openSettings(panel: SettingsPanel): Outcome<String>

    fun openCamera(video: Boolean): Outcome<String>

    fun notifications(): List<NotificationItem>

    fun replyNotification(
        key: String,
        text: String,
    ): Outcome<String>

    fun nowMillis(): Long = System.currentTimeMillis()
}
