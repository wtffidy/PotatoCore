package com.tato.potatocore.client.script;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PastebinClient {
    private static final String API_URL = "https://pastebin.com/api/api_post.php";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "PotatoCore-Pastebin");
        thread.setDaemon(true);
        return thread;
    });

    private PastebinClient() {
    }

    public static CompletableFuture<String> importPaste(String pasteUrlOrId) {
        return CompletableFuture.supplyAsync(() -> {
            String pasteId = extractPasteId(pasteUrlOrId);
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) URI.create("https://pastebin.com/raw/" + pasteId).toURL().openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);
                connection.setRequestProperty("User-Agent", "PotatoCore/1.0");
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("Pastebin returned HTTP " + status);
                try (InputStream input = connection.getInputStream()) {
                    return new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (IOException exception) {
                throw new IllegalStateException("Pastebin import failed: " + exception.getMessage(), exception);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, EXECUTOR);
    }

    public static CompletableFuture<String> exportPaste(String apiKey, String title, String code, ScriptLanguage language) {
        return CompletableFuture.supplyAsync(() -> {
            if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("Enter your Pastebin developer API key before exporting.");
            if (code == null || code.isBlank()) throw new IllegalStateException("There is no code to export.");

            String body = form("api_dev_key", apiKey)
                    + "&" + form("api_option", "paste")
                    + "&" + form("api_paste_code", code)
                    + "&" + form("api_paste_name", title == null || title.isBlank() ? "PotatoCore script" : title)
                    + "&" + form("api_paste_format", language == ScriptLanguage.LUA ? "lua" : "text")
                    + "&" + form("api_paste_private", "1")
                    + "&" + form("api_paste_expire_date", "N");

            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) URI.create(API_URL).toURL().openConnection();
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body.getBytes(StandardCharsets.UTF_8));
                }

                int status = connection.getResponseCode();
                InputStream responseStream = status >= 200 && status < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                if (responseStream == null) throw new IOException("Pastebin returned HTTP " + status + " without an error response.");
                String response;
                try (InputStream input = responseStream) {
                    response = new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
                }
                if (status != HttpURLConnection.HTTP_OK || !response.startsWith("https://pastebin.com/")) {
                    throw new IOException("Pastebin rejected the upload: " + response);
                }
                return response;
            } catch (IOException exception) {
                throw new IllegalStateException("Pastebin export failed: " + exception.getMessage(), exception);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, EXECUTOR);
    }

    private static String extractPasteId(String input) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException("Enter a Pastebin URL or paste ID.");
        String value = input.trim();
        if (value.matches("[A-Za-z0-9]{8}")) return value;

        URI uri;
        try {
            uri = URI.create(value.startsWith("http") ? value : "https://" + value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("That does not look like a Pastebin URL or ID.");
        }

        String host = uri.getHost();
        if (!"pastebin.com".equalsIgnoreCase(host) && !"www.pastebin.com".equalsIgnoreCase(host)) {
            throw new IllegalArgumentException("Only pastebin.com URLs are supported.");
        }

        String path = uri.getPath();
        String[] segments = path == null ? new String[0] : path.split("/");
        for (int index = segments.length - 1; index >= 0; index--) {
            if (segments[index].matches("[A-Za-z0-9]{8}")) return segments[index];
        }
        throw new IllegalArgumentException("Could not find a valid Pastebin ID in that URL.");
    }

    private static String form(String key, String value) {
        return URLEncoder.encode(key, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
