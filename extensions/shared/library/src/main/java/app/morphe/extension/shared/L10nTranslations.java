/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.morphe.extension.shared;

import java.util.Map;

/**
 * Hushfacebook's text in every language the bundle carries, one table per language.
 *
 * <p>Only the default English text is kept: English is the language the keys are written in,
 * so the bundle carries no translation table and every lookup falls back to English.
 */
public final class L10nTranslations {
    private L10nTranslations() {
    }

    /** The language tags with a table, lower case. Only English is kept, so there are none. */
    static final String[] LANGUAGES = {};

    /**
     * The table for one language tag, or null when nothing was translated into it.
     * Only English is kept, so no language has a table.
     */
    static Map<String, String> of(String language) {
        return null;
    }
}
