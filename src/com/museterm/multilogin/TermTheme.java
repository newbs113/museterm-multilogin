package com.museterm.multilogin;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * macOS Terminal.app (Dark / Pro) design system:
 * - Authentic window chrome colors + traffic light dots
 * - ANSI bright palette
 * - Monospace typography everywhere (closest Android built-in match to
 *   SF Mono / Menlo on MacBook)
 */
public final class TermTheme {

    // Surfaces
    public static final int BG_WINDOW = Color.parseColor("#161618");
    public static final int BG_CANVAS = Color.parseColor("#1B1B1E");
    public static final int BG_TITLEBAR = Color.parseColor("#2A2A2E");
    public static final int BG_PANEL = Color.parseColor("#222226");
    public static final int BG_ELEVATED = Color.parseColor("#2C2C31");
    public static final int BG_INPUT = Color.parseColor("#111113");
    public static final int BG_TAB_ACTIVE = Color.parseColor("#1B1B1E");
    public static final int BG_TAB_IDLE = Color.parseColor("#252529");

    // Borders / dividers
    public static final int BORDER = Color.parseColor("#3B3B42");
    public static final int BORDER_SUBTLE = Color.parseColor("#2F2F35");

    // Text
    public static final int TEXT_PRIMARY = Color.parseColor("#F2F2F4");
    public static final int TEXT_SECONDARY = Color.parseColor("#B8B8C0");
    public static final int TEXT_MUTED = Color.parseColor("#7E7E87");

    // macOS Traffic Lights
    public static final int DOT_RED = Color.parseColor("#FF5F56");
    public static final int DOT_YELLOW = Color.parseColor("#FFBD2E");
    public static final int DOT_GREEN = Color.parseColor("#27C93F");

    // macOS Terminal ANSI colors
    public static final int ANSI_GREEN = Color.parseColor("#32D74B");
    public static final int ANSI_RED = Color.parseColor("#FF453A");
    public static final int ANSI_YELLOW = Color.parseColor("#FFD60A");
    public static final int ANSI_BLUE = Color.parseColor("#0A84FF");
    public static final int ANSI_CYAN = Color.parseColor("#64D2FF");
    public static final int ANSI_MAGENTA = Color.parseColor("#BF5AF2");
    public static final int ANSI_ORANGE = Color.parseColor("#FF9F0A");

    public static final Typeface MONO = Typeface.MONOSPACE;
    public static final Typeface MONO_BOLD = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private TermTheme() {
    }

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static int parseColorSafe(String hex, int fallback) {
        try {
            return Color.parseColor(hex);
        } catch (Exception e) {
            return fallback;
        }
    }

    public static GradientDrawable box(Context ctx, int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (stroke != 0) {
            d.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        }
        return d;
    }

    public static GradientDrawable pill(Context ctx, int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, 999));
        if (stroke != 0) {
            d.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        }
        return d;
    }

    public static GradientDrawable circle(int fill, int stroke, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke != 0 && strokePx > 0) {
            d.setStroke(strokePx, stroke);
        }
        return d;
    }

    public static TextView mono(Context ctx, String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? MONO_BOLD : MONO);
        return tv;
    }

    public static String asciiBar(double pct, int width) {
        double clamped = Math.max(0.0, Math.min(100.0, pct));
        int filled = (int) Math.round(clamped / 100.0 * width);
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < width; i++) {
            sb.append(i < filled ? '█' : '░');
        }
        sb.append(']');
        return sb.toString();
    }

    public static String formatDuration(long startMs) {
        if (startMs <= 0L) {
            return "0m";
        }
        long diff = Math.max(0L, System.currentTimeMillis() - startMs);
        long totalMin = diff / 60000L;
        long days = totalMin / (60 * 24);
        long hours = (totalMin % (60 * 24)) / 60;
        long mins = totalMin % 60;
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        if (hours > 0) {
            return hours + "h " + mins + "m";
        }
        return Math.max(0, mins) + "m";
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String formatTime(long ms) {
        if (ms <= 0L) {
            return "--:--";
        }
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
    }

    public static String formatTimeSec(long ms) {
        if (ms <= 0L) {
            return "--:--:--";
        }
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ms));
    }

    public static String formatDate(long ms) {
        if (ms <= 0L) {
            return "—";
        }
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ms));
    }
}
