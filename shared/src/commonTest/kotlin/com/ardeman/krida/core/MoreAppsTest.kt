package com.ardeman.krida.core

import com.ardeman.krida.core.more.MoreApps
import kotlin.test.Test
import kotlin.test.assertEquals

class MoreAppsTest {
    private fun app(
        id: String,
        icon: String = "https://x.test/$id.png",
        links: String = """{"web":{"id":"https://x.test/","en":"https://x.test/en/"}}""",
    ) = """{"id":"$id","name":"N","detail":{"id":"i","en":"e"},"icon":"$icon","links":$links}"""

    private fun ids(vararg apps: String) =
        MoreApps.parse("""{"apps":[${apps.joinToString(",")}]}""", android = true, indonesian = true).apps.map { it.id }

    @Test
    fun bundledListOpensTheStoreOrTheSite() {
        val android = MoreApps.parse(MoreApps.BUNDLED, android = true, indonesian = false).apps
        val ios = MoreApps.parse(MoreApps.BUNDLED, android = false, indonesian = true).apps
        assertEquals(listOf("coba-lagi", "bedug", "bilah-aksara", "catat-saja"), android.map { it.id })
        assertEquals(android.map { it.id }, ios.map { it.id })
        assertEquals("https://play.google.com/store/apps/details?id=com.ardeman.cobalagi", android[0].link)
        assertEquals("https://bedug.ardeman.com/en/", android[1].link)
        assertEquals("https://apps.apple.com/app/id6824662589", ios[1].link)
        assertEquals("Notes, tasks and money", android[3].detail)
        assertEquals("Catatan, tugas, dan keuangan", ios[3].detail)
        assertEquals("catat-saja.png", ios[3].iconFile)
        assertEquals(listOf("Released", "Closed test", "Closed test", "Web"), android.map { it.status })
        assertEquals(listOf("Rilis", "Rilis", "Uji tertutup", "Web"), ios.map { it.status })
    }

    @Test
    fun skipsItselfDuplicatesAndBrokenEntries() {
        val unknown = app("a").replaceFirst("{", """{"status":{"android":"new"},""")
        assertEquals("", MoreApps.parse("""{"apps":[$unknown]}""", android = true, indonesian = true).apps.single().status)
        assertEquals(listOf("a", "b"), ids(app("krida"), app("a"), """{"id":"half"}""", "7", app("a"), app("b")))
    }

    @Test
    fun skipsUnsafeLinksAndIcons() {
        assertEquals(
            listOf("ok"),
            ids(
                app("ok"),
                app("http", links = """{"android":"http://x.test/"}"""),
                app("scheme", links = """{"android":"tel:1"}"""),
                app("nolink", links = "{}"),
                app("icon", icon = "http://x.test/icon.png"),
                app("path", icon = "https://x.test/.."),
            ),
        )
    }

    @Test
    fun unusableTextGivesNoApps() {
        for (raw in listOf("", "<html>", "[]", "{}", """{"apps":{}}""")) {
            assertEquals(emptyList(), MoreApps.parse(raw, android = false, indonesian = false).apps)
        }
    }

    @Test
    fun filterShowsOnlyForALongListWithSeveralCategories() {
        fun filters(vararg categories: String): List<String> {
            val names = listOf("empty", "a", "b").joinToString(",") { """{"id":"$it","name":{"id":"$it-id","en":"$it-en"}}""" }
            val apps = categories.mapIndexed { i, c -> app("app$i").replaceFirst("{", """{"category":"$c",""") }
            val list = MoreApps.parse(
                """{"categories":[$names],"apps":[${apps.joinToString(",")}]}""", android = true, indonesian = false,
            )
            assertEquals(categories.map { if (it == "unknown") "" else it }, list.apps.map { it.category })
            return list.categories.map { it.name }
        }
        assertEquals(listOf("a-en", "b-en"), filters("b", "a", "a", "unknown", "b"))
        assertEquals(emptyList(), filters("a", "b", "a", "b"))
        assertEquals(emptyList(), filters("a", "a", "a", "a", "a"))
    }
}
