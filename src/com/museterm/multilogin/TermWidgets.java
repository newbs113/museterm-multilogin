package com.museterm.multilogin;

import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reusable macOS Terminal.app UI widgets: traffic-light title bar,
 * terminal buttons, monospace inputs, status pills, and cards.
 */
public final class TermWidgets {

    private TermWidgets() {
    }

    public static LinearLayout makeTitleBar(
            Context ctx,
            String title,
            Runnable onRed,
            Runnable onYellow,
            Runnable onGreen,
            View rightAction) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(TermTheme.BG_TITLEBAR);
        int padH = TermTheme.dp(ctx, 12);
        int padV = TermTheme.dp(ctx, 10);
        bar.setPadding(padH, padV, padH, padV);

        LinearLayout dots = new LinearLayout(ctx);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        dots.addView(makeTrafficDot(ctx, TermTheme.DOT_RED, onRed));
        dots.addView(spacerW(ctx, 7));
        dots.addView(makeTrafficDot(ctx, TermTheme.DOT_YELLOW, onYellow));
        dots.addView(spacerW(ctx, 7));
        dots.addView(makeTrafficDot(ctx, TermTheme.DOT_GREEN, onGreen));
        bar.addView(dots);

        TextView titleView = TermTheme.mono(ctx, title, 12.5f, TermTheme.TEXT_SECONDARY, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = TermTheme.dp(ctx, 8);
        tp.rightMargin = TermTheme.dp(ctx, 8);
        bar.addView(titleView, tp);

        if (rightAction != null) {
            bar.addView(rightAction);
        } else {
            // Keep title centered relative to dots.
            View balance = new View(ctx);
            bar.addView(balance, new LinearLayout.LayoutParams(
                    TermTheme.dp(ctx, 50), TermTheme.dp(ctx, 1)));
        }
        return bar;
    }

    private static View makeTrafficDot(Context ctx, int color, Runnable onClick) {
        int size = TermTheme.dp(ctx, 12);
        View dot = new View(ctx);
        dot.setBackground(TermTheme.circle(color, Color.argb(60, 0, 0, 0), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        dot.setLayoutParams(lp);
        if (onClick != null) {
            dot.setOnClickListener(v -> onClick.run());
        }
        return dot;
    }

    public static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(TermTheme.BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, TermTheme.dp(ctx, 1))));
        return v;
    }

    public static View spacerW(Context ctx, int dp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(TermTheme.dp(ctx, dp), 1));
        return v;
    }

    public static View spacerH(Context ctx, int dp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, TermTheme.dp(ctx, dp)));
        return v;
    }

    public static TextView button(Context ctx, String text, int textColor, int fill, int stroke) {
        TextView tv = TermTheme.mono(ctx, text, 12f, textColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setBackground(TermTheme.box(ctx, fill, stroke, 6));
        int h = TermTheme.dp(ctx, 12);
        int v = TermTheme.dp(ctx, 9);
        tv.setPadding(h, v, h, v);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    public static TextView chip(Context ctx, String text, int textColor, int fill, int stroke) {
        TextView tv = TermTheme.mono(ctx, text, 10.5f, textColor, true);
        tv.setSingleLine(true);
        tv.setBackground(TermTheme.box(ctx, fill, stroke, 4));
        tv.setPadding(TermTheme.dp(ctx, 6), TermTheme.dp(ctx, 3),
                TermTheme.dp(ctx, 6), TermTheme.dp(ctx, 3));
        return tv;
    }

    public static EditText input(Context ctx, String hint, boolean secret) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(TermTheme.TEXT_MUTED);
        et.setTextColor(TermTheme.TEXT_PRIMARY);
        et.setTypeface(TermTheme.MONO);
        et.setTextSize(13f);
        et.setBackground(TermTheme.box(ctx, TermTheme.BG_INPUT, TermTheme.BORDER, 6));
        et.setPadding(TermTheme.dp(ctx, 12), TermTheme.dp(ctx, 10),
                TermTheme.dp(ctx, 12), TermTheme.dp(ctx, 10));
        if (secret) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        return et;
    }

    public static LinearLayout card(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackground(TermTheme.box(ctx, TermTheme.BG_PANEL, TermTheme.BORDER, 8));
        int p = TermTheme.dp(ctx, 12);
        ll.setPadding(p, p, p, p);
        return ll;
    }

    public static TextView promptLine(Context ctx, String path, String cmd) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(TermTheme.MONO);
        tv.setTextSize(11.5f);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int s1 = sb.length();
        sb.append("muse@macbook");
        sb.setSpan(new android.text.style.ForegroundColorSpan(TermTheme.ANSI_GREEN),
                s1, sb.length(), 0);
        int s2 = sb.length();
        sb.append(" " + path + " % ");
        sb.setSpan(new android.text.style.ForegroundColorSpan(TermTheme.ANSI_CYAN),
                s2, sb.length(), 0);
        int s3 = sb.length();
        sb.append(cmd);
        sb.setSpan(new android.text.style.ForegroundColorSpan(TermTheme.TEXT_PRIMARY),
                s3, sb.length(), 0);
        tv.setText(sb);
        return tv;
    }
}
