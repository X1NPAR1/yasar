package com.x1npar1.yasar.automation

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.automation.screen.Bounds
import com.x1npar1.yasar.automation.screen.ScreenSimplifier
import com.x1npar1.yasar.automation.screen.UiNode
import com.x1npar1.yasar.automation.text.TurkishText
import org.junit.Test

class ScreenSimplifierTest {
    private val s = ScreenSimplifier()

    private fun b(
        t: Int,
        h: Int = 100,
    ) = Bounds(0, t, 1080, t + h)

    private val whatsappChat =
        UiNode(
            className = "android.widget.FrameLayout",
            bounds = Bounds(0, 0, 1080, 2400),
            children =
                listOf(
                    UiNode(className = "android.widget.TextView", text = "Ahmet Yılmaz", resourceId = "com.whatsapp:id/conversation_contact_name", bounds = b(80)),
                    UiNode(
                        className = "androidx.recyclerview.widget.RecyclerView",
                        scrollable = true,
                        bounds = Bounds(0, 200, 1080, 2000),
                        children =
                            listOf(
                                UiNode(
                                    className = "android.view.ViewGroup",
                                    clickable = true,
                                    bounds = b(300),
                                    children =
                                        listOf(
                                            UiNode(className = "android.widget.TextView", text = "Merhaba", bounds = b(300, 50)),
                                            UiNode(className = "android.widget.TextView", text = "10:42", bounds = b(350, 50)),
                                        ),
                                ),
                                UiNode(className = "android.widget.TextView", text = "Gizli", visible = false, bounds = b(500)),
                            ),
                    ),
                    UiNode(className = "android.widget.EditText", hint = "Mesaj", editable = true, clickable = true, resourceId = "com.whatsapp:id/entry", bounds = b(2100)),
                    UiNode(className = "android.widget.ImageButton", contentDescription = "Gönder", clickable = true, resourceId = "com.whatsapp:id/send", bounds = Bounds(950, 2100, 1080, 2200)),
                    UiNode(className = "android.widget.TextView", text = "offscreen", bounds = Bounds(0, 3000, 100, 3100)),
                ),
        )

    @Test
    fun `numbers actionable and text nodes, absorbs row children, drops invisible`() {
        val st = s.simplify(whatsappChat, "com.whatsapp", 1080, 2400)
        val labels = st.elements.map { it.label }
        assertThat(labels).contains("Ahmet Yılmaz")
        assertThat(labels).contains("Merhaba · 10:42")
        assertThat(labels).doesNotContain("Merhaba")
        assertThat(labels).doesNotContain("Gizli")
        assertThat(labels).doesNotContain("offscreen")
        val send = st.elements.first { it.resourceId == "com.whatsapp:id/send" }
        assertThat(send.role).isEqualTo("icon")
        assertThat(send.label).isEqualTo("Gönder")
        assertThat(st.elements.first { it.editable }.role).isEqualTo("input")
        assertThat(st.elements.map { it.id }).isEqualTo((1..st.elements.size).toList())
        assertThat(st.sensitive).isFalse()
    }

    @Test
    fun `render wraps screen as data with compact lines`() {
        val text = s.simplify(whatsappChat, "com.whatsapp", 1080, 2400).render()
        assertThat(text).startsWith("<SCREEN app=\"com.whatsapp\">")
        assertThat(text).contains("icon \"Gönder\" id=send {tap}")
        assertThat(text).endsWith("</SCREEN>")
    }

    @Test
    fun `password field marks screen sensitive and hides text`() {
        val root =
            UiNode(
                bounds = Bounds(0, 0, 1080, 2400),
                children = listOf(UiNode(className = "android.widget.EditText", text = "hunter2", editable = true, password = true, bounds = b(500))),
            )
        val st = s.simplify(root, "com.example", 1080, 2400)
        assertThat(st.sensitive).isTrue()
        assertThat(st.render()).doesNotContain("hunter2")
    }

    @Test
    fun `blacklisted package is sensitive`() {
        val st = s.simplify(whatsappChat, "com.ziraat.ziraatmobil", 1080, 2400, setOf("com.ziraat.ziraatmobil"))
        assertThat(st.sensitive).isTrue()
        assertThat(st.sensitiveReason).isEqualTo("hassas uygulama")
    }

    @Test
    fun `caps element count keeping actionable ones`() {
        val many = (0 until 300).map { UiNode(className = "android.widget.TextView", text = "t$it", bounds = Bounds(0, it * 5, 100, it * 5 + 5)) }
        val root = UiNode(bounds = Bounds(0, 0, 1080, 2400), children = many + UiNode(className = "android.widget.Button", text = "OK", clickable = true, bounds = Bounds(0, 2300, 100, 2390)))
        val st = ScreenSimplifier(maxElements = 50).simplify(root, "x", 1080, 2400)
        assertThat(st.elements).hasSize(50)
        assertThat(st.truncated).isTrue()
        assertThat(st.elements.map { it.label }).contains("OK")
    }

    @Test
    fun `turkish fuzzy matching`() {
        assertThat(TurkishText.normalize("ŞİRİN Çiçek")).isEqualTo("sirin cicek")
        assertThat(TurkishText.similarity("vatsap", "WhatsApp")).isGreaterThan(0.6)
        assertThat(TurkishText.similarity("whatsap", "WhatsApp Business")).isGreaterThan(0.8)
        val ranked = TurkishText.rank("ahmet", listOf("Ahmet Yılmaz", "Mehmet Kaya", "Ahmet Kaya")) { it }
        assertThat(ranked.map { it.first }).containsExactly("Ahmet Yılmaz", "Ahmet Kaya")
    }
}
