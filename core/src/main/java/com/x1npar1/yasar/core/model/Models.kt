package com.x1npar1.yasar.core.model

/**
 * Risk classification for every action the assistant can take (prompt §2.1).
 * LOW runs silently, MEDIUM is announced, HIGH needs spoken confirmation unless the user trusted it,
 * CRITICAL (payment, banking, password entry) always needs confirmation and can never be relaxed.
 */
enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
    ;

    val alwaysConfirm: Boolean get() = this == CRITICAL
}

/** Lightweight result type used across module boundaries. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>

    data class Err(val message: String, val cause: Throwable? = null) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> =
    when (this) {
        is Outcome.Ok -> Outcome.Ok(transform(value))
        is Outcome.Err -> this
    }

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Ok)?.value

/** Visible state of the voice assistant; drives the orb animation and the overlay panel. */
enum class AssistantState { IDLE, LISTENING, THINKING, ACTING, SPEAKING, AWAITING_CONFIRMATION }
