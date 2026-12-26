package com.ardeman.krida.core.more

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** One of the owner's other apps, ready to show. [icon] is an https PNG, [iconFile] its file name. [category] is
 *  an [AppCategory.id] and [status] the release stage on this platform as shown (Released, Closed
 *  test, Web…); both are empty when the list names none. */
data class OtherApp(
    val id: String,
    val name: String,
    val category: String,
    val status: String,
    val detail: String,
    val icon: String,
    val iconFile: String,
    val link: String,
)

data class AppCategory(val id: String, val name: String)

/** [categories] are the filters: only those with an app here, and none when they would not narrow the list. */
data class MoreAppsList(val apps: List<OtherApp>, val categories: List<AppCategory>)

/**
 * The owner's app list, shared by all of their apps: `public/apps/v1.json` in the profile project,
 * served at [URL]. The phone fetches it at most once per [REFRESH_MS] and keeps the last good copy;
 * [BUNDLED] shows until then.
 */
object MoreApps {
    const val URL: String = "https://ardeman.com/apps/v1.json"
    const val REFRESH_MS: Long = 24L * 60 * 60 * 1000
    /** An icon file bigger than this is not kept. */
    const val MAX_ICON_BYTES: Int = 300_000

    /** With more apps than this the list scrolls inside its card and the category filter shows. */
    const val SCROLL_AFTER: Int = 4

