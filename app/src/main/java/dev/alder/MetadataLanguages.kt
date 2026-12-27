package dev.alder

/**
 * Curated BCP-47 metadata languages supported by TMDB (API-23 safe).
 * Empty tag ("") means follow the app/system display language.
 */
object MetadataLanguages {
    data class Entry(val tag: String, val label: String)

    val ALL: List<Entry> = listOf(
        Entry("", ""),
        Entry("en-US", "English (US) · en-US"),
        Entry("en-GB", "English (UK) · en-GB"),
        Entry("ko-KR", "한국어 (Korean) · ko-KR"),
        Entry("ja-JP", "日本語 (Japanese) · ja-JP"),
        Entry("zh-CN", "简体中文 (Chinese Simplified) · zh-CN"),
        Entry("zh-TW", "繁體中文 (Chinese Traditional) · zh-TW"),
        Entry("es-ES", "Español (Spain) · es-ES"),
        Entry("es-MX", "Español (Mexico) · es-MX"),
        Entry("fr-FR", "Français (French) · fr-FR"),
        Entry("de-DE", "Deutsch (German) · de-DE"),
        Entry("it-IT", "Italiano (Italian) · it-IT"),
        Entry("pt-BR", "Português (Brazil) · pt-BR"),
        Entry("pt-PT", "Português (Portugal) · pt-PT"),
        Entry("ru-RU", "Русский (Russian) · ru-RU"),
        Entry("hi-IN", "हिन्दी (Hindi) · hi-IN"),
        Entry("th-TH", "ไทย (Thai) · th-TH"),
        Entry("vi-VN", "Tiếng Việt (Vietnamese) · vi-VN"),
        Entry("id-ID", "Bahasa Indonesia · id-ID"),
        Entry("ar-SA", "العربية (Arabic) · ar-SA"),
        Entry("tr-TR", "Türkçe (Turkish) · tr-TR"),
        Entry("pl-PL", "Polski (Polish) · pl-PL"),
        Entry("nl-NL", "Nederlands (Dutch) · nl-NL"),
        Entry("sv-SE", "Svenska (Swedish) · sv-SE"),
        Entry("no-NO", "Norsk (Norwegian) · no-NO"),
        Entry("da-DK", "Dansk (Danish) · da-DK"),
        Entry("fi-FI", "Suomi (Finnish) · fi-FI"),
        Entry("cs-CZ", "Čeština (Czech) · cs-CZ"),
        Entry("uk-UA", "Українська (Ukrainian) · uk-UA"),
        Entry("he-IL", "עברית (Hebrew) · he-IL"),
        Entry("el-GR", "Ελληνικά (Greek) · el-GR"),
        Entry("hu-HU", "Magyar (Hungarian) · hu-HU"),
        Entry("ro-RO", "Română (Romanian) · ro-RO"),
    )

    fun labelFor(tag: String, followAppLabel: String): String {
        val clean = tag.trim()
        if (clean.isEmpty()) return followAppLabel
        return ALL.firstOrNull { it.tag.equals(clean, ignoreCase = true) }?.label ?: clean
    }

    fun filter(query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return ALL
        return ALL.filter { it.tag.isEmpty() || it.tag.lowercase().contains(q) || it.label.lowercase().contains(q) }
    }
}
