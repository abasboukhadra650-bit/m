package com.iptv.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One unified channels screen: by country (flags), by channel name (logos), by category, by quality. Biggest groups first. */
class LiveFragment : Fragment() {
    companion object { fun of(mode: String) = LiveFragment().apply { arguments = Bundle().apply { putString("mode", mode) } } }

    private class Index(
        val countries: List<Pair<String, List<Media>>>, val brands: List<Pair<String, List<Media>>>,
        val cats: List<Pair<String, List<Media>>>, val quality: List<Pair<Int, List<Media>>>
    )

    private var all: List<Media> = emptyList()
    private var idx: Index? = null
    private var mode = "countries"
    private var selKey = ""
    private lateinit var modeBar: LinearLayout
    private lateinit var tileBar: LinearLayout
    private lateinit var tileScroll: HorizontalScrollView
    private lateinit var status: TextView
    private lateinit var titleTv: TextView
    private val ad = GridAdapter()
    private val modeViews = LinkedHashMap<String, TextView>()
    private val tileViews = LinkedHashMap<String, View>()
    private var dp = 1f
    private fun px(v: Int) = (v * dp).toInt()
    private val modes = listOf("all" to "🌐 الكل", "fav" to "⭐ المفضلة", "countries" to "🌍 الدول",
        "brands" to "🏷 حسب اسم القناة", "cats" to "🗂 الفئات", "quality" to "🎞 الجودة")