    private const val SELF = "krida"
    private const val MAX_APPS = 50
    private val iconName = Regex("[a-z0-9][a-z0-9-]*\\.png")
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The apps to show, without Krida itself. An entry that is broken or has an unsafe link is
     * skipped; empty when nothing in [raw] is usable, so the caller keeps the list it has.
     */
    fun parse(raw: String, android: Boolean, indonesian: Boolean): MoreAppsList {
        val root = try {
            json.parseToJsonElement(raw) as? JsonObject
        } catch (_: Exception) {
            null
        }
        fun labels(key: String) = entries(root, key, Label.serializer())
            .map { AppCategory(it.id, it.name.pick(indonesian)) }
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.id }
        val named = labels("categories")
        val statuses = labels("statuses")
        val apps = entries(root, "apps", Entry.serializer())
            .mapNotNull { it.toApp(android, indonesian, named, statuses) }
            .filter { it.id != SELF }.distinctBy { it.id }.take(MAX_APPS)
        val used = named.filter { category -> apps.any { it.category == category.id } }
        val filters = if (apps.size > SCROLL_AFTER && used.size > 1) used else emptyList()
        return MoreAppsList(apps, filters)
    }

    private fun <T> entries(root: JsonObject?, key: String, serializer: KSerializer<T>): List<T> =
        (root?.get(key) as? JsonArray).orEmpty().mapNotNull { element ->
            try {
                json.decodeFromJsonElement(serializer, element)
            } catch (_: Exception) {
                null
            }
        }

    private fun Entry.toApp(
        android: Boolean,
        indonesian: Boolean,
        categories: List<AppCategory>,
        statuses: List<AppCategory>,
    ): OtherApp? {
        val link = (if (android) links.android else links.ios) ?: links.web?.pick(indonesian) ?: return null
        val file = icon.substringAfterLast('/')
        val text = detail.pick(indonesian)
        if (!link.startsWith("https://") || !icon.startsWith("https://") || !iconName.matches(file)) return null
        if (id.isBlank() || name.isBlank() || text.isBlank()) return null
        val stage = if (android) status?.android else status?.ios
        return OtherApp(
            id, name,
            categories.find { it.id == category }?.id.orEmpty(),
            statuses.find { it.id == stage }?.name.orEmpty(),
            text, icon, file, link,
        )
    }

    @Serializable
    private data class Entry(
        val id: String,
        val name: String,
        val category: String? = null,
        val status: Status? = null,
        val detail: Texts,
        val icon: String,
        val links: Links,
    )

    @Serializable
    private data class Label(val id: String, val name: Texts)

    /** Ids from the list's `statuses`. */
    @Serializable
    private data class Status(val android: String? = null, val ios: String? = null)

    @Serializable
    private data class Texts(@SerialName("id") val indonesian: String, @SerialName("en") val english: String) {
        fun pick(indonesian: Boolean) = if (indonesian) this.indonesian else english
    }

    @Serializable
    private data class Links(val android: String? = null, val ios: String? = null, val web: Texts? = null)

    /** Shown offline and before the first fetch. The app ships an icon for each of these. */
    val BUNDLED: String = """
{
  "categories": [
    {
      "id": "games",
      "name": {
        "id": "Game",
        "en": "Games"
      }
    },
    {
      "id": "learning",
      "name": {
        "id": "Belajar",
        "en": "Learning"
      }
    },
    {
      "id": "worship",
      "name": {
        "id": "Ibadah",
        "en": "Worship"
      }
    },
    {
      "id": "productivity",
      "name": {
        "id": "Produktivitas",
        "en": "Productivity"
      }
    }
  ],
  "statuses": [
    {
      "id": "stable",
      "name": {
        "id": "Rilis",
        "en": "Released"
      }
    },
    {
      "id": "beta",
      "name": {
        "id": "Beta",
        "en": "Beta"
      }
    },
    {
      "id": "closed",
      "name": {
        "id": "Uji tertutup",
        "en": "Closed test"
      }
    },
    {
      "id": "web",
      "name": {
        "id": "Web",
        "en": "Web"
      }
    }
  ],
  "apps": [
    {
      "id": "coba-lagi",
      "name": "Coba Lagi",
      "category": "learning",
      "status": {
        "android": "stable",
        "ios": "stable"
      },
      "detail": {
        "id": "Belajar coding sambil bermain",
        "en": "Learn to code through play"
      },
      "icon": "https://ardeman.com/apps/icons/coba-lagi.png",
      "links": {
        "android": "https://play.google.com/store/apps/details?id=com.ardeman.cobalagi",
        "ios": "https://apps.apple.com/app/id6823508005",
        "web": {
          "id": "https://cobalagi.ardeman.com/",
          "en": "https://cobalagi.ardeman.com/"
        }
      }
    },
    {
      "id": "bedug",
      "name": "Bedug",
      "category": "worship",
      "status": {
        "android": "closed",
        "ios": "stable"
      },
      "detail": {
        "id": "Jadwal salat, Al-Qur’an, dan zikir",
        "en": "Prayer times, Quran and dhikr"
      },
      "icon": "https://ardeman.com/apps/icons/bedug.png",
      "links": {
        "ios": "https://apps.apple.com/app/id6824662589",
        "web": {
          "id": "https://bedug.ardeman.com/",
          "en": "https://bedug.ardeman.com/en/"
        }
      }
    },
    {
      "id": "bilah-aksara",
      "name": "Bilah Aksara",
      "category": "games",
      "status": {
        "android": "closed",
        "ios": "closed"
      },
      "detail": {
        "id": "Petualangan aksi dunia terbuka",
        "en": "Open-world action adventure"
      },
      "icon": "https://ardeman.com/apps/icons/bilah-aksara.png",
      "links": {
        "web": {
          "id": "https://bilahaksara.ardeman.com/",
          "en": "https://bilahaksara.ardeman.com/"
        }
      }
    },
    {
      "id": "catat-saja",
      "name": "Catat Saja",
      "category": "productivity",
      "status": {
        "android": "web",
        "ios": "web"
      },
      "detail": {
        "id": "Catatan, tugas, dan keuangan",
        "en": "Notes, tasks and money"
      },
      "icon": "https://ardeman.com/apps/icons/catat-saja.png",
      "links": {
        "web": {
          "id": "https://catatsaja.ardeman.com/",
          "en": "https://catatsaja.ardeman.com/"
        }
      }
    }
  ]
}
""".trimIndent()
}
