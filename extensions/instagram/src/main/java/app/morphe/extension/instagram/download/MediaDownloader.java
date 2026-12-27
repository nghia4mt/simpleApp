package app.morphe.extension.instagram.download;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Minimal, clean media downloader saving Instagram videos, photos, and voice messages
 * into Android's MediaStore (API 29+) or public storage directories (API 28).
 */
public final class MediaDownloader {
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int BUFFER_SIZE = 16 * 1024;
    private static final String SUBFOLDER = "Instagram";

    public enum MediaKind {
        VIDEO("video/mp4", "mp4", Environment.DIRECTORY_MOVIES),
        IMAGE("image/jpeg", "jpg", Environment.DIRECTORY_PICTURES),
        AUDIO("audio/mp4", "m4a", Environment.DIRECTORY_MUSIC);

        final String defaultMime;
        final String defaultExtension;
        final String baseDirectory;

        MediaKind(String defaultMime, String defaultExtension, String baseDirectory) {
            this.defaultMime = defaultMime;
            this.defaultExtension = defaultExtension;
            this.baseDirectory = baseDirectory;
        }
    }

    /** Abstraction for writing downloaded bytes, allowing unit tests without Android MediaStore. */
    interface Sink {
        @NonNull
        OutputStream open(@Nullable String serverMime) throws IOException;

        void commit() throws IOException;

        void abort();

        @NonNull
        String locationLabel();
    }

    private MediaDownloader() {
    }

    /**
     * Starts an asynchronous download for {@code url}. Safe to call from UI threads.
     * Shows English toast notifications for progress, completion, or failure.
     */
    public static void download(
            @Nullable Context context,
            @Nullable String url,
            @NonNull MediaKind kind,
            @NonNull String fileName
    ) {
        if (!InstagramMedia.isHttpUrl(url)) {
            showToast("Download failed: invalid media URL");
            return;
        }
        Context appContext = resolveContext(context);
        if (appContext == null) {
            showToast("Download failed: application context unavailable");
            return;
        }
        String targetUrl = url.trim();
        showToast("Downloading...");
        boolean queued = Utils.runOnBackgroundThread(() -> {
            Sink sink = new PlatformMediaSink(appContext, kind, fileName);
            try {
                long written = fetchToSink(targetUrl, sink);
                if (written <= 0L) {
                    sink.abort();
                    showToast("Download failed: empty media response");
                    return;
                }
                showToast("Saved to " + sink.locationLabel());
            } catch (Throwable failure) {
                sink.abort();
                Logger.printException(() -> "MediaDownloader: failed saving " + fileName, failure);
                String detail = failure.getMessage();
                showToast(detail != null && !detail.isEmpty()
                        ? "Download failed: " + detail
                        : "Download failed");
            }
        });
        if (!queued) {
            showToast("Download failed: downloader queue busy");
        }
    }

