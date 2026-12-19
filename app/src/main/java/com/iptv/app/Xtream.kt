package com.iptv.app

import android.net.Uri
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

private fun JsonObject.s(k: String): String? = get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

class XSrc(val base: String, val user: String, val pass: String) {
    val key: String = (base + user).hashCode().toString().replace("-", "n")
    fun api(action: String, extra: String = ""): String =
        "$base/player_api.php?username=${URLEncoder.encode(user, "UTF-8")}&password=${URLEncoder.encode(pass, "UTF-8")}&action=$action$extra"
}

class XResult(val live: List<Media>, val movies: List<Media>, val series: List<Media>)

/** VOD library with Xtream-style API (player_api.php / get.php links, or host + username + password). */
object Xtream {
    fun parse(url: String): XSrc? {
        val uri = try { Uri.parse(url.trim()) } catch (e: Exception) { return null }
        val user = uri.getQueryParameter("username") ?: return null
        val pass = uri.getQueryParameter("password") ?: return null
        val auth = uri.encodedAuthority ?: return null
        return XSrc((uri.scheme ?: "http") + "://" + auth, user, pass)
    }

    private suspend fun list(x: XSrc, action: String): List<JsonObject> {
        val body = Repo.cachedGet(x.api(action), 6 * 3600_000L)
        return withContext(Dispatchers.Default) {
            val el = JsonParser.parseString(body)
            if (!el.isJsonArray) emptyList() else el.asJsonArray.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
        }
    }

    private suspend fun cats(x: XSrc, action: String): Map<String, String> =
        try { list(x, action).associate { (it.s("category_id") ?: "") to (it.s("category_name") ?: "") } } catch (e: Exception) { emptyMap() }

    suspend fun load(x: XSrc): XResult {
        val vc = cats(x, "get_vod_categories")
        val movies = list(x, "get_vod_streams").mapNotNull { o ->
            val id = o.s("stream_id") ?: return@mapNotNull null
            val name = o.s("name") ?: return@mapNotNull null
            Media("pl_x_${x.key}_$id", name, o.s("stream_icon"), Kind.MOVIE,
                "${x.base}/movie/${x.user}/${x.pass}/$id.${o.s("container_extension") ?: "mp4"}",
                o.s("rating"), o.s("added")?.toLongOrNull() ?: 0L, vc[o.s("category_id") ?: ""] ?: "VOD")
        }
        val sc = cats(x, "get_series_categories")
        val series = try {
            list(x, "get_series").mapNotNull { o ->
                val id = o.s("series_id") ?: return@mapNotNull null
                val name = o.s("name") ?: return@mapNotNull null
                Media("pl_xs_${x.key}_$id", name, o.s("cover"), Kind.SERIES, null, o.s("rating"),
                    (o.s("last_modified") ?: o.s("added"))?.toLongOrNull() ?: 0L, sc[o.s("category_id") ?: ""] ?: "Series")
            }
        } catch (e: Exception) { emptyList() }
        val lc = cats(x, "get_live_categories")
        val live = try {
            list(x, "get_live_streams").mapNotNull { o ->
                val id = o.s("stream_id") ?: return@mapNotNull null
                val name = o.s("name") ?: return@mapNotNull null
                Media("xl_${x.key}_$id", name, o.s("stream_icon"), Kind.LIVE, "${x.base}/live/${x.user}/${x.pass}/$id.m3u8",
                    null, 0L, lc[o.s("category_id") ?: ""] ?: "Live", null, Countries.of(null, lc[o.s("category_id") ?: ""], name))
            }
        } catch (e: Exception) { emptyList() }
        return XResult(live, movies, series)
    }

    suspend fun episodes(x: XSrc, seriesId: String): List<Media> {
        val body = Repo.cachedGet(x.api("get_series_info", "&series_id=${URLEncoder.encode(seriesId, "UTF-8")}"), 6 * 3600_000L)
        return withContext(Dispatchers.Default) {
            val root: JsonElement = JsonParser.parseString(body)
            val eps = root.takeIf { it.isJsonObject }?.asJsonObject?.get("episodes")
            if (eps == null || !eps.isJsonObject) return@withContext emptyList<Media>()
            val out = mutableListOf<Triple<Int, Int, Media>>()
            for ((season, arr) in eps.asJsonObject.entrySet()) {
                if (!arr.isJsonArray) continue
                for (e in arr.asJsonArray) {
                    val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val id = o.s("id") ?: continue
                    val ext = o.s("container_extension") ?: "mp4"
                    val n = o.s("episode_num")?.toIntOrNull() ?: 0
                    val sn = season.toIntOrNull() ?: 0
                    out.add(Triple(sn, n, Media("ep_xt_${x.key}_$id", "S$sn E$n · ${o.s("title") ?: ""}", null, Kind.MOVIE,
                        "${x.base}/series/${x.user}/${x.pass}/$id.$ext")))
                }
            }
            out.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
        }
    }

