package com.museterm.multilogin;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.Color;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * macOS Terminal-themed PIN + Biometric lock screen.
 * Uses Android's native BiometricPrompt (API 28+, zero external libraries)
 * with salted PBKDF2 PIN verification fallback.
 */
public class LockActivity extends Activity {

    private Models.Settings settings;
    private final StringBuilder entered = new StringBuilder();
    private TextView display;
    private TextView feedback;
    private CancellationSignal bioCancel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(TermTheme.BG_TITLEBAR);
        getWindow().setNavigationBarColor(TermTheme.BG_WINDOW);

        settings = AppStore.loadSettings(this);
        if (!settings.isPinEnabled()) {
            MuseTermApp.markUnlocked();
            finish();
            return;
        }

        buildUi();
        if (settings.biometricEnabled) {
            triggerBiometric();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TermTheme.BG_WINDOW);

        root.addView(TermWidgets.makeTitleBar(
                this,
                "museterm — locked — pam_auth",
                this::finishAffinity,
                null,
                settings.biometricEnabled ? this::triggerBiometric : null,
                null
        ));
        root.addView(TermWidgets.divider(this));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(TermTheme.dp(this, 24), TermTheme.dp(this, 36),
                TermTheme.dp(this, 24), TermTheme.dp(this, 24));

        body.addView(TermWidgets.promptLine(this, "~", "sudo unlock --vault"));
        body.addView(TermWidgets.spacerH(this, 10));

        TextView subtitle = TermTheme.mono(this,
                "Masukkan PIN untuk membuka MuseTerm", 12f, TermTheme.TEXT_MUTED, false);
        body.addView(subtitle);
        body.addView(TermWidgets.spacerH(this, 22));

        display = TermTheme.mono(this, "PIN: _", 22f, TermTheme.ANSI_GREEN, true);
        display.setGravity(Gravity.CENTER);
        display.setBackground(TermTheme.box(this, TermTheme.BG_INPUT, TermTheme.BORDER, 8));
        display.setPadding(TermTheme.dp(this, 20), TermTheme.dp(this, 16),
                TermTheme.dp(this, 20), TermTheme.dp(this, 16));
        body.addView(display, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body.addView(TermWidgets.spacerH(this, 10));
        feedback = TermTheme.mono(this, "", 11.5f, TermTheme.ANSI_RED, false);
        feedback.setGravity(Gravity.CENTER);
        body.addView(feedback);
        body.addView(TermWidgets.spacerH(this, 22));

        // Numeric keypad
        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"CLR", "0", "OK"},
        };
        for (String[] row : rows) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < row.length; i++) {
                final String key = row[i];
                int tc = "OK".equals(key) ? TermTheme.BG_WINDOW
                        : ("CLR".equals(key) ? TermTheme.ANSI_YELLOW : TermTheme.TEXT_PRIMARY);
                int bg = "OK".equals(key) ? TermTheme.ANSI_GREEN : TermTheme.BG_PANEL;
                int st = "OK".equals(key) ? TermTheme.ANSI_GREEN : TermTheme.BORDER;
                TextView btn = TermWidgets.button(this, key, tc, bg, st);
                btn.setTextSize(16f);
                btn.setPadding(0, TermTheme.dp(this, 16), 0, TermTheme.dp(this, 16));
                btn.setOnClickListener(v -> onKey(key));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) {
                    lp.leftMargin = TermTheme.dp(this, 8);
                }
                r.addView(btn, lp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.bottomMargin = TermTheme.dp(this, 8);
            body.addView(r, rp);
        }

        if (settings.biometricEnabled) {
            body.addView(TermWidgets.spacerH(this, 12));
            TextView bioBtn = TermWidgets.button(this, "$ auth --biometric",
                    TermTheme.ANSI_CYAN, Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
            bioBtn.setOnClickListener(v -> triggerBiometric());
            body.addView(bioBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void onKey(String key) {
        feedback.setText("");
        if ("CLR".equals(key)) {
            if (entered.length() > 0) {
                entered.deleteCharAt(entered.length() - 1);
            }
        } else if ("OK".equals(key)) {
            submit();
            return;
        } else if (entered.length() < 8) {
            entered.append(key);
        }
        StringBuilder mask = new StringBuilder("PIN: ");
        for (int i = 0; i < entered.length(); i++) {
            mask.append('●');
        }
        mask.append('_');
        display.setText(mask.toString());
    }

    private void submit() {
        String pin = entered.toString();
        if (pin.length() < 4) {
            feedback.setText("[ERR] minimal 4 digit");
            return;
        }
        if (PinLock.verify(pin, settings.pinSaltHex, settings.pinHashHex)) {
            MuseTermApp.markUnlocked();
            finish();
        } else {
            entered.setLength(0);
            display.setText("PIN: _");
            feedback.setText("[DENIED] PIN salah, coba lagi");
        }
    }

    private void triggerBiometric() {
        try {
            bioCancel = new CancellationSignal();
            BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                    .setTitle("Buka MuseTerm")
                    .setSubtitle("Verifikasi biometrik untuk membuka vault akun")
                    .setNegativeButton("Gunakan PIN", getMainExecutor(),
                            (DialogInterface d, int which) -> {
                                // User chose PIN fallback.
                            })
                    .build();
            prompt.authenticate(bioCancel, getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            MuseTermApp.markUnlocked();
                            finish();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            // Keep PIN keypad active.
                        }
                    });
        } catch (Exception ignored) {
            // Device may lack biometric hardware; PIN fallback stays ready.
        }
    }

    @Override
    protected void onDestroy() {
        if (bioCancel != null) {
            bioCancel.cancel();
        }
        super.onDestroy();
    }

    @Override
    @Deprecated
    public void onBackPressed() {
        finishAffinity();
    }
}
