// 二改新增：热搜仓库、缓存与默认关闭偏好单测
package dev.bilby.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import dev.bilby.api.BiliClient
import dev.bilby.api.BiliResult
import dev.bilby.api.DeviceFingerprint
import dev.bilby.api.WbiKeys
import dev.bilby.api.WbiSigner
import dev.bilby.ui.BilbyWindowSize
import dev.bilby.ui.search.searchHotPreviewColumns
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHotRepositoryTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Test
    fun `square response merges pinned and list, cleans fields, signs request and limits result`() = runTest {
        var requestedUrl = ""
        var referer = ""
        val listJson = (1..15).joinToString(",") { i ->
            """{"keyword":"词$i","show_name":"展示$i","icon":"http://i0.hdslb.com/$i.png","recommend_reason":"热度·上升"}"""
        }
        val body = """
            {"code":0,"message":"0","data":{"trending":{
              "top_list":[{"keyword":"置顶词","show_name":"置顶展示","show_live_icon":true}],
              "list":[
                {"keyword":"置顶词","show_name":"重复置顶"},
                $listJson,
                {"keyword":"图标对象","icon":{"url":"//i0.hdslb.com/obj.png"}},
                {"keyword":"数字图标","icon":0},
                {"keyword":"","show_name":"纯展示回退"},
                {"keyword":"  ","show_name":"  "}
              ]
            }}}
        """.trimIndent()
        val (repo, _) = makeRepo(nowMillis = { 10_000L }) { req ->
            requestedUrl = req.url.toString()
            referer = req.headers[HttpHeaders.Referrer].orEmpty()
            jsonResponse(body)
        }

        val preview = repo.hotSearch(limit = 10)
        assertTrue(preview is BiliResult.Ok)
        val items = (preview as BiliResult.Ok).value
        assertEquals(10, items.size)
        assertEquals("置顶词", items[0].keyword)
        assertEquals("置顶展示", items[0].displayName)
        assertTrue(items[0].isTop)
        assertTrue(items[0].isLive)
        assertEquals("词1", items[1].keyword)
        assertFalse(items[1].isTop)
        assertEquals("https://i0.hdslb.com/1.png", items[1].iconUrl)
        assertEquals("热度  上升", items[1].recommendReason)
        assertFalse(items.any { it.keyword == "  " })
        assertTrue(requestedUrl.contains("/x/web-interface/wbi/search/square"))
        assertTrue(requestedUrl.contains("w_rid=") && requestedUrl.contains("wts="))
        assertTrue(requestedUrl.contains("limit=30"))
        assertEquals("https://search.bilibili.com/", referer)

        val all = repo.hotSearch(limit = 30)
        assertTrue(all is BiliResult.Ok)
        val allItems = (all as BiliResult.Ok).value
        assertEquals(19, allItems.size)
        assertEquals("https://i0.hdslb.com/obj.png", allItems.first { it.keyword == "图标对象" }.iconUrl)
        assertEquals("", allItems.first { it.keyword == "数字图标" }.iconUrl)
        assertEquals("纯展示回退", allItems.last().keyword)
        assertEquals("纯展示回退", allItems.last().displayName)
        assertTrue(allItems.none { it.recommendReason.contains('·') })
    }

    @Test
    fun `falls back to root-level hotword envelope when square fails`() = runTest {
        val squareCalls = AtomicInteger()
        val fallbackCalls = AtomicInteger()
        val (repo, _) = makeRepo { req ->
            if (req.url.encodedPath.endsWith("/x/web-interface/wbi/search/square")) {
                squareCalls.incrementAndGet()
                jsonResponse("""{"code":-412,"message":"risk","data":null}""")
            } else if (req.url.host == "s.search.bilibili.com" && req.url.encodedPath == "/main/hotword") {
                fallbackCalls.incrementAndGet()
                jsonResponse(
                    """{"code":0,"message":"0","top_list":[{"keyword":"热搜置顶"}],"list":[{"keyword":"热搜甲"},{"keyword":"热搜置顶"},{"keyword":"热搜乙","show_live_icon":true}]}""",
                )
            } else {
                error("unexpected url ${req.url}")
            }
        }

        val result = repo.hotSearch(limit = 30)
        assertTrue(result is BiliResult.Ok)
        val items = (result as BiliResult.Ok).value
        assertEquals(listOf("热搜置顶", "热搜甲", "热搜乙"), items.map { it.keyword })
        assertEquals(listOf(true, false, false), items.map { it.isTop })
        assertTrue(items.last().isLive)
        assertEquals(1, squareCalls.get())
        assertEquals(1, fallbackCalls.get())
    }

    @Test
    fun `fallback business error is returned and logged instead of swallowed`() = runTest {
        val (repo, _) = makeRepo {
            if (it.url.host == "s.search.bilibili.com") {
                jsonResponse("""{"code":-500,"message":"fallback boom","list":[]}""")
            } else {
                jsonResponse("""{"code":0,"message":"0","data":{"trending":{"list":[]}}}""")
            }
        }
        val result = repo.hotSearch()
        assertTrue(result is BiliResult.ApiError)
        assertEquals(-500, (result as BiliResult.ApiError).code)
    }

    @Test
    fun `cache lasts five minutes and forceRefresh bypasses cache`() = runTest {
        var clock = 1_000L
        val calls = AtomicInteger()
        val (repo, _) = makeRepo(nowMillis = { clock }) {
            val n = calls.incrementAndGet()
            jsonResponse("""{"code":0,"data":{"trending":{"list":[{"keyword":"词$n"}]}}}""")
        }

        assertEquals("词1", (repo.hotSearch(10) as BiliResult.Ok).value.single().keyword)
        clock += 4 * 60 * 1000L
        assertEquals("词1", (repo.hotSearch(10) as BiliResult.Ok).value.single().keyword)
        assertEquals(1, calls.get())

        clock += 2 * 60 * 1000L
        assertEquals("词2", (repo.hotSearch(10) as BiliResult.Ok).value.single().keyword)
        assertEquals(2, calls.get())

        assertEquals("词3", (repo.hotSearch(10, forceRefresh = true) as BiliResult.Ok).value.single().keyword)
        assertEquals(3, calls.get())
    }

    @Test
    fun `search hot preference defaults to false and persists changes`() = runTest {
        assertFalse(AppearancePrefs().searchHotEnabled)
        val settings = SettingsStore(inMemoryPreferencesStore())
        assertFalse(settings.appearancePrefs.first().searchHotEnabled)
        settings.saveSearchHotEnabled(true)
        assertTrue(settings.appearancePrefs.first().searchHotEnabled)
        settings.saveSearchHotEnabled(false)
        assertFalse(settings.appearancePrefs.first().searchHotEnabled)
    }

    @Test
    fun `hot layout policy follows compact width and compact height breakpoints`() {
        assertEquals(2, searchHotPreviewColumns(BilbyWindowSize.Compact))
        assertEquals(3, searchHotPreviewColumns(BilbyWindowSize.Medium))
        assertEquals(3, searchHotPreviewColumns(BilbyWindowSize.Expanded))
    }

    private fun makeRepo(
        nowMillis: () -> Long = { 0L },
        handler: suspend MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): Pair<SearchRepository, SettingsStore> {
        val prefs = inMemoryPreferencesStore()
        val http = HttpClient(MockEngine(handler)) {
            expectSuccess = false
            install(ContentNegotiation) { json(json) }
        }
        val settings = SettingsStore(prefs)
        val client = BiliClient(
            http = http,
            settings = settings,
            wbiSigner = WbiSigner { WbiKeys("0".repeat(32), "1".repeat(32)) },
            fingerprint = DeviceFingerprint(FingerprintStore(prefs), http, json),
        )
        return SearchRepository(client, nowMillis) to settings
    }

    private fun MockRequestHandleScope.jsonResponse(body: String) = respond(
        content = body,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun inMemoryPreferencesStore(initial: Preferences = emptyPreferences()): DataStore<Preferences> =
        object : DataStore<Preferences> {
            private val mutex = Mutex()
            private val state = MutableStateFlow(initial)
            override val data: Flow<Preferences> = state
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                mutex.withLock {
                    val updated = transform(state.value)
                    state.value = updated
                    updated
                }
        }
}
