package com.slasher.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class PublicMediaCompatibilityTest {
    private ServerSocket server;
    private Thread http;
    private String base;

    @Before public void startServer() throws Exception {
        server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        http = new Thread(this::serve);
        http.setDaemon(true);
        http.start();
        base = "http://127.0.0.1:" + server.getLocalPort();
    }

    @After public void closeServer() throws Exception { server.close(); http.join(2000); }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                String line = request.readLine();
                if (line == null) continue;
                String[] first = line.split(" ", 3);
                while ((line = request.readLine()) != null && !line.isEmpty()) {}
                String headers;
                String body = "";
                switch (first[1].split("\\?", 2)[0]) {
                    case "/page":
                        headers = "200 OK\r\nContent-Type: text/html";
                        body = "<a href='/movie?token=abc%2B123' download>Download public video</a>";
                        break;
                    case "/movie":
                        headers = "200 OK\r\nContent-Type: application/octet-stream\r\n"
                                + "Content-Disposition: attachment; filename*=UTF-8''sample%20video.webm";
                        break;
                    case "/short":
                        headers = "302 Found\r\nLocation: https://www.netflix.com/watch/12345";
                        break;
                    default:
                        headers = "404 Not Found";
                }
                OutputStream out = client.getOutputStream();
                out.write(("HTTP/1.1 " + headers + "\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                if (!"HEAD".equals(first[0])) out.write(body.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } catch (IOException closed) {
                if (server.isClosed()) return;
            }
        }
    }

    @Test public void handlesPublicVideoContainersAndDownloadLinks() throws Exception {
        JSONObject result = MediaResolver.resolve(base + "/page");
        JSONObject format = result.getJSONArray("formats").getJSONObject(0);
        assertEquals("video/webm", format.getString("mime"));
        assertEquals("webm", format.getString("extension"));
        assertEquals(base + "/movie?token=abc%2B123", format.getString("url"));
        assertEquals("sample video.webm", MediaResolver.resolve(format.getString("url")).getString("title"));
    }

    @Test public void recognizesOnlyOfficialSubscriptionLinksIncludingRedirects() throws Exception {
        assertSubscription("https://www.netflix.com/br/title/12345", "Netflix");
        assertSubscription("https://www.disneyplus.com/pt-br/play/abc", "Disney+");
        assertSubscription("https://www.primevideo.com/detail/abc", "Prime Video");
        assertSubscription("https://www.amazon.com.br/gp/video/detail/abc", "Prime Video");
        assertNull(StreamingLinks.provider("https://amazon.com.br/dp/abc"));
        assertNull(StreamingLinks.provider("https://netflix.com.example.org/watch/12345"));
        assertSubscription(base + "/short", "Netflix");
    }

    @Test public void acceptsPrivacyEnhancedVideoEmbedsWithoutAcceptingChannels() throws Exception {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", MediaResolver.normalizeSourceUrl(
                "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?start=15"));
        try {
            MediaResolver.normalizeSourceUrl("https://www.youtube-nocookie.com/channel/example");
            fail("Only validated video IDs should be accepted");
        } catch (MediaResolver.ResolutionException expected) {
            assertEquals("INVALID_VIDEO_LINK", expected.getCode());
        }
    }

    private static void assertSubscription(String url, String provider) throws Exception {
        try {
            MediaResolver.resolve(url);
            fail("Subscription link should open via the service");
        } catch (MediaResolver.ResolutionException expected) {
            assertEquals("SUBSCRIPTION_SERVICE", expected.getCode());
            assertTrue(expected.getMessage().contains(provider));
            assertNotNull(expected.openUrl);
        }
    }
}