    private fun pill(c: Int, r: Int = 20) = GradientDrawable().apply { cornerRadius = px(r).toFloat(); setColor(c) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val ctx = requireContext(); dp = ctx.resources.displayMetrics.density
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val ms = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        modeBar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(16), px(4), px(16), px(4)) }
        modes.forEach { (k, label) ->
            val t = TextView(ctx).apply {
                text = label; textSize = 15f; setTextColor(Color.WHITE); setPadding(px(14), px(7), px(14), px(7))
                isFocusable = true; isClickable = true; setOnClickListener { setMode(k) }
                setOnFocusChangeListener { v, f -> v.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(100).start() }
            }
            modeViews[k] = t
            modeBar.addView(t, LinearLayout.LayoutParams(-2, -2).apply { setMargins(px(3), 0, px(3), 0) })
        }
        ms.addView(modeBar); root.addView(ms, LinearLayout.LayoutParams(-1, -2))
        tileScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        tileBar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(12), px(4), px(12), px(4)) }
        tileScroll.addView(tileBar); root.addView(tileScroll, LinearLayout.LayoutParams(-1, -2))
        titleTv = TextView(ctx).apply { setTextColor(Color.WHITE); textSize = 17f; setPadding(px(20), px(6), px(20), px(2)) }
        root.addView(titleTv, LinearLayout.LayoutParams(-1, -2))
        status = TextView(ctx).apply { setTextColor(Color.WHITE); textSize = 18f; setPadding(px(24), px(24), px(24), px(8)) }
        root.addView(status, LinearLayout.LayoutParams(-2, -2))
        val spans = maxOf(3, ctx.resources.displayMetrics.widthPixels / px(170))
        val grid = RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, spans); adapter = ad
            clipToPadding = false; setPadding(px(12), px(8), px(12), px(24))
        }
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        super.onViewCreated(view, s)
        status.text = "جاري تحميل القنوات…"
        val radio = arguments?.getString("mode") == "radio"
        viewLifecycleOwner.lifecycleScope.launch {
            all = try { if (radio) Library.radioAll() else Library.liveAll() } catch (e: Exception) { emptyList() }
            if (all.isEmpty()) { status.text = "ما كاين حتى قناة.\nزيد رابط من ⚙ الإعدادات."; return@launch }
            status.visibility = View.GONE
            idx = withContext(Dispatchers.Default) { buildIndex(all) }
            setMode("countries")
        }
    }

    private fun buildIndex(l: List<Media>): Index {
        val byC = l.groupBy { it.country ?: "?" }.toList().sortedByDescending { it.second.size }
        val countries = byC.filter { it.first == "ma" } + byC.filter { it.first != "ma" && it.first != "?" } + byC.filter { it.first == "?" }
        val brands = l.groupBy { brandKey(it.title) }.filter { it.key.length >= 2 && it.value.size >= 3 }.toList().sortedByDescending { it.second.size }
        val cats = l.groupBy { it.group ?: "Other" }.toList().sortedByDescending { it.second.size }
        val quality = (0..3).mapNotNull { q -> val x = l.filter { Library.qualityOf(it.title) == q }; if (x.isEmpty()) null else q to x }
        return Index(countries, brands, cats, quality)
    }

    fun back(): Boolean {
        if (idx != null && (mode != "countries" || selKey != tileViews.keys.firstOrNull())) { setMode("countries"); return true }
        return false
    }

    private fun setMode(m: String) {
        mode = m
        modeViews.forEach { (k, v) -> v.background = pill(if (k == m) 0xFF1E88E5.toInt() else 0x33FFFFFF) }
        tileBar.removeAllViews(); tileViews.clear()
        val ix = idx ?: return
        when (m) {
            "all" -> { tileScroll.visibility = View.GONE; showList("🌐 كل القنوات", all) }
            "fav" -> { tileScroll.visibility = View.GONE; showList("⭐ المفضلة", Store.list("fav").filter { it.kind == Kind.LIVE }, false) }
            else -> {
                tileScroll.visibility = View.VISIBLE
                when (m) {
                    "countries" -> ix.countries.forEach { (c, l) ->
                        addTile("c:$c", if (c == "?") "🌐" else Countries.flag(c), null, if (c == "?") "غير محدد" else Countries.name(c), l.size)
                    }
                    "brands" -> ix.brands.forEach { (b, l) -> addTile("b:$b", "📺", l.firstOrNull { !it.image.isNullOrBlank() }?.image, b.uppercase(), l.size) }
                    "cats" -> ix.cats.forEach { (g, l) -> addTile("g:$g", Countries.catIcon(g), null, g, l.size) }
                    else -> ix.quality.forEach { (q, l) ->
                        addTile("q:$q", listOf("🔷", "🟦", "🟩", "🟨")[q], null, listOf("4K", "Full HD", "HD", "SD")[q], l.size)
                    }
                }
                tileViews.keys.firstOrNull()?.let { selectTile(it) }
            }
        }
    }

    private fun addTile(key: String, icon: String, logo: String?, label: String, count: Int) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isFocusable = true; isClickable = true
            setPadding(px(8), px(8), px(8), px(6)); background = pill(0x22FFFFFF, 14)
            setOnClickListener { selectTile(key) }
            setOnFocusChangeListener { v, f -> v.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(100).start() }
        }
        val iconBox = FrameLayout(ctx)
        iconBox.addView(TextView(ctx).apply { text = icon; textSize = 28f; gravity = Gravity.CENTER }, FrameLayout.LayoutParams(px(52), px(52)))
        if (!logo.isNullOrBlank()) {
            val iv = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(px(2), px(2), px(2), px(2)) }
            iconBox.addView(iv, FrameLayout.LayoutParams(px(52), px(52)))
            Glide.with(iv).load(logo).into(iv)
        }
        box.addView(iconBox, LinearLayout.LayoutParams(px(52), px(52)))
        box.addView(TextView(ctx).apply {
            text = label; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(px(86), -2))
        box.addView(TextView(ctx).apply { text = "$count"; textSize = 11f; setTextColor(0xFFB0BEC5.toInt()); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(px(86), -2))
        tileViews[key] = box
        tileBar.addView(box, LinearLayout.LayoutParams(-2, -2).apply { setMargins(px(4), 0, px(4), 0) })
    }

    private fun selectTile(key: String) {
        selKey = key
        tileViews.forEach { (k, v) -> v.background = pill(if (k == key) 0xFF1E88E5.toInt() else 0x22FFFFFF, 14) }
        val ix = idx ?: return
        val raw = key.substring(2)
        val nm: String
        val list: List<Media>
        when {
            key.startsWith("c:") -> {
                nm = if (raw == "?") "🌐 غير محدد" else "${Countries.flag(raw)} ${Countries.name(raw)}"
                list = ix.countries.firstOrNull { it.first == raw }?.second ?: emptyList()
            }
            key.startsWith("b:") -> { nm = raw.uppercase(); list = ix.brands.firstOrNull { it.first == raw }?.second ?: emptyList() }
            key.startsWith("g:") -> { nm = raw; list = ix.cats.firstOrNull { it.first == raw }?.second ?: emptyList() }
            else -> {
                val q = raw.toIntOrNull() ?: 0
                nm = listOf("🔷 4K", "🟦 Full HD", "🟩 HD", "🟨 SD")[q]
                list = ix.quality.firstOrNull { it.first == q }?.second ?: emptyList()
            }
        }
        showList(nm, list)
    }

    private fun showList(name: String, l: List<Media>, sort: Boolean = true) {
        titleTv.text = "$name — ${l.size}"
        ad.submit(if (sort) l.sortedWith(compareBy({ Library.qualityOf(it.title) }, { it.title.lowercase() })) else l)
    }

    private fun cardBg(focused: Boolean) = GradientDrawable().apply {
        cornerRadius = px(14).toFloat(); setColor(0xCC0B3D4D.toInt())
        setStroke(px(if (focused) 3 else 1), if (focused) 0xFFFFC107.toInt() else 0x33FFFFFF)
    }

    private class VH(v: View, val img: ImageView, val name: TextView) : RecyclerView.ViewHolder(v)

    private inner class GridAdapter : RecyclerView.Adapter<VH>() {
        private var items: List<Media> = emptyList()
        fun submit(l: List<Media>) { items = l; notifyDataSetChanged() }
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val ctx = p.context
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; isFocusable = true; isClickable = true
                layoutParams = RecyclerView.LayoutParams(-1, px(150)).apply { setMargins(px(6), px(6), px(6), px(6)) }
                background = cardBg(false)
            }
            val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(px(14), px(12), px(14), px(4)) }
            card.addView(img, LinearLayout.LayoutParams(-1, 0, 1f))
            val name = TextView(ctx).apply {
                setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER; maxLines = 2; minLines = 2
                ellipsize = TextUtils.TruncateAt.END; setPadding(px(6), px(2), px(6), px(8))
            }
            card.addView(name, LinearLayout.LayoutParams(-1, -2))
            card.setOnFocusChangeListener { v, f ->
                v.background = cardBg(f); v.animate().scaleX(if (f) 1.07f else 1f).scaleY(if (f) 1.07f else 1f).setDuration(100).start()
            }
            return VH(card, img, name)
        }

        override fun onBindViewHolder(h: VH, i: Int) {
            val m = items[i]
            h.name.text = (if (Store.isFav(m)) "★ " else "") + m.title
            if (m.image.isNullOrBlank()) { Glide.with(h.img).clear(h.img); h.img.setImageDrawable(null) }
            else Glide.with(h.img).load(m.image).into(h.img)
            h.itemView.setOnClickListener { Nav.open(requireActivity(), m, items) }
        }
    }
}
