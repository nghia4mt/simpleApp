package app.morphe.extension.instagram.download;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bridge stubs into Instagram's obfuscated media models plus pure-Java media URL selection
 * and filename helpers.
 * <p>
 * Stub methods return {@code null} / {@code 0} by default and have their bodies populated at
 * patch time by {@code MediaBridges} and the download patches.
 */
@SuppressWarnings({"unused", "SameReturnValue"})
public final class InstagramMedia {
    private static final Pattern BASE_URL_PATTERN =
            Pattern.compile("<BaseURL[^>]*>([^<]+)</BaseURL>", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNSAFE_FILENAME_CHARS = Pattern.compile("[^A-Za-z0-9._-]+");

    private InstagramMedia() {
    }

    // --- Patch-populated media model bridges ---

    @Nullable
    public static List<?> videoVersions(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static String dashManifest(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static String mediaId(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static Object owner(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static Long takenAt(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static String username(@Nullable Object user) {
        return null;
    }

    @Nullable
    public static String versionUrl(@Nullable Object version) {
        return null;
    }

    @Nullable
    public static Integer versionWidth(@Nullable Object version) {
        return null;
    }

    @Nullable
    public static Integer versionHeight(@Nullable Object version) {
        return null;
    }

    @Nullable
    public static Object imageVersions(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static List<?> imageCandidates(@Nullable Object imageInfo) {
        return null;
    }

    @Nullable
    public static String candidateUrl(@Nullable Object imageUrl) {
        return null;
    }

    @Nullable
    public static Integer candidateWidth(@Nullable Object imageUrl) {
        return null;
    }

    @Nullable
    public static Integer candidateHeight(@Nullable Object imageUrl) {
        return null;
    }

    @Nullable
    public static List<?> carouselMedia(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static Boolean storyImageWithMusic(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static Integer originalMediaType(@Nullable Object media) {
        return null;
    }

    @Nullable
    public static Object storyMedia(@Nullable Object storyItem) {
        return null;
    }

    @Nullable
    public static Object feedMenuMedia(@Nullable Object menuHelper) {
        return null;
    }

    @Nullable
    public static Object feedMenuItemState(@Nullable Object menuHelper) {
        return null;
    }

    public static int carouselIndex(@Nullable Object itemState) {
        return 0;
    }

    public static void addDownloadRow(@Nullable Object menuHelper, @Nullable ArrayList<Object> rows) {
    }

    // --- Pure-Java selection & naming helpers ---

    /** Returns true if {@code url} is an HTTP or HTTPS URL. */
    public static boolean isHttpUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        return trimmed.startsWith("https://") || trimmed.startsWith("http://");
    }

    /** Resolves the active carousel page when {@code media} is a carousel, or {@code media} itself. */
    @Nullable
    public static Object resolveCarouselPage(@Nullable Object media, int pageIndex) {
        if (media == null) {
            return null;
        }
        List<?> pages = carouselMedia(media);
        if (pages == null || pages.isEmpty()) {
            return media;
        }
        int clamped = pageIndex < 0 ? 0 : Math.min(pageIndex, pages.size() - 1);
        Object page = pages.get(clamped);
        return page != null ? page : media;
    }

    /** Returns true when a story carries a static photo overlaid with music rather than a filmed video. */
    public static boolean isPhotoStoryWithMusic(@Nullable Object media) {
        if (media == null) {
            return false;
        }
        return Boolean.TRUE.equals(storyImageWithMusic(media))
                || Integer.valueOf(1).equals(originalMediaType(media));
    }

    /** Selects the highest-resolution HTTP(S) video URL from {@code media}, or null if none exists. */
    @Nullable
    public static String bestVideoUrl(@Nullable Object media) {
        if (media == null) {
            return null;
        }
        List<?> versions = videoVersions(media);
        String bestUrl = null;
        long bestArea = -1L;
        if (versions != null) {
            for (Object version : versions) {
                if (version == null) {
                    continue;
                }
                String url = versionUrl(version);
                if (!isHttpUrl(url)) {
                    continue;
                }
                long area = pixelArea(versionWidth(version), versionHeight(version));
                if (bestUrl == null || area > bestArea) {
                    bestUrl = url.trim();
                    bestArea = area;
                }
            }
        }
        if (bestUrl != null) {
            return bestUrl;
        }
        return extractDashBaseUrl(dashManifest(media));
    }

    /** Selects the highest-resolution HTTP(S) image URL from {@code media}, or null if none exists. */
    @Nullable
    public static String bestImageUrl(@Nullable Object media) {
        if (media == null) {
            return null;
        }
        Object info = imageVersions(media);
        if (info == null) {
            return null;
        }
        List<?> candidates = imageCandidates(info);
        if (candidates == null) {
            return null;
        }
        String bestUrl = null;
        long bestArea = -1L;
        for (Object candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            String url = candidateUrl(candidate);
            if (!isHttpUrl(url)) {
                continue;
            }
            long area = pixelArea(candidateWidth(candidate), candidateHeight(candidate));
            if (bestUrl == null || area > bestArea) {
                bestUrl = url.trim();
                bestArea = area;
            }
        }
        return bestUrl;
    }

    /** Extracts a fallback BaseURL from an XML DASH manifest when progressive versions are absent. */
    @Nullable
    static String extractDashBaseUrl(@Nullable String manifest) {
        if (manifest == null || manifest.isEmpty()) {
            return null;
        }
        Matcher matcher = BASE_URL_PATTERN.matcher(manifest);
        while (matcher.find()) {
            String raw = matcher.group(1);
            if (raw == null) {
                continue;
            }
            String decoded = raw.replace("&amp;", "&").trim();
            if (isHttpUrl(decoded)) {
                return decoded;
            }
        }
        return null;
    }

    /** Builds a filesystem-safe download filename such as {@code ig_user_12345.mp4}. */
    @NonNull
    public static String buildFileName(@NonNull String kind, @Nullable Object media, @NonNull String extension) {
        String cleanExt = sanitizeToken(extension, "bin");
        String user = null;
        String id = null;
        Long taken = null;
        if (media != null) {
            Object ownerObj = owner(media);
            user = ownerObj != null ? username(ownerObj) : null;
            id = mediaId(media);
            taken = takenAt(media);
        }
        StringBuilder name = new StringBuilder("ig_");
        if (user != null && !user.trim().isEmpty()) {
            name.append(sanitizeToken(user, kind)).append('_');
        } else {
            name.append(sanitizeToken(kind, "media")).append('_');
        }
        if (id != null && !id.trim().isEmpty()) {
            name.append(sanitizeToken(id, String.valueOf(System.currentTimeMillis())));
        } else if (taken != null && taken > 0L) {
            name.append(taken);
        } else {
            name.append(System.currentTimeMillis());
        }
        name.append('.').append(cleanExt.toLowerCase(Locale.ROOT));
        return name.toString();
    }

    private static long pixelArea(@Nullable Integer width, @Nullable Integer height) {
        if (width == null || height == null || width <= 0 || height <= 0) {
            return 0L;
        }
        return (long) width * (long) height;
    }

    @NonNull
    static String sanitizeToken(@Nullable String raw, @NonNull String fallback) {
        if (raw == null) {
            return fallback;
        }
        String cleaned = UNSAFE_FILENAME_CHARS.matcher(raw.trim()).replaceAll("_");
        cleaned = cleaned.replaceAll("^_+|_+$", "");
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
