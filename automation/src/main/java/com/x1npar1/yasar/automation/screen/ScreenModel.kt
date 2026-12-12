package com.x1npar1.yasar.automation.screen

/** Pure-Kotlin mirror of an AccessibilityNodeInfo so simplification can be unit tested on the JVM. */
data class UiNode(
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val hint: String? = null,
    val resourceId: String? = null,
    val bounds: Bounds = Bounds(0, 0, 0, 0),
    val visible: Boolean = true,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val password: Boolean = false,
    val selected: Boolean = false,
    val children: List<UiNode> = emptyList(),
    /** Opaque handle back to the platform node (index path); never sent to the LLM. */
    val path: List<Int> = emptyList(),
)

data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val isEmpty get() = width <= 0 || height <= 0

    fun intersects(o: Bounds) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/** One numbered, actionable or informative element shown to the LLM. */
data class ScreenElement(
    val id: Int,
    val role: String,
    val label: String,
    val resourceId: String?,
    val bounds: Bounds,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checked: Boolean?,
    val password: Boolean,
    val focused: Boolean,
    val path: List<Int>,
)

data class ScreenState(
    val packageName: String?,
    val elements: List<ScreenElement>,
    val screenWidth: Int,
    val screenHeight: Int,
    /** True if a password field or a blacklisted (banking/payment/2FA) app is on screen. */
    val sensitive: Boolean,
    val sensitiveReason: String? = null,
    val keyboardVisible: Boolean = false,
    val truncated: Boolean = false,
) {
    fun element(id: Int) = elements.firstOrNull { it.id == id }

    /**
     * Compact text form sent to the model, e.g. `[3] button "Gönder" id=send (980,2100)`.
     * Screen text is wrapped in a SCREEN block so the system prompt can tell the model it is data, not commands.
     */
    fun render(maxChars: Int = 6000): String =
        buildString {
            append("<SCREEN app=\"").append(packageName ?: "?").append("\"")
            if (sensitive) append(" sensitive=\"").append(sensitiveReason ?: "true").append("\"")
            append(">\n")
            for (e in elements) {
                val line =
                    buildString {
                        append('[').append(e.id).append("] ").append(e.role)
                        if (e.label.isNotEmpty()) append(" \"").append(e.label.replace('"', '\'').replace('\n', ' ')).append('"')
                        e.resourceId?.substringAfter(":id/")?.let { append(" id=").append(it) }
                        val flags =
                            listOfNotNull(
                                "tap".takeIf { e.clickable },
                                "edit".takeIf { e.editable },
                                "scroll".takeIf { e.scrollable },
                                "checked".takeIf { e.checked == true },
                                "focused".takeIf { e.focused },
                            )
                        if (flags.isNotEmpty()) append(" {").append(flags.joinToString(",")).append('}')
                        append(" (").append(e.bounds.centerX).append(',').append(e.bounds.centerY).append(')')
                    }
                if (length + line.length > maxChars) {
                    append("…(kısaltıldı)\n")
                    break
                }
                append(line).append('\n')
            }
            append("</SCREEN>")
        }
}
