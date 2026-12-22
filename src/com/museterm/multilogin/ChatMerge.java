package com.museterm.multilogin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java chat merge / deduplication logic.
 * Solves muse-akun-sync's strict (createdAt > since) polling limitation by
 * requesting with a small overlap window (since - 1000ms) and deduplicating
 * deterministically by message ID.
 */
public final class ChatMerge {

    public static final int MAX_LOCAL_MESSAGES = 500;
    public static final long OVERLAP_MS = 1000L;

    private ChatMerge() {
    }

    public static long nextSince(List<Models.ChatMessage> existing) {
        long max = 0L;
        if (existing != null) {
            for (Models.ChatMessage m : existing) {
                if (m != null && m.createdAt > max) {
                    max = m.createdAt;
                }
            }
        }
        if (max <= OVERLAP_MS) {
            return 0L;
        }
        return max - OVERLAP_MS;
    }

    public static List<Models.ChatMessage> merge(
            List<Models.ChatMessage> existing,
            List<Models.ChatMessage> incoming) {
        Map<String, Models.ChatMessage> byId = new LinkedHashMap<>();
        if (existing != null) {
            for (Models.ChatMessage m : existing) {
                if (m != null && m.id != null && !m.id.isEmpty()) {
                    byId.put(m.id, m);
                }
            }
        }
        if (incoming != null) {
            for (Models.ChatMessage m : incoming) {
                if (m != null && m.id != null && !m.id.isEmpty()) {
                    byId.put(m.id, m);
                }
            }
        }
        List<Models.ChatMessage> sorted = new ArrayList<>(byId.values());
        Collections.sort(sorted, new Comparator<Models.ChatMessage>() {
            @Override
            public int compare(Models.ChatMessage a, Models.ChatMessage b) {
                int c = Long.compare(a.createdAt, b.createdAt);
                if (c != 0) {
                    return c;
                }
                return String.valueOf(a.id).compareTo(String.valueOf(b.id));
            }
        });
        if (sorted.size() > MAX_LOCAL_MESSAGES) {
            return new ArrayList<>(sorted.subList(
                    sorted.size() - MAX_LOCAL_MESSAGES, sorted.size()));
        }
        return sorted;
    }

    public static int countNew(List<Models.ChatMessage> before,
                               List<Models.ChatMessage> after) {
        if (after == null || after.isEmpty()) {
            return 0;
        }
        Map<String, Boolean> seen = new LinkedHashMap<>();
        if (before != null) {
            for (Models.ChatMessage m : before) {
                if (m != null && m.id != null) {
                    seen.put(m.id, Boolean.TRUE);
                }
            }
        }
        int added = 0;
        for (Models.ChatMessage m : after) {
            if (m != null && m.id != null && !seen.containsKey(m.id)) {
                added++;
            }
        }
        return added;
    }
}
