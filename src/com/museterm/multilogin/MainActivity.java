package com.museterm.multilogin;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MuseTerm Hub Activity styled after macOS Terminal.app (Dark / Pro).
 * Provides 4 terminal tabs:
 *   ~/accounts — Isolated multi-login account manager (12 independent slots)
 *   ~/chat     — Public multi-client room chat (auto-sync + room switch)
 *   ~/sys      — Device/process memory & per-slot token quota diagnostics
 *   ~/sync     — Public multi-client auth (register/login/legacy) + PIN lock
 */
public class MainActivity extends Activity {

    private static final String TAB_ACCOUNTS = "accounts";
    private static final String TAB_CHAT = "chat";
    private static final String TAB_SYS = "sys";
    private static final String TAB_SYNC = "sync";

    private static final String[] COLOR_PRESETS = {
            "#27C93F", "#5AC8FA", "#FF9F0A", "#BF5AF2",
            "#FF5F56", "#FFBD2E", "#64D2FF", "#30D158",
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Models.Settings settings;
    private List<Models.Account> accounts = new ArrayList<>();
    private List<Models.ChatMessage> messages = new ArrayList<>();
    private String activeTab = TAB_ACCOUNTS;
    private String searchQuery = "";
    private String chatKind = "pesan";
    private boolean cursorOn = true;
    private boolean chatFetching = false;
    private boolean chatSending = false;

    private LinearLayout titleContainer;
    private LinearLayout contentContainer;
    private LinearLayout tabBar;
    private TextView chatStatusLine;
    private ScrollView chatScroll;
    private LinearLayout chatList;
    private TextView chatSenderChip;
    private TextView chatRoomChip;
    private EditText chatInput;
    private TextView chatSendBtn;
    private TextView syncLogView;
    private LinearLayout accountListContainer;
    private TextView accountStatsView;
    private LinearLayout sysContainer;

    private final Runnable chatPoller = new Runnable() {
        @Override
        public void run() {
            if (TAB_CHAT.equals(activeTab) && settings.autoSyncChat && settings.isServerConfigured()) {
                fetchMessages(false);
            }
            ui.postDelayed(this, 4000L);
        }
    };

    private final Runnable sysRefresher = new Runnable() {
        @Override
        public void run() {
            if (TAB_SYS.equals(activeTab)) {
                renderSysContent();
            }
            ui.postDelayed(this, 2500L);
        }
    };

    private final Runnable cursorBlink = new Runnable() {
        @Override
        public void run() {
            cursorOn = !cursorOn;
            updateTitleBar();
            ui.postDelayed(this, 750L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(TermTheme.BG_TITLEBAR);
        getWindow().setNavigationBarColor(TermTheme.BG_TITLEBAR);

        settings = AppStore.loadSettings(this);
        accounts = AppStore.loadAccounts(this);
        messages = AppStore.loadChatCache(this);

        buildShell();
        showTab(TAB_ACCOUNTS);
    }

    @Override
    protected void onResume() {
        super.onResume();
        settings = AppStore.loadSettings(this);
        accounts = AppStore.loadAccounts(this);
        if (MuseTermApp.needsUnlock(settings)) {
            startActivity(new Intent(this, LockActivity.class));
            return;
        }
        if (TAB_ACCOUNTS.equals(activeTab)) {
            renderAccountsList();
        } else if (TAB_SYS.equals(activeTab)) {
            renderSysContent();
        } else if (TAB_CHAT.equals(activeTab) && settings.isServerConfigured()) {
            fetchMessages(false);
        }
        ui.removeCallbacks(chatPoller);
        ui.postDelayed(chatPoller, 1500L);
        ui.removeCallbacks(sysRefresher);
        ui.postDelayed(sysRefresher, 2500L);
        ui.removeCallbacks(cursorBlink);
        ui.postDelayed(cursorBlink, 750L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(chatPoller);
        ui.removeCallbacks(sysRefresher);
        ui.removeCallbacks(cursorBlink);
        MuseTermApp.markBackgrounded();
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TermTheme.BG_WINDOW);

        titleContainer = new LinearLayout(this);
        titleContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(titleContainer);
        root.addView(TermWidgets.divider(this));

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setBackgroundColor(TermTheme.BG_CANVAS);
        root.addView(contentContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(TermWidgets.divider(this));
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundColor(TermTheme.BG_TITLEBAR);
        tabBar.setPadding(TermTheme.dp(this, 6), TermTheme.dp(this, 6),
                TermTheme.dp(this, 6), TermTheme.dp(this, 6));
        root.addView(tabBar);

        setContentView(root);
        updateTitleBar();
        renderTabBar();
    }

    private void updateTitleBar() {
        if (titleContainer == null) {
            return;
        }
        titleContainer.removeAllViews();
        String userLabel = !settings.clientUsername.isEmpty()
                ? settings.clientUsername + "@muse"
                : "muse@macbook";
        String cursor = cursorOn ? " ▮" : "  ";
        String title = userLabel + " — ~/" + activeTab + cursor;

        TextView lockChip = null;
        if (settings.isPinEnabled()) {
            lockChip = TermWidgets.chip(this, "LOCK", TermTheme.ANSI_YELLOW,
                    Color.parseColor("#2A2410"), TermTheme.ANSI_YELLOW);
            lockChip.setOnClickListener(v -> lockNow());
        } else {
            lockChip = TermWidgets.chip(this, "+ACC", TermTheme.ANSI_GREEN,
                    Color.parseColor("#112A16"), TermTheme.ANSI_GREEN);
            lockChip.setOnClickListener(v -> showAccountDialog(null));
        }

        titleContainer.addView(TermWidgets.makeTitleBar(
                this,
                title,
                this::finish,
                () -> moveTaskToBack(true),
                () -> {
                    if (TAB_CHAT.equals(activeTab)) {
                        fetchMessages(true);
                    } else if (TAB_SYS.equals(activeTab)) {
                        renderSysContent();
                    } else if (TAB_ACCOUNTS.equals(activeTab)) {
                        accounts = AppStore.loadAccounts(this);
                        renderAccountsList();
                    }
                },
                lockChip
        ));
    }

    private void renderTabBar() {
        tabBar.removeAllViews();
        addTabButton(TAB_ACCOUNTS, "~/accounts");
        addTabButton(TAB_CHAT, "~/chat");
        addTabButton(TAB_SYS, "~/sys");
        addTabButton(TAB_SYNC, "~/sync");
    }

    private void addTabButton(final String tab, String label) {
        boolean active = tab.equals(activeTab);
        TextView tv = TermTheme.mono(this, label, 11.5f,
                active ? TermTheme.ANSI_GREEN : TermTheme.TEXT_MUTED, active);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setBackground(TermTheme.box(this,
                active ? TermTheme.BG_TAB_ACTIVE : TermTheme.BG_TAB_IDLE,
                active ? TermTheme.BORDER : TermTheme.BORDER_SUBTLE, 6));
        tv.setPadding(TermTheme.dp(this, 6), TermTheme.dp(this, 10),
                TermTheme.dp(this, 6), TermTheme.dp(this, 10));
        tv.setOnClickListener(v -> showTab(tab));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = TermTheme.dp(this, 3);
        lp.rightMargin = TermTheme.dp(this, 3);
        tabBar.addView(tv, lp);
    }

    private void showTab(String tab) {
        activeTab = tab;
        updateTitleBar();
        renderTabBar();
        contentContainer.removeAllViews();
        if (TAB_ACCOUNTS.equals(tab)) {
            buildAccountsTab();
        } else if (TAB_CHAT.equals(tab)) {
            buildChatTab();
            if (settings.isServerConfigured()) {
                fetchMessages(false);
            }
        } else if (TAB_SYS.equals(tab)) {
            buildSysTab();
        } else {
            buildSyncTab();
        }
    }

    // ------------------------------------------------------------------
    // TAB 1: ~/accounts (Multi-login account manager)
    // ------------------------------------------------------------------

    private void buildAccountsTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int p = TermTheme.dp(this, 14);
        wrap.setPadding(p, p, p, p);

        wrap.addView(TermWidgets.promptLine(this, "~/accounts", "ls -la --isolated"));
        wrap.addView(TermWidgets.spacerH(this, 8));

        accountStatsView = TermTheme.mono(this, "", 11f, TermTheme.TEXT_MUTED, false);
        wrap.addView(accountStatsView);
        wrap.addView(TermWidgets.spacerH(this, 12));

        // Search + Add bar
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        EditText search = TermWidgets.input(this, "grep akun / email / role…", false);
        search.setText(searchQuery);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.US);
                renderAccountsList();
            }
        });
        controls.addView(search, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        controls.addView(TermWidgets.spacerW(this, 8));

        TextView addBtn = TermWidgets.button(this, "+ new",
                TermTheme.BG_WINDOW, TermTheme.ANSI_GREEN, TermTheme.ANSI_GREEN);
        addBtn.setOnClickListener(v -> showAccountDialog(null));
        controls.addView(addBtn);
        wrap.addView(controls);
        wrap.addView(TermWidgets.spacerH(this, 14));

        accountListContainer = new LinearLayout(this);
        accountListContainer.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(accountListContainer);

        scroll.addView(wrap);
        contentContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        renderAccountsList();
    }

