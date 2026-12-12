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

    private val phoneBook =
        listOf(
            com.x1npar1.yasar.agent.tools.Contact("Mervişimmm", "05346302012"),
            com.x1npar1.yasar.agent.tools.Contact("Arçelik Servis", "02328555800"),
            com.x1npar1.yasar.agent.tools.Contact("Derviş Yusuf Yeğenoğlu", "05438656400"),
            com.x1npar1.yasar.agent.tools.Contact("Hasan Şenol Gea Servis", "05321717590"),
        )

    @Test fun `stretched nickname matches only that person`() {
        for (q in listOf("Mervişime", "mervişim", "Merviş")) {
            val m = com.x1npar1.yasar.agent.android.ContactMatcher.match(q, phoneBook)
            assertThat(m).isInstanceOf(com.x1npar1.yasar.agent.tools.ContactMatch.Unique::class.java)
            assertThat((m as com.x1npar1.yasar.agent.tools.ContactMatch.Unique).contact.name).isEqualTo("Mervişimmm")
        }
    }

    @Test fun `ordinal answer picks from the listed options`() {
        val opts = phoneBook.take(3)
        assertThat(com.x1npar1.yasar.agent.tools.pickOption("birinci", opts)!!.name).isEqualTo("Mervişimmm")
        assertThat(com.x1npar1.yasar.agent.tools.pickOption("ikincisi", opts)!!.name).isEqualTo("Arçelik Servis")
        assertThat(com.x1npar1.yasar.agent.tools.pickOption("Derviş olan", opts)!!.name).isEqualTo("Derviş Yusuf Yeğenoğlu")
        assertThat(com.x1npar1.yasar.agent.tools.pickOption("bilmiyorum", opts)).isNull()
    }

    @Test fun `youtube requests play directly`() {
        for ((cmd, q) in listOf(
            "YouTube'dan Kurtlar Vadisi Pusu aç" to "kurtlar vadisi pusu",
            "youtubede tarkan şımarık çal" to "tarkan şımarık",
            "Şımarık'ı YouTube'dan aç" to "şımarık",
            "YouTube'dan şu filmi aç Recep İvedik" to null,
        )) {
            val c = OfflineIntentParser.parse(cmd)
            if (q == null) continue
            assertThat(c!!.tool).isEqualTo("play_youtube")
            assertThat(c.args["query"]!!.jsonPrimitive.content).isEqualTo(q)
        }
        assertThat(OfflineIntentParser.parse("YouTube'u aç")?.tool).isNotEqualTo("play_youtube")
        assertThat(com.x1npar1.yasar.agent.tools.youTubeIdFromHtml("x\"videoRenderer\":{\"videoId\":\"dQw4w9WgXcQ\",")).isEqualTo("dQw4w9WgXcQ")
    }

    @Test fun `long messages are described, not read aloud`() {
        val recipe = (1..20).joinToString("\n") { "Adım $it: karıştır" }
        val q = com.x1npar1.yasar.agent.tools.quoteForConfirm(recipe)
        assertThat(q.length).isLessThan(120)
        assertThat(com.x1npar1.yasar.agent.tools.fullTextBlock(recipe)).contains("Adım 20")
        assertThat(com.x1npar1.yasar.agent.tools.fullTextBlock("geliyorum")).isEmpty()
    }

    @Test fun `merve never suggests erdal or mervisim`() {
        val book = phoneBook + listOf(Contact("Merve Kaya", "05551112233"), Contact("Erdal", "05559998877"))
        for (q in listOf("Merve", "Merve'ye", "merveye")) {
            val m = ContactMatcher.match(q, book)
            assertThat(m).isInstanceOf(ContactMatch.Unique::class.java)
            assertThat((m as ContactMatch.Unique).contact.name).isEqualTo("Merve Kaya")
        }
        assertThat(ContactMatcher.match("Merve", listOf(Contact("Erdal", "05559998877")))).isEqualTo(ContactMatch.NotFound)
    }
}
