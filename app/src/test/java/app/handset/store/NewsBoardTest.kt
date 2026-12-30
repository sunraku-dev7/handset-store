package app.handset.store

import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.remote.CommunityPost
import app.handset.store.data.remote.CommunityRequest
import app.handset.store.data.remote.PromptFeed
import app.handset.store.data.repo.CommunityLists
import app.handset.store.data.repo.News
import app.handset.store.data.repo.NewsBoard
import app.handset.store.data.repo.openNotice
import app.handset.store.data.repo.writtenTo
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class NewsBoardTest {
    private val hour = 60 * 60_000L
    private val keys = newKeys()
    private val publicKey = Base64.getEncoder().encodeToString(keys.public.encoded)

    private fun newKeys(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun signed(name: String, at: Long, more: String = "", by: KeyPair = keys): String {
        val body = """{"file":"$name","at":$at$more}"""
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(by.private)
            update(body.toByteArray())
            sign()
        }
        return buildJsonObject {
            put("body", body)
            put("sig", Base64.getEncoder().encodeToString(sig))
        }.toString()
    }

    @Test
    fun onlyOurOwnFilesAreRead() {
        val good = signed("news", 5)
        assertNotNull(openNotice(good, "news", publicKey))
        assertNull("a different file", openNotice(good, "approved", publicKey))
        assertNull("changed on the way", openNotice(good.replace(":5", ":6"), "news", publicKey))
        assertNull("signed by someone else", openNotice(signed("news", 5, by = newKeys()), "news", publicKey))
        assertNull("a sign-in page", openNotice("<html></html>", "news", publicKey))
    }

    /** Made by worker/src/news.js with a throwaway key, so both sides are known to agree. */
    @Test
    fun aFileFromTheServerIsRead() {
        val key = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE9dawM/tmdKX1v4mMftOOp0YR7BZCFGmcfnnUILI3rM5AD/WRI3dp3TNIzxVptAWbYz9Uj8MozGmYUMFPcMs+0A=="
        val file = """{"body":"{\"file\":\"news\",\"at\":1798480384531,\"prompts\":{\"prompts\":[{\"id\":\"hi\",\"type\":\"announcement\",\"title\":\"Héllo ✓\"}],\"chatAt\":0,\"chats\":{}},\"controls\":{\"blockedAppIds\":[],\"blockedPackages\":[]},\"posts\":[],\"requests\":[],\"listed\":[],\"stamps\":{\"approved\":1798480384525,\"community\":1798480384530}}","sig":"MEUCIAqxO/nuVszD5qL7WMNYpg4a4ePQ3CcCbpn0QuFu/6/OAiEA1hz0K1sFPPt4geQg9QSWcIgybQuva0p1d9BNlejFXA0="}"""
        val feed = HttpClientProvider.json.decodeFromString<PromptFeed>(openNotice(file, "news", key)!!["prompts"].toString())
        assertEquals("Héllo ✓", feed.prompts.single().title)
        assertEquals(emptyMap<String, Long>(), feed.chats)
    }

    /** Hosts a, b and the server, each with its own copy of every file. */
    private inner class Net {
        var now = 1_000 * hour
        val asked = mutableListOf<String>()
        val pages = mutableMapOf<String, String>()
        val folder = Files.createTempDirectory("news").toFile()

        fun board() = NewsBoard(folder, publicKey, listOf("a/", "b/"), "server/", { now }) { url ->
            asked += url
            pages[url] ?: throw IOException("unreachable")
        }
    }

    private fun NewsBoard.at(): Long? = runBlocking { news() }?.get("at")?.jsonPrimitive?.content?.toLong()

    @Test
    fun theServerIsAskedOnceADay() {
        val net = Net()
        val board = net.board()
        net.pages["a/news.json"] = signed("news", 5)
        net.pages["server/news.json"] = signed("news", 6)
        assertEquals("the server knew better", 6L, board.at())
        assertEquals(6L, board.at())
        assertEquals(listOf("a/news.json", "server/news.json"), net.asked)

        repeat(90) {
            net.now += hour / 4
            board.at()
        }
        assertEquals(1, net.asked.count { it.startsWith("server") })
        assertEquals("an older copy is not taken", 6L, board.at())
        // Without any connection the last one stays, also after a restart.
        net.pages.clear()
        net.now += hour
        assertEquals(6L, net.board().at())
        // A server that is down is left alone for two hours, not asked every time.
        net.now += 24 * hour
        net.asked.clear()
        repeat(8) {
            board.at()
            net.now += hour / 4
        }
        assertEquals(1, net.asked.count { it.startsWith("server") })
    }

    @Test
    fun aBlockedHostIsAskedLast() {
        val net = Net()
        net.pages["b/news.json"] = signed("news", 5)
        assertEquals(5L, net.board().at())
        net.asked.clear()
        net.now += hour
        net.board().at()
        assertEquals(listOf("b/news.json"), net.asked)
        net.now += 6 * hour
        net.asked.clear()
        net.board().at()
        assertEquals("a/news.json", net.asked.first())
    }

    @Test
    fun largeFilesAreFetchedOnlyWhenTheyChanged() {
        val net = Net()
        val board = net.board()
        net.pages["a/news.json"] = signed("news", 5, ""","stamps":{"community":3}""")
        net.pages["server/news.json"] = signed("news", 1)
        net.pages["a/community.json"] = signed("community", 3)
        runBlocking { board.file("community") }
        net.now += hour
        runBlocking { board.file("community") }
        assertEquals(1, net.asked.count { it.endsWith("community.json") })
        net.pages["a/news.json"] = signed("news", 9, ""","stamps":{"community":8}""")
        net.pages["a/community.json"] = signed("community", 8)
        net.now += hour
        assertEquals("8", runBlocking { board.file("community") }?.get("at")?.jsonPrimitive?.content)
        assertEquals("the server is spared", 1, net.asked.count { it.startsWith("server") })
    }

    @Test
    fun publicListsKeepThisPhonesOwnMarks() {
        val lists = HttpClientProvider.json.decodeFromString<CommunityLists>(
            """{"file":"community","at":7,"posts":[{"id":1,"title":"A","body":"","author":"x","likes":4}],
               "requests":[{"id":3,"name":"New","url":"u"},{"id":2,"name":"Old","url":"u","votes":9},{"id":1,"name":"Bad","url":"u"}]}""",
        )
        val marked = lists.markedLike(
            listOf(CommunityPost(id = 1, title = "A", author = "x", liked = true)),
            listOf(CommunityRequest(id = 2, name = "Old", voted = true, mine = true)),
            hidden = setOf("1"),
        )
        assertEquals(listOf(true to 4), marked.posts.map { it.liked to it.likes })
        assertEquals(listOf("New", "Old"), marked.requests.map { it.name })
        assertEquals(listOf(false, true), marked.requests.map { it.voted && it.mine })
        assertEquals(9, marked.requests.last().votes)
    }

    @Test
    fun notificationsReadTheShortEntries() {
        val news = HttpClientProvider.json.decodeFromString<News>(
            """{"file":"news","at":7,"stamps":{},"posts":[{"id":1,"title":"A","author":"x","authorName":"X"}],
               "requests":[{"id":3,"name":"New"}],"listed":[{"id":2,"name":"Kite","url":"https://github.com/kite/app"}]}""",
        )
        assertEquals("X", news.posts.single().authorName)
        assertEquals(3L, news.requests.single().id)
        assertEquals("Kite", news.listed.single().name)
    }

    @Test
    fun onlyAnAnswerToThisPersonCounts() {
        val feed = PromptFeed(chatAt = 50, chats = mapOf("mine" to 20L))
        assertEquals(20L, writtenTo("mine", feed))
        assertEquals(0L, writtenTo("other", feed))
        assertEquals("not known yet", 50L, writtenTo("", feed))
        assertEquals("from the server", 50L, writtenTo("mine", feed.copy(chats = null)))
    }
}
