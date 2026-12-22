package com.museterm.multilogin;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-process-safe JSON file storage (avoids Android's deprecated and
 * racy cross-process SharedPreferences).
 * - accounts.json, settings.json, chat_cache.json: owned by the Hub process.
 * - status_slot_<N>.json: written only by process :slot_<N>, read by Hub.
 * Every write writes to a sibling .tmp file and atomically renames it.
 */
public final class AppStore {

    private static final Object FILE_LOCK = new Object();

    private AppStore() {
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getApplicationContext().getFilesDir(), "museterm");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    private static File file(Context ctx, String name) {
        return new File(dir(ctx), name);
    }

    public static List<Models.Account> loadAccounts(Context ctx) {
        synchronized (FILE_LOCK) {
            String raw = readText(file(ctx, "accounts.json"));
            if (raw.isEmpty()) {
                return new ArrayList<>();
            }
            try {
                return Models.accountsFromJsonArray(new JSONArray(raw));
            } catch (Exception e) {
                return new ArrayList<>();
            }
        }
    }

    public static void saveAccounts(Context ctx, List<Models.Account> accounts) {
        synchronized (FILE_LOCK) {
            JSONArray arr = Models.accountsToJsonArray(accounts, true);
            writeTextAtomic(file(ctx, "accounts.json"), arr.toString());
        }
    }

    public static int nextFreeSlot(List<Models.Account> accounts) {
        boolean[] used = new boolean[Models.MAX_SLOTS + 1];
        if (accounts != null) {
            for (Models.Account a : accounts) {
                if (a != null && a.slot >= 1 && a.slot <= Models.MAX_SLOTS) {
                    used[a.slot] = true;
                }
            }
        }
        for (int i = 1; i <= Models.MAX_SLOTS; i++) {
            if (!used[i]) {
                return i;
            }
        }
        return 0;
    }

    public static Models.Account findBySlot(Context ctx, int slot) {
        for (Models.Account a : loadAccounts(ctx)) {
            if (a.slot == slot) {
                return a;
            }
        }
        return null;
    }

    public static Models.Settings loadSettings(Context ctx) {
        synchronized (FILE_LOCK) {
            String raw = readText(file(ctx, "settings.json"));
            if (raw.isEmpty()) {
                return new Models.Settings();
            }
            try {
                return Models.Settings.fromJson(new JSONObject(raw));
            } catch (Exception e) {
                return new Models.Settings();
            }
        }
    }

    public static void saveSettings(Context ctx, Models.Settings settings) {
        synchronized (FILE_LOCK) {
            writeTextAtomic(file(ctx, "settings.json"), settings.toJson().toString());
        }
    }

    public static Models.SlotStatus loadSlotStatus(Context ctx, int slot) {
        if (slot < 1 || slot > Models.MAX_SLOTS) {
            return new Models.SlotStatus();
        }
        String raw = readText(file(ctx, "status_slot_" + slot + ".json"));
        if (raw.isEmpty()) {
            Models.SlotStatus empty = new Models.SlotStatus();
            empty.slot = slot;
            return empty;
        }
        try {
            return Models.SlotStatus.fromJson(new JSONObject(raw), slot);
        } catch (Exception e) {
            Models.SlotStatus empty = new Models.SlotStatus();
            empty.slot = slot;
            return empty;
        }
    }

    public static void saveSlotStatus(Context ctx, Models.SlotStatus status) {
        if (status == null || status.slot < 1 || status.slot > Models.MAX_SLOTS) {
            return;
        }
        status.updatedAt = System.currentTimeMillis();
        writeTextAtomic(file(ctx, "status_slot_" + status.slot + ".json"),
                status.toJson().toString());
    }

    public static void clearSlotStatus(Context ctx, int slot) {
        if (slot < 1 || slot > Models.MAX_SLOTS) {
            return;
        }
        File f = file(ctx, "status_slot_" + slot + ".json");
        if (f.exists()) {
            f.delete();
        }
    }

    public static List<Models.ChatMessage> loadChatCache(Context ctx) {
        synchronized (FILE_LOCK) {
            String raw = readText(file(ctx, "chat_cache.json"));
            if (raw.isEmpty()) {
                return new ArrayList<>();
            }
            try {
                return Models.messagesFromJsonArray(new JSONArray(raw));
            } catch (Exception e) {
                return new ArrayList<>();
            }
        }
    }

    public static void saveChatCache(Context ctx, List<Models.ChatMessage> messages) {
        synchronized (FILE_LOCK) {
            JSONArray arr = new JSONArray();
            if (messages != null) {
                int start = Math.max(0, messages.size() - ChatMerge.MAX_LOCAL_MESSAGES);
                for (int i = start; i < messages.size(); i++) {
                    arr.put(messages.get(i).toJson());
                }
            }
            writeTextAtomic(file(ctx, "chat_cache.json"), arr.toString());
        }
    }

    private static String readText(File f) {
        if (f == null || !f.exists()) {
            return "";
        }
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeTextAtomic(File target, String content) {
        File tmp = new File(target.getAbsolutePath() + ".tmp."
                + android.os.Process.myPid() + "." + Thread.currentThread().getId());
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        } catch (Exception e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(target)) {
            if (target.exists()) {
                target.delete();
            }
            if (!tmp.renameTo(target)) {
                tmp.delete();
            }
        }
    }
}