    private void renderAccountsList() {
        if (accountListContainer == null) {
            return;
        }
        accountListContainer.removeAllViews();

        int onlineCount = 0;
        int assignedCount = 0;
        for (Models.Account a : accounts) {
            if (a.slot >= 1 && a.slot <= Models.MAX_SLOTS) {
                assignedCount++;
                Models.SlotStatus st = AppStore.loadSlotStatus(this, a.slot);
                if ("in".equals(st.loginState)) {
                    onlineCount++;
                }
            }
        }
        String cloud = settings.isServerConfigured()
                ? ("cloud:" + (settings.clientUsername.isEmpty() ? "legacy" : settings.clientUsername))
                : "cloud:local-only";
        accountStatsView.setText(String.format(Locale.US,
                "total:%d  slots:%d/%d  online:%d  [%s]",
                accounts.size(), assignedCount, Models.MAX_SLOTS, onlineCount, cloud));

        List<Models.Account> filtered = new ArrayList<>();
        for (Models.Account a : accounts) {
            if (searchQuery.isEmpty()) {
                filtered.add(a);
            } else {
                String hay = (a.name + " " + a.email + " " + a.role + " " + a.notes)
                        .toLowerCase(Locale.US);
                if (hay.contains(searchQuery)) {
                    filtered.add(a);
                }
            }
        }

        if (filtered.isEmpty()) {
            LinearLayout empty = TermWidgets.card(this);
            empty.addView(TermTheme.mono(this,
                    accounts.isEmpty()
                            ? "(empty) Belum ada akun Muse AI.\nTekan '+ new' untuk membuat profil terisolasi."
                            : "(no match) Tidak ada akun cocok dengan filter '" + searchQuery + "'.",
                    12f, TermTheme.TEXT_MUTED, false));
            accountListContainer.addView(empty);
            return;
        }

        for (Models.Account acc : filtered) {
            accountListContainer.addView(makeAccountCard(acc));
            accountListContainer.addView(TermWidgets.spacerH(this, 10));
        }
    }