    suspend fun vodInfo(x: XSrc, vodId: String): Info {
        val body = Repo.cachedGet(x.api("get_vod_info", "&vod_id=${URLEncoder.encode(vodId, "UTF-8")}"), 6 * 3600_000L)
        return withContext(Dispatchers.Default) {
            val o = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject?.get("info")?.takeIf { it.isJsonObject }?.asJsonObject
            if (o == null) Info(null, null, null, null, null, null, null, null, null) else {
                val bd = o.get("backdrop_path")
                val backdrop = when {
                    bd != null && bd.isJsonArray && bd.asJsonArray.size() > 0 && bd.asJsonArray[0].isJsonPrimitive -> bd.asJsonArray[0].asString
                    bd != null && bd.isJsonPrimitive -> bd.asString
                    else -> null
                }
                Info(o.s("plot") ?: o.s("description"), o.s("cast"), o.s("director"), o.s("genre"),
                    (o.s("releasedate") ?: o.s("release_date"))?.take(4), o.s("duration"), o.s("rating"), backdrop, o.s("movie_image"))
            }
        }
    }

    /** JSON catalog: [{title|name, url|stream|link, poster|image|logo|cover, group|category}, ...] */
    fun jsonCatalog(t: String): List<Media> {
        val el = JsonParser.parseString(t)
        val arr = when {
            el.isJsonArray -> el.asJsonArray
            el.isJsonObject -> el.asJsonObject.entrySet().firstOrNull { it.value.isJsonArray }?.value?.asJsonArray
            else -> null
        } ?: return emptyList()
        return arr.mapNotNull { x ->
            val o = x.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = o.s("url") ?: o.s("stream") ?: o.s("link") ?: o.s("src") ?: return@mapNotNull null
            val title = o.s("title") ?: o.s("name") ?: url.substringAfterLast('/')
            Media("pl_j_${url.hashCode()}", title, o.s("poster") ?: o.s("image") ?: o.s("logo") ?: o.s("cover") ?: o.s("thumbnail"),
                Kind.MOVIE, url, o.s("rating"), 0L, o.s("group") ?: o.s("category") ?: o.s("genre") ?: "JSON")
        }
    }
}

/** Open directory / web folder listing with video files (Apache, nginx, ...). Follows sub-folders (2 levels). */
object OpenDir {
    private val hrefRe = Regex("href=[\"']([^\"'#]+)[\"']", RegexOption.IGNORE_CASE)
    private val vid = listOf(".mp4", ".mkv", ".avi", ".mov", ".m4v", ".webm")

    suspend fun crawl(root: String, firstHtml: String): List<Media> {
        val out = ArrayList<Media>(); val seen = HashSet<String>(); var pages = 0
        val dir0 = if (root.substringBefore('?').endsWith("/")) root.substringBefore('?') else root.substringBefore('?') + "/"
        suspend fun walk(dir: String, html: String, depth: Int, group: String) {
            pages++
            for (m in hrefRe.findAll(html)) {
                val href = m.groupValues[1]
                if (href.startsWith("?") || href.startsWith("mailto") || href.startsWith("javascript")) continue
                val abs = try { java.net.URI(dir).resolve(href).toString() } catch (e: Exception) { continue }
                val clean = abs.substringBefore('?')
                if (!clean.startsWith(dir) || clean == dir) continue
                val raw = clean.trimEnd('/').substringAfterLast('/')
                val name = try { java.net.URLDecoder.decode(raw, "UTF-8") } catch (e: Exception) { raw }
                if (clean.endsWith("/")) {
                    if (depth < 2 && pages < 150 && seen.add(clean)) {
                        val sub = try { Repo.m3uText(clean) } catch (e: Exception) { continue }
                        walk(clean, sub, depth + 1, name)
                    }
                } else if (vid.any { clean.lowercase().endsWith(it) } && seen.add(clean)) {
                    out.add(Media("pl_d_${clean.hashCode()}", name.substringBeforeLast('.').replace('.', ' ').replace('_', ' '),
                        null, Kind.MOVIE, abs, null, 0L, group))
                }
            }
        }
        val g0 = try { java.net.URI(dir0).path.trimEnd('/').substringAfterLast('/') } catch (e: Exception) { "" }
        walk(dir0, firstHtml, 0, g0.ifBlank { "Library" })
        return out
    }
}
