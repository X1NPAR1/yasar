package com.x1npar1.yasar.agent

import com.google.common.truth.Truth.assertThat
import com.x1npar1.yasar.agent.android.ContactMatcher
import com.x1npar1.yasar.agent.offline.OfflineIntentParser
import com.x1npar1.yasar.agent.tools.Contact
import com.x1npar1.yasar.agent.tools.ContactMatch
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class ConversationFixesTest {
    private val book =
        listOf(
            Contact("Kocam ❤️", "+905321234567"),
            Contact("Mehmet Yılmaz", "05330000001"),
            Contact("Annem", "05330000002"),
            Contact("Ali Veli", "05330000003"),
        )

    @Test fun `endearment with case suffix finds the husband contact`() {
        val m = ContactMatcher.match("Kocacım'a", book)
        assertThat((m as ContactMatch.Unique).contact.name).isEqualTo("Kocam ❤️")
        assertThat((ContactMatcher.match("kocacım", book) as ContactMatch.Unique).contact.name).isEqualTo("Kocam ❤️")
    }

    @Test fun `relation words match saved relation names`() {
        val book2 = listOf(Contact("Eşim", "0532"), Contact("Mehmet", "0533"))
        assertThat((ContactMatcher.match("kocama", book2) as ContactMatch.Unique).contact.name).isEqualTo("Eşim")
        assertThat((ContactMatcher.match("anneciğime", book) as ContactMatch.Unique).contact.name).isEqualTo("Annem")
    }

    @Test fun `dative name still matches`() {
        assertThat((ContactMatcher.match("Ali'ye", book) as ContactMatch.Unique).contact.name).isEqualTo("Ali Veli")
    }

    @Test fun `text written tool call is recovered`() {
        val calls = TextToolCallParser.parse("send_whatsapp(contact=\"Kocacım\", text=\"Mehmet bana on lira gönder\")", setOf("send_whatsapp"))
        assertThat(calls).hasSize(1)
        assertThat(calls[0].arguments["contact"]!!.jsonPrimitive.content).isEqualTo("Kocacım")
        assertThat(calls[0].arguments["text"]!!.jsonPrimitive.content).isEqualTo("Mehmet bana on lira gönder")
        val json = TextToolCallParser.parse("<tool_call>{\"name\":\"set_alarm\",\"arguments\":{\"hour\":7}}</tool_call>", setOf("set_alarm"))
        assertThat(json.single().name).isEqualTo("set_alarm")
        assertThat(TextToolCallParser.looksLikeCode("send_whatsapp(contact=\"x\")")).isTrue()
        assertThat(TextToolCallParser.looksLikeCode("Mesajı gönderdim.")).isFalse()
    }

    @Test fun `offline parser separates recipient from message text`() {
        val c = OfflineIntentParser.parse("Kocacım'a WhatsApp'tan şunu yaz Mehmet bana on lira gönder")!!
        assertThat(c.tool).isEqualTo("send_whatsapp")
        assertThat(c.args["contact"]!!.jsonPrimitive.content).isEqualTo("Kocacım")
        assertThat(c.args["text"]!!.jsonPrimitive.content).isEqualTo("Mehmet bana on lira gönder")
    }

    @Test fun `offline parser handles text before the verb`() {
        val c = OfflineIntentParser.parse("Ahmet'e WhatsApp'tan geliyorum yaz")!!
        assertThat(c.tool).isEqualTo("send_whatsapp")
        assertThat(c.args["contact"]!!.jsonPrimitive.content).isEqualTo("Ahmet")
        assertThat(c.args["text"]!!.jsonPrimitive.content).isEqualTo("geliyorum")
    }
}