    private View makeAccountCard(final Models.Account acc) {
        LinearLayout card = TermWidgets.card(this);
        int accent = TermTheme.parseColorSafe(acc.colorHex, TermTheme.ANSI_GREEN);
        Models.SlotStatus st = acc.slot >= 1 ? AppStore.loadSlotStatus(this, acc.slot) : null;

        // Top row: color dot + slot + name + status badge
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(TermTheme.circle(accent, 0, 0));
        top.addView(dot, new LinearLayout.LayoutParams(
                TermTheme.dp(this, 10), TermTheme.dp(this, 10)));
        top.addView(TermWidgets.spacerW(this, 8));

        String slotLabel = acc.slot >= 1 ? String.format(Locale.US, "[S%02d]", acc.slot) : "[--]";
        top.addView(TermWidgets.chip(this, slotLabel, accent, TermTheme.BG_INPUT, accent));
        top.addView(TermWidgets.spacerW(this, 8));

        TextView nameTv = TermTheme.mono(this, acc.name, 14f, TermTheme.TEXT_PRIMARY, true);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(nameTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String state = st != null ? st.loginState : "unknown";
        String badgeText = "in".equals(state)
                ? ("ON " + TermTheme.formatDuration(st.loginStartMs))
                : ("out".equals(state) ? "LOGOUT" : "IDLE");
        int badgeColor = "in".equals(state) ? TermTheme.ANSI_GREEN
                : ("out".equals(state) ? TermTheme.ANSI_RED : TermTheme.TEXT_MUTED);
        int badgeFill = "in".equals(state) ? Color.parseColor("#112A16")
                : ("out".equals(state) ? Color.parseColor("#2E1414") : TermTheme.BG_ELEVATED);
        top.addView(TermWidgets.chip(this, badgeText, badgeColor, badgeFill, badgeColor));
        card.addView(top);

        // Metadata line
        StringBuilder meta = new StringBuilder();
        if (!acc.email.isEmpty()) {
            meta.append(acc.email);
        }
        if (!acc.role.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(acc.role);
        }
        if (meta.length() > 0) {
            card.addView(TermWidgets.spacerH(this, 6));
            card.addView(TermTheme.mono(this, meta.toString(), 11.5f, TermTheme.ANSI_CYAN, false));
        }

        // Token quota line if scanned
        if (st != null && (!st.tokenPct.isEmpty() || !st.tokenPlan.isEmpty())) {
            card.addView(TermWidgets.spacerH(this, 6));
            double pct = TokenTextParser.parsePctNumber(st.tokenPct);
            String bar = pct >= 0 ? TermTheme.asciiBar(pct, 10) + " " + st.tokenPct + "%" : "";
            String line = "tok: " + (st.tokenPlan.isEmpty() ? "" : st.tokenPlan + " ") + bar;
            card.addView(TermTheme.mono(this, line.trim(), 10.5f, TermTheme.ANSI_YELLOW, false));
        }

        if (!acc.notes.isEmpty()) {
            card.addView(TermWidgets.spacerH(this, 6));
            TextView notesTv = TermTheme.mono(this, "# " + acc.notes, 11f, TermTheme.TEXT_MUTED, false);
            notesTv.setMaxLines(2);
            notesTv.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(notesTv);
        }

        // Action row
        card.addView(TermWidgets.spacerH(this, 10));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        TextView launchBtn = TermWidgets.button(this, "$ open_session",
                TermTheme.BG_WINDOW, accent, accent);
        launchBtn.setOnClickListener(v -> launchAccount(acc));
        actions.addView(launchBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(TermWidgets.spacerW(this, 6));

        TextView editBtn = TermWidgets.button(this, "edit",
                TermTheme.TEXT_PRIMARY, TermTheme.BG_ELEVATED, TermTheme.BORDER);
        editBtn.setOnClickListener(v -> showAccountDialog(acc));
        actions.addView(editBtn);
        actions.addView(TermWidgets.spacerW(this, 6));

        TextView delBtn = TermWidgets.button(this, "rm",
                TermTheme.ANSI_RED, Color.parseColor("#2E1414"), TermTheme.ANSI_RED);
        delBtn.setOnClickListener(v -> confirmDeleteAccount(acc));
        actions.addView(delBtn);

        card.addView(actions);
        return card;
    }

    private void launchAccount(Models.Account acc) {
        if (acc.slot < 1 || acc.slot > Models.MAX_SLOTS) {
            int free = AppStore.nextFreeSlot(accounts);
            if (free == 0) {
                toast("Semua " + Models.MAX_SLOTS + " slot profil sudah terpakai.");
                return;
            }
            acc.slot = free;
            acc.updatedAt = System.currentTimeMillis();
            AppStore.saveAccounts(this, accounts);
            renderAccountsList();
        }
        Intent intent = new Intent(this, SlotActivities.forSlot(acc.slot));
        intent.putExtra(BaseSlotActivity.EXTRA_ACCOUNT_NAME, acc.name);
        intent.putExtra(BaseSlotActivity.EXTRA_ACCOUNT_COLOR, acc.colorHex);
        startActivity(intent);
    }

    private void showAccountDialog(final Models.Account existing) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p = TermTheme.dp(this, 16);
        form.setPadding(p, p, p, TermTheme.dp(this, 8));
        form.setBackgroundColor(TermTheme.BG_PANEL);

        form.addView(TermTheme.mono(this, "label akun *", 11f, TermTheme.ANSI_GREEN, true));
        EditText nameEt = TermWidgets.input(this, "contoh: Muse Utama / Alpha", false);
        if (existing != null) nameEt.setText(existing.name);
        form.addView(nameEt);
        form.addView(TermWidgets.spacerH(this, 8));

        form.addView(TermTheme.mono(this, "email / catatan login", 11f, TermTheme.ANSI_CYAN, false));
        EditText emailEt = TermWidgets.input(this, "opsional (JANGAN isi password!)", false);
        if (existing != null) emailEt.setText(existing.email);
        form.addView(emailEt);
        form.addView(TermWidgets.spacerH(this, 8));

        form.addView(TermTheme.mono(this, "role / label fungsi", 11f, TermTheme.ANSI_CYAN, false));
        EditText roleEt = TermWidgets.input(this, "contoh: Riset / Konten / Client", false);
        if (existing != null) roleEt.setText(existing.role);
        form.addView(roleEt);
        form.addView(TermWidgets.spacerH(this, 8));

        form.addView(TermTheme.mono(this, "catatan", 11f, TermTheme.ANSI_CYAN, false));
        EditText notesEt = TermWidgets.input(this, "opsional", false);
        if (existing != null) notesEt.setText(existing.notes);
        form.addView(notesEt);
        form.addView(TermWidgets.spacerH(this, 10));

        form.addView(TermTheme.mono(this, "warna ansi terminal", 11f, TermTheme.TEXT_MUTED, false));
        form.addView(TermWidgets.spacerH(this, 6));
        final String[] chosenColor = {existing != null ? existing.colorHex
                : Models.defaultColorForSlot(Math.max(1, AppStore.nextFreeSlot(accounts)))};
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        final List<View> swatches = new ArrayList<>();
        for (final String hex : COLOR_PRESETS) {
            final View sw = new View(this);
            int size = TermTheme.dp(this, 26);
            int col = TermTheme.parseColorSafe(hex, TermTheme.ANSI_GREEN);
            sw.setBackground(TermTheme.circle(col,
                    hex.equalsIgnoreCase(chosenColor[0]) ? TermTheme.TEXT_PRIMARY : 0,
                    TermTheme.dp(this, 2)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.rightMargin = TermTheme.dp(this, 8);
            sw.setOnClickListener(v -> {
                chosenColor[0] = hex;
                for (int i = 0; i < swatches.size(); i++) {
                    String h = COLOR_PRESETS[i];
                    swatches.get(i).setBackground(TermTheme.circle(
                            TermTheme.parseColorSafe(h, TermTheme.ANSI_GREEN),
                            h.equalsIgnoreCase(chosenColor[0]) ? TermTheme.TEXT_PRIMARY : 0,
                            TermTheme.dp(this, 2)));
                }
            });
            swatches.add(sw);
            colorRow.addView(sw, lp);
        }
        form.addView(colorRow);

        ScrollView sv = new ScrollView(this);
        sv.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(existing == null ? "$ new_account" : "$ edit_account")
                .setView(sv)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = nameEt.getText().toString().trim();
            if (name.isEmpty()) {
                toast("Label akun wajib diisi.");
                return;
            }
            if (existing == null) {
                int slot = AppStore.nextFreeSlot(accounts);
                Models.Account acc = new Models.Account();
                acc.slot = slot;
                acc.name = name;
                acc.email = emailEt.getText().toString().trim();
                acc.role = roleEt.getText().toString().trim();
                acc.notes = notesEt.getText().toString().trim();
                acc.colorHex = chosenColor[0];
                acc.updatedAt = System.currentTimeMillis();
                accounts.add(acc);
            } else {
                existing.name = name;
                existing.email = emailEt.getText().toString().trim();
                existing.role = roleEt.getText().toString().trim();
                existing.notes = notesEt.getText().toString().trim();
                existing.colorHex = chosenColor[0];
                existing.updatedAt = System.currentTimeMillis();
            }
            AppStore.saveAccounts(this, accounts);
            renderAccountsList();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void confirmDeleteAccount(final Models.Account acc) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("$ rm " + acc.name)
                .setMessage("Hapus akun ini dari daftar lokal? (Data cookie di slot "
                        + acc.slot + " hanya dihapus dari metadata lokal.)")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> {
                    accounts.remove(acc);
                    if (acc.slot >= 1) {
                        AppStore.clearSlotStatus(this, acc.slot);
                    }
                    AppStore.saveAccounts(this, accounts);
                    renderAccountsList();
                })
                .show();
    }

    // ------------------------------------------------------------------
    // TAB 2: ~/chat (Public multi-client chat room)
    // ------------------------------------------------------------------

    private void buildChatTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Header bar: room + sender + status
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(TermTheme.BG_PANEL);
        header.setPadding(TermTheme.dp(this, 12), TermTheme.dp(this, 10),
                TermTheme.dp(this, 12), TermTheme.dp(this, 10));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);

        chatRoomChip = TermWidgets.chip(this, "#" + settings.chatRoom,
                TermTheme.ANSI_CYAN, Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
        chatRoomChip.setOnClickListener(v -> showRoomPicker());
        row1.addView(chatRoomChip);
        row1.addView(TermWidgets.spacerW(this, 8));

        chatSenderChip = TermWidgets.chip(this, "as:" + effectiveSender(),
                TermTheme.ANSI_GREEN, Color.parseColor("#112A16"), TermTheme.ANSI_GREEN);
        chatSenderChip.setOnClickListener(v -> showSenderPicker());
        row1.addView(chatSenderChip);
        row1.addView(new View(this), new LinearLayout.LayoutParams(
                0, 1, 1f));

        TextView syncBtn = TermWidgets.chip(this, "SYNC", TermTheme.TEXT_PRIMARY,
                TermTheme.BG_ELEVATED, TermTheme.BORDER);
        syncBtn.setOnClickListener(v -> fetchMessages(true));
        row1.addView(syncBtn);
        header.addView(row1);

        header.addView(TermWidgets.spacerH(this, 6));
        chatStatusLine = TermTheme.mono(this,
                settings.isServerConfigured() ? "[IDLE] siap sinkronisasi"
                        : "[OFFLINE] atur server & login di tab ~/sync",
                10.5f, settings.isServerConfigured() ? TermTheme.TEXT_MUTED : TermTheme.ANSI_YELLOW, false);
        header.addView(chatStatusLine);
        wrap.addView(header);
        wrap.addView(TermWidgets.divider(this));

        chatScroll = new ScrollView(this);
        chatScroll.setBackgroundColor(TermTheme.BG_WINDOW);
        chatList = new LinearLayout(this);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatList.setPadding(TermTheme.dp(this, 12), TermTheme.dp(this, 10),
                TermTheme.dp(this, 12), TermTheme.dp(this, 10));
        chatScroll.addView(chatList);
        wrap.addView(chatScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Composer
        wrap.addView(TermWidgets.divider(this));
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setBackgroundColor(TermTheme.BG_PANEL);
        composer.setPadding(TermTheme.dp(this, 10), TermTheme.dp(this, 8),
                TermTheme.dp(this, 10), TermTheme.dp(this, 8));

        // Kind selector chips
        HorizontalScrollView kindScroll = new HorizontalScrollView(this);
        final LinearLayout kindRow = new LinearLayout(this);
        kindRow.setOrientation(LinearLayout.HORIZONTAL);
        renderKindChips(kindRow);
        kindScroll.addView(kindRow);
        composer.addView(kindScroll);
        composer.addView(TermWidgets.spacerH(this, 6));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        chatInput = TermWidgets.input(this, "$ echo \"pesan ke semua client…\"", false);
        inputRow.addView(chatInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        inputRow.addView(TermWidgets.spacerW(this, 8));

        chatSendBtn = TermWidgets.button(this, "SEND",
                TermTheme.BG_WINDOW, TermTheme.ANSI_GREEN, TermTheme.ANSI_GREEN);
        chatSendBtn.setOnClickListener(v -> sendChatMessage());
        inputRow.addView(chatSendBtn);
        composer.addView(inputRow);
        wrap.addView(composer);

        contentContainer.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        renderMessages(true);
    }

    private void renderKindChips(final LinearLayout kindRow) {
        kindRow.removeAllViews();
        String[] kinds = {"pesan", "brief", "hasil"};
        for (final String k : kinds) {
            boolean active = k.equals(chatKind);
            int c = "brief".equals(k) ? TermTheme.ANSI_YELLOW
                    : ("hasil".equals(k) ? TermTheme.ANSI_CYAN : TermTheme.ANSI_GREEN);
            TextView tv = TermWidgets.chip(this, (active ? "* " : "") + k,
                    active ? c : TermTheme.TEXT_MUTED,
                    active ? TermTheme.BG_INPUT : TermTheme.BG_ELEVATED,
                    active ? c : TermTheme.BORDER_SUBTLE);
            tv.setOnClickListener(v -> {
                chatKind = k;
                renderKindChips(kindRow);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = TermTheme.dp(this, 6);
            kindRow.addView(tv, lp);
        }
    }

    private String effectiveSender() {
        if (settings.activeSender != null && !settings.activeSender.isEmpty()) {
            return settings.activeSender;
        }
        if (!settings.clientUsername.isEmpty()) {
            return settings.clientUsername;
        }
        return "Client";
    }

    private void showRoomPicker() {
        final EditText et = TermWidgets.input(this, "nama room (huruf/angka/-)", false);
        et.setText(settings.chatRoom);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("$ cd /chat/room")
                .setView(et)
                .setNeutralButton("#global", (d, w) -> switchRoom("global"))
                .setNegativeButton("Batal", null)
                .setPositiveButton("Masuk", (d, w) -> {
                    String r = et.getText().toString().trim().toLowerCase(Locale.US)
                            .replaceAll("[^a-z0-9_-]", "");
                    if (!r.isEmpty()) {
                        switchRoom(r);
                    }
                })
                .show();
    }

    private void switchRoom(String room) {
        settings.chatRoom = room;
        AppStore.saveSettings(this, settings);
        if (chatRoomChip != null) {
            chatRoomChip.setText("#" + room);
        }
        renderMessages(true);
        fetchMessages(true);
    }

    private void showSenderPicker() {
        List<String> opts = new ArrayList<>();
        if (!settings.clientUsername.isEmpty()) {
            opts.add(settings.clientUsername);
        }
        opts.add(settings.clientName);
        for (Models.Account a : accounts) {
            if (!opts.contains(a.name)) {
                opts.add(a.name);
            }
        }
        opts.add("+ Ketik nama lain…");
        final String[] arr = opts.toArray(new String[0]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("$ whoami (pengirim)")
                .setItems(arr, (d, which) -> {
                    if (which == arr.length - 1) {
                        EditText et = TermWidgets.input(this, "nama pengirim", false);
                        et.setText(effectiveSender());
                        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Nama Pengirim")
                                .setView(et)
                                .setNegativeButton("Batal", null)
                                .setPositiveButton("Pakai", (d2, w2) -> {
                                    String v = et.getText().toString().trim();
                                    if (!v.isEmpty()) {
                                        settings.activeSender = v;
                                        AppStore.saveSettings(this, settings);
                                        chatSenderChip.setText("as:" + effectiveSender());
                                    }
                                }).show();
                    } else {
                        settings.activeSender = arr[which];
                        AppStore.saveSettings(this, settings);
                        chatSenderChip.setText("as:" + effectiveSender());
                    }
                }).show();
    }

    private void renderMessages(boolean scrollToBottom) {
        if (chatList == null) {
            return;
        }
        chatList.removeAllViews();
        String room = settings.chatRoom;
        int shown = 0;
        for (Models.ChatMessage m : messages) {
            String msgRoom = (m.room == null || m.room.isEmpty()) ? "global" : m.room;
            if (!room.equals(msgRoom)) {
                continue;
            }
            shown++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(TermTheme.box(this, TermTheme.BG_PANEL, TermTheme.BORDER_SUBTLE, 6));
            int p = TermTheme.dp(this, 10);
            row.setPadding(p, TermTheme.dp(this, 8), p, TermTheme.dp(this, 8));

            String who = m.sender;
            if (!m.clientUsername.isEmpty() && !m.clientUsername.equalsIgnoreCase(m.sender)) {
                who += " @" + m.clientUsername;
            }
            int kindColor = "brief".equals(m.kind) ? TermTheme.ANSI_YELLOW
                    : ("hasil".equals(m.kind) ? TermTheme.ANSI_CYAN : TermTheme.ANSI_GREEN);
            String headText = String.format(Locale.US, "[%s] %s [%s]",
                    TermTheme.formatTime(m.createdAt), who, m.kind);
            row.addView(TermTheme.mono(this, headText, 10.5f, kindColor, true));
            row.addView(TermWidgets.spacerH(this, 3));

            TextView body = TermTheme.mono(this, m.text, 12.5f, TermTheme.TEXT_PRIMARY, false);
            body.setTextIsSelectable(true);
            row.addView(body);

            chatList.addView(row);
            chatList.addView(TermWidgets.spacerH(this, 7));
        }

        if (shown == 0) {
            chatList.addView(TermTheme.mono(this,
                    settings.isServerConfigured()
                            ? "(room #" + room + " kosong — kirim pesan pertama!)"
                            : "Hubungkan server di tab ~/sync untuk chat antar client secara online.",
                    12f, TermTheme.TEXT_MUTED, false));
        }

        if (scrollToBottom && chatScroll != null) {
            chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void fetchMessages(final boolean manual) {
        if (!settings.isServerConfigured() || chatFetching) {
            return;
        }
        chatFetching = true;
        if (manual && chatStatusLine != null) {
            chatStatusLine.setText("[SYNC] mengambil pesan #" + settings.chatRoom + "…");
            chatStatusLine.setTextColor(TermTheme.ANSI_YELLOW);
        }
        long since = ChatMerge.nextSince(messages);
        SyncClient.getMessages(settings, since, settings.chatRoom, new SyncClient.Callback() {
            @Override
            public void onSuccess(JSONObject json) {
                chatFetching = false;
                JSONArray arr = json.optJSONArray("messages");
                List<Models.ChatMessage> incoming = Models.messagesFromJsonArray(arr);
                int added = ChatMerge.countNew(messages, incoming);
                if (added > 0 || manual) {
                    messages = ChatMerge.merge(messages, incoming);
                    AppStore.saveChatCache(MainActivity.this, messages);
                    renderMessages(added > 0);
                }
                if (chatStatusLine != null) {
                    chatStatusLine.setText("[OK] tersinkron " + TermTheme.formatTimeSec(System.currentTimeMillis()));
                    chatStatusLine.setTextColor(TermTheme.ANSI_GREEN);
                }
            }

            @Override
            public void onError(String message) {
                chatFetching = false;
                if (chatStatusLine != null) {
                    chatStatusLine.setText("[ERR] " + message);
                    chatStatusLine.setTextColor(TermTheme.ANSI_RED);
                }
            }
        });
    }

    private void sendChatMessage() {
        if (chatSending) {
            return;
        }
        if (!settings.isServerConfigured()) {
            toast("Konfigurasi server & login di tab ~/sync terlebih dulu.");
            return;
        }
        String text = chatInput.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        chatSending = true;
        chatSendBtn.setEnabled(false);
        chatSendBtn.setText("...");
        String sender = effectiveSender();
        String role = settings.authMode.equals("account") ? "client" : "operator";
        SyncClient.postMessage(settings, sender, role, chatKind, text, settings.chatRoom,
                new SyncClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject json) {
                        chatSending = false;
                        chatSendBtn.setEnabled(true);
                        chatSendBtn.setText("SEND");
                        chatInput.setText("");
                        Models.ChatMessage m = Models.ChatMessage.fromJson(json.optJSONObject("message"));
                        if (m != null) {
                            List<Models.ChatMessage> one = new ArrayList<>();
                            one.add(m);
                            messages = ChatMerge.merge(messages, one);
                            AppStore.saveChatCache(MainActivity.this, messages);
                            renderMessages(true);
                        } else {
                            fetchMessages(true);
                        }
                    }

                    @Override
                    public void onError(String message) {
                        chatSending = false;
                        chatSendBtn.setEnabled(true);
                        chatSendBtn.setText("SEND");
                        toast("Gagal kirim: " + message);
                    }
                });
    }

    // ------------------------------------------------------------------
    // TAB 3: ~/sys (Memory + Storage + Per-slot Token quota diagnostics)
    // ------------------------------------------------------------------

    private void buildSysTab() {
        ScrollView sv = new ScrollView(this);
        sysContainer = new LinearLayout(this);
        sysContainer.setOrientation(LinearLayout.VERTICAL);
        int p = TermTheme.dp(this, 14);
        sysContainer.setPadding(p, p, p, p);
        sv.addView(sysContainer);
        contentContainer.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        renderSysContent();
    }

    private void renderSysContent() {
        if (sysContainer == null) {
            return;
        }
        sysContainer.removeAllViews();
        sysContainer.addView(TermWidgets.promptLine(this, "~/sys", "htop --slots --quota"));
        sysContainer.addView(TermWidgets.spacerH(this, 10));

        // Memory card
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) {
            am.getMemoryInfo(mi);
        }
        long totalRam = mi.totalMem;
        long availRam = mi.availMem;
        long usedRam = Math.max(0L, totalRam - availRam);
        double ramPct = totalRam > 0 ? (usedRam * 100.0 / totalRam) : 0.0;

        Debug.MemoryInfo procMem = new Debug.MemoryInfo();
        Debug.getMemoryInfo(procMem);
        long pssBytes = procMem.getTotalPss() * 1024L;
        Runtime rt = Runtime.getRuntime();
        long heapUsed = rt.totalMemory() - rt.freeMemory();
        long heapMax = rt.maxMemory();

        StatFs stat = new StatFs(getFilesDir().getAbsolutePath());
        long freeDisk = stat.getAvailableBytes();

        LinearLayout memCard = TermWidgets.card(this);
        memCard.addView(TermTheme.mono(this, "DEVICE MEMORY", 11f, TermTheme.ANSI_CYAN, true));
        memCard.addView(TermWidgets.spacerH(this, 6));
        memCard.addView(TermTheme.mono(this,
                String.format(Locale.US, "RAM  %s %.0f%%", TermTheme.asciiBar(ramPct, 14), ramPct),
                12f, ramPct > 85 ? TermTheme.ANSI_RED : TermTheme.ANSI_GREEN, true));
        memCard.addView(TermTheme.mono(this,
                "used: " + TermTheme.formatBytes(usedRam) + " / " + TermTheme.formatBytes(totalRam)
                        + (mi.lowMemory ? " [LOW]" : ""),
                11f, TermTheme.TEXT_SECONDARY, false));
        memCard.addView(TermTheme.mono(this,
                "free: " + TermTheme.formatBytes(availRam), 11f, TermTheme.TEXT_MUTED, false));
        memCard.addView(TermWidgets.spacerH(this, 6));
        memCard.addView(TermTheme.mono(this,
                "hub_pss: " + TermTheme.formatBytes(pssBytes)
                        + "   heap: " + TermTheme.formatBytes(heapUsed)
                        + "/" + TermTheme.formatBytes(heapMax),
                10.5f, TermTheme.TEXT_SECONDARY, false));
        memCard.addView(TermTheme.mono(this,
                "storage_free: " + TermTheme.formatBytes(freeDisk),
                10.5f, TermTheme.TEXT_MUTED, false));
        sysContainer.addView(memCard);
        sysContainer.addView(TermWidgets.spacerH(this, 12));

        // Slot quota card
        LinearLayout slotCard = TermWidgets.card(this);
        slotCard.addView(TermTheme.mono(this, "ISOLATED SLOT QUOTAS", 11f, TermTheme.ANSI_YELLOW, true));
        slotCard.addView(TermWidgets.spacerH(this, 6));
        if (accounts.isEmpty()) {
            slotCard.addView(TermTheme.mono(this, "(belum ada slot terdaftar)",
                    11f, TermTheme.TEXT_MUTED, false));
        } else {
            for (Models.Account a : accounts) {
                if (a.slot < 1) continue;
                Models.SlotStatus st = AppStore.loadSlotStatus(this, a.slot);
                String line = String.format(Locale.US, "S%02d %-14s [%s]",
                        a.slot,
                        a.name.length() > 14 ? a.name.substring(0, 14) : a.name,
                        "in".equals(st.loginState) ? "ONLINE" : ("out".equals(st.loginState) ? "OUT" : "IDLE"));
                slotCard.addView(TermTheme.mono(this, line, 11f,
                        "in".equals(st.loginState) ? TermTheme.ANSI_GREEN : TermTheme.TEXT_SECONDARY, true));
                if (!st.tokenPct.isEmpty() || !st.tokenPlan.isEmpty()) {
                    double pct = TokenTextParser.parsePctNumber(st.tokenPct);
                    String q = "    plan=" + (st.tokenPlan.isEmpty() ? "?" : st.tokenPlan)
                            + (pct >= 0 ? " " + TermTheme.asciiBar(pct, 8) + " " + st.tokenPct + "%" : "");
                    if (!st.tokenReset.isEmpty()) {
                        q += " reset:" + st.tokenReset;
                    }
                    slotCard.addView(TermTheme.mono(this, q, 10f, TermTheme.ANSI_YELLOW, false));
                } else {
                    slotCard.addView(TermTheme.mono(this,
                            "    token: belum discan (tekan TOK di sesi)", 10f, TermTheme.TEXT_MUTED, false));
                }
                slotCard.addView(TermWidgets.spacerH(this, 6));
            }
        }
        sysContainer.addView(slotCard);
    }

    // ------------------------------------------------------------------
    // TAB 4: ~/sync (Public multi-client auth + sync + PIN/biometric lock)
    // ------------------------------------------------------------------

    private void buildSyncTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int p = TermTheme.dp(this, 14);
        wrap.setPadding(p, p, p, p);

        wrap.addView(TermWidgets.promptLine(this, "~/sync", "muse-cloud --status"));
        wrap.addView(TermWidgets.spacerH(this, 10));

        // Server connection card
        LinearLayout cloudCard = TermWidgets.card(this);
        cloudCard.addView(TermTheme.mono(this, "ONLINE MULTI-CLIENT SERVER", 11f, TermTheme.ANSI_CYAN, true));
        cloudCard.addView(TermWidgets.spacerH(this, 4));
        cloudCard.addView(TermTheme.mono(this,
                "Daftar/login akun client Anda. Data daftar akun pribadi terisolasi per user, "
                        + "room chat dibagi antar semua client.",
                10.5f, TermTheme.TEXT_MUTED, false));
        cloudCard.addView(TermWidgets.spacerH(this, 8));

        final EditText urlEt = TermWidgets.input(this, "https://muse-akun-sync.onrender.com", false);
        urlEt.setText(settings.serverUrl);
        cloudCard.addView(urlEt);
        cloudCard.addView(TermWidgets.spacerH(this, 8));

        LinearLayout pingRow = new LinearLayout(this);
        pingRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView pingBtn = TermWidgets.button(this, "$ ping /health",
                TermTheme.ANSI_CYAN, Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
        pingBtn.setOnClickListener(v -> {
            String u = SyncClient.normalizeBaseUrl(urlEt.getText().toString());
            settings.serverUrl = u;
            AppStore.saveSettings(this, settings);
            logSync("[...] ping " + u + "/health");
            SyncClient.health(u, new SyncClient.Callback() {
                @Override public void onSuccess(JSONObject json) {
                    logSync("[OK] service=" + json.optString("service")
                            + " v" + json.optString("version")
                            + " storage=" + json.optString("storage"));
                }
                @Override public void onError(String message) {
                    logSync("[ERR] " + message);
                }
            });
        });
        pingRow.addView(pingBtn);
        cloudCard.addView(pingRow);
        cloudCard.addView(TermWidgets.spacerH(this, 10));

        if (settings.isServerConfigured()) {
            String who = settings.clientUsername.isEmpty()
                    ? "legacy-token" : ("@" + settings.clientUsername + " (" + settings.clientName + ")");
            cloudCard.addView(TermWidgets.chip(this, "CONNECTED: " + who,
                    TermTheme.ANSI_GREEN, Color.parseColor("#112A16"), TermTheme.ANSI_GREEN));
            cloudCard.addView(TermWidgets.spacerH(this, 10));

            LinearLayout syncBtns = new LinearLayout(this);
            syncBtns.setOrientation(LinearLayout.HORIZONTAL);
            TextView pullBtn = TermWidgets.button(this, "$ pull",
                    TermTheme.TEXT_PRIMARY, TermTheme.BG_ELEVATED, TermTheme.BORDER);
            pullBtn.setOnClickListener(v -> pullAccounts());
            syncBtns.addView(pullBtn, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            syncBtns.addView(TermWidgets.spacerW(this, 6));

            TextView pushBtn = TermWidgets.button(this, "$ push",
                    TermTheme.BG_WINDOW, TermTheme.ANSI_GREEN, TermTheme.ANSI_GREEN);
            pushBtn.setOnClickListener(v -> pushAccounts());
            syncBtns.addView(pushBtn, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            syncBtns.addView(TermWidgets.spacerW(this, 6));

            TextView outBtn = TermWidgets.button(this, "logout",
                    TermTheme.ANSI_RED, Color.parseColor("#2E1414"), TermTheme.ANSI_RED);
            outBtn.setOnClickListener(v -> logoutCloud());
            syncBtns.addView(outBtn);
            cloudCard.addView(syncBtns);
        } else {
            // Register / Login form
            cloudCard.addView(TermTheme.mono(this, "LOGIN / DAFTAR AKUN CLIENT", 11f, TermTheme.ANSI_GREEN, true));
            cloudCard.addView(TermWidgets.spacerH(this, 6));
            final EditText userEt = TermWidgets.input(this, "username (min 3 huruf/angka)", false);
            cloudCard.addView(userEt);
            cloudCard.addView(TermWidgets.spacerH(this, 6));
            final EditText passEt = TermWidgets.input(this, "password (min 8 karakter)", true);
            cloudCard.addView(passEt);
            cloudCard.addView(TermWidgets.spacerH(this, 6));
            final EditText dispEt = TermWidgets.input(this, "display name (untuk daftar)", false);
            cloudCard.addView(dispEt);
            cloudCard.addView(TermWidgets.spacerH(this, 8));

            LinearLayout authBtns = new LinearLayout(this);
            authBtns.setOrientation(LinearLayout.HORIZONTAL);
            TextView loginBtn = TermWidgets.button(this, "$ login",
                    TermTheme.BG_WINDOW, TermTheme.ANSI_GREEN, TermTheme.ANSI_GREEN);
            loginBtn.setOnClickListener(v -> {
                String u = SyncClient.normalizeBaseUrl(urlEt.getText().toString());
                String usr = userEt.getText().toString().trim();
                String pwd = passEt.getText().toString();
                settings.serverUrl = u;
                AppStore.saveSettings(this, settings);
                logSync("[...] login sebagai " + usr + "…");
                SyncClient.login(u, usr, pwd, new AuthCallback(u));
            });
            authBtns.addView(loginBtn, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            authBtns.addView(TermWidgets.spacerW(this, 8));

            TextView regBtn = TermWidgets.button(this, "$ register",
                    TermTheme.ANSI_CYAN, Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
            regBtn.setOnClickListener(v -> {
                String u = SyncClient.normalizeBaseUrl(urlEt.getText().toString());
                String usr = userEt.getText().toString().trim();
                String pwd = passEt.getText().toString();
                String disp = dispEt.getText().toString().trim();
                settings.serverUrl = u;
                AppStore.saveSettings(this, settings);
                logSync("[...] mendaftarkan " + usr + "…");
                SyncClient.register(u, usr, pwd, disp, new AuthCallback(u));
            });
            authBtns.addView(regBtn, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cloudCard.addView(authBtns);
            cloudCard.addView(TermWidgets.spacerH(this, 10));

            // Legacy v2.0 bearer token fallback
            cloudCard.addView(TermTheme.mono(this, "atau pakai Token Bearer v2.0:", 10.5f, TermTheme.TEXT_MUTED, false));
            cloudCard.addView(TermWidgets.spacerH(this, 4));
            final EditText tokEt = TermWidgets.input(this, "ACCESS_TOKEN", true);
            cloudCard.addView(tokEt);
            cloudCard.addView(TermWidgets.spacerH(this, 6));
            TextView useTok = TermWidgets.button(this, "Pakai Token Legacy",
                    TermTheme.TEXT_PRIMARY, TermTheme.BG_ELEVATED, TermTheme.BORDER);
            useTok.setOnClickListener(v -> {
                String u = SyncClient.normalizeBaseUrl(urlEt.getText().toString());
                String t = tokEt.getText().toString().trim();
                if (u.isEmpty() || t.isEmpty()) {
                    toast("Isi URL server dan token terlebih dulu.");
                    return;
                }
                settings.serverUrl = u;
                settings.accessToken = t;
                settings.authMode = "legacy";
                settings.clientUsername = "";
                AppStore.saveSettings(this, settings);
                showTab(TAB_SYNC);
            });
            cloudCard.addView(useTok);
        }

        cloudCard.addView(TermWidgets.spacerH(this, 10));
        syncLogView = TermTheme.mono(this,
                settings.lastSyncAt > 0
                        ? "last_sync: " + TermTheme.formatDate(settings.lastSyncAt)
                                + " " + TermTheme.formatTimeSec(settings.lastSyncAt)
                        : "log: siap",
                10.5f, TermTheme.TEXT_MUTED, false);
        cloudCard.addView(syncLogView);
        wrap.addView(cloudCard);
        wrap.addView(TermWidgets.spacerH(this, 14));

        // Lock / Security card
        LinearLayout lockCard = TermWidgets.card(this);
        lockCard.addView(TermTheme.mono(this, "VAULT LOCK (PIN & BIOMETRIK)", 11f, TermTheme.ANSI_YELLOW, true));
        lockCard.addView(TermWidgets.spacerH(this, 4));
        lockCard.addView(TermTheme.mono(this,
                "status: " + (settings.isPinEnabled()
                        ? ("AKTIF" + (settings.biometricEnabled ? " + biometrik" : ""))
                        : "nonaktif"),
                11.5f, settings.isPinEnabled() ? TermTheme.ANSI_GREEN : TermTheme.TEXT_MUTED, true));
        lockCard.addView(TermWidgets.spacerH(this, 8));

        LinearLayout lockBtns = new LinearLayout(this);
        lockBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView pinBtn = TermWidgets.button(this,
                settings.isPinEnabled() ? "Ubah PIN" : "Aktifkan PIN",
                TermTheme.ANSI_YELLOW, Color.parseColor("#2A2410"), TermTheme.ANSI_YELLOW);
        pinBtn.setOnClickListener(v -> showSetPinDialog());
        lockBtns.addView(pinBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (settings.isPinEnabled()) {
            lockBtns.addView(TermWidgets.spacerW(this, 6));
            TextView bioBtn = TermWidgets.button(this,
                    settings.biometricEnabled ? "Bio: ON" : "Bio: OFF",
                    TermTheme.ANSI_CYAN, Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
            bioBtn.setOnClickListener(v -> {
                settings.biometricEnabled = !settings.biometricEnabled;
                AppStore.saveSettings(this, settings);
                showTab(TAB_SYNC);
            });
            lockBtns.addView(bioBtn);
            lockBtns.addView(TermWidgets.spacerW(this, 6));
            TextView offBtn = TermWidgets.button(this, "Matikan",
                    TermTheme.ANSI_RED, Color.parseColor("#2E1414"), TermTheme.ANSI_RED);
            offBtn.setOnClickListener(v -> {
                settings.pinSaltHex = "";
                settings.pinHashHex = "";
                settings.biometricEnabled = false;
                AppStore.saveSettings(this, settings);
                showTab(TAB_SYNC);
            });
            lockBtns.addView(offBtn);
        }
        lockCard.addView(lockBtns);

        if (settings.isPinEnabled()) {
            lockCard.addView(TermWidgets.spacerH(this, 8));
            TextView lockNowBtn = TermWidgets.button(this, "$ lock_now",
                    TermTheme.TEXT_PRIMARY, TermTheme.BG_ELEVATED, TermTheme.BORDER);
            lockNowBtn.setOnClickListener(v -> lockNow());
            lockCard.addView(lockNowBtn);
        }
        wrap.addView(lockCard);
        wrap.addView(TermWidgets.spacerH(this, 10));

        wrap.addView(TermTheme.mono(this,
                "Catatan keamanan: password & cookie Muse AI TIDAK pernah dikirim ke server. "
                        + "Sesi tersimpan lokal terisolasi di proses Android masing-masing slot.",
                10f, TermTheme.TEXT_MUTED, false));

        sv.addView(wrap);
        contentContainer.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private class AuthCallback implements SyncClient.Callback {
        private final String baseUrl;

        AuthCallback(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        @Override
        public void onSuccess(JSONObject json) {
            String token = json.optString("token", "").trim();
            JSONObject user = json.optJSONObject("user");
            if (token.isEmpty()) {
                logSync("[ERR] Server tidak mengembalikan token sesi.");
                return;
            }
            settings.serverUrl = baseUrl;
            settings.accessToken = token;
            settings.authMode = "account";
            if (user != null) {
                settings.clientUsername = user.optString("username", "");
                String disp = user.optString("displayName", "");
                if (!disp.isEmpty()) {
                    settings.clientName = disp;
                    settings.activeSender = disp;
                } else if (!settings.clientUsername.isEmpty()) {
                    settings.clientName = settings.clientUsername;
                    settings.activeSender = settings.clientUsername;
                }
            }
            AppStore.saveSettings(MainActivity.this, settings);
            toast("Terhubung sebagai @" + settings.clientUsername);
            showTab(TAB_SYNC);
        }

        @Override
        public void onError(String message) {
            logSync("[ERR] " + message);
        }
    }

    private void pullAccounts() {
        logSync("[...] menarik daftar akun dari cloud…");
        SyncClient.getAccounts(settings, new SyncClient.Callback() {
            @Override
            public void onSuccess(JSONObject json) {
                List<Models.Account> remote = Models.accountsFromJsonArray(json.optJSONArray("accounts"));
                // Preserve local slot & color assignments matched by account id
                for (Models.Account r : remote) {
                    for (Models.Account l : accounts) {
                        if (r.id.equals(l.id)) {
                            r.slot = l.slot;
                            r.colorHex = l.colorHex;
                            break;
                        }
                    }
                }
                accounts = remote;
                for (Models.Account r : accounts) {
                    if (r.slot == 0) {
                        r.slot = AppStore.nextFreeSlot(accounts);
                    }
                }
                AppStore.saveAccounts(MainActivity.this, accounts);
                settings.lastSyncAt = System.currentTimeMillis();
                AppStore.saveSettings(MainActivity.this, settings);
                logSync("[OK] pull selesai (" + accounts.size() + " akun)");
            }

            @Override
            public void onError(String message) {
                logSync("[ERR] " + message);
            }
        });
    }

    private void pushAccounts() {
        logSync("[...] mengunggah " + accounts.size() + " akun ke cloud…");
        SyncClient.putAccounts(settings, accounts, new SyncClient.Callback() {
            @Override
            public void onSuccess(JSONObject json) {
                settings.lastSyncAt = System.currentTimeMillis();
                AppStore.saveSettings(MainActivity.this, settings);
                logSync("[OK] push selesai (" + json.optInt("count", accounts.size()) + " akun)");
            }

            @Override
            public void onError(String message) {
                logSync("[ERR] " + message);
            }
        });
    }

    private void logoutCloud() {
        final Models.Settings prev = settings;
        if ("account".equals(prev.authMode) && prev.isServerConfigured()) {
            SyncClient.logout(prev, new SyncClient.Callback() {
                @Override public void onSuccess(JSONObject json) {}
                @Override public void onError(String message) {}
            });
        }
        settings.accessToken = "";
        settings.clientUsername = "";
        AppStore.saveSettings(this, settings);
        messages = new ArrayList<>();
        AppStore.saveChatCache(this, messages);
        showTab(TAB_SYNC);
    }

    private void showSetPinDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p = TermTheme.dp(this, 16);
        form.setPadding(p, p, p, TermTheme.dp(this, 8));
        EditText pin1 = TermWidgets.input(this, "PIN baru (4-8 digit)", true);
        pin1.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        EditText pin2 = TermWidgets.input(this, "Ulangi PIN", true);
        pin2.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        form.addView(pin1);
        form.addView(TermWidgets.spacerH(this, 8));
        form.addView(pin2);

        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("$ passwd --vault-pin")
                .setView(form)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", null)
                .create();
        d.setOnShowListener(dlg -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = pin1.getText().toString().trim();
            String b = pin2.getText().toString().trim();
            if (!PinLock.isValidPinFormat(a)) {
                toast("PIN harus 4-8 digit angka.");
                return;
            }
            if (!a.equals(b)) {
                toast("PIN konfirmasi tidak sama.");
                return;
            }
            PinLock.HashPair hp = PinLock.create(a);
            settings.pinSaltHex = hp.saltHex;
            settings.pinHashHex = hp.hashHex;
            AppStore.saveSettings(this, settings);
            MuseTermApp.markUnlocked();
            d.dismiss();
            showTab(TAB_SYNC);
            toast("PIN aktif.");
        }));
        d.show();
    }

    private void lockNow() {
        MuseTermApp.markLocked();
        startActivity(new Intent(this, LockActivity.class));
    }

    private void logSync(String msg) {
        if (syncLogView != null) {
            syncLogView.setText(msg);
            syncLogView.setTextColor(msg.startsWith("[OK]") ? TermTheme.ANSI_GREEN
                    : (msg.startsWith("[ERR]") ? TermTheme.ANSI_RED : TermTheme.ANSI_YELLOW));
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
