package com.x1npar1.yasar.automation.screen

/**
 * Turns a raw accessibility tree into a short numbered list (prompt §5.2, primary layer).
 *
 * Rules:
 *  - drop invisible, zero-size and off-screen nodes;
 *  - keep nodes that are actionable (tap/edit/scroll/check) or carry text/description;
 *  - an actionable node without its own label inherits the joined text of its descendants, and those
 *    descendants are then not listed separately (a list row becomes one element, not five);
 *  - password fields are flagged and their text is never exported;
 *  - output is capped at [maxElements], actionable elements first.
 */
class ScreenSimplifier(
    private val maxElements: Int = 120,
) {
    fun simplify(
        root: UiNode?,
        packageName: String?,
        screenWidth: Int,
        screenHeight: Int,
        sensitivePackages: Set<String> = emptySet(),
    ): ScreenState {
        val screen = Bounds(0, 0, screenWidth, screenHeight)
        val out = mutableListOf<Pending>()
        var hasPassword = false
        var keyboard = false

        fun visit(
            n: UiNode,
            insideActionable: Boolean,
        ) {
            if (!n.visible || n.bounds.isEmpty || !n.bounds.intersects(screen)) return
            if (n.password) hasPassword = true
            if (n.className?.contains("inputmethod", ignoreCase = true) == true) keyboard = true
            val actionable = n.clickable || n.longClickable || n.editable || n.scrollable || n.checkable
            val ownLabel = label(n)
            when {
                actionable -> {
                    val lbl = ownLabel.ifEmpty { descendantText(n).take(MAX_LABEL) }
                    out += Pending(n, lbl, true)
                    // Scrollable containers keep listing children; plain buttons/rows absorb them.
                    n.children.forEach { visit(it, insideActionable = !n.scrollable) }
                }
                ownLabel.isNotEmpty() && !insideActionable -> {
                    out += Pending(n, ownLabel, false)
                    n.children.forEach { visit(it, insideActionable) }
                }
                else -> n.children.forEach { visit(it, insideActionable) }
            }
        }
        root?.let { visit(it, false) }

        val ordered = out.sortedWith(compareByDescending<Pending> { it.actionable }.thenBy { it.node.bounds.top }.thenBy { it.node.bounds.left })
        val kept = ordered.take(maxElements).sortedWith(compareBy<Pending> { it.node.bounds.top }.thenBy { it.node.bounds.left })
        val elements =
            kept.mapIndexed { i, p ->
                val n = p.node
                ScreenElement(
                    id = i + 1,
                    role = role(n),
                    label = if (n.password) "•••" else p.label,
                    resourceId = n.resourceId,
                    bounds = n.bounds,
                    clickable = n.clickable || n.longClickable,
                    editable = n.editable,
                    scrollable = n.scrollable,
                    checked = if (n.checkable) n.checked else null,
                    password = n.password,
                    focused = n.focused,
                    path = n.path,
                )
            }
        val blacklisted = packageName != null && packageName in sensitivePackages
        return ScreenState(
            packageName = packageName,
            elements = elements,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            sensitive = hasPassword || blacklisted,
            sensitiveReason =
                when {
                    blacklisted -> "hassas uygulama"
                    hasPassword -> "şifre alanı"
                    else -> null
                },
            keyboardVisible = keyboard,
            truncated = out.size > maxElements,
        )
    }

    private data class Pending(val node: UiNode, val label: String, val actionable: Boolean)

    private fun label(n: UiNode): String =
        listOfNotNull(n.text, n.contentDescription, n.hint.takeIf { n.text.isNullOrBlank() })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")
            .take(MAX_LABEL)

    private fun descendantText(n: UiNode): String =
        n.children.asSequence()
            .filter { it.visible }
            .flatMap { c -> sequenceOf(label(c)) + sequenceOf(descendantText(c)) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")

    private fun role(n: UiNode): String {
        val c = n.className?.substringAfterLast('.')?.lowercase().orEmpty()
        return when {
            n.editable -> "input"
            "switch" in c || "toggle" in c -> "switch"
            "checkbox" in c -> "checkbox"
            "radio" in c -> "radio"
            "imagebutton" in c || ("image" in c && n.clickable) -> "icon"
            "button" in c -> "button"
            n.scrollable -> "list"
            "image" in c -> "image"
            n.clickable -> "item"
            else -> "text"
        }
    }

    private companion object {
        const val MAX_LABEL = 80
    }
}
