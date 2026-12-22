package com.museterm.multilogin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Core data models shared across the Hub process and isolated WebView slot
 * processes. Mirrors the muse-akun-sync server schema (accounts + messages)
 * while adding local-only slot assignment and terminal accent color.
 */
public final class Models {

    public static final int MAX_SLOTS = 12;

    private Models() {
    }

    public static final class Account {
        public String id;
        public int slot; // 1..MAX_SLOTS, 0 if unassigned
        public String name;
        public String email;
        public String role;
        public String status; // "Aktif", "Istirahat", "Arsip"
        public String colorHex; // ANSI terminal color hex
        public String notes;
        public long updatedAt;

        public Account() {
            this.id = UUID.randomUUID().toString().replace("-", "");
            this.slot = 0;
            this.name = "";
            this.email = "";
            this.role = "";
            this.status = "Aktif";
            this.colorHex = "#27C93F";
            this.notes = "";
            this.updatedAt = System.currentTimeMillis();
        }

        public JSONObject toJson(boolean includeLocal) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", nonNull(id));
                o.put("name", nonNull(name));
                o.put("email", nonNull(email));
                o.put("role", nonNull(role));
                o.put("status", normalizeStatus(status));
                o.put("notes", nonNull(notes));
                o.put("updatedAt", updatedAt > 0 ? updatedAt : System.currentTimeMillis());
                if (includeLocal) {
                    o.put("slot", slot);
                    o.put("colorHex", validHex(colorHex));
                }
            } catch (Exception ignored) {
            }
            return o;
        }

        public static Account fromJson(JSONObject o) {
            if (o == null) {
                return null;
            }
            String name = o.optString("name", "").trim();
            if (name.isEmpty()) {
                return null;
            }
            Account a = new Account();
            String id = o.optString("id", "").trim();
            if (!id.isEmpty()) {
                a.id = id;
            }
            a.name = name.length() > 80 ? name.substring(0, 80) : name;
            a.email = clip(o.optString("email", ""), 120);
            a.role = clip(o.optString("role", ""), 120);
            a.status = normalizeStatus(o.optString("status", "Aktif"));
            a.notes = clip(o.optString("notes", ""), 1000);
            a.updatedAt = o.optLong("updatedAt", System.currentTimeMillis());
            int s = o.optInt("slot", 0);
            a.slot = (s >= 1 && s <= MAX_SLOTS) ? s : 0;
            String color = o.optString("colorHex", "");
            a.colorHex = color.isEmpty() ? defaultColorForSlot(a.slot) : validHex(color);
            return a;
        }
    }

    public static final class SlotStatus {
        public int slot;
        public String loginState = "unknown"; // "in", "out", "unknown"
        public long loginStartMs = 0L;
        public String detectedName = "";
        public String lastUrl = "";
        public String tokenPlan = "";
        public String tokenPct = "";
        public String tokenReset = "";
        public String tokenAddPct = "";
        public String tokenAddLeft = "";
        public long tokenUpdatedAt = 0L;
        public long updatedAt = 0L;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("slot", slot);
                o.put("loginState", nonNull(loginState));
                o.put("loginStartMs", loginStartMs);
                o.put("detectedName", nonNull(detectedName));
                o.put("lastUrl", nonNull(lastUrl));
                o.put("tokenPlan", nonNull(tokenPlan));
                o.put("tokenPct", nonNull(tokenPct));
                o.put("tokenReset", nonNull(tokenReset));
                o.put("tokenAddPct", nonNull(tokenAddPct));
                o.put("tokenAddLeft", nonNull(tokenAddLeft));
                o.put("tokenUpdatedAt", tokenUpdatedAt);
                o.put("updatedAt", updatedAt);
            } catch (Exception ignored) {
            }
            return o;
        }

        public static SlotStatus fromJson(JSONObject o, int fallbackSlot) {
            SlotStatus s = new SlotStatus();
            s.slot = fallbackSlot;
            if (o == null) {
                return s;
            }
            s.slot = o.optInt("slot", fallbackSlot);
            s.loginState = o.optString("loginState", "unknown");
            s.loginStartMs = o.optLong("loginStartMs", 0L);
            s.detectedName = o.optString("detectedName", "");
            s.lastUrl = o.optString("lastUrl", "");
            s.tokenPlan = o.optString("tokenPlan", "");
            s.tokenPct = o.optString("tokenPct", "");
            s.tokenReset = o.optString("tokenReset", "");
            s.tokenAddPct = o.optString("tokenAddPct", "");
            s.tokenAddLeft = o.optString("tokenAddLeft", "");
            s.tokenUpdatedAt = o.optLong("tokenUpdatedAt", 0L);
            s.updatedAt = o.optLong("updatedAt", 0L);
            return s;
        }
    }

    public static final class ChatMessage {
        public String id;
        public String sender;
        public String role;
        public String kind; // "pesan", "brief", "hasil"
        public String text;
        public String room;
        public String clientUsername;
        public long createdAt;

        public ChatMessage() {
            this.id = UUID.randomUUID().toString().replace("-", "");
            this.sender = "Client";
            this.role = "";
            this.kind = "pesan";
            this.text = "";
            this.room = "global";
            this.clientUsername = "";
            this.createdAt = System.currentTimeMillis();
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", nonNull(id));
                o.put("sender", nonNull(sender));
                o.put("role", nonNull(role));
                o.put("kind", normalizeKind(kind));
                o.put("text", nonNull(text));
                o.put("room", nonNull(room).isEmpty() ? "global" : room);
                o.put("clientUsername", nonNull(clientUsername));
                o.put("createdAt", createdAt);
            } catch (Exception ignored) {
            }
            return o;
        }

        public static ChatMessage fromJson(JSONObject o) {
            if (o == null) {
                return null;
            }
            String text = o.optString("text", "").trim();
            if (text.isEmpty()) {
                return null;
            }
            ChatMessage m = new ChatMessage();
            String id = o.optString("id", "").trim();
            if (!id.isEmpty()) {
                m.id = id;
            }
            m.sender = clip(o.optString("sender", "Client"), 80);
            if (m.sender.isEmpty()) {
                m.sender = "Client";
            }
            m.role = clip(o.optString("role", ""), 80);
            m.kind = normalizeKind(o.optString("kind", "pesan"));
            m.text = text.length() > 4000 ? text.substring(0, 4000) : text;
            m.room = clip(o.optString("room", "global"), 40);
            if (m.room.isEmpty()) {
                m.room = "global";
            }
            m.clientUsername = clip(o.optString("clientUsername", ""), 40);
            m.createdAt = o.optLong("createdAt", System.currentTimeMillis());
            return m;
        }
    }

    public static final class Settings {
        public String serverUrl = "";
        public String accessToken = "";
        public String authMode = "account"; // "account" (register/login) or "legacy" (ACCESS_TOKEN)
        public String clientUsername = "";
        public String clientName = "macbook-client";
        public String activeSender = "Client";
        public String chatRoom = "global";
        public String pinSaltHex = "";
        public String pinHashHex = "";
        public boolean biometricEnabled = false;
        public int lockTimeoutSec = 60; // 0 = immediate on pause
        public long lastSyncAt = 0L;
        public boolean autoSyncChat = true;

        public boolean isPinEnabled() {
            return pinSaltHex != null && !pinSaltHex.isEmpty()
                    && pinHashHex != null && !pinHashHex.isEmpty();
        }

        public boolean isServerConfigured() {
            return serverUrl != null && !serverUrl.trim().isEmpty()
                    && accessToken != null && !accessToken.trim().isEmpty();
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("serverUrl", nonNull(serverUrl));
                o.put("accessToken", nonNull(accessToken));
                o.put("authMode", nonNull(authMode));
                o.put("clientUsername", nonNull(clientUsername));
                o.put("clientName", nonNull(clientName));
                o.put("activeSender", nonNull(activeSender));
                o.put("chatRoom", nonNull(chatRoom));
                o.put("pinSaltHex", nonNull(pinSaltHex));
                o.put("pinHashHex", nonNull(pinHashHex));
                o.put("biometricEnabled", biometricEnabled);
                o.put("lockTimeoutSec", lockTimeoutSec);
                o.put("lastSyncAt", lastSyncAt);
                o.put("autoSyncChat", autoSyncChat);
            } catch (Exception ignored) {
            }
            return o;
        }

        public static Settings fromJson(JSONObject o) {
            Settings s = new Settings();
            if (o == null) {
                return s;
            }
            s.serverUrl = o.optString("serverUrl", "").trim();
            s.accessToken = o.optString("accessToken", "").trim();
            s.authMode = o.optString("authMode", "account").trim();
            if (s.authMode.isEmpty()) {
                s.authMode = "account";
            }
            s.clientUsername = o.optString("clientUsername", "").trim();
            s.clientName = o.optString("clientName", "macbook-client").trim();
            if (s.clientName.isEmpty()) {
                s.clientName = "macbook-client";
            }
            s.activeSender = o.optString("activeSender", "Client").trim();
            if (s.activeSender.isEmpty()) {
                s.activeSender = "Client";
            }
            s.chatRoom = o.optString("chatRoom", "global").trim();
            if (s.chatRoom.isEmpty()) {
                s.chatRoom = "global";
            }
            s.pinSaltHex = o.optString("pinSaltHex", "");
            s.pinHashHex = o.optString("pinHashHex", "");
            s.biometricEnabled = o.optBoolean("biometricEnabled", false);
            s.lockTimeoutSec = o.optInt("lockTimeoutSec", 60);
            s.lastSyncAt = o.optLong("lastSyncAt", 0L);
            s.autoSyncChat = o.optBoolean("autoSyncChat", true);
            return s;
        }
    }

    public static JSONArray accountsToJsonArray(List<Account> list, boolean includeLocal) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (Account a : list) {
                if (a != null) {
                    arr.put(a.toJson(includeLocal));
                }
            }
        }
        return arr;
    }

    public static List<Account> accountsFromJsonArray(JSONArray arr) {
        List<Account> out = new ArrayList<>();
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            Account a = Account.fromJson(arr.optJSONObject(i));
            if (a != null) {
                out.add(a);
            }
        }
        return out;
    }

    public static List<ChatMessage> messagesFromJsonArray(JSONArray arr) {
        List<ChatMessage> out = new ArrayList<>();
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            ChatMessage m = ChatMessage.fromJson(arr.optJSONObject(i));
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    public static String normalizeStatus(String status) {
        if ("Istirahat".equals(status) || "Arsip".equals(status)) {
            return status;
        }
        return "Aktif";
    }

    public static String normalizeKind(String kind) {
        if (kind == null) {
            return "pesan";
        }
        String k = kind.trim().toLowerCase();
        if ("brief".equals(k) || "hasil".equals(k)) {
            return k;
        }
        return "pesan";
    }

    public static String validHex(String hex) {
        if (hex != null && hex.matches("^#[0-9A-Fa-f]{6}$")) {
            return hex.toUpperCase();
        }
        return "#27C93F";
    }

    public static String defaultColorForSlot(int slot) {
        String[] palette = {
                "#27C93F", // ANSI green
                "#5AC8FA", // ANSI bright blue/cyan
                "#FF9F0A", // ANSI orange
                "#BF5AF2", // ANSI magenta
                "#FF5F56", // ANSI red
                "#FFBD2E", // ANSI yellow
                "#64D2FF", // ANSI cyan
                "#30D158", // emerald
                "#FF375F", // pink-red
                "#AC8E68", // warm sand
                "#66D4CF", // teal
                "#E5E5EA", // silver
        };
        if (slot <= 0) {
            return palette[0];
        }
        return palette[(slot - 1) % palette.length];
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