    static long fetchToSink(@NonNull String initialUrl, @NonNull Sink sink) throws IOException {
        HttpURLConnection conn = openWithRedirects(initialUrl);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            String mime = conn.getContentType();
            long total = 0L;
            try (InputStream in = conn.getInputStream();
                 OutputStream out = sink.open(mime)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (read > 0) {
                        out.write(buffer, 0, read);
                        total += read;
                    }
                }
                out.flush();
            }
            if (total <= 0L) {
                throw new IOException("empty response body");
            }
            sink.commit();
            return total;
        } finally {
            conn.disconnect();
        }
    }

    @NonNull
    private static HttpURLConnection openWithRedirects(@NonNull String initialUrl) throws IOException {
        String current = initialUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!InstagramMedia.isHttpUrl(current)) {
                throw new IOException("unsupported URL scheme");
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "*/*");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.trim().isEmpty()) {
                    throw new IOException("redirect missing Location header");
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("too many redirects");
    }

    @NonNull
    static String resolveMime(@NonNull MediaKind kind, @Nullable String serverMime) {
        if (serverMime == null) {
            return kind.defaultMime;
        }
        String base = serverMime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (kind == MediaKind.VIDEO && base.startsWith("video/")) {
            return base;
        }
        if (kind == MediaKind.IMAGE && base.startsWith("image/")) {
            return base;
        }
        if (kind == MediaKind.AUDIO && (base.startsWith("audio/") || "application/ogg".equals(base))) {
            return base;
        }
        return kind.defaultMime;
    }

    @Nullable
    private static Context resolveContext(@Nullable Context candidate) {
        if (candidate != null) {
            Context app = candidate.getApplicationContext();
            return app != null ? app : candidate;
        }
        return Utils.isContextSet() ? Utils.getContext() : null;
    }

    private static void showToast(@NonNull String message) {
        try {
            if (Utils.isContextSet()) {
                Utils.showToastShort(message);
            }
        } catch (Throwable ignored) {
        }
    }

    private static final class PlatformMediaSink implements Sink {
        private final Context context;
        private final MediaKind kind;
        private final String fileName;
        private final String relativePath;
        @Nullable
        private Uri mediaUri;
        @Nullable
        private File legacyFile;
        @Nullable
        private OutputStream stream;
        private boolean committed;

        PlatformMediaSink(Context context, MediaKind kind, String fileName) {
            this.context = context;
            this.kind = kind;
            this.fileName = fileName;
            this.relativePath = kind.baseDirectory + "/" + SUBFOLDER;
        }

        @NonNull
        @Override
        public OutputStream open(@Nullable String serverMime) throws IOException {
            String mime = resolveMime(kind, serverMime);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);

                ContentResolver resolver = context.getContentResolver();
                Uri collection = mediaCollection(kind);
                mediaUri = resolver.insert(collection, values);
                if (mediaUri == null) {
                    throw new IOException("MediaStore refused entry");
                }
                OutputStream os = resolver.openOutputStream(mediaUri, "w");
                if (os == null) {
                    throw new IOException("unable to open MediaStore stream");
                }
                stream = os;
                return os;
            }
            if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new IOException("storage permission required on Android 9");
            }
            File baseDir = Environment.getExternalStoragePublicDirectory(kind.baseDirectory);
            File targetDir = new File(baseDir, SUBFOLDER);
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw new IOException("unable to create " + targetDir.getAbsolutePath());
            }
            legacyFile = uniqueFile(targetDir, fileName);
            stream = new FileOutputStream(legacyFile);
            return stream;
        }

        @Override
        public void commit() throws IOException {
            closeStreamQuietly();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (mediaUri != null) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    context.getContentResolver().update(mediaUri, done, null, null);
                    committed = true;
                }
            } else if (legacyFile != null) {
                MediaScannerConnection.scanFile(
                        context,
                        new String[]{legacyFile.getAbsolutePath()},
                        null,
                        null
                );
                committed = true;
            }
        }

        @Override
        public void abort() {
            closeStreamQuietly();
            if (committed) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (mediaUri != null) {
                    try {
                        context.getContentResolver().delete(mediaUri, null, null);
                    } catch (Throwable ignored) {
                    }
                    mediaUri = null;
                }
            } else if (legacyFile != null && legacyFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                legacyFile.delete();
            }
        }

        @NonNull
        @Override
        public String locationLabel() {
            return relativePath;
        }

        private void closeStreamQuietly() {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
                stream = null;
            }
        }

        @NonNull
        @RequiresApi(Build.VERSION_CODES.Q)
        private static Uri mediaCollection(@NonNull MediaKind kind) {
            switch (kind) {
                case VIDEO:
                    return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                case IMAGE:
                    return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                case AUDIO:
                    return MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            }
            return MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        }

        @NonNull
        private static File uniqueFile(@NonNull File dir, @NonNull String requested) {
            File candidate = new File(dir, requested);
            if (!candidate.exists()) {
                return candidate;
            }
            int dot = requested.lastIndexOf('.');
            String stem = dot > 0 ? requested.substring(0, dot) : requested;
            String ext = dot > 0 ? requested.substring(dot) : "";
            for (int i = 1; i < 1000; i++) {
                File next = new File(dir, stem + "_" + i + ext);
                if (!next.exists()) {
                    return next;
                }
            }
            return new File(dir, stem + "_" + System.currentTimeMillis() + ext);
        }
    }
}
