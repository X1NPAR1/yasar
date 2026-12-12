package com.x1npar1.yasar.agent.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import com.x1npar1.yasar.agent.tools.Contact
import com.x1npar1.yasar.agent.tools.ContactMatch
import com.x1npar1.yasar.agent.tools.ContactResolver
import com.x1npar1.yasar.agent.tools.MemoryStore
import com.x1npar1.yasar.automation.text.TurkishText
import com.x1npar1.yasar.data.db.AliasDao
import com.x1npar1.yasar.data.db.AliasEntity
import com.x1npar1.yasar.data.db.MemoryDao
import com.x1npar1.yasar.data.db.MemoryEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Pure matching logic, unit-tested separately from the ContentResolver query. */
object ContactMatcher {
    // Applied to ASCII-folded text (TurkishText.normalize): case endings, then possessive, then diminutive.
    private val caseEnding = Regex("(n[iu]n|[dt][ae]n|[dt][ae]|y?l[ae]|y?[iu]|y?[ae]|n[ae])$")
    private val possessive = Regex("(imiz|umuz|[iu]m|m)$")
    private val diminutive = Regex("(c[iu]g[iu]m|c[ie]g[ie]m|cag[iu]m|c[iu]m|c[iu]k)$")

    /** Relationship words people use instead of names; a contact saved as any member of the group matches. */
    private val relations =
        listOf(
            setOf("koca", "esim", "hayat", "hayatim", "ask", "askim", "sevgili", "bey", "hubby", "husband"),
            setOf("kari", "esim", "hayat", "hayatim", "ask", "askim", "sevgili", "hanim", "wife"),
            setOf("anne", "ana", "annis", "mom", "mama", "valide"),
            setOf("baba", "babis", "dad", "peder"),
            setOf("kardes", "abi", "abla", "bro", "sis"),
            setOf("dede", "dedis"),
            setOf("nine", "babaanne", "anneanne", "nene"),
        )

    /** "Kocacım'a" → {kocacima, kocacim, kocaci, koca}; never shorter than 3 letters. */
    fun stems(word: String): Set<String> {
        val out = linkedSetOf<String>()
        // "Mervişimmm" → "mervisim": stretched letters are affection, not spelling.
        var w = TurkishText.normalize(word.replace(Regex("['’]"), "")).replace(" ", "").replace(STRETCH, "$1")
        out += w
        for (r in listOf(caseEnding, diminutive, possessive)) {
            val cut = w.replace(r, "")
            if (cut.length >= 3 && cut != w) {
                w = cut
                out += w
            }
        }
        return out.filter { it.length >= 3 }.toSet()
    }

    /** Letters only, emoji and stretched letters removed: "Mervişimmm ❤️" → "mervisim". */
    private fun clean(name: String) =
        TurkishText.normalize(name.replace(Regex("['’]"), "")).replace(Regex("[^a-z0-9 ]"), " ").replace(STRETCH, "$1").trim()

    private val STRETCH = Regex("(.)\\1{2,}")

    private fun related(stems: Set<String>): Set<String> = relations.filter { g -> stems.any { it in g } }.flatten().toSet()

