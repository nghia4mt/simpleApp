package app.morphe.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.instagram.InstagramExtensionTest;
import app.morphe.extension.instagram.settings.Settings;

public class DownloadTest {

    @BeforeClass
    public static void ensureContext() {
        InstagramExtensionTest.initFakeContext();
    }

    @Before
    public void resetSettings() {
        Settings.DOWNLOAD_REEL.save(true);
        Settings.DOWNLOAD_STORY.save(true);
        Settings.DOWNLOAD_VIDEO.save(true);
        Settings.DOWNLOAD_VOICE_MESSAGES.save(true);
    }

    @Test
    public void reelDownloadGatesRespectSetting() {
        assertEquals(1, ReelDownload.offer(0));
        assertEquals(0, ReelDownload.withhold(1));

        ArrayList<Object> reduced = new ArrayList<>(Arrays.asList("Playback", "Report"));
        ReelDownload.addTo(reduced, "DOWNLOAD");
        assertEquals("DOWNLOAD", reduced.get(0));
        ReelDownload.addTo(reduced, "DOWNLOAD");
        assertEquals(3, reduced.size());

        assertTrue(Settings.DOWNLOAD_REEL.save(false));
        assertEquals(0, ReelDownload.offer(0));
        assertEquals(1, ReelDownload.withhold(1));
        assertFalse(ReelDownload.save("DOWNLOAD", new Object(), null));
    }

    @Test
    public void storyDownloadAppendsLabelOnceAndInvokesDismissListener() {
        CharSequence[] base = new CharSequence[]{"Report", "Copy link"};
        CharSequence[] extended = StoryDownload.labels(base);
        assertArrayEquals(new CharSequence[]{"Report", "Copy link", "Download"}, extended);
        assertArrayEquals(extended, StoryDownload.labels(extended));

        List<CharSequence> list = new ArrayList<>(Arrays.asList(base));
        StoryDownload.labelList(list);
        StoryDownload.labelList(list);
        assertEquals(Arrays.asList("Report", "Copy link", "Download"), list);

        AtomicBoolean dismissed = new AtomicBoolean(false);
        StoryDownload.menuClosed((DialogInterface.OnDismissListener) dialog -> dismissed.set(true));
        assertTrue(dismissed.get());

        assertFalse(StoryDownload.save("Report", new Object()));
        assertTrue(Settings.DOWNLOAD_STORY.save(false));
        assertArrayEquals(base, StoryDownload.labels(base));
        assertFalse(StoryDownload.save("Download", new Object()));
    }

    @Test
    public void videoDownloadShortListAddsDownloadFirstWhenEnabled() {
        List<Object> shortList = Arrays.asList("WHY", "REPORT");
        List<Object> updated = VideoDownload.allow(shortList, "DOWNLOAD");
        assertEquals(Arrays.asList("DOWNLOAD", "WHY", "REPORT"), updated);
        assertEquals(updated, VideoDownload.allow(updated, "DOWNLOAD"));

        assertEquals(0, VideoDownload.ownPost(0, null));
        assertTrue(Settings.DOWNLOAD_VIDEO.save(false));
        assertEquals(shortList, VideoDownload.allow(shortList, "DOWNLOAD"));
        assertFalse(VideoDownload.save(new Object(), null, null));
    }

    @Test
    public void voiceMessageAndDirectSaveMenuHandleNullAndDisabledStates() {
        assertTrue(DirectSaveMenu.offer(1, null));
        assertFalse(DirectSaveMenu.offer(0, null));
        assertFalse(DirectSaveMenu.save(null, null));
        assertFalse(VoiceMessage.offer(0, null));
        assertFalse(VoiceMessage.save(null, null));
        assertNull(VoiceMessage.audio(new Object()));
        assertNull(VoiceMessage.viewMode(new Object()));
    }

    @Test
    public void mediaHelpersValidateUrlsSanitizeNamesAndExtractDash() {
        assertTrue(InstagramMedia.isHttpUrl("https://cdn.example.com/video.mp4"));
        assertTrue(InstagramMedia.isHttpUrl("http://cdn.example.com/audio.m4a"));
        assertFalse(InstagramMedia.isHttpUrl("file:///data/local/tmp/clip.mp4"));
        assertFalse(InstagramMedia.isHttpUrl("javascript:alert(1)"));
        assertFalse(InstagramMedia.isHttpUrl(null));

        String name = InstagramMedia.buildFileName("reel", null, "MP4");
        assertTrue(name.startsWith("ig_reel_"));
        assertTrue(name.endsWith(".mp4"));

        String dash = "<MPD><Representation mimeType=\"video/mp4\"><BaseURL>https://cdn.example.com/v.mp4?a=1&amp;b=2</BaseURL></Representation></MPD>";
        assertEquals("https://cdn.example.com/v.mp4?a=1&b=2", InstagramMedia.extractDashBaseUrl(dash));
        assertNull(InstagramMedia.extractDashBaseUrl("<MPD><BaseURL>file:///bad</BaseURL></MPD>"));
    }

    @Test
    public void mediaDownloaderFetchesOverHttpAndFollowsRedirects() throws Exception {
        byte[] payload = "FAKE_MP4_BYTES".getBytes(StandardCharsets.UTF_8);
        try (ServerSocket server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress())) {
            Thread serverThread = new Thread(() -> {
                for (int i = 0; i < 2; i++) {
                    try (Socket client = server.accept()) {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                        String requestLine = reader.readLine();
                        String line;
                        while ((line = reader.readLine()) != null && !line.isEmpty()) {
                            // consume headers
                        }
                        OutputStream out = client.getOutputStream();
                        if (requestLine != null && requestLine.contains("/redirect")) {
                            out.write(("HTTP/1.1 302 Found\r\nLocation: /media.mp4\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                        } else {
                            out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: " + payload.length + "\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                            out.write(payload);
                        }
                        out.flush();
                    } catch (Exception ignored) {
                        return;
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            int port = server.getLocalPort();
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            AtomicBoolean committed = new AtomicBoolean(false);
            MediaDownloader.Sink sink = new MediaDownloader.Sink() {
                @Override
                public OutputStream open(String serverMime) {
                    assertEquals("video/mp4", MediaDownloader.resolveMime(MediaDownloader.MediaKind.VIDEO, serverMime));
                    return captured;
                }

                @Override
                public void commit() {
                    committed.set(true);
                }

                @Override
                public void abort() {
                }

                @Override
                public String locationLabel() {
                    return "Movies/Instagram";
                }
            };

            long written = MediaDownloader.fetchToSink("http://127.0.0.1:" + port + "/redirect", sink);
            assertEquals(payload.length, written);
            assertTrue(committed.get());
            assertArrayEquals(payload, captured.toByteArray());
        }
    }
}
