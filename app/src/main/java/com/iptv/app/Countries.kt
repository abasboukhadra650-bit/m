package com.iptv.app

/** Country detection (tvg-id suffix like "2M.ma", "FR| TF1" prefixes, group names) + flags + category icons. */
object Countries {
    private val names = mapOf(
        "ma" to "المغرب", "dz" to "الجزائر", "tn" to "تونس", "eg" to "مصر", "ly" to "ليبيا", "mr" to "موريتانيا",
        "sa" to "السعودية", "ae" to "الإمارات", "qa" to "قطر", "kw" to "الكويت", "bh" to "البحرين", "om" to "عمان",
        "ye" to "اليمن", "iq" to "العراق", "sy" to "سوريا", "lb" to "لبنان", "jo" to "الأردن", "ps" to "فلسطين", "sd" to "السودان",
        "fr" to "فرنسا", "be" to "بلجيكا", "ch" to "سويسرا", "es" to "إسبانيا", "pt" to "البرتغال", "it" to "إيطاليا",
        "de" to "ألمانيا", "nl" to "هولندا", "uk" to "بريطانيا", "us" to "أمريكا", "ca" to "كندا", "tr" to "تركيا",
        "br" to "البرازيل", "ru" to "روسيا", "in" to "الهند", "pk" to "باكستان", "ir" to "إيران", "pl" to "بولندا",
        "ro" to "رومانيا", "gr" to "اليونان", "se" to "السويد", "at" to "النمسا", "cn" to "الصين", "jp" to "اليابان",
        "kr" to "كوريا", "mx" to "المكسيك", "ua" to "أوكرانيا", "il" to "إسرائيل", "sn" to "السنغال", "ci" to "ساحل العاج"
    )

    private val kw = listOf(
        "ma" to listOf("morocco", "maroc", "مغرب"), "dz" to listOf("algeria", "algérie", "algerie", "جزائر"),
        "tn" to listOf("tunisia", "tunisie", "تونس"), "eg" to listOf("egypt", "égypte", "مصر"),
        "sa" to listOf("saudi", "ksa", "سعود"), "ae" to listOf("emirates", "uae", "الإمارات"),
        "qa" to listOf("qatar", "قطر"), "kw" to listOf("kuwait", "كويت"), "iq" to listOf("iraq", "عراق"),
        "lb" to listOf("lebanon", "liban", "لبنان"), "fr" to listOf("france", "french", "français"),
        "es" to listOf("spain", "españa", "spanish"), "it" to listOf("italy", "italia"), "de" to listOf("germany", "deutsch"),
        "tr" to listOf("turkey", "türk", "turk", "ترك"), "us" to listOf("usa", "united states", "american"),
        "uk" to listOf("united kingdom", "british", "britain")
    )

    private val prefixRe = Regex("^\\s*([A-Za-z]{2})\\s*[|:\\-–]\\s*")

    fun name(c: String): String = names[c] ?: c.uppercase()

    fun flag(c: String): String {
        val x = if (c == "uk") "gb" else c
        if (x.length != 2 || !x.all { it in 'a'..'z' }) return "🌐"
        return x.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }

    fun of(tvgId: String?, group: String?, title: String): String? {
        val id = tvgId?.substringBefore('@')?.substringAfterLast('.', "")?.lowercase()
        if (id != null && id.length == 2 && id.all { it in 'a'..'z' }) return if (id == "gb") "uk" else id
        val m = prefixRe.find(title) ?: prefixRe.find(group ?: "")
        val p = m?.groupValues?.get(1)?.lowercase()
        if (p != null && names.containsKey(p)) return p
        val g = (group ?: "").lowercase()
        for ((c, ks) in kw) if (ks.any { g.contains(it) }) return c
        return null
    }

    fun catIcon(group: String): String {
        val s = group.lowercase()
        fun has(vararg k: String) = k.any { s.contains(it) }
        return when {
            has("news", "أخبار", "info") -> "📰"
            has("sport", "رياض") -> "⚽"
            has("movie", "film", "cinema", "أفلام") -> "🎬"
            has("series", "مسلسل", "drama") -> "🎭"
            has("kid", "child", "cartoon", "anim", "أطفال") -> "🧸"
            has("music", "موسيق") -> "🎵"
            has("relig", "quran", "قرآن", "islam", "دين") -> "🕌"
            has("doc", "وثائق") -> "🎥"
            has("radio", "راديو") -> "📻"
            has("entertain", "ترفيه") -> "🎉"
            has("comedy") -> "😂"
            has("educat", "تعليم") -> "🎓"
            has("cook", "lifestyle") -> "🍳"
            has("business") -> "💼"
            has("weather") -> "⛅"
            has("shop") -> "🛍"
            has("travel") -> "✈"
            has("culture", "ثقاف") -> "🏛"
            has("family") -> "👨‍👩‍👧"
            has("legislative") -> "⚖"
            has("outdoor") -> "🌲"
            has("science") -> "🔬"
            has("classic") -> "📼"
            else -> "📺"
        }
    }
}