    fun match(
        query: String,
        contacts: List<Contact>,
    ): ContactMatch {
        val raw = query.trim()
        if (raw.isEmpty()) return ContactMatch.NotFound
        val nq = TurkishText.normalize(raw.replace(Regex("['’]"), ""))
        val exact = contacts.filter { TurkishText.normalize(it.name) == nq }.distinctBy { it.phone.takeLast(10) }
        if (exact.size == 1) return ContactMatch.Unique(exact.first())
        if (exact.size > 1) return ContactMatch.Ambiguous(exact)

        // Word/stem level: "kocacım" matches "Kocam ❤️", "Kocişim", "Ahmet Koca"; "ali'ye" matches "Ali Veli".
        val qWords = raw.split(' ').filter { it.isNotBlank() }
        val qStems = qWords.flatMap { stems(it) }.toSet()
        val qRelated = related(qStems)
        val scored =
            contacts.mapNotNull { c ->
                val cStems = c.name.split(' ').flatMap { stems(it) }.toSet()
                when {
                    qWords.size > 1 && qStems.isNotEmpty() && qWords.all { w -> stems(w).any { it in cStems } } -> c to 3
                    qStems.any { it in cStems } -> c to 2
                    qRelated.isNotEmpty() && related(cStems).any { it in qRelated } -> c to 1
                    else -> null
                }
            }
        val best = scored.maxOfOrNull { it.second }
        if (best != null) {
            val top = scored.filter { it.second == best }.map { it.first }.distinctBy { it.phone.filter(Char::isDigit).takeLast(10) }
            return if (top.size == 1) ContactMatch.Unique(top.first()) else ContactMatch.Ambiguous(top)
        }

        // Prefix: "mervis" (from "Mervişime") is the start of "Mervişimmm ❤️"'s first word.
        // Longest stem first: "Merve" must find Merve, not "Mervişim" through the shorter cut "merv".
        val prefixed =
            qStems.filter { it.length >= 4 }.sortedByDescending { it.length }.firstNotNullOfOrNull { q ->
                contacts.filter { c -> clean(c.name).split(' ').any { w -> w.startsWith(q) || (q.startsWith(w) && w.length >= 4) } }
                    .distinctBy { it.phone.filter(Char::isDigit).takeLast(10) }
                    .takeIf { it.isNotEmpty() }
            }.orEmpty()
        if (prefixed.size == 1) return ContactMatch.Unique(prefixed.first(), sure = false)
        if (prefixed.size in 2..3) return ContactMatch.Ambiguous(prefixed)

        // Typos only: same first letter and very close ("Mervis" ≠ "Servis", "Derviş").
        val q = qStems.maxByOrNull { it.length } ?: nq
        val fuzzy =
            contacts.mapNotNull { c ->
                val score = clean(c.name).split(' ').filter { it.isNotEmpty() && it[0] == q.firstOrNull() }.maxOfOrNull { w -> qStems.maxOf { TurkishText.similarity(it, w) } }
                if (score != null && score >= 0.8) c to score else null
            }.sortedByDescending { it.second }.distinctBy { it.first.phone.filter(Char::isDigit).takeLast(10) }
        return when {
            fuzzy.isEmpty() -> ContactMatch.NotFound
            fuzzy.size == 1 || fuzzy[0].second - fuzzy[1].second > 0.1 -> ContactMatch.Unique(fuzzy[0].first, sure = false)
            else -> ContactMatch.Ambiguous(fuzzy.take(3).map { it.first })
        }
    }
}

@Singleton
class AndroidContactResolver
    @Inject
    constructor(
        @ApplicationContext private val ctx: Context,
        private val aliases: AliasDao,
    ) : ContactResolver {
        override suspend fun resolve(query: String): ContactMatch =
            withContext(Dispatchers.IO) {
                if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    return@withContext ContactMatch.NoPermission
                }
                val all = cachedContacts()
                // User-defined nicknames ("annem", "kanka") win over name matching.
                val aliasKey = TurkishText.normalize(query)
                val alias =
                    aliases.find(aliasKey)
                        ?: ContactMatcher.stems(query).sortedByDescending { it.length }.firstNotNullOfOrNull { aliases.find(it) }
                if (alias != null) {
                    alias.phone?.let { return@withContext ContactMatch.Unique(Contact(alias.contactName, it)) }
                    val m = ContactMatcher.match(alias.contactName, all)
                    if (m !is ContactMatch.NotFound) return@withContext m
                }
                ContactMatcher.match(query, all)
            }

        override suspend fun learn(
            query: String,
            contact: Contact,
        ) = withContext(Dispatchers.IO) {
            // Remember the user's own word for this person ("mervişim"), so next time nobody is asked.
            ContactMatcher.stems(query).maxByOrNull { it.length }?.let { aliases.upsert(AliasEntity(it, contact.name, contact.phone)) }
            aliases.upsert(AliasEntity(TurkishText.normalize(query), contact.name, contact.phone))
        }

        @Volatile private var cache: Pair<Long, List<Contact>>? = null

        /** Reading the whole address book takes 100-500 ms on large phones; reuse it for 5 minutes. */
        private fun cachedContacts(): List<Contact> {
            val now = System.currentTimeMillis()
            cache?.let { (at, list) -> if (now - at < CACHE_MS) return list }
            return loadContacts().also { cache = now to it }
        }

        private fun loadContacts(): List<Contact> {
            if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
            val out = mutableListOf<Contact>()
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null,
                null,
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val number = c.getString(1) ?: continue
                    out += Contact(name, number)
                }
            }
            return out
        }

        private companion object {
            const val CACHE_MS = 5 * 60_000L
        }
    }

@Singleton
class RoomMemoryStore
    @Inject
    constructor(private val dao: MemoryDao) : MemoryStore {
        override suspend fun remember(fact: String) = dao.insert(MemoryEntity(fact = fact.take(300)))

        override suspend fun recall(): List<String> = dao.all().map { it.fact }
    }
