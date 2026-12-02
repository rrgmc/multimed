package com.rangelreale.multimed.i18n

import java.util.Locale

/**
 * The languages the app can be set to (keep in step with `res/xml/locales_config.xml` and the
 * `values-*` folders). [tag] is the BCP 47 language tag; empty for [SYSTEM], which follows the
 * phone's language.
 */
enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ENGLISH("en-US"),
    PORTUGUESE_BRAZIL("pt-BR"),
    ;

    companion object {
        /**
         * The option a stored or system language tag stands for: the exact language and region,
         * else the same language ("pt" or "pt-PT" → Brazilian Portuguese, "en-GB" → English),
         * else [SYSTEM] (blank or unknown tags). Only the first tag of a list counts.
         */
        fun fromTag(tags: String?): AppLanguage {
            val first = tags?.split(',')?.firstOrNull()?.trim().orEmpty()
            if (first.isEmpty()) return SYSTEM
            val locale = Locale.forLanguageTag(first)
            val chosen = entries.filter { it != SYSTEM }
            return chosen.firstOrNull { Locale.forLanguageTag(it.tag) == locale }
                ?: chosen.firstOrNull { Locale.forLanguageTag(it.tag).language == locale.language }
                ?: SYSTEM
        }
    }
}
