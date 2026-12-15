/*
 * Copyright 2026 Morphe.
 * Adapted from https://github.com/itolkien/morphe-universal-captions
 * https://github.com/MorpheApp/morphe-patches/pull/3754
 * https://github.com/MorpheApp/morphe-patches/pull/3891
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.captions;

import androidx.annotation.Nullable;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import app.morphe.extension.shared.Logger;

@SuppressWarnings("unused")
public final class AutoTranslateCaptionsPatch {

    private static final Pattern LANGUAGE_CODE_PATTERN = Pattern.compile("[a-z]{2,8}(-[A-Za-z0-9]{2,8})*");
    private static final Pattern VSS_ID_SUFFIX_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    /**
     * Translation languages added if YouTube does not offer them.
     * Language codes are the codes YouTube uses for translations
     * (player translation languages of video FlcePQVkmM4, 2026-10-16).
     * Not all languages may be available for all videos.
     */
    private static final String[] TRANSLATION_LANGUAGES = {
            "aa", "ab", "af", "ak", "am", "ar", "as", "ay", "az", "ba", "be", "bg", "bho", "bn",
            "bo", "br", "bs", "ca", "ceb", "co", "crs", "cs", "cy", "da", "de", "dv", "dz", "ee",
            "el", "en", "eo", "es", "et", "eu", "fa", "fi", "fil", "fj", "fo", "fr", "fy", "ga",
            "gaa", "gd", "gl", "gn", "gu", "gv", "ha", "haw", "hi", "hmn", "hr", "ht", "hu", "hy",
            "id", "ig", "is", "it", "iu", "iw", "ja", "jv", "ka", "kha", "kk", "kl", "km", "kn",
            "ko", "kri", "ku", "ky", "la", "lb", "lg", "ln", "lo", "lt", "lua", "luo", "lv", "mfe",
            "mg", "mi", "mk", "ml", "mn", "mr", "ms", "mt", "my", "ne", "new", "nl", "no", "nso",
            "ny", "oc", "om", "or", "os", "pa", "pam", "pl", "ps", "pt", "pt-PT", "qu", "rn", "ro",
            "ru", "rw", "sa", "sd", "sg", "si", "sk", "sl", "sm", "sn", "so", "sq", "sr", "ss",
            "st", "su", "sv", "sw", "ta", "te", "tg", "th", "ti", "tk", "tn", "to", "tr", "ts",
            "tt", "tum", "ug", "uk", "ur", "uz", "ve", "vi", "war", "wo", "xh", "yi", "yo",
            "zh-Hans", "zh-Hant", "zu"
    };

    /**
     * @return Translation languages. If the selected language is an alias of a language
     *         then the alias is used instead, so the selection is kept.
     */
    public static String[] translationLanguages(String selected) {
        String[] codes = TRANSLATION_LANGUAGES.clone();
        String canonical = translationLanguage(selected);
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(canonical)) {
                codes[i] = selected;
                break;
            }
        }
        return codes;
    }

    public static String translationLanguageName(String language, Locale locale) {
        String code = translationLanguage(language);
        if (code == null) code = language;
        // YouTube's generic pt target is Brazilian Portuguese.
        return Locale.forLanguageTag("pt".equals(code) ? "pt-BR" : code).getDisplayName(locale);
    }

    @Nullable
    static String translationLanguage(@Nullable String language) {
        if (language == null || !LANGUAGE_CODE_PATTERN.matcher(language).matches()) return null;
        for (String code : TRANSLATION_LANGUAGES) {
            if (code.equalsIgnoreCase(language)) return code;
        }
        for (String code : TRANSLATION_LANGUAGES) {
            if (getLanguageKey(code).equals(getLanguageKey(language))) return code;
        }
        return null;
    }

    /** ASR processing shares the same canonical URL validation as native translation tracks. */
    static boolean isAutomaticCaption(String vss, String url) {
        if (vss == null) return false;
        boolean translated = vss.startsWith("ta.");
        if (!translated && !vss.matches("a\\.[A-Za-z0-9_-]+")) return false;
        Map<String, String> fields = captionParameters(url);
        if (fields == null || !"asr".equals(fields.get("kind"))) return false;
        String target = fields.get("tlang");
        return translated
                ? target != null && LANGUAGE_CODE_PATTERN.matcher(target).matches()
                        && vss.endsWith("." + target)
                : !fields.containsKey("tlang");
    }

    @Nullable
    public static URI timedTextUri(@Nullable String url) {
        if (url == null) return null;
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || !("youtube.com".equalsIgnoreCase(host)
                    || host.toLowerCase(Locale.ROOT).endsWith(".youtube.com"))
                    || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !"/api/timedtext".equals(uri.getRawPath())) return null;
            return uri;
        } catch (IllegalArgumentException ex) {
            Logger.printDebug(() -> "Invalid timed text URL", ex);
            return null;
        }
    }

    /** Keep YouTube URL validation shared by original and native translated tracks. */
    @Nullable
    static Map<String, String> captionParameters(@Nullable String url) {
        if (url == null) return null;
        try {
            URI uri = timedTextUri(url);
            if (uri == null || uri.getRawQuery() == null) return null;
            Map<String, String> fields = new HashMap<>();
            for (String part : uri.getRawQuery().split("&", -1)) {
                int split = part.indexOf('=');
                String rawKey = split < 0 ? part : part.substring(0, split);
                //noinspection CharsetObjectCanBeUsed
                String key = URLDecoder.decode(rawKey, "UTF-8");
                switch (key) {
                    case "v", "lang", "kind", "name", "tlang", "variant" -> { }
                    default -> { continue; }
                }
                if (!key.equals(rawKey) || fields.containsKey(key)) return null;
                //noinspection CharsetObjectCanBeUsed
                fields.put(key, URLDecoder.decode(split < 0 ? "" : part.substring(split + 1), "UTF-8"));
            }
            return fields;
        } catch (IllegalArgumentException | UnsupportedEncodingException ex) {
            Logger.printDebug(() -> "Invalid caption url" + ": " + ex.getClass().getSimpleName());
            return null;
        }
    }

    /** Canonical aliases while retaining the region/script for exact track selection. */
    static String normalizeLanguageCode(String languageCode) {
        if (languageCode == null) return "";
        String code = languageCode.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        int dash = code.indexOf('-');
        String primary = dash < 0 ? code : code.substring(0, dash);
        String canonical = switch (primary) {
            case "iw" -> "he";
            case "in" -> "id";
            case "ji" -> "yi";
            case "tl" -> "fil";
            case "nb" -> "no";
            default -> primary;
        };
        return canonical + code.substring(primary.length());
    }

    /**
     * @return Key that is the same for all codes of a language.
     */
    public static String getLanguageKey(String languageCode) {
        String code = normalizeLanguageCode(languageCode);
        String primary = code.split("-")[0];
        switch (primary) {
            // Traditional and Simplified Chinese are different translations.
            case "zh":
                // Script takes priority over region.
                if (code.contains("-hant")) return "zh-hant";
                if (code.contains("-hans")) return "zh-hans";
                if (code.endsWith("-tw") || code.endsWith("-hk")) return "zh-hant";
                if (code.endsWith("-cn") || code.endsWith("-sg")) return "zh-hans";
                return code;
            // YouTube translates to Brazilian (pt) and European (pt-PT) Portuguese.
            case "pt":
                return code.endsWith("-pt") ? "pt-pt" : "pt";
            default:
                return primary;
        }
    }
}
