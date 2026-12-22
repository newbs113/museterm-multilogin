package com.museterm.multilogin;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP client for the user's muse-akun-sync server (v2.0 contract).
 * Uses Authorization: Bearer <ACCESS_TOKEN>, bounded thread pool,
 * try-with-resources streams, and delivers callbacks on the main thread.
 */
public final class SyncClient {

    public interface Callback {
        void onSuccess(JSONObject json);

        void onError(String message);
    }

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SyncClient() {
    }

    public static String normalizeBaseUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String u = raw.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    public static void health(String baseUrl, Callback cb) {
        request("GET", normalizeBaseUrl(baseUrl), "", "/health", null, false, cb);
    }

    public static void register(String baseUrl, String username, String password,
                                String displayName, Callback cb) {
        try {
            JSONObject body = new JSONObject();
            body.put("username", username);
            body.put("password", password);
            body.put("displayName", displayName == null ? "" : displayName);
            request("POST", normalizeBaseUrl(baseUrl), "", "/api/auth/register", body, false, cb);
        } catch (Exception e) {
            postError(cb, "Gagal menyiapkan pendaftaran: " + e.getMessage());
        }
    }

    public static void login(String baseUrl, String username, String password, Callback cb) {
        try {
            JSONObject body = new JSONObject();
            body.put("username", username);
            body.put("password", password);
            request("POST", normalizeBaseUrl(baseUrl), "", "/api/auth/login", body, false, cb);
        } catch (Exception e) {
            postError(cb, "Gagal menyiapkan login: " + e.getMessage());
        }
    }

    public static void logout(Models.Settings s, Callback cb) {
        request("POST", normalizeBaseUrl(s.serverUrl), s.accessToken,
                "/api/auth/logout", new JSONObject(), true, cb);
    }

    public static void me(Models.Settings s, Callback cb) {
        request("GET", normalizeBaseUrl(s.serverUrl), s.accessToken,
                "/api/auth/me", null, true, cb);
    }

    public static void getAccounts(Models.Settings s, Callback cb) {
        request("GET", normalizeBaseUrl(s.serverUrl), s.accessToken,
                "/api/accounts", null, true, cb);
    }

    public static void putAccounts(Models.Settings s, List<Models.Account> accounts, Callback cb) {
        try {
            JSONObject body = new JSONObject();
            JSONArray arr = Models.accountsToJsonArray(accounts, false);
            body.put("accounts", arr);
            request("PUT", normalizeBaseUrl(s.serverUrl), s.accessToken,
                    "/api/accounts", body, true, cb);
        } catch (Exception e) {
            postError(cb, "Gagal menyiapkan data akun: " + e.getMessage());
        }
    }

    public static void deleteRemoteAccount(Models.Settings s, String accountId, Callback cb) {
        try {
            String path = "/api/accounts/" + URLEncoder.encode(accountId, "UTF-8").replace("+", "%20");
            request("DELETE", normalizeBaseUrl(s.serverUrl), s.accessToken, path, null, true, cb);
        } catch (Exception e) {
            postError(cb, "ID akun tidak valid.");
        }
    }

    public static void getMessages(Models.Settings s, long sinceMs, Callback cb) {
        getMessages(s, sinceMs, s.chatRoom, cb);
    }

    public static void getMessages(Models.Settings s, long sinceMs, String room, Callback cb) {
        String r = (room == null || room.trim().isEmpty()) ? "global" : room.trim();
        try {
            String path = "/api/messages?room=" + URLEncoder.encode(r, "UTF-8");
            if (sinceMs > 0L) {
                path += "&since=" + sinceMs;
            }
            request("GET", normalizeBaseUrl(s.serverUrl), s.accessToken, path, null, true, cb);
        } catch (Exception e) {
            postError(cb, "Gagal menyiapkan permintaan pesan.");
        }
    }

    public static void postMessage(Models.Settings s, String sender, String role,
                                   String kind, String text, Callback cb) {
        postMessage(s, sender, role, kind, text, s.chatRoom, cb);
    }

    public static void postMessage(Models.Settings s, String sender, String role,
                                   String kind, String text, String room, Callback cb) {
        try {
            JSONObject body = new JSONObject();
            body.put("sender", sender);
            body.put("role", role == null ? "" : role);
            body.put("kind", Models.normalizeKind(kind));
            body.put("text", text);
            body.put("room", (room == null || room.trim().isEmpty()) ? "global" : room.trim());
            request("POST", normalizeBaseUrl(s.serverUrl), s.accessToken,
                    "/api/messages", body, true, cb);
        } catch (Exception e) {
            postError(cb, "Gagal menyiapkan pesan: " + e.getMessage());
        }
    }

    private static void request(final String method,
                                final String baseUrl,
                                final String token,
                                final String path,
                                final JSONObject body,
                                final boolean requireAuth,
                                final Callback cb) {
        if (baseUrl.isEmpty()) {
            postError(cb, "URL server belum diatur di tab ~/sync.");
            return;
        }
        if (!baseUrl.startsWith("https://") && !baseUrl.startsWith("http://")) {
            postError(cb, "URL server harus diawali https://");
            return;
        }
        if (baseUrl.startsWith("http://")) {
            postError(cb, "Koneksi HTTP tidak diizinkan demi keamanan. Gunakan https://");
            return;
        }
        if (requireAuth && (token == null || token.trim().isEmpty())) {
            postError(cb, "ACCESS_TOKEN belum diatur di tab ~/sync.");
            return;
        }
        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(baseUrl + path);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod(method);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(25000);
                conn.setRequestProperty("Accept", "application/json");
                if (requireAuth) {
                    conn.setRequestProperty("Authorization", "Bearer " + token.trim());
                }
                if (body != null) {
                    byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setFixedLengthStreamingMode(payload.length);
                    try (OutputStream out = conn.getOutputStream()) {
                        out.write(payload);
                        out.flush();
                    }
                }
                int code = conn.getResponseCode();
                InputStream stream = (code >= 200 && code < 300)
                        ? conn.getInputStream() : conn.getErrorStream();
                String text = readStream(stream);
                if (code >= 200 && code < 300) {
                    final JSONObject json = text.trim().isEmpty()
                            ? new JSONObject() : new JSONObject(text);
                    MAIN.post(() -> cb.onSuccess(json));
                } else {
                    String detail = extractError(text);
                    String msg = "HTTP " + code + (detail.isEmpty() ? "" : ": " + detail);
                    if (code == 401) {
                        msg = "HTTP 401: ACCESS_TOKEN tidak valid.";
                    }
                    postError(cb, msg);
                }
            } catch (Exception e) {
                String m = e.getMessage();
                postError(cb, "Koneksi gagal" + (m == null || m.isEmpty() ? "" : ": " + m));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private static String readStream(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) != -1) {
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private static String extractError(String text) {
        try {
            JSONObject o = new JSONObject(text);
            String e = o.optString("error", "");
            return e.isEmpty() ? o.optString("message", "").trim() : e.trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static void postError(final Callback cb, final String msg) {
        MAIN.post(() -> cb.onError(msg));
    }
}
