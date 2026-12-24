/* LauncherActivity - the app's front screen: the game, its settings, the driver and mods, then Play.
 *
 * Everything is built in code (no resources, no support libraries: tools/android/build_apk.py compiles this with javac
 * and d8 against android.jar). Settings are the runtime's own files in the app's external files folder:
 * config/graphics.ini (runtime/gfx_options.c) and config/controls.ini (runtime/android/nnpad_android.c); a value is
 * changed on its line and every comment stays. Play starts GameActivity (android.app.NativeActivity running libsmo.so).
 * Game files are the player's own: unpacked from their NSP / XCI with their prod.keys (GameImporter.java), or copied
 * from a folder they choose (the layout tools/android/push_data.py makes).
 * Android port (2026-11-02). */
package com.mobileodyssey.game;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.ImageView;
import org.json.JSONArray;
import org.json.JSONObject;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class LauncherActivity extends Activity {
    static final int BG = 0xFF141016, CARD = 0xFF1E1820, CARD2 = 0xFF2E2633, TEXT = 0xFFF5E9EC, DIM = 0xFFC4B4BC,
                     ACCENT = 0xFFFFB4AC, ACCENT2 = 0xFF9CD9C3, OK = 0xFF8FD9A8, WARN = 0xFFFFCF8A;
    /* skoped fork, Material 3 Expressive tones: a warm coral primary on deep plum, mint and gold accents, tonal surfaces. */
    static final int SURF2 = 0xFF241C28, SURF3 = 0xFF352A37, ON_ACCENT = 0xFF4E1215, PRIMARY_CONT = 0xFF8F2429,
                     ON_PC = 0xFFFFDAD7, SEC_CONT = 0xFF5C4322, ON_SEC = 0xFFFFE2BD, DARK = 0xFF1B1216;
    static final int REQ_GAME = 1, REQ_DRIVER = 2, REQ_MOD = 3, REQ_KEYS = 4, REQ_PACKAGE = 5, REQ_SAVE_OUT = 6, REQ_SAVE_IN = 7, REQ_LOGS = 8, REQ_BENCH = 9, REQ_MOD_FOLDER = 10;
    static final int DIS_BG = 0xFF3A2F38, DIS_TXT = 0xFFE8DEE2;
    volatile boolean gbTried, gbOffline, drvTried, drvOffline;
    /* GameBanana list state: the active search ("" = newest mods), the last loaded page, if more pages exist,
     * if a request runs, and a counter so an older answer is dropped when a newer request replaced it. */
    volatile String gbQuery = "";
    volatile int gbPage = 1, gbGen;
    volatile boolean gbMore, gbLoading;
    final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
    java.util.Map<String, byte[]> keys;                  /* the parsed prod.keys while an NSP / XCI import runs (the file stays in keysFile()) */
    static final String[] TABS = {"Game", "Graphics", "Controls", "Advanced", "Mods", "Drivers"};

    File root, config;
    LinearLayout content;
    ScrollView scroll;                                   /* the page; its position is kept when the same page is drawn again */
    List<TextView> tabViews = new ArrayList<>();
    int tab = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = getExternalFilesDir(null);
        config = new File(root, "config");
        config.mkdirs();
        {   /* 0.2.8: "30 fps, full speed" (frame_rate = 30) is gone; the same is the FPS limit at 30 with Steady game speed on */
            Ini g0 = new Ini(new File(config, "graphics.ini"));
            if ("30".equals(g0.get("frame_rate", "60").trim())) {
                if (parse(g0.get("fps_cap", "60"), 60f) >= 60f) g0.set("fps_cap", "30");
                g0.set("steady_speed", "on");
                g0.remove("frame_rate");
            }
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        migrateExpressiveDefaults();

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(22), dp(22), dp(22), dp(6));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Odyssey", 36, TEXT, 900);
        title.setLetterSpacing(-0.03f);
        titles.addView(title);
        titles.addView(text("Super Mario Odyssey on Android", 13, DIM, 500));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView ver = text("beta " + appVersion(), 13, ON_SEC, 800);
        ver.setPadding(dp(14), dp(7), dp(14), dp(7));
        ver.setBackground(round(SEC_CONT, 18));
        head.addView(ver);
        page.addView(head);

        /* skoped fork: all six tabs share the width of the screen and their text shrinks a little when the font is
         * large, so no tab (for example "Advanced") is clipped at the right edge on a narrow phone. */
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(12), dp(8), dp(12), dp(10));
        for (int i = 0; i < TABS.length; i++) {
            final int t = i;
            TextView tv = text(TABS[i], 13, DIM, 700);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setPadding(dp(2), dp(11), dp(2), dp(11));
            tv.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP);
            tv.setOnClickListener(v -> show(t));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
            tlp.setMargins(i == 0 ? 0 : dp(4), 0, 0, 0);
            tv.setLayoutParams(tlp);
            tabs.addView(tv);
            tabViews.add(tv);
        }
        page.addView(tabs);

        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll = sv;
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(32));
        sv.addView(content);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        page.setOnApplyWindowInsetsListener((v, in) -> {      /* Android 15 draws apps under the system bars: keep clear of them */
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in;
        });
        setContentView(page);
        show(b != null ? b.getInt("tab", 0) : 0);         /* back from the landscape layout editor: the page the player was on */
        restartIfAsked();
    }

    /* 0.2.3, "Restart the game" in the in-game menu: GameActivity ends its process and sends EXTRA_RESTART here; the game is
     * started again once that process is gone (a new GameActivity must not land in the process that is ending). */
    static final String EXTRA_RESTART = "com.mobileodyssey.game.RESTART";
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); restartIfAsked(); }
    void restartIfAsked() {
        Intent i = getIntent();
        if (i == null || !i.getBooleanExtra(EXTRA_RESTART, false)) return;
        i.removeExtra(EXTRA_RESTART);
        long t0 = android.os.SystemClock.uptimeMillis();
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.post(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                if (gameProcessAlive() && android.os.SystemClock.uptimeMillis() - t0 < 8000) { h.postDelayed(this, 100); return; }
                startGame();
            }
        });
    }
    boolean gameProcessAlive() {
        android.app.ActivityManager am = getSystemService(android.app.ActivityManager.class);
        List<android.app.ActivityManager.RunningAppProcessInfo> ps = am != null ? am.getRunningAppProcesses() : null;
        if (ps != null) for (android.app.ActivityManager.RunningAppProcessInfo p : ps) if (p.processName.endsWith(":game")) return true;
        return false;
    }

    @Override protected void onDestroy() { pool.shutdownNow(); super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("tab", tab); }
    @Override protected void onResume() { super.onResume(); benchFinish(); driverTrialCheck(); if (content != null) show(tab); }

    /* skoped fork, one-time migration: Android used to default CPU boost to "on" (Always), the warmest setting. That made
     * the phone hot and then Android slowed the whole phone down (upstream issue 23). An existing graphics.ini that still
     * has the old default is moved to "auto" once; a later choice of "Always" by the player is kept. */
    void migrateExpressiveDefaults() {
        File marker = new File(config, ".m3_defaults");
        if (marker.exists()) return;
        File gi = new File(config, "graphics.ini");
        if (!gi.exists()) return;                    /* 0.6.4: the runtime writes graphics.ini on the first game start: migrate on the next launcher start */
        Ini g = new Ini(gi);
        if ("on".equalsIgnoreCase(g.get("boost", null))) g.set("boost", "auto");
        try (OutputStream o = new FileOutputStream(marker)) { o.write("1\n".getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) { }
    }

    void show(int t) {
        final int keep = t == tab && scroll != null ? scroll.getScrollY() : 0;      /* a setting changed: stay where the user was */
        final boolean changed = t != tab;
        tab = t;
        for (int i = 0; i < tabViews.size(); i++) {
            TextView tv = tabViews.get(i);
            boolean on = i == t;
            tv.setTextColor(on ? ON_ACCENT : DIM);
            tv.setBackground(on ? round(ACCENT, 22) : round(CARD, 22));
        }
        content.removeAllViews();
        switch (t) {
            case 0: gamePage(); break;
            case 1: graphicsPage(); break;
            case 2: controlsPage(); break;
            case 3: advancedPage(); break;
            case 4: modsPage(); break;
            default: driversPage(); break;
        }
        content.setFocusableInTouchMode(true);
        content.requestFocus();                         /* the search box must not pop up the keyboard by itself */
        if (changed && content != null) {                    /* M3 Expressive motion: the page rises and fades in */
            content.setAlpha(0f);
            content.setTranslationY(dp(18));
            content.animate().alpha(1f).translationY(0f).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
        }
        if (keep > 0 && scroll != null) scroll.post(() -> scroll.scrollTo(0, keep));
    }

    /* ------------------------------------------------------------ pages */
    View chip(String label, String value, int col) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(11));
        c.setBackground(round(0x33FFFFFF, 20));
        c.addView(text(label, 11, DIM, 600));
        c.addView(text(value, 14, col, 700));
        return c;
    }
    LinearLayout.LayoutParams chipLp(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (left) lp.setMargins(0, 0, dp(5), 0); else lp.setMargins(dp(5), 0, 0, 0);
        return lp;
    }
    View stepHeader(String num, String title, String state, int col) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(8));
        TextView n = text(num, 16, ON_ACCENT, 900);
        GradientDrawable g = new GradientDrawable();
        g.setColor(ACCENT);
        g.setShape(GradientDrawable.OVAL);
        n.setBackground(g);
        n.setGravity(Gravity.CENTER);
        r.addView(n, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView t = text(title, 17, TEXT, 800);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
        tlp.setMargins(dp(12), 0, dp(8), 0);
        r.addView(t, tlp);
        TextView st = text(state, 12, col, 800);
        st.setPadding(dp(10), dp(5), dp(10), dp(5));
        st.setBackground(round(SURF3, 14));
        r.addView(st);
        return r;
    }

    void gamePage() {
        boolean have = gameInstalled();
        Ini g = new Ini(new File(config, "graphics.ini"));
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(22), dp(22), dp(22), dp(22));
        GradientDrawable hg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF3E2431, 0xFF231B2B});
        hg.setCornerRadius(dp(32));
        hero.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.setMargins(0, dp(6), 0, dp(14));
        hero.setLayoutParams(hlp);
        hero.addView(text("Super Mario Odyssey", 27, TEXT, 900));
        hero.addView(text("Version 1.0.0 · recompiled for your phone", 13, DIM, 500));
        hero.addView(space(16));
        int cap = Math.round(parse(g.get("fps_cap", "60"), 60f));
        boolean st = "on".equalsIgnoreCase(g.get("steady_speed", "off")) || "on".equalsIgnoreCase(g.get("frame_generation", "off"));
        String capTxt = cap >= 60 || cap <= 0 ? "60 fps" : cap + " fps" + (st ? "" : " · slow motion");
        String rsv = g.get("resolution_scale", "1.00");
        String resTxt = "auto".equalsIgnoreCase(rsv) ? ("handheld".equalsIgnoreCase(g.get("console_mode", "docked")) ? "1280×720" : "1920×1080") : Math.round(parse(rsv, 1f) * 100) + "%";
        String boost = g.get("boost", "auto");
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(chip("Game files", have ? "Installed" : "Missing", have ? OK : WARN), chipLp(true));
        row1.addView(chip("Graphics driver", driverStatus(), ACCENT2), chipLp(false));
        hero.addView(row1);
        hero.addView(space(8));
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(chip("FPS limit", capTxt, cap > 0 && cap < 60 && !st ? WARN : TEXT), chipLp(true));
        row2.addView(chip("CPU boost", "auto".equalsIgnoreCase(boost) ? "Auto" : "on".equalsIgnoreCase(boost) ? "Always" : "Off", "off".equalsIgnoreCase(boost) ? OK : ACCENT2), chipLp(false));
        hero.addView(row2);
        hero.addView(space(18));
        Button play = button(have ? "▶  Play" : "Import game files first", have ? ACCENT : SURF3);
        play.setTextSize(19);
        play.setTypeface(Typeface.create("sans-serif", 800));
        play.setEnabled(have);
        play.setOnClickListener(v -> { if (!archOk()) return; String bad = guardDriver(); if (bad != null) toast("Custom driver turned off: " + bad); vulkanOk(this::startGame); });
        hero.addView(play, new LinearLayout.LayoutParams(-1, dp(68)));
        TextView hint = text(have ? "Resolution " + resTxt + " · More options in the Graphics tab" : "Add your own game files below to start.", 12, DIM, 500);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, 0);
        hero.addView(hint);
        content.addView(hero);

        LinearLayout imp = card();
        imp.addView(header("Your game files"));
        imp.addView(text("Use your own copy of the game: the prod.keys dumped from your own console, then an NSP or XCI of "
                + "version 1.0.0 (the base game, no update). The keys stay in this app's private storage (no other app can "
                + "read them) until you remove them; the game files are unpacked into this app's own folder. Nothing is sent "
                + "anywhere.", 13, DIM, 400));
        imp.addView(space(10));
        boolean haveKeys = keysFile().exists();
        imp.addView(stepHeader("1", "prod.keys", haveKeys ? "Imported" : "Needed", haveKeys ? OK : WARN));
        Button kb = button(haveKeys ? "Import prod.keys again…" : "Import prod.keys…", haveKeys ? SURF3 : ACCENT2);
        kb.setOnClickListener(v -> startActivityForResult(openAny(), REQ_KEYS));
        imp.addView(kb, new LinearLayout.LayoutParams(-1, dp(54)));
        if (haveKeys) {
            imp.addView(space(6));
            Button rk = button("Remove the keys", SURF3);
            rk.setOnClickListener(v -> confirm("Remove the prod.keys from this app?", "Remove", () -> { keysFile().delete(); toast("Keys removed"); show(0); }));
            imp.addView(rk, new LinearLayout.LayoutParams(-1, dp(54)));
        }
        imp.addView(space(16));
        imp.addView(stepHeader("2", "The game", have ? "Installed" : "Not installed", have ? OK : WARN));
        Button nsp = button("Import from NSP / XCI…", haveKeys ? ACCENT2 : SURF3);
        nsp.setOnClickListener(v -> {
            if (!keysFile().exists()) {
                new AlertDialog.Builder(this).setTitle("prod.keys first").setMessage("The game's files are encrypted: import the "
                        + "prod.keys dumped from your own console first (step 1).").setPositiveButton("OK", null).show();
                return;
            }
            startActivityForResult(openAny(), REQ_PACKAGE);
        });
        imp.addView(nsp, new LinearLayout.LayoutParams(-1, dp(54)));
        imp.addView(space(6));
        imp.addView(text("Or a folder the PC tools made (it holds romfs/ and dump/):", 12, DIM, 400));
        imp.addView(space(4));
        Button pick = button("Import from a folder…", SURF3);
        pick.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_GAME));
        imp.addView(pick, new LinearLayout.LayoutParams(-1, dp(54)));
        TextView path = text("Folder: " + root.getAbsolutePath(), 11, DIM, 400);
        path.setPadding(0, dp(10), 0, 0);
        imp.addView(path);
        content.addView(imp);

        LinearLayout sv = card();
        sv.addView(header("Save data"));
        File[] files = listFiles(saveDir());
        long last = 0;
        for (File f : files) last = Math.max(last, f.lastModified());
        sv.addView(statusLine("Your save", files.length == 0 ? "none yet" : files.length + " files · "
                + new java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(new java.util.Date(last)), files.length == 0 ? DIM : OK));
        sv.addView(text("Export makes a .zip of your save to keep or move to another phone. Import replaces the save "
                + "with one from a .zip (from this app, or the save folder of the game from elsewhere); the current save is "
                + "kept as a backup in userdata/.", 12, DIM, 400));
        sv.addView(space(10));
        Button ex = button("Export save…", ACCENT2);
        ex.setEnabled(files.length > 0);          /* text and pill change with the state (button(): dark text on mint, pale text on dark grey when off) */
        ex.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/zip");
            i.putExtra(Intent.EXTRA_TITLE, "odyssey-save-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(new java.util.Date()) + ".zip");
            startActivityForResult(i, REQ_SAVE_OUT);
        });
        sv.addView(ex, new LinearLayout.LayoutParams(-1, dp(54)));
        sv.addView(space(6));
        Button in = button("Import save…", SURF3);
        in.setOnClickListener(v -> {
            if (gameRunning()) { gameRunningDialog(); return; }
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/zip");
            startActivityForResult(i, REQ_SAVE_IN);
        });
        sv.addView(in, new LinearLayout.LayoutParams(-1, dp(54)));
        content.addView(sv);
    }

    void graphicsPage() {
        Ini g = new Ini(new File(config, "graphics.ini"));
        LinearLayout c = card();
        c.addView(header("Performance"));
        c.addView(toggle(g, "steady_speed", "Steady game speed", "on", "off", "off",
                "Keeps the game at its normal speed when your fps is below 60. Turn it on if you set the FPS limit below 60, "
                + "or the game plays in slow motion. Movement can look a little less smooth."));
        c.addView(slider(g, "fps_cap", "FPS limit", 20, 60, 5, 60, "", 1f,
                "60 = no limit. If you set it below 60, turn on Steady game speed, or the game plays in slow motion."));
        fpsWarn = text("\u26A0 Turn on Steady game speed: with the FPS limit below 60 the game plays in slow motion without it.", 12, WARN, true);
        fpsWarn.setPadding(0, dp(2), 0, dp(6));
        c.addView(fpsWarn);
        fpsWarnUpdate(g);
        c.addView(choice(g, "frame_generation", "Frame generation", new String[]{"off", "on", "auto"}, new String[]{"Off", "On", "Auto"}, "off",
                "Makes one extra frame after each real one from the camera's and the characters' motion, so 30 real frames a second show as 60. "
                + "Looks smoother but still answers like 30. While it is on the game runs at up to half your screen's refresh, at its normal speed. "
                + "Auto: on only while your phone cannot hold 60 but can keep up with it, off again when it cannot. Can also be switched in the in-game menu."));
        c.addView(choice(g, "frame_generation_quality", "Frame generation quality", new String[]{"high", "fast"}, new String[]{"High", "Fast"}, "high",
                "Fast: for slower GPUs. Made frames follow only the camera, so characters and moving objects look like 30 in them."));
        c.addView(choice(g, "boost", "CPU boost", new String[]{"auto", "on", "off"}, new String[]{"Auto", "Always", "Off"}, "auto",
                "Keeps the phone's CPU clocks up so heavy scenes hold the frame rate. Auto (the new default): only while frames are late, "
                + "and it pauses by itself when the phone gets warm. Always: the most fps, the warmest, the most battery. "
                + "Off: cooler and longer battery life, fewer fps in heavy scenes."));
        if (!"off".equalsIgnoreCase(g.get("boost", "auto"))) {      /* 0.4: the warning while boost is on (the page is built again at each choice) */
            TextView bw = text("⚠ CPU boost raises the frame rate, but your phone gets warmer and the battery drains faster while it is on. "
                    + "If it does not give you a noticeable boost on your phone, it might not be worth turning on.", 12, WARN, true);
            bw.setPadding(0, dp(2), 0, dp(6));
            c.addView(bw);
        }
        c.addView(choice(g, "shader_wait", "New shaders", new String[]{"hold", "skip"}, new String[]{"Wait", "Skip until ready"}, "hold",
                "Skip avoids a stutter the first time an effect appears; the effect is missing for a moment instead."));
        c.addView(choice(g, "diagnostics", "Diagnostics", new String[]{"off", "on"}, new String[]{"Off", "On"}, "off",
                "On: on Mali and PowerVR GPUs, about once a minute one frame is measured and small pictures of it go into the exported logs (a short hitch). Other GPUs: nothing."));
        content.addView(c);

        /* everything that decides the picture's size, together: the mode the game is told, then the scale of what it draws */
        boolean hh = "handheld".equalsIgnoreCase(g.get("console_mode", "docked"));
        int bw = hh ? 1280 : 1600, bh = hh ? 720 : 900;
        LinearLayout r = card();
        r.addView(header("Resolution"));
        r.addView(choice(g, "console_mode", "Console mode", new String[]{"docked", "handheld"}, new String[]{"Docked", "Handheld"}, "docked",
                "What the game is told it runs as; it picks its own picture size for each: docked " + "1600x900, handheld 1280x720."));
        r.addView(toggle(g, "widescreen", "Widescreen", "on", "off", "on", "The 3D view fills a wide phone screen in play and cutscenes instead of black bars at the sides. "
                + "The HUD and menus stay 16:9 in the middle, and the title screen keeps its bars. The picture is stretched from the game's size, so it is a little softer: a higher resolution makes up for it."));
        r.addView(choice(g, "resolution_scale", "Resolution", new String[]{"auto", "1.50", "2.00"},
                new String[]{"Native\n" + (hh ? "1280x720" : "1920x1080"), "1.5x\n" + size(bw, bh, 1.5f), "2x\n" + size(bw, bh, 2f)}, "1.00",
                "Native: as the console shows the game (docked 1080p, handheld 720p). 1.5x and 2x multiply the game's own size, "
                + "as an emulator's resolution multiplier, and shrink the picture to your screen: much smoother edges, more "
                + "GPU work (2x held 30 fps in the 30 fps mode on a Galaxy S24 Ultra)."));
        String rv = g.get("resolution_scale", "1.00");
        float cur = "auto".equalsIgnoreCase(rv) ? (hh ? 1f : 1.2f) : parse(rv, 1f);
        r.addView(slider(g, "resolution_scale", "Custom scale", 25, 200, 5, Math.round(cur * 100), "%", 0.01f,
                "Now " + size(bw, bh, cur) + ". Your own scale of the game's " + bw + "x" + bh + "; moving it replaces the choice above."));
        content.addView(r);

        LinearLayout q = card();
        q.addView(header("Quality"));
        q.addView(choice(g, "anti_aliasing", "Anti-aliasing", new String[]{"off", "fxaa"}, new String[]{"Off", "FXAA"}, "fxaa",
                "FXAA smooths jagged edges on the final picture. Cheap; the picture gets a little softer."));
        q.addView(choice(g, "upscaling", "Upscaler", new String[]{"bilinear", "bicubic", "fsr", "gsr"},
                new String[]{"Bilinear", "Bicubic", "AMD FSR 1", "Snapdragon GSR"}, "bilinear",
                "How the picture is enlarged to your screen when the resolution is lower than the screen's (a scale under 100%, "
                + "and a little even at 100% on most phones). All four work on any GPU. Bilinear: soft. Bicubic: a little sharper. "
                + "FSR 1 and GSR: sharp edges, so a lower scale looks closer to full; GSR is the cheaper of the two. "
                + "Bicubic, FSR and GSR replace FXAA where they enlarge."));
        q.addView(choice(g, "output_size", "Output size", new String[]{"auto", "full", "game"},
                new String[]{"Auto", "Full screen", "Game's size"}, "auto",
                "Game's size: the picture goes to the screen at the game's own size and your phone's display hardware enlarges it, "
                + "which saves GPU time and heat (most on Mali phones). The touch controls look a little softer. "
                + "Auto: Game's size on non-Snapdragon phones with the Bilinear upscaler, Full screen otherwise."));
        q.addView(choice(g, "pass_barriers", "Pass barriers", new String[]{"auto", "light", "full"},
                new String[]{"Auto", "Light", "Full"}, "auto",
                "How the GPU waits between the steps of drawing a frame. Light: each step waits only for what it uses, so the GPU "
                + "keeps busy (much faster on Mali phones). Full: each step waits for everything before it (the safest; try it if "
                + "the picture shows glitches). Auto: Light on Mali, Full on other GPUs. Takes effect when the game starts."));
        q.addView(slider(g, "sharpening", "Sharpening (Bilinear, Bicubic)", 0, 100, 5, 75, "%", 1f,
                "Contrast-adaptive: brings back fine detail (useful with FXAA or a high resolution scale) without hardening edges. 0 = off. "
                + "FSR and GSR use their own sharpening below instead."));
        q.addView(slider(g, "fsr_sharpness", "FSR sharpness", 0, 100, 5, 90, "%", 1f,
                "FSR 1's own sharpening (RCAS). 90% is AMD's default."));
        q.addView(slider(g, "gsr_sharpness", "GSR sharpness", 0, 100, 5, 50, "%", 1f,
                "GSR's edge sharpness. 50% is Qualcomm's default."));
        q.addView(choice(g, "anisotropic_filtering", "Anisotropic filtering", new String[]{"game", "2", "4", "8", "16"},
                new String[]{"Game", "2x", "4x", "8x", "16x"}, "game", "Sharper textures at an angle; costs a little GPU time."));
        content.addView(q);

        LinearLayout d = card();
        d.addView(header("Display"));
        d.addView(choice(g, "vsync", "Presentation", new String[]{"clock", "on", "mailbox", "off"},
                new String[]{"Clock", "VSync", "Mailbox", "Off"}, "mailbox", "Clock: lowest latency, paced at 60 Hz by the game itself."));
        d.addView(toggle(g, "fps_counter", "FPS counter", "on", "off", "on", "The frame rate in the top left corner."));
        d.addView(toggle(g, "fps_average", "Average FPS", "on", "off", "off", null));
        d.addView(toggle(g, "fps_low", "1% low", "on", "off", "off", "The frame rate of the slowest 1% of frames: how bad the stutters get."));
        d.addView(toggle(g, "frame_time", "Frame time", "on", "off", "off", "Milliseconds between frames. Average, 1% low and frame time are of the last 10 seconds or so."));
        d.addView(toggle(g, "overlay_gpu", "GPU time", "on", "off", "off", "How long the GPU works on each frame."));
        d.addView(toggle(g, "overlay_cpu", "CPU clock cap", "on", "off", "off", "How far the system lets the main CPU cores clock, in percent of their top speed. It drops when the phone limits itself for heat."));
        d.addView(toggle(g, "overlay_soc", "Chip temperature", "on", "off", "off", "The hottest CPU or GPU sensor, where the phone lets apps read it."));
        d.addView(toggle(g, "overlay_battery", "Battery", "on", "off", "off", "Battery temperature and charge, + while charging."));
        d.addView(toggle(g, "overlay_ram", "Memory", "on", "off", "off", "The game's memory and the phone's used and total memory."));
        d.addView(toggle(g, "overlay_thermal", "Throttle dot", "on", "off", "off", "Green, yellow or red: how much the phone is limiting itself for heat, from Android's heat state and its forecast."));
        d.addView(toggle(g, "overlay_graph", "Frame graph", "on", "off", "off", "The last 48 frames as bars: yellow when a frame was late, red when it took twice as long."));
        d.addView(toggle(g, "overlay_driver", "Graphics driver", "on", "off", "off", null));
        d.addView(slider(g, "fps_size", "Overlay size", 50, 200, 10, 100, "%", 1f, null));
        content.addView(d);
        content.addView(note("Changes apply the next time the game starts. CPU boost now pauses by itself when the phone gets warm."));
    }

    void controlsPage() {
        Ini c = new Ini(new File(config, "controls.ini"));
        LinearLayout t = card();
        t.addView(header("Touch controls"));
        t.addView(choice(c, "touch", "Show touch controls", new String[]{"auto", "on", "off"}, new String[]{"Auto", "Always", "Off"}, "auto",
                "Auto hides them while a controller is in use. In game, the ring at the top switches them off and on."));
        t.addView(slider(c, "touch_opacity", "Opacity", 10, 100, 5, 45, "%", 0.01f, null));
        t.addView(slider(c, "touch_scale", "Size", 60, 160, 5, 100, "%", 0.01f, null));
        t.addView(choice(c, "camera_touch", "Camera", new String[]{"stick", "drag"}, new String[]{"Right stick", "Drag"}, "stick",
                "Right stick: a second stick that turns the camera. Drag: the camera follows your finger."));
        t.addView(slider(c, "camera_speed", "Camera speed", 20, 400, 10, 100, "%", 0.01f, null));
        t.addView(choice(c, "touch_player", "Touch controls are", new String[]{"1", "2"}, new String[]{"Player 1", "Player 2"}, "1",
                "Player 2: with a controller connected, the controller is player 1 (Mario) and touch is player 2, for the game's two-player mode (pause menu, Two Players: player 2 plays Cappy). Without a controller, touch stays player 1. Two controllers work either way: the second one is player 2."));
        t.addView(space(8));
        int placed = 0;
        for (String k : LayoutEditorActivity.KEYS) if (c.get("pos_" + k, null) != null) placed++;
        t.addView(statusLine("Layout", placed == 0 ? "as made" : placed + " controls placed by you", DIM));
        Button edit = button("Edit the layout…", ACCENT2);
        edit.setOnClickListener(v -> startActivity(new Intent(this, LayoutEditorActivity.class)));
        t.addView(edit, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(t);

        LinearLayout p = card();
        p.addView(header("Controller"));
        p.addView(choice(c, "layout", "Face buttons", new String[]{"positional", "labels"}, new String[]{"By position", "By label"}, "positional",
                "By position: the right button is A, as on the console. By label: the printed letters decide."));
        p.addView(slider(c, "deadzone", "Stick dead zone", 0, 50, 1, 15, "%", 0.01f, null));
        p.addView(toggle(c, "motion", "Motion controls", "on", "off", "on", "The phone's own sensors as the console's (Cappy throws)."));
        content.addView(p);

        LinearLayout k = card();
        k.addView(header("Controller buttons"));
        k.addView(text("Tap a button, then press the controller button you want for it. A key another button had moves "
                + "to that button, so nothing is left without a key. The sticks and analog triggers keep their own axes.", 12, DIM, false));
        boolean labels = "labels".equalsIgnoreCase(c.get("layout", "positional"));
        for (int i = 0; i < BIND_KEYS.length; i++) {
            final int b = i;
            int code = boundKey(c, b, labels);
            boolean own = c.get("bind_" + BIND_KEYS[b], null) != null;
            View row = statusLine(BIND_NAMES[b], keyName(code) + (own ? "  ✎" : ""), own ? ACCENT2 : TEXT);
            row.setPadding(0, dp(9), 0, dp(9));
            row.setOnClickListener(v -> captureKey(c, b, labels));
            k.addView(row);
        }
        k.addView(space(8));
        Button rb = button("Controller buttons to defaults", CARD2);
        rb.setOnClickListener(v -> confirm("Reset the controller buttons?", () -> { for (String s : BIND_KEYS) c.remove("bind_" + s); show(2); }));
        k.addView(rb, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(k);
        content.addView(note("Controller and touch changes are picked up while the game runs."));
    }

    /* ------------------------------------------------------------ controller bindings
     * bind_<button> = <Android key code> in controls.ini (nnpad_android.c key_bit): the key replaces the button's own. */
    static final String[] BIND_KEYS = {"A", "B", "X", "Y", "L", "R", "ZL", "ZR", "LS", "R3", "PLUS", "MINUS", "UP", "DOWN", "LEFT", "RIGHT", "EXIT"};
    static final String[] BIND_NAMES = {"A", "B", "X", "Y", "L", "R", "ZL", "ZR", "Left stick click", "Right stick click", "+ (Plus)", "- (Minus)",
                                        "D-pad up", "D-pad down", "D-pad left", "D-pad right", "Exit the game (asks first)"};
    static int defaultKey(int b, boolean labels) {         /* key_bit_default in nnpad_android.c */
        switch (BIND_KEYS[b]) {
            case "A": return labels ? KeyEvent.KEYCODE_BUTTON_A : KeyEvent.KEYCODE_BUTTON_B;     /* by position: the right button */
            case "B": return labels ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_A;
            case "X": return labels ? KeyEvent.KEYCODE_BUTTON_X : KeyEvent.KEYCODE_BUTTON_Y;
            case "Y": return labels ? KeyEvent.KEYCODE_BUTTON_Y : KeyEvent.KEYCODE_BUTTON_X;
            case "L": return KeyEvent.KEYCODE_BUTTON_L1;
            case "R": return KeyEvent.KEYCODE_BUTTON_R1;
            case "ZL": return KeyEvent.KEYCODE_BUTTON_L2;
            case "ZR": return KeyEvent.KEYCODE_BUTTON_R2;
            case "LS": return KeyEvent.KEYCODE_BUTTON_THUMBL;
            case "R3": return KeyEvent.KEYCODE_BUTTON_THUMBR;
            case "PLUS": return KeyEvent.KEYCODE_BUTTON_START;
            case "MINUS": return KeyEvent.KEYCODE_BUTTON_SELECT;
            case "UP": return KeyEvent.KEYCODE_DPAD_UP;
            case "DOWN": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "LEFT": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "EXIT": return KeyEvent.KEYCODE_BUTTON_MODE;      /* not a console button: nnpad_android.c g_exit_key */
            default: return KeyEvent.KEYCODE_DPAD_RIGHT;
        }
    }
    static int boundKey(Ini c, int b, boolean labels) {
        int k = (int) parse(c.get("bind_" + BIND_KEYS[b], "0"), 0);
        return k > 0 ? k : defaultKey(b, labels);
    }
    static String keyName(int code) {
        String s = KeyEvent.keyCodeToString(code);
        if (s.startsWith("KEYCODE_")) s = s.substring(8);
        switch (s) {
            case "BUTTON_THUMBL": return "Left stick click";
            case "BUTTON_THUMBR": return "Right stick click";
            case "BUTTON_L1": return "L1";
            case "BUTTON_R1": return "R1";
            case "BUTTON_L2": return "L2";
            case "BUTTON_R2": return "R2";
            case "BUTTON_MODE": return "Home / Guide";
        }
        if (s.startsWith("BUTTON_") && s.length() == 8) return "Button " + s.charAt(7);
        s = s.replace("BUTTON_", "").replace("DPAD_", "D-pad ").replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return s.isEmpty() ? String.valueOf(code) : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
    /* Waits for one key from a controller (not the phone's own keys) and gives it to button b. */
    void captureKey(Ini c, int b, boolean labels) {
        AlertDialog d = new AlertDialog.Builder(this).setTitle(BIND_NAMES[b])
                .setMessage("Press the button on your controller for " + BIND_NAMES[b] + ".\n\nNow: " + keyName(boundKey(c, b, labels)))
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Default", (x, w) -> { c.remove("bind_" + BIND_KEYS[b]); show(2); }).create();
        d.setOnKeyListener((x, code, ev) -> {
            int src = ev.getSource();
            boolean pad = (src & (InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK)) != 0
                    || ((src & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD && ev.getDevice() != null && !ev.getDevice().isVirtual());
            if (!pad || code >= 512) return false;           /* the phone's back key and the like keep working */
            if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return true;
            int old = boundKey(c, b, labels);
            for (int o = 0; o < BIND_KEYS.length; o++)       /* the button that had this key gets b's old one */
                if (o != b && boundKey(c, o, labels) == code) setBind(c, o, old, labels);
            setBind(c, b, code, labels);
            d.dismiss();
            toast(BIND_NAMES[b] + " = " + keyName(code));
            show(2);
            return true;
        });
        d.show();
    }
    static void setBind(Ini c, int b, int code, boolean labels) {
        if (code == defaultKey(b, labels)) c.remove("bind_" + BIND_KEYS[b]);
        else c.set("bind_" + BIND_KEYS[b], String.valueOf(code));
    }

    void advancedPage() {
        /* skoped fork: the graphics driver controls moved to their own Drivers tab (driversPage). */

        LinearLayout lg = card();
        lg.addView(header("Logs"));
        File log = new File(root, "log.txt");
        lg.addView(statusLine("Last game log", log.exists() ? new java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(log.lastModified())) : "none yet", DIM));
        lg.addView(text("Export makes a .zip to share when reporting a problem: the game's log of the last two runs, this "
                + "app's Android log (crashes), the settings files, and the phone model, Android version and app version. "
                + "No save, keys or game files.", 12, DIM, false));
        lg.addView(space(8));
        Button el = button("Export logs…", CARD2);
        el.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/zip");
            i.putExtra(Intent.EXTRA_TITLE, "odyssey-logs-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(new java.util.Date()) + ".zip");
            startActivityForResult(i, REQ_LOGS);
        });
        lg.addView(el, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(lg);

        LinearLayout bc = card();                         /* 0.5.3: the benchmark (smo_bench.c) */
        bc.addView(header("Benchmark"));
        File br = new File(root, "bench_result.txt");
        bc.addView(statusLine("Last result", br.exists() ? new java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(br.lastModified())) : "none yet", DIM));
        bc.addView(text("Plays the same spot in Cascade Kingdom with the same settings on every phone (100% scale, frame generation off, "
                + "60 fps limit), so results from different phones can be compared. It first waits until the spot's graphics are built, "
                + "then measures for 60 seconds. It takes about 2 to 4 minutes. Your save and settings are put back afterwards. "
                + "Let the phone cool down first. The result goes into Export logs.", 12, DIM, false));
        bc.addView(space(8));
        Button rb = button("Run benchmark", CARD2);
        rb.setOnClickListener(v -> { if (archOk()) vulkanOk(this::benchStart); });
        bc.addView(rb, new LinearLayout.LayoutParams(-1, dp(48)));
        if (br.exists()) {
            bc.addView(space(6));
            Button sb = button("Show last result", CARD2);
            sb.setOnClickListener(v -> benchShow());
            bc.addView(sb, new LinearLayout.LayoutParams(-1, dp(48)));
            bc.addView(space(6));
            Button eb = button("Export result…", CARD2);
            eb.setOnClickListener(v -> benchExportAsk());
            bc.addView(eb, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        content.addView(bc);

        LinearLayout r = card();
        r.addView(header("Reset"));
        Button rg = button("Graphics settings to defaults", CARD2);
        rg.setOnClickListener(v -> confirm("Reset graphics settings?", () -> { new File(config, "graphics.ini").delete(); show(3); }));
        r.addView(rg, new LinearLayout.LayoutParams(-1, dp(48)));
        r.addView(space(6));
        Button rc = button("Control settings to defaults", CARD2);
        rc.setOnClickListener(v -> confirm("Reset control settings?", () -> { new File(config, "controls.ini").delete(); show(3); }));
        r.addView(rc, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(r);
    }

    /* skoped fork: one installed mod: name, size, on/off switch and a remove button. */
    View modRow(Ini m, File dir) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(10), dp(10));
        row.setBackground(round(SURF3, 20));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(rlp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(dir.getName(), 15, TEXT, 700));
        File[] files = listFiles(dir);
        long bytes = 0;
        for (File f : files) bytes += f.length();
        texts.addView(text(files.length + " files · " + (bytes / 1024) + " KB", 11, DIM, 400));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this);
        s.setChecked(!"off".equalsIgnoreCase(m.get(dir.getName(), "on")));
        styleSwitch(s, getResources().getDisplayMetrics().density);
        s.setOnCheckedChangeListener((x, on) -> { m.set(dir.getName(), on ? "on" : "off"); toast(dir.getName() + (on ? " on" : " off")); });
        row.addView(s);
        TextView rm = text("Remove", 12, 0xFFFFDAD6, 800);
        rm.setPadding(dp(12), dp(8), dp(12), dp(8));
        rm.setBackground(round(0xFF6B2B30, 16));
        press(rm);
        rm.setOnClickListener(v -> confirm("Remove the mod \"" + dir.getName() + "\"?", "Remove", () -> { deleteTree(dir); m.remove(dir.getName()); toast("Mod removed"); show(4); }));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.setMargins(dp(8), 0, 0, 0);
        row.addView(rm, mlp);
        return row;
    }

    void modsPage() {
        File mods = new File(root, "mods");
        mods.mkdirs();
        Ini m = new Ini(new File(config, "mods.ini"));
        LinearLayout c = card();
        c.addView(header("Mods"));
        c.addView(text("A mod is a folder or .zip of files that replace the game's own (for example romfs/…). Turn one off to "
                + "keep it without loading it. When two mods change the same file, the first by name wins. Mods are read when "
                + "the game starts.", 13, DIM, 400));
        c.addView(space(12));
        File[] list = mods.listFiles(File::isDirectory);
        if (list != null) {                                /* skip a half-finished install folder */
            List<File> dirs = new ArrayList<>();
            for (File f : list) if (!f.getName().startsWith(".install-")) dirs.add(f);
            list = dirs.toArray(new File[0]);
            java.util.Arrays.sort(list);                    /* the order the game looks at them in (nnfs.c mods_load) */
        }
        if (list == null || list.length == 0) {
            TextView none = text("No mods installed yet.", 14, DIM, 500);
            none.setPadding(0, dp(6), 0, dp(10));
            c.addView(none);
        } else for (File f : list) c.addView(modRow(m, f));
        c.addView(space(12));
        Button file = button("Add a mod file (.zip)…", ACCENT2);
        file.setOnClickListener(v -> {
            if (gameRunning()) { gameRunningDialog(); return; }
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
            startActivityForResult(i, REQ_MOD);
        });
        c.addView(file, new LinearLayout.LayoutParams(-1, dp(54)));
        c.addView(space(6));
        Button folder = button("Add a mod folder…", SURF3);
        folder.setOnClickListener(v -> {
            if (gameRunning()) { gameRunningDialog(); return; }
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_MOD_FOLDER);
        });
        c.addView(folder, new LinearLayout.LayoutParams(-1, dp(54)));
        content.addView(c);

        /* skoped fork: GameBanana mod browser (game id 6376 = Super Mario Odyssey, checked with the public API). */
        LinearLayout gb = card();
        gb.addView(header("GameBanana mods"));
        gb.addView(text("Mods for Super Mario Odyssey from GameBanana (gamebanana.com). Tap Download to get a mod's file and "
                + "install it into the list above. The list and cover pictures are saved for offline use. Mods are credited "
                + "to GameBanana and to their authors.", 13, DIM, 400));
        gb.addView(space(8));
        if (!gbTried) {                                   /* back on the page: restore the search and page saved last time */
            JSONObject meta = cachedObject("gb_mods_meta.json");
            if (meta != null) {
                gbQuery = meta.optString("query", "");
                gbPage = Math.max(1, meta.optInt("page", 1));
                gbMore = meta.optBoolean("more", false);
            }
        }
        final String q0 = gbQuery == null ? "" : gbQuery;
        final android.widget.EditText search = new android.widget.EditText(this);
        search.setSingleLine(true);
        search.setHint("Search mods");
        search.setHintTextColor(DIM);
        search.setTextColor(TEXT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        search.setBackground(round(SURF3, 18));
        search.setPadding(dp(14), 0, dp(14), 0);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (!q0.isEmpty()) { search.setText(q0); search.setSelection(search.length()); }
        search.setOnEditorActionListener((v, actionId, ev) -> { gbSearch(search.getText().toString()); return true; });
        LinearLayout srow = new LinearLayout(this);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        srow.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button go = button("Search", ACCENT2);
        go.setTextSize(13);
        go.setPadding(dp(12), dp(4), dp(12), dp(4));
        go.setOnClickListener(v -> gbSearch(search.getText().toString()));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(94), dp(46));
        glp.setMargins(dp(8), 0, 0, 0);
        srow.addView(go, glp);
        gb.addView(srow);
        gb.addView(space(8));
        LinearLayout acts = new LinearLayout(this);
        Button ref = button("Refresh", SURF3);
        ref.setOnClickListener(v -> gbLoadList(true));
        acts.addView(ref, new LinearLayout.LayoutParams(0, dp(46), 1));
        Button web = button("Open GameBanana", SURF3);
        web.setOnClickListener(v -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://gamebanana.com/games/" + GB_GAME))); } catch (Exception ignored) { } });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, dp(46), 1);
        wlp.setMargins(dp(6), 0, 0, 0);
        acts.addView(web, wlp);
        gb.addView(acts);
        if (gbOffline) {
            TextView off = text("Offline: showing the saved list. Search, Load more and downloads need a connection.", 12, WARN, 700);
            off.setPadding(0, dp(4), 0, dp(6));
            gb.addView(off);
        }
        JSONArray cached = cachedArray("gb_mods.json");
        if (cached == null || cached.length() == 0) {
            gb.addView(space(10));
            String msg = gbLoading ? "Loading the mod list…"
                    : !q0.isEmpty() ? "No mods found for \"" + q0 + "\". Clear the box and tap Search to see the newest mods."
                    : gbTried ? "No mods loaded yet. Tap Refresh to try again." : "Loading the mod list…";
            gb.addView(text(msg, 13, DIM, 500));
        } else {
            for (int i = 0; i < cached.length(); i++) {
                JSONObject mo = cached.optJSONObject(i);
                if (mo != null) gb.addView(gbModRow(mo));
            }
            gb.addView(space(8));
            if (gbLoading) {
                gb.addView(text("Loading…", 13, DIM, 500));
            } else if (gbMore) {                          /* more pages exist on GameBanana */
                Button more = button("Load more", SURF3);
                more.setOnClickListener(v -> gbLoadMore());
                gb.addView(more, new LinearLayout.LayoutParams(-1, dp(46)));
            }
        }
        content.addView(gb);
        gbLoadList(false);                                /* first visit: load page 1 in the background */

        LinearLayout p = card();
        p.addView(header("Mod folder"));
        TextView path = text(mods.getAbsolutePath(), 13, TEXT, 600);
        path.setTextIsSelectable(true);
        p.addView(path);
        p.addView(space(6));
        p.addView(text("Installed mods live in this folder, one folder per mod. A mod .zip may hold a single top folder "
                + "(for example MyMod/romfs/…) and it is flattened when installed.", 12, DIM, 400));
        content.addView(p);
    }

    /* ------------------------------------------------------------ importing */
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == REQ_KEYS) {
            byte[] raw;
            java.util.Map<String, byte[]> k;
            try { raw = readAll(getContentResolver().openInputStream(u)); k = GameImporter.parseKeys(new String(raw, StandardCharsets.UTF_8)); }
            catch (Exception e) { toast("Could not read that file: " + e.getMessage()); return; }
            boolean ok = k.containsKey("header_key");
            k.clear();
            if (!ok) { toast("That is not a prod.keys file (no header_key in it)"); return; }
            try (OutputStream o = new FileOutputStream(keysFile())) { o.write(raw); }
            catch (Exception e) { toast("Could not keep the keys: " + e.getMessage()); return; }
            java.util.Arrays.fill(raw, (byte) 0);
            toast("Keys imported");
            show(0);
        } else if (req == REQ_PACKAGE) {
            try { keys = GameImporter.parseKeys(new String(readAll(new FileInputStream(keysFile())), StandardCharsets.UTF_8)); }
            catch (Exception e) { toast("Could not read the imported keys: " + e.getMessage()); return; }
            importPackage(u);
        }
        else if (req == REQ_GAME) importGame(u);
        else if (req == REQ_DRIVER) background("Installing the driver…", () -> installDriverZip(u), () -> show(5));
        else if (req == REQ_MOD) background("Installing the mod…", () -> installModZip(u, modName(u)), () -> show(4));
        else if (req == REQ_MOD_FOLDER) background("Installing the mod folder…", () -> installModFolder(u), () -> show(4));
        else if (req == REQ_SAVE_OUT) background("Exporting the save…", () -> exportSave(u), () -> toast("Save exported"));
        else if (req == REQ_LOGS) background("Exporting the logs…", () -> exportLogs(u), () -> toast("Logs exported"));
        else if (req == REQ_BENCH) background("Exporting the benchmark result…", () -> exportBench(u), () -> toast("Benchmark result exported"));
        else if (req == REQ_SAVE_IN) confirmImportSave(u);
    }

    /* ------------------------------------------------------------ save data
     * <files>/userdata/save is the game's committed save (runtime/nnfs.c: the game's writes go to save.work.<pid> and
     * only Commit moves them there; save.commit is a commit to finish at the next start). */
    File userdata() { return new File(root, "userdata"); }
    File saveDir() { return new File(userdata(), "save"); }
    static File[] listFiles(File dir) {                 /* every file below dir */
        List<File> out = new ArrayList<>();
        java.util.ArrayDeque<File> todo = new java.util.ArrayDeque<>();
        todo.add(dir);
        while (!todo.isEmpty()) {
            File[] k = todo.poll().listFiles();
            if (k != null) for (File f : k) if (f.isDirectory()) todo.add(f); else out.add(f);
        }
        return out.toArray(new File[0]);
    }
    /* The game runs in this app's process: libsmo.so is loaded once it has started, until the app is closed. */
    /* The game runs in its own process (":game", GameActivity in the manifest), so it can end while this app stays. */
    int gamePid() {
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> l = getSystemService(android.app.ActivityManager.class).getRunningAppProcesses();
        if (l != null) for (android.app.ActivityManager.RunningAppProcessInfo p : l) if (p.processName.endsWith(":game")) return p.pid;
        return 0;
    }
    boolean gameRunning() { return gamePid() != 0; }
    void gameRunningDialog() {
        new AlertDialog.Builder(this).setTitle("The game is still running")
                .setMessage("A save can only be replaced while the game is closed, or the game would write over it. Leave the "
                        + "game with its Exit button (the house at the top of the touch controls), or close it here. Closing "
                        + "it here is like switching the console off: progress since the game last saved is lost.")
                .setPositiveButton("Close the game", (d, w) -> { int pid = gamePid(); if (pid != 0) android.os.Process.killProcess(pid); toast("Game closed"); })
                .setNegativeButton("Cancel", null).show();
    }
    void exportSave(Uri out) throws Exception {
        File dir = saveDir();
        String base = dir.getCanonicalPath() + File.separator;
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(getContentResolver().openOutputStream(out))) {
            for (File f : listFiles(dir)) {
                z.putNextEntry(new ZipEntry("save/" + f.getCanonicalPath().substring(base.length()).replace(File.separatorChar, '/')));
                try (InputStream in = new FileInputStream(f)) { pipe(in, z); }
                z.closeEntry();
            }
        }
    }
    /* For problem reports: the runtime's logs, this app's own logcat (Android shows an app only its own lines), the
     * settings and what phone it is. Nothing of the save, the keys or the game files. */
    void exportLogs(Uri out) throws Exception {
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(getContentResolver().openOutputStream(out))) {
            StringBuilder info = new StringBuilder();
            info.append("app ").append(appVersion()).append('\n')
                .append("android ").append(android.os.Build.VERSION.RELEASE).append(" (api ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
                .append("phone ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append('\n')
                .append("chip ").append(android.os.Build.SOC_MANUFACTURER).append(' ').append(android.os.Build.SOC_MODEL).append('\n')
                .append("abi ").append(String.join(" ", android.os.Build.SUPPORTED_ABIS)).append('\n')
                .append("custom driver ").append(customDriverName()).append('\n')
                .append("graphics driver ").append(driverStatus()).append('\n');
            String failedDrv = driverFailedNote();
            if (!failedDrv.isEmpty()) info.append("driver failed ").append(failedDrv).append('\n');
            info.append("game files ").append(gameInstalled() ? "installed" : "missing").append('\n');
            z.putNextEntry(new ZipEntry("info.txt"));
            z.write(info.toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            String[][] files = {{"log.txt", "log.txt"}, {"log.prev.txt", "log.prev.txt"}, {"config/graphics.ini", "graphics.ini"},
                                {"config/controls.ini", "controls.ini"}, {"config/mods.ini", "mods.ini"}, {"config/env.txt", "env.txt"}, {"bench_result.txt", "bench_result.txt"}};
            for (String[] f : files) {
                File src = new File(root, f[0]);
                if (!src.isFile()) continue;
                z.putNextEntry(new ZipEntry(f[1]));
                try (InputStream in = new FileInputStream(src)) { pipe(in, z); }
                z.closeEntry();
            }
            File[] diag = new File(root, "diag").listFiles();  /* 0.1.3: the frames measured on this GPU (nvn_vk_draw.c, diag_present) */
            if (diag != null) for (File f : diag) {
                if (!f.isFile()) continue;
                z.putNextEntry(new ZipEntry("diag/" + f.getName()));
                try (InputStream in = new FileInputStream(f)) { pipe(in, z); }
                z.closeEntry();
            }
            Process p = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,system,crash").redirectErrorStream(true).start();
            z.putNextEntry(new ZipEntry("logcat.txt"));
            try (InputStream in = p.getInputStream()) { pipe(in, z); }
            z.closeEntry();
            p.waitFor();
        }
    }
    void confirmImportSave(Uri zip) {
        if (gameRunning()) { gameRunningDialog(); return; }
        new AlertDialog.Builder(this).setTitle("Replace your save?")
                .setMessage("The save in this .zip replaces the current one. The current save is kept as a backup folder in userdata/.")
                .setPositiveButton("Replace", (d, w) -> background("Importing the save…", () -> importSave(zip), () -> { toast("Save imported"); show(0); }))
                .setNegativeButton("Cancel", null).show();
    }
    void importSave(Uri zip) throws Exception {
        File tmp = new File(userdata(), "save.import");
        unzip(zip, tmp, true);
        File top = tmp;                                    /* the files may sit in a folder of the zip (save/ of an export) */
        for (File[] k; (k = top.listFiles()) != null && k.length == 1 && k[0].isDirectory(); ) top = k[0];
        if (listFiles(top).length == 0) { deleteTree(tmp); throw new java.io.IOException("there are no files in that .zip"); }
        File save = saveDir(), bak = null;
        if (save.exists()) {
            bak = new File(userdata(), "save-backup-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date()));
            if (!save.renameTo(bak)) { deleteTree(tmp); throw new java.io.IOException("could not keep the current save as a backup"); }
        }
        File[] old = userdata().listFiles();               /* a commit or working folder of the old save must not land on the new one */
        if (old != null) for (File f : old) {
            String n = f.getName();
            if (n.equals("save.commit") || n.startsWith("save.journal.") || n.startsWith("save.work.")) deleteTree(f);
        }
        if (!top.renameTo(save)) {
            if (bak != null) bak.renameTo(save);          /* the old save back where it was */
            deleteTree(tmp);
            throw new java.io.IOException("could not put the new save in place; your save is unchanged");
        }
        deleteTree(tmp);
    }

    /* skoped fork, mods: install a mod .zip as mods/<name>/. A zip with one top folder (MyMod/romfs/...) is flattened, so
     * the files sit at mods/<name>/romfs/... as nnfs.c mods_load expects. The same code installs a manual .zip from the
     * file picker and a .zip downloaded from GameBanana (gbInstall). */
    void installModZip(Uri zip, String name) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(zip)) { installModStream(in, name); }
    }
    void installModStream(InputStream in, String name) throws Exception {
        File mods = new File(root, "mods");
        mods.mkdirs();
        File tmp = new File(mods, ".install-" + System.currentTimeMillis());
        tmp.mkdirs();
        String base = tmp.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                File out = new File(tmp, e.getName());
                if (!out.getCanonicalPath().startsWith(base)) continue;     /* no entry may write outside the folder */
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) { pipe(z, os); }
            }
        }
        File top = tmp;
        for (File[] k; (k = top.listFiles()) != null && k.length == 1 && k[0].isDirectory(); ) top = k[0];
        File dest = new File(mods, name);
        deleteTree(dest);
        if (!top.renameTo(dest)) copyDir(top, dest);
        deleteTree(tmp);
    }
    void installModFolder(Uri tree) throws Exception {
        String doc = DocumentsContract.getTreeDocumentId(tree);
        String raw = doc.substring(doc.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9 _.-]", "_");
        if (raw.isEmpty()) raw = "mod";
        File dest = new File(new File(root, "mods"), raw);
        deleteTree(dest);
        dest.mkdirs();
        copyTreeAll(tree, doc, dest, 0);
    }
    void copyDir(File src, File dest) throws Exception {
        File[] k = src.listFiles();
        if (k == null) return;
        dest.mkdirs();
        for (File f : k) if (f.isDirectory()) copyDir(f, new File(dest, f.getName())); else copyFile(f, new File(dest, f.getName()));
    }
    void copyTreeAll(Uri tree, String docId, File dest, int depth) throws Exception {
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        try (android.database.Cursor cur = getContentResolver().query(kids, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                String id = cur.getString(0), name = cur.getString(1), mime = cur.getString(2);
                File out = new File(dest, name);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { out.mkdirs(); copyTreeAll(tree, id, out, depth + 1); }
                else try (InputStream in = getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id));
                          OutputStream os = new FileOutputStream(out)) { pipe(in, os); }
            }
        }
    }

    Intent openAny() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        return i;
    }

    /* The player's NSP / XCI with their prod.keys (GameImporter); the parsed keys are dropped from memory when it ends. */
    void importPackage(Uri pkg) {
        final java.util.Map<String, byte[]> k = keys;
        keys = null;
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Importing the game").setMessage("Starting…").setCancelable(false).show();
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String err = null;
            try (android.os.ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(pkg, "r");
                 FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
                new GameImporter(in.getChannel(), k, s -> runOnUiThread(() -> d.setMessage(s))).run(root);
            } catch (Exception e) { err = e.getMessage(); }
            k.clear();
            final String fe = err;
            runOnUiThread(() -> {
                getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                dismissSafely(d);
                if (isFinishing() || isDestroyed()) return;   /* the launcher was rebuilt meanwhile (rotation): its new screen shows the result */
                if (fe != null) new AlertDialog.Builder(this).setTitle("Import failed").setMessage(fe).setPositiveButton("OK", null).show();
                else toast("Game imported");
                show(0);
            });
        }).start();
    }

    void importGame(Uri tree) {
        background("Copying game files…", () -> {
            String doc = DocumentsContract.getTreeDocumentId(tree);
            copyTree(tree, doc, root, 0);
        }, () -> { toast(gameInstalled() ? "Game files imported" : "romfs/ or dump/ not found in that folder"); show(0); });
    }

    void copyTree(Uri tree, String docId, File dest, int depth) throws Exception {
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        try (android.database.Cursor cur = getContentResolver().query(kids, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                String id = cur.getString(0), name = cur.getString(1), mime = cur.getString(2);
                if (depth == 0 && !(name.equals("romfs") || name.equals("dump") || name.equals("sysdata") || name.equals("manual"))) continue;
                File out = new File(dest, name);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { out.mkdirs(); copyTree(tree, id, out, depth + 1); }
                else try (InputStream in = getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id));
                          OutputStream os = new FileOutputStream(out)) { pipe(in, os); }
            }
        }
    }

    void unzip(Uri zip, File dest, boolean fresh) throws Exception {
        if (fresh) deleteTree(dest);
        dest.mkdirs();
        String base = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(getContentResolver().openInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                File out = new File(dest, e.getName());
                if (!out.getCanonicalPath().startsWith(base)) continue;          /* no entry may write outside the folder */
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) { pipe(z, os); }
            }
        }
    }

    String modName(Uri u) {
        String n = u.getLastPathSegment();
        n = n == null ? "mod" : n.substring(n.lastIndexOf('/') + 1).replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9 _.-]", "_");
        return n.isEmpty() ? "mod" : n;
    }

    /* ------------------------------------------------------------ GameBanana mod browser (skoped fork)
     * gamebanana.com public API (read only, no key): the game id of SUPER MARIO ODYSSEY is 6376
     * (checked with /apiv11/Util/Game/NameMatch?_sName=Super%20Mario%20Odyssey). The list and the cover pictures are
     * kept under files/cache/ so the page works offline; downloads need a connection. Mods belong to their authors. */
    static final int GB_GAME = 6376;
    static final String GB_API = "https://gamebanana.com/apiv11", GB_UA = "OdysseyAndroidPort/0.6.4";
    File cacheDir() { File d = new File(root, "cache"); d.mkdirs(); return d; }

    JSONArray cachedArray(String name) {
        File f = new File(cacheDir(), name);
        if (!f.isFile()) return null;
        try { return new JSONArray(new String(readAll(new FileInputStream(f)), StandardCharsets.UTF_8)); } catch (Exception e) { return null; }
    }
    void saveArray(String name, JSONArray a) {
        try {
            File t = new File(cacheDir(), name + ".tmp");
            try (OutputStream o = new FileOutputStream(t)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            t.renameTo(new File(cacheDir(), name));
        } catch (Exception ignored) { }
    }
    JSONObject cachedObject(String name) {
        File f = new File(cacheDir(), name);
        if (!f.isFile()) return null;
        try { return new JSONObject(new String(readAll(new FileInputStream(f)), StandardCharsets.UTF_8)); } catch (Exception e) { return null; }
    }
    void saveObject(String name, JSONObject o) {
        try {
            File t = new File(cacheDir(), name + ".tmp");
            try (OutputStream os = new FileOutputStream(t)) { os.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            t.renameTo(new File(cacheDir(), name));
        } catch (Exception ignored) { }
    }
    static byte[] httpGet(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", GB_UA);
        c.setRequestProperty("Accept", "application/json");
        int code = c.getResponseCode();
        if (code >= 400) { c.disconnect(); throw new java.io.IOException("HTTP " + code); }
        try (InputStream in = c.getInputStream()) { return readAll(in); }
    }
    static void httpDownload(String url, File out) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", GB_UA);
        int code = c.getResponseCode();
        if (code >= 400) { c.disconnect(); throw new java.io.IOException("HTTP " + code); }
        out.getParentFile().mkdirs();
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) { pipe(in, os); }
    }

    /* "  spaces  " -> "spaces", at most 60 characters (the search field limit). */
    static String cleanQuery(String s) {
        String q = s == null ? "" : s.trim().replaceAll("\\s+", " ");
        return q.length() > 60 ? q.substring(0, 60) : q;
    }
    void gbLoadList(boolean force) {                      /* force = Refresh: page 1 again */
        if (gbLoading) return;
        if (gbTried && !force) return;
        gbFetch(gbQuery == null ? "" : gbQuery, 1, false, force);
    }
    void gbSearch(String text) {                          /* empty text = back to the newest mods */
        gbFetch(cleanQuery(text), 1, false, true);
    }
    void gbLoadMore() {
        if (gbLoading || !gbMore) return;
        gbFetch(gbQuery == null ? "" : gbQuery, gbPage + 1, true, true);
    }
    /* One page (15 records): the newest mods (Subfeed) or the results of a search (Util/Search/Results).
     * append = add the page to the saved list (Load more). redraw = the page shows "Loading…" at once. */
    void gbFetch(final String q, final int page, final boolean append, final boolean redraw) {
        final int gen = ++gbGen;
        gbTried = true;
        gbLoading = true;
        if (redraw) show(4);
        new Thread(() -> {
            boolean ok = false, more = false;
            final JSONArray got = new JSONArray();
            try {
                String url = q.isEmpty()
                        ? GB_API + "/Game/" + GB_GAME + "/Subfeed?_nPage=" + page + "&_nPerpage=15&_sSort=default"
                        : GB_API + "/Util/Search/Results?_sModelName=Mod&_sSearchString=" + Uri.encode(q) + "&_idGameRow=" + GB_GAME + "&_nPage=" + page;
                JSONObject res = new JSONObject(new String(httpGet(url), StandardCharsets.UTF_8));
                JSONArray recs = res.optJSONArray("_aRecords");
                JSONObject md = res.optJSONObject("_aMetadata");
                if (recs != null) for (int i = 0; i < recs.length(); i++) {
                    JSONObject r = recs.optJSONObject(i);
                    if (r == null || !"Mod".equals(r.optString("_sModelName"))) continue;
                    JSONObject m = new JSONObject();
                    m.put("id", r.optInt("_idRow"));
                    m.put("name", r.optString("_sName"));
                    JSONObject sb = r.optJSONObject("_aSubmitter");
                    m.put("author", sb != null ? sb.optString("_sName", "?") : "?");
                    JSONObject rc = r.optJSONObject("_aRootCategory"), sc = r.optJSONObject("_aSubCategory");
                    String cat = rc != null ? rc.optString("_sName", "") : "";
                    if (sc != null && !sc.optString("_sName", "").isEmpty()) cat += (cat.isEmpty() ? "" : " / ") + sc.optString("_sName");
                    m.put("cat", cat);
                    String cover = "";
                    JSONObject pm = r.optJSONObject("_aPreviewMedia");
                    JSONArray imgs = pm != null ? pm.optJSONArray("_aImages") : null;
                    if (imgs != null && imgs.length() > 0) {
                        JSONObject im = imgs.optJSONObject(0);
                        if (im != null) {
                            String base = im.optString("_sBaseUrl", ""), f = im.optString("_sFile220", "");
                            if (f.isEmpty()) f = im.optString("_sFile", "");
                            if (!base.isEmpty() && !f.isEmpty()) cover = base + "/" + f;
                        }
                    }
                    m.put("cover", cover);
                    m.put("dl", -1);
                    got.put(m);
                }
                /* _bIsComplete: this was the last page; the Subfeed also holds non-Mod rows, so look at the raw count */
                more = recs != null && recs.length() > 0 && !(md != null && md.optBoolean("_bIsComplete", false));
                gbFillCounts(got);
                ok = true;
            } catch (Exception ignored) { }
            final boolean fok = ok, fmore = more;
            runOnUiThread(() -> {
                if (gen != gbGen) return;                 /* a newer search or refresh replaced this request */
                gbLoading = false;
                gbOffline = !fok;
                if (fok) {
                    JSONArray out = new JSONArray();
                    java.util.Set<Integer> seen = new java.util.HashSet<>();
                    if (append) {
                        JSONArray old = cachedArray("gb_mods.json");
                        if (old != null) for (int i = 0; i < old.length(); i++) {
                            JSONObject o = old.optJSONObject(i);
                            if (o != null && seen.add(o.optInt("id", -1))) out.put(o);
                        }
                    }
                    for (int i = 0; i < got.length(); i++) {
                        JSONObject o = got.optJSONObject(i);
                        if (o != null && seen.add(o.optInt("id", -1))) out.put(o);
                    }
                    gbQuery = q;
                    gbPage = Math.max(1, page);
                    gbMore = fmore;
                    saveArray("gb_mods.json", out);
                    JSONObject meta = new JSONObject();
                    try { meta.put("query", gbQuery).put("page", gbPage).put("more", gbMore); } catch (Exception ignored) { }
                    saveObject("gb_mods_meta.json", meta);
                }
                if (!isFinishing() && !isDestroyed() && tab == 4) show(4);
            });
        }, "gb-list").start();
    }
    /* Download counts for a whole page in one request: GameBanana's Core API answers [[count], ...] in the order of
     * the ids given. Before, every mod cost its own ProfilePage request (up to 15 calls per page). */
    static void gbFillCounts(JSONArray mods) {
        try {
            StringBuilder sb = new StringBuilder("https://api.gamebanana.com/Core/Item/Data?");
            List<JSONObject> targets = new ArrayList<>();
            for (int i = 0; i < mods.length(); i++) {
                JSONObject m = mods.optJSONObject(i);
                int id = m != null ? m.optInt("id", -1) : -1;
                if (id <= 0) continue;
                targets.add(m);
                sb.append("itemtype%5B%5D=Mod&itemid%5B%5D=").append(id).append("&fields%5B%5D=downloads&");
            }
            if (targets.isEmpty()) return;
            sb.append("format=json");
            JSONArray rows = new JSONArray(new String(httpGet(sb.toString()), StandardCharsets.UTF_8));
            for (int i = 0; i < targets.size() && i < rows.length(); i++) {
                Object v = rows.opt(i);
                if (v instanceof JSONArray && ((JSONArray) v).length() > 0) v = ((JSONArray) v).opt(0);
                if (v instanceof Number) targets.get(i).put("dl", ((Number) v).intValue());
            }
        } catch (Exception ignored) {                      /* no counts this time: the rows show "downloads: —" */ }
    }
    void gbImage(ImageView iv, JSONObject m) {
        final int id = m.optInt("id");
        File f = new File(cacheDir(), "gb_" + id + ".jpg");
        if (f.isFile()) {
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bm != null) { iv.setImageBitmap(bm); return; }
        }
        final String url = m.optString("cover", "");
        if (url.isEmpty() || pool.isShutdown()) return;
        pool.submit(() -> {
            try {
                byte[] b = httpGet(url);
                try (OutputStream o = new FileOutputStream(f)) { o.write(b); }
                final android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bm != null) runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) iv.setImageBitmap(bm); });
            } catch (Exception ignored) { }
        });
    }
    static String countText(int n) {
        if (n < 0) return "downloads: —";
        if (n >= 1000000) return String.format(java.util.Locale.ROOT, "%.1fM downloads", n / 1e6);
        if (n >= 1000) return String.format(java.util.Locale.ROOT, "%.1fk downloads", n / 1e3);
        return n + (n == 1 ? " download" : " downloads");
    }
    View gbModRow(JSONObject mo) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setBackground(round(SURF3, 20));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.setMargins(0, dp(6), 0, 0);
        row.setLayoutParams(rlp);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(round(SURF2, 14));
        iv.setClipToOutline(true);
        row.addView(iv, new LinearLayout.LayoutParams(dp(72), dp(72)));
        gbImage(iv, mo);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
        clp.setMargins(dp(12), 0, dp(8), 0);
        TextView nm = text(mo.optString("name", "?"), 14, TEXT, 700);
        nm.setMaxLines(2);
        cols.addView(nm);
        cols.addView(text("by " + mo.optString("author", "?"), 12, DIM, 500));
        String cat = mo.optString("cat", "");
        if (!cat.isEmpty()) cols.addView(text(cat, 11, DIM, 500));
        cols.addView(text(countText(mo.optInt("dl", -1)), 11, ACCENT2, 700));
        row.addView(cols, clp);
        Button get = button("Download", ACCENT2);
        get.setTextSize(12);
        get.setPadding(dp(10), dp(4), dp(10), dp(4));
        get.setMinHeight(dp(40));
        get.setOnClickListener(v -> gbFetchFiles(mo));
        row.addView(get, new LinearLayout.LayoutParams(-2, dp(42)));
        return row;
    }
    /* Asks GameBanana for the mod's file list, then downloads the chosen .zip and installs it like a manual .zip. */
    void gbFetchFiles(JSONObject mo) {
        if (gameRunning()) { gameRunningDialog(); return; }
        final int id = mo.optInt("id");
        final String name = mo.optString("name", "Mod " + id);
        AlertDialog d = new AlertDialog.Builder(this).setMessage("Getting the files of \"" + name + "\"…").setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            List<String[]> files = new ArrayList<>();         /* file name, url, size */
            try {
                JSONObject dp = new JSONObject(new String(httpGet(GB_API + "/Mod/" + id + "/DownloadPage"), StandardCharsets.UTF_8));
                JSONArray fa = dp.optJSONArray("_aFiles");
                if (fa != null) for (int i = 0; i < fa.length(); i++) {
                    JSONObject f = fa.optJSONObject(i);
                    if (f == null) continue;
                    files.add(new String[]{f.optString("_sFile", "mod.zip"), f.optString("_sDownloadUrl", ""), String.valueOf(f.optLong("_nFilesize", 0))});
                }
            } catch (Exception e) { err = e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> {
                dismissSafely(d);
                if (isFinishing() || isDestroyed()) return;
                if (fe != null) { toast("Could not get the mod's files: " + fe); return; }
                if (files.isEmpty()) { toast("This mod has no download file"); return; }
                if (files.size() == 1) gbInstall(id, name, files.get(0)[1], files.get(0)[0], true);
                else {
                    String[] labels = new String[files.size()];
                    for (int i = 0; i < files.size(); i++) {
                        long sz = 0;
                        try { sz = Long.parseLong(files.get(i)[2]); } catch (Exception ignored) { }
                        labels[i] = files.get(i)[0] + (sz > 0 ? "  (" + String.format(java.util.Locale.ROOT, "%.1f MB", sz / 1048576.0) + ")" : "");
                    }
                    new AlertDialog.Builder(this).setTitle("Pick a file for " + name).setItems(labels, (x, i) ->
                            gbInstall(id, name, files.get(i)[1], files.get(i)[0], false))
                            .setNegativeButton("Cancel", null).show();
                }
            });
        }, "gb-files").start();
    }
    void gbInstall(int id, String modName, String url, String fileName, boolean single) {
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) { toast("Only .zip mod files can be installed: " + fileName); return; }
        if (url.isEmpty()) { toast("No download link for " + fileName); return; }
        final String folder = sanitizeModName(single ? modName : modName + " - " + fileName.replaceAll("(?i)\\.zip$", ""));
        final boolean[] ok = {false};
        background("Downloading and installing the mod…", () -> {
            File tmp = new File(cacheDir(), "dl_" + id + ".zip");
            try {
                httpDownload(url, tmp);
                try (InputStream in = new FileInputStream(tmp)) { installModStream(in, folder); }
                ok[0] = true;
            } finally { tmp.delete(); }
        }, () -> {
            if (ok[0]) {
                new Ini(new File(config, "mods.ini")).set(folder, "on");
                toast("Installed: " + folder);
            }
            if (tab == 4) show(4);
        });
    }
    static String sanitizeModName(String s) {
        String n = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("^[. ]+|[. ]+$", "");
        if (n.length() > 60) n = n.substring(0, 60);
        return n.isEmpty() ? "mod" : n;
    }

    /* ------------------------------------------------------------ Turnip driver manager (skoped fork)
     * The port already loads a custom Vulkan driver: runtime/android/android_driver.c reads <files>/driver
     * (meta.json + the driver .so) and opens it through libadrenotools when graphics.ini has driver = custom; the
     * launcher only adds a browser and a store under drivers/. Repos checked to cover Adreno 8xx (SM8850 = Snapdragon
     * 8 Elite Gen 5, Adreno 840):
     *  - The412Banner/Banners-Turnip: "-A8xx" and "-Banners-AIO" zips (README lists Adreno 810..840, 850)
     *  - K11MCH1/AdrenoToolsDrivers: turnip_a8xx.zip (v26.0.0-rc08, "a8xx Turnip")
     *  - StevenMXZ/Adreno-Tools-Drivers: "Gen8" zips (repo description: A8xx) */
    static final String[][] TURNIP_REPOS = {
            {"The412Banner/Banners-Turnip", "Banners-Turnip"},
            {"K11MCH1/AdrenoToolsDrivers", "K11MCH1"},
            {"StevenMXZ/Adreno-Tools-Drivers", "StevenMXZ"}};
    static boolean turnipAsset(String repo, String asset) {
        String a = asset.toLowerCase(java.util.Locale.ROOT);
        if (!a.endsWith(".zip")) return false;
        if (repo.contains("K11MCH1")) return a.equals("turnip_a8xx.zip");
        if (repo.contains("StevenMXZ")) return a.contains("gen8");
        return a.endsWith("-a8xx.zip") || a.endsWith("-banners-aio.zip");
    }
    void drvLoadList(boolean force) {
        if (drvTried && !force) return;
        drvTried = true;
        new Thread(() -> {
            JSONArray out = new JSONArray();
            for (String[] repo : TURNIP_REPOS) {
                try {
                    JSONArray rels = new JSONArray(new String(httpGet("https://api.github.com/repos/" + repo[0] + "/releases?per_page=3"), StandardCharsets.UTF_8));
                    for (int i = 0; i < rels.length(); i++) {
                        JSONObject r = rels.optJSONObject(i);
                        if (r == null) continue;
                        String tag = r.optString("tag_name", "");
                        JSONArray as = r.optJSONArray("assets");
                        if (as == null) continue;
                        for (int j = 0; j < as.length(); j++) {
                            JSONObject a = as.optJSONObject(j);
                            if (a == null) continue;
                            String an = a.optString("name", "");
                            if (!turnipAsset(repo[0], an)) continue;
                            JSONObject d = new JSONObject();
                            d.put("src", repo[1]);
                            d.put("tag", tag);
                            d.put("asset", an);
                            d.put("url", a.optString("browser_download_url", ""));
                            d.put("size", a.optLong("size", 0));
                            d.put("gpu", an.toLowerCase(java.util.Locale.ROOT).contains("aio") ? "All Adreno" : "Adreno 8xx");
                            out.put(d);
                        }
                    }
                } catch (Exception ignored) { }
            }
            if (out.length() > 0) saveArray("drivers.json", out);
            drvOffline = out.length() == 0;
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed() && tab == 5) show(5); });
        }, "drv-list").start();
    }
    String driverLabel(File dir) {
        try {
            String s = new String(readAll(new FileInputStream(new File(dir, "meta.json"))), StandardCharsets.UTF_8);
            int i = s.indexOf("\"name\"");
            if (i >= 0) { int a = s.indexOf('"', s.indexOf(':', i) + 1), b = s.indexOf('"', a + 1); if (a > 0 && b > a) return s.substring(a + 1, b); }
        } catch (Exception ignored) { }
        return dir.getName();
    }
    static String sanitizeDriverDir(String asset) {
        String n = asset.replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9._-]", "_");
        return n.isEmpty() ? "driver" : n;
    }
    void unzipFile(File zip, File dest) throws Exception {
        dest.mkdirs();
        String base = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                File out = new File(dest, e.getName());
                if (!out.getCanonicalPath().startsWith(base)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) { pipe(z, os); }
            }
        }
    }
    View turnipRow(JSONObject d) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(10), dp(10));
        row.setBackground(round(SURF3, 20));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.setMargins(0, dp(6), 0, 0);
        row.setLayoutParams(rlp);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.VERTICAL);
        cols.addView(text(d.optString("src", "?") + " · " + d.optString("tag", ""), 14, TEXT, 700));
        cols.addView(text(d.optString("asset", ""), 11, DIM, 500));
        cols.addView(text(d.optString("gpu", "") + " · " + String.format(java.util.Locale.ROOT, "%.1f MB", d.optLong("size", 0) / 1048576.0), 11, ACCENT2, 700));
        row.addView(cols, new LinearLayout.LayoutParams(0, -2, 1));
        Button get = button("Get", ACCENT2);
        get.setTextSize(12);
        get.setPadding(dp(12), dp(4), dp(12), dp(4));
        get.setMinHeight(dp(40));
        get.setOnClickListener(v -> driverDownload(d));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, dp(42));
        glp.setMargins(dp(8), 0, 0, 0);
        row.addView(get, glp);
        return row;
    }
    void driverDownload(JSONObject d) {
        final String url = d.optString("url", ""), asset = d.optString("asset", "");
        if (url.isEmpty()) return;
        final String slug = sanitizeDriverDir(asset);
        final boolean[] ok = {false};
        background("Downloading " + slug + "…", () -> {
            File tmp = new File(cacheDir(), "drv_" + slug + ".zip");
            try {
                httpDownload(url, tmp);
                File dest = new File(new File(root, "drivers"), slug);
                deleteTree(dest);
                unzipFile(tmp, dest);
                File[] k = dest.listFiles();
                if (k == null || k.length == 0) { deleteTree(dest); throw new java.io.IOException("the zip had no files"); }
                String[] why = new String[1];
                if (driverLib(dest, why) == null) { deleteTree(dest); throw new java.io.IOException("not an AdrenoTools driver package: " + why[0]); }
                ok[0] = true;
            } finally { tmp.delete(); }
        }, () -> {
            if (ok[0]) toast("Driver downloaded: " + slug);
            if (tab == 5) show(5);
        });
    }
    /* 0.6.4: the installed package must be usable before it is made active. */
    void installDriverZip(Uri zip) throws Exception {
        File d = new File(root, "driver");
        deleteTree(d);
        unzip(zip, d, true);
        String[] why = new String[1];
        if (driverLib(d, why) == null) { deleteTree(d); throw new java.io.IOException("not an AdrenoTools driver package: " + why[0]); }
        new Ini(new File(config, "graphics.ini")).set("driver", "custom");
        new File(root, DRIVER_FAILED).delete();
    }
    void driverActivate(File dir) {
        final boolean[] ok = {false};
        background("Switching the driver…", () -> {
            String[] why = new String[1];
            if (driverLib(dir, why) == null) throw new java.io.IOException("this is not a usable AdrenoTools driver package: " + why[0]);
            File dest = new File(root, "driver");
            deleteTree(dest);
            copyDir(dir, dest);
            try (OutputStream o = new FileOutputStream(new File(dest, ".from"))) { o.write(dir.getName().getBytes(StandardCharsets.UTF_8)); }
            ok[0] = true;
        }, () -> {
            if (ok[0]) {
                new Ini(new File(config, "graphics.ini")).set("driver", "custom");
                new File(root, DRIVER_FAILED).delete();
                toast("Active driver: " + driverLabel(dir) + " (used at the next game start)");
            }
            if (tab == 5) show(5);
        });
    }
    View driverRow(Ini g, File dir, boolean active) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(10), dp(10));
        row.setBackground(round(SURF3, 20));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(rlp);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.VERTICAL);
        cols.addView(text(driverLabel(dir), 14, TEXT, 700));
        cols.addView(text((active ? "Active · " : "") + dir.getName(), 11, active ? ACCENT2 : DIM, 500));
        row.addView(cols, new LinearLayout.LayoutParams(0, -2, 1));
        if (!active) {
            Button use = button("Use", ACCENT2);
            use.setTextSize(12);
            use.setPadding(dp(12), dp(4), dp(12), dp(4));
            use.setMinHeight(dp(38));
            use.setOnClickListener(v -> driverActivate(dir));
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, dp(40));
            ulp.setMargins(dp(6), 0, 0, 0);
            row.addView(use, ulp);
        }
        TextView del = text("Delete", 12, 0xFFFFDAD6, 800);
        del.setPadding(dp(10), dp(8), dp(10), dp(8));
        del.setBackground(round(0xFF6B2B30, 16));
        press(del);
        del.setOnClickListener(v -> confirm("Delete the driver \"" + driverLabel(dir) + "\"?", "Delete", () -> {
            String from = "";
            try { from = new String(readAll(new FileInputStream(new File(root, "driver/.from"))), StandardCharsets.UTF_8).trim(); } catch (Exception ignored) { }
            if (dir.getName().equals(from)) deleteTree(new File(root, "driver"));
            deleteTree(dir);
            toast("Driver deleted");
            show(5);
        }));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.setMargins(dp(6), 0, 0, 0);
        row.addView(del, dlp);
        return row;
    }
    void driversPage() {
        Ini g = new Ini(new File(config, "graphics.ini"));
        boolean custom = !"phone's own".equals(driverStatus());
        String[] pwhy = new String[1];
        File pdir = new File(root, "driver");
        boolean pkgBad = pdir.isDirectory() && driverLib(pdir, pwhy) == null;
        content.addView(note("Snapdragon phones can use a custom Vulkan driver (Mesa Turnip). Other phones (MediaTek, Exynos) "
                + "always use their own driver."));
        LinearLayout c = card();
        c.addView(header("Active graphics driver"));
        c.addView(statusLine("Active", driverStatus(), custom ? ACCENT2 : DIM));
        c.addView(text("The port loads a custom Vulkan driver from its own data folder (files/driver, through libadrenotools; "
                + "runtime/android/android_driver.c). The choice is graphics.ini driver = custom / system. A driver change "
                + "takes effect the next time the game starts. If a custom driver makes the game close right after it starts, "
                + "the app switches back to the phone's own driver by itself.", 12, DIM, 400));
        if (pkgBad) {
            TextView bad = text("The package in files/driver cannot be used (" + pwhy[0] + "). The phone's own driver is used.", 12, WARN, true);
            bad.setPadding(0, dp(4), 0, dp(4));
            c.addView(bad);
        }
        String failed = driverFailedNote();
        if (!failed.isEmpty()) {
            TextView fl = text("Last custom driver that did not start the game: " + failed, 12, WARN, true);
            fl.setPadding(0, dp(2), 0, dp(4));
            c.addView(fl);
        }
        c.addView(space(8));
        Button stock = button(custom ? "Switch to the phone's own driver (stock)" : "Phone's own driver (stock) is active", custom ? ACCENT2 : SURF3);
        stock.setEnabled(custom);
        stock.setOnClickListener(v -> { g.set("driver", "system"); toast("Using the phone's own driver"); show(5); });
        c.addView(stock, new LinearLayout.LayoutParams(-1, dp(50)));
        content.addView(c);

        LinearLayout dd = card();
        dd.addView(header("Downloaded drivers"));
        File store = new File(root, "drivers");
        File[] ds = store.listFiles(File::isDirectory);
        String activeSrc = "";
        try { activeSrc = new String(readAll(new FileInputStream(new File(root, "driver/.from"))), StandardCharsets.UTF_8).trim(); } catch (Exception ignored) { }
        if (ds == null || ds.length == 0) {
            dd.addView(text("No drivers downloaded yet. Get one below, or install an adrenotools driver package (.zip).", 13, DIM, 500));
        } else {
            java.util.Arrays.sort(ds, java.util.Comparator.comparing(File::getName));
            for (File d : ds) dd.addView(driverRow(g, d, custom && d.getName().equals(activeSrc)));
        }
        dd.addView(space(10));
        Button imp = button("Install a driver package (.zip)…", SURF3);
        imp.setOnClickListener(v -> { Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/zip"); startActivityForResult(i, REQ_DRIVER); });
        dd.addView(imp, new LinearLayout.LayoutParams(-1, dp(48)));
        dd.addView(space(6));
        Button rm = button("Remove the custom driver files", SURF3);
        rm.setOnClickListener(v -> confirm("Remove all custom driver files?", "Remove", () -> { deleteTree(new File(root, "driver")); deleteTree(store); new File(root, DRIVER_FAILED).delete(); toast("Custom driver files removed"); show(5); }));
        dd.addView(rm, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(dd);

        LinearLayout br = card();
        br.addView(header("Mesa Turnip builds (GitHub)"));
        String chip = "";
        try { chip = android.os.Build.SOC_MODEL == null ? "" : android.os.Build.SOC_MODEL; } catch (Exception ignored) { }
        br.addView(text("Turnip builds for Adreno 8xx, including Adreno 840 (Snapdragon 8 Elite Gen 5, SM8850). Sources: "
                + "The412Banner/Banners-Turnip (A8xx, Banners-AIO), K11MCH1/AdrenoToolsDrivers (turnip_a8xx) and "
                + "StevenMXZ/Adreno-Tools-Drivers (Gen8). Your chip: " + (chip.isEmpty() ? "unknown" : chip) + ". "
                + "Get downloads the zip; tap Use above to make it active.", 12, DIM, 400));
        br.addView(space(8));
        drvLoadList(false);
        if (drvOffline) {
            TextView off = text("Offline: showing the saved list. Downloads need a connection.", 12, WARN, 700);
            off.setPadding(0, dp(4), 0, dp(6));
            br.addView(off);
        }
        Button ref = button("Refresh the driver list", SURF3);
        ref.setOnClickListener(v -> drvLoadList(true));
        br.addView(ref, new LinearLayout.LayoutParams(-1, dp(46)));
        JSONArray list = cachedArray("drivers.json");
        if (list == null || list.length() == 0) {
            br.addView(space(8));
            br.addView(text(drvTried ? "No builds loaded yet. Tap Refresh to try again." : "Loading the build list…", 13, DIM, 500));
        } else for (int i = 0; i < list.length(); i++) {
            JSONObject d = list.optJSONObject(i);
            if (d != null) br.addView(turnipRow(d));
        }
        content.addView(br);
    }

    /* ------------------------------------------------------------ state */
    File keysFile() { return new File(getFilesDir(), "prod.keys"); }       /* internal storage: this app only */
    boolean gameInstalled() {
        File romfs = new File(root, "romfs"), npdm = new File(root, "dump/base/exefs/main.npdm");
        String[] k = romfs.list();
        return k != null && k.length > 0 && npdm.exists();
    }
    String customDriverName() {
        File d = new File(root, "driver");
        if (driverLib(d, null) == null) return "none";          /* 0.6.4: an unusable package counts as none (stock) */
        try {
            String s = new String(readAll(new FileInputStream(new File(d, "meta.json"))), StandardCharsets.UTF_8);
            int i = s.indexOf("\"name\"");
            if (i >= 0) { int a = s.indexOf('"', s.indexOf(':', i) + 1), b2 = s.indexOf('"', a + 1); if (a > 0 && b2 > a) return s.substring(a + 1, b2); }
        } catch (Exception ignored) { }
        return "installed";
    }
    String driverStatus() {
        String n = customDriverName();
        boolean sys = "system".equals(new Ini(new File(config, "graphics.ini")).get("driver", "custom"));
        return n.equals("none") || sys ? "phone's own" : n;
    }
    boolean customDriverActive() { return !"phone's own".equals(driverStatus()); }

    /* 0.6.4, the custom driver guard. Measured cause of the v0.6.2 launch crash on the OnePlus CPH2747 (SM8850,
     * Android 17): the new Drivers tab could leave graphics.ini driver = custom with a Turnip driver package in
     * files/driver. The runtime (runtime/android/android_driver.c) then loads that driver instead of the phone's own;
     * the new Turnip builds are experimental on this phone and the game stops right after it starts. The launcher now:
     *  - checks the package before every start: meta.json libraryName (or the first .so) must name a real, 64-bit ARM
     *    (AArch64) shared library of a sane size, and meta.json minApi must not be newer than this Android;
     *  - writes a trial marker when the game starts with a custom driver, and GameActivity writes a clean-exit marker
     *    when the player leaves the game normally; if the game ended early without the clean-exit marker, the app
     *    switches to the phone's own driver (graphics.ini driver = system) and says so;
     *  - refuses to activate or download a package that fails the check. */
    static final String DRIVER_TRIAL = ".driver_trial", DRIVER_CLEAN = ".game_clean_exit", DRIVER_FAILED = ".driver_failed";

    /* Returns the library file name of a usable driver package in dir, or null; why[0] gets a short reason. */
    static String driverLib(File dir, String[] why) {
        if (dir == null || !dir.isDirectory()) { if (why != null) why[0] = "no driver folder"; return null; }
        String lib = "";
        int minApi = 0;
        File meta = new File(dir, "meta.json");
        if (meta.isFile()) {
            try {
                JSONObject o = new JSONObject(new String(readAll(new FileInputStream(meta)), StandardCharsets.UTF_8));
                lib = o.optString("libraryName", "").trim();
                minApi = o.optInt("minApi", 0);
            } catch (Exception ignored) { }
        }
        if (lib.isEmpty() || lib.contains("/") || lib.contains("\\")) {
            lib = "";
            File[] k = dir.listFiles();
            if (k != null) for (File f : k) if (f.isFile() && f.getName().endsWith(".so")) { lib = f.getName(); break; }
        }
        if (lib.isEmpty()) { if (why != null) why[0] = "no .so library in files/driver"; return null; }
        File f = new File(dir, lib);
        if (!f.isFile()) { if (why != null) why[0] = "the library " + lib + " named in meta.json is missing"; return null; }
        if (f.length() < 65536) { if (why != null) why[0] = lib + " is too small to be a Vulkan driver"; return null; }
        if (minApi > android.os.Build.VERSION.SDK_INT) { if (why != null) why[0] = "the driver needs Android API " + minApi + " or newer"; return null; }
        try (InputStream in = new FileInputStream(f)) {
            byte[] h = new byte[64];
            int n = 0;
            for (int r; n < 64 && (r = in.read(h, n, 64 - n)) >= 0; ) n += r;
            if (n < 64 || h[0] != 0x7f || h[1] != 'E' || h[2] != 'L' || h[3] != 'F' || h[4] != 2 || h[5] != 1
                    || (h[18] & 0xff) != 0xB7 || (h[19] & 0xff) != 0) {
                if (why != null) why[0] = lib + " is not a 64-bit ARM (AArch64) library";
                return null;
            }
        } catch (Exception e) { if (why != null) why[0] = "could not read " + lib; return null; }
        return lib;
    }

    void markDriverFailed(String note) {
        try (OutputStream o = new FileOutputStream(new File(root, DRIVER_FAILED))) { o.write((note + "\n").getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) { }
    }
    String driverFailedNote() {
        try { return new String(readAll(new FileInputStream(new File(root, DRIVER_FAILED))), StandardCharsets.UTF_8).trim(); }
        catch (Exception e) { return ""; }
    }
    /* Turns an unusable custom driver off (stock) before a start. Returns the reason when it changed a setting, else null. */
    String guardDriver() {
        File d = new File(root, "driver");
        if (!d.isDirectory()) return null;
        String[] why = new String[1];
        if (driverLib(d, why) != null) return null;
        Ini g = new Ini(new File(config, "graphics.ini"));
        if (!"system".equalsIgnoreCase(g.get("driver", "custom"))) g.set("driver", "system");
        markDriverFailed(driverLabel(d) + " (" + why[0] + ")");
        return why[0];
    }
    /* Every start of the game goes through here: the driver guard, then a trial marker when a custom driver is active. */
    void startGame() {
        guardDriver();
        File clean = new File(root, DRIVER_CLEAN), trial = new File(root, DRIVER_TRIAL);
        clean.delete();
        trial.delete();
        if (customDriverActive()) {
            try (OutputStream o = new FileOutputStream(trial)) {
                o.write((customDriverName() + "\n" + android.os.SystemClock.elapsedRealtime()).getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        }
        startActivity(new Intent(this, GameActivity.class));
    }
    /* Back on the launcher: a custom-driver start that ended early without GameActivity's clean-exit marker failed.
     * Switch to the phone's own driver (stock) so the next Play works. */
    private int trialTries;
    void driverTrialCheck() {
        if (root == null) return;
        File trial = new File(root, DRIVER_TRIAL);
        if (!trial.exists()) { trialTries = 0; return; }
        if (gameProcessAlive()) {                             /* the game's process may take a moment to end after a crash */
            if (trialTries++ < 30) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::driverTrialCheck, 1000);
            return;
        }
        trialTries = 0;
        String name = "the custom driver";
        long t0 = 0;
        try {
            String s = new String(readAll(new FileInputStream(trial)), StandardCharsets.UTF_8).trim();
            int nl = s.indexOf('\n');
            if (nl > 0) { name = s.substring(0, nl); try { t0 = Long.parseLong(s.substring(nl + 1).trim()); } catch (Exception ignored) { } }
            else if (!s.isEmpty()) name = s;
        } catch (Exception ignored) { }
        trial.delete();
        boolean clean = new File(root, DRIVER_CLEAN).exists();
        new File(root, DRIVER_CLEAN).delete();
        long ran = android.os.SystemClock.elapsedRealtime() - t0;
        if (clean || t0 <= 0 || ran < 0 || ran > 180000) return;       /* left normally, or a marker from an old start */
        new Ini(new File(config, "graphics.ini")).set("driver", "system");
        markDriverFailed(name + " (the game closed " + Math.max(1, ran / 1000) + " s after it started)");
        new AlertDialog.Builder(this).setTitle("Switched back to the phone's own driver")
            .setMessage("The game closed right after it started with the custom driver \"" + name + "\".\n\n"
                + "The app switched back to your phone's own graphics driver (stock). Tap Play to start the game again. "
                + "You can try another custom driver from the Drivers tab.")
            .setPositiveButton("OK", null).show();
    }

    /* ------------------------------------------------------------ small views: Material 3 Expressive */
    /* M3 Expressive press: a button shrinks a little and springs back. */
    void press(View v) {
        v.setOnTouchListener((x, e) -> {
            if (!x.isEnabled()) return false;
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                x.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start();
            } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                x.animate().scaleX(1f).scaleY(1f).setDuration(190)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.5f)).start();
            }
            return false;
        });
    }
    static int onColor(int bg) {
        double lum = 0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg);
        return lum > 140 ? DARK : TEXT;
    }
    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(22), dp(20), dp(22), dp(20));
        c.setBackground(round(CARD, 30));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(14));
        c.setLayoutParams(lp);
        return c;
    }
    TextView header(String s) { TextView t = text(s.toUpperCase(), 12, ACCENT, 800); t.setLetterSpacing(0.12f); t.setPadding(0, 0, 0, dp(8)); return t; }
    TextView note(String s) { TextView t = text(s, 12, DIM, 500); t.setPadding(dp(6), dp(8), dp(6), dp(6)); return t; }
    View statusLine(String k, String v, int col) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(5), 0, dp(5));
        r.addView(text(k, 14, DIM, 500), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(text(v, 14, col, 700));
        return r;
    }
    /* The manifest's versionName (bumped for every build handed out; CHANGELOG.md): on the launcher and in exported logs. */
    String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }
    TextView text(String s, int sp, int col, boolean bold) { return text(s, sp, col, bold ? 700 : 400); }
    TextView text(String s, int sp, int col, int weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(col);
        t.setTypeface(Typeface.create("sans-serif", weight));
        return t;
    }
    Button button(String s, int col) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        /* skoped fork, contrast fix: the text colour follows the state. Enabled: dark on a light pill (for example the
         * mint "Export save…" button), light on a dark pill. Disabled: pale text on a dark grey pill, never a light
         * text on a light pill. */
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{DIS_TXT, onColor(col)}));
        b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif", 700));
        b.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        bg.setCornerRadius(dp(27));
        bg.setColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{DIS_BG, col}));
        b.setBackground(bg);
        b.setPadding(dp(20), dp(6), dp(20), dp(6));
        b.setMinHeight(dp(50));
        press(b);
        return b;
    }
    View space(int h) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h))); return v; }
    GradientDrawable round(int col, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(col); g.setCornerRadius(dp(r)); return g; }
    /* M3 Expressive "connected button group": pill segments, the chosen one filled with the primary tone. */
    View choice(Ini ini, String key, String label, String[] vals, String[] names, String def, String help) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(12), 0, dp(6));
        row.addView(text(label, 15, TEXT, 700));
        LinearLayout seg = new LinearLayout(this);
        seg.setPadding(0, dp(8), 0, 0);
        String cur = ini.get(key, def);
        boolean known = false;
        for (String v : vals) known |= v.equalsIgnoreCase(cur);
        if (!known && key.equals("diagnostics")) cur = def;      /* a value from an older version (diagnostics = auto) */
        for (int i = 0; i < vals.length; i++) {
            final String v = vals[i];
            boolean on = v.equalsIgnoreCase(cur);
            TextView b = text(names[i], 13, on ? ON_ACCENT : TEXT, 700);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(8), dp(12), dp(8), dp(12));
            b.setBackground(round(on ? ACCENT : SURF3, 19));
            b.setOnClickListener(x -> { ini.set(key, v); show(tab); });
            press(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(i == 0 ? 0 : dp(5), 0, 0, 0);
            seg.addView(b, lp);
        }
        row.addView(seg);
        if (help != null) {
            TextView h = text(help, 12, DIM, 400);
            h.setPadding(0, dp(7), 0, 0);
            h.setLineSpacing(dp(2), 1f);
            row.addView(h);
        }
        return row;
    }

    View slider(Ini ini, String key, String label, int min, int max, int step, int defPct, String unit, float scale, String help) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(12), 0, dp(6));
        int cur = Math.round(parse(ini.get(key, String.valueOf(defPct * scale)), defPct * scale) / scale);
        cur = Math.max(min, Math.min(max, cur));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(label, 15, TEXT, 700), new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = text(cur + unit, 13, ON_PC, 800);
        val.setPadding(dp(11), dp(5), dp(11), dp(5));
        val.setBackground(round(PRIMARY_CONT, 14));
        head.addView(val);
        row.addView(head);
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / step);
        sb.setProgress((cur - min) / step);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(ACCENT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(SURF3));
        sb.setSplitTrack(false);
        sb.setPadding(dp(4), dp(8), dp(4), dp(8));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { val.setText((min + p * step) + unit); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) {
                float v = (min + s.getProgress() * step) * scale;
                ini.set(key, String.format(java.util.Locale.ROOT, "%.2f", v));
                show(tab);                          /* choices that name this value (presets) show whether they still match it */
            }
        });
        row.addView(sb);
        if (help != null) {
            TextView h = text(help, 12, DIM, 400);
            h.setPadding(0, dp(4), 0, 0);
            h.setLineSpacing(dp(2), 1f);
            row.addView(h);
        }
        return row;
    }

    View toggle(Ini ini, String key, String label, String on, String off, String def, String help) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(6));
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(TEXT);
        s.setTextSize(15);
        s.setTypeface(Typeface.create("sans-serif", 600));
        s.setChecked(on.equalsIgnoreCase(ini.get(key, def)));
        styleSwitch(s, getResources().getDisplayMetrics().density);
        s.setOnCheckedChangeListener((x, c) -> {
            ini.set(key, c ? on : off);
            fpsWarnUpdate(ini);
            if ("boost".equals(key) || "widescreen".equals(key)) show(tab);     /* the note under the choice follows the switch */
        });
        row.addView(s);
        if (help != null) {
            TextView h = text(help, 12, DIM, 400);
            h.setPadding(0, dp(2), 0, 0);
            h.setLineSpacing(dp(2), 1f);
            row.addView(h);
        }
        return row;
    }

    /* 0.2.8: a switch shows its state by its track: the accent colour when on, dark grey when off (one colour for both looked
     * the same either way); the thumb is white when on, light grey when off. Used by the in-game menu too. */
    static ColorStateList switchTrack() {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, 0xFF4A3D4A});
    }
    static ColorStateList switchThumb() {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{DARK, 0xFFB9A9B2});
    }
    /* The theme's track is drawn see-through, so the colour came out dull: a solid rounded bar of our own instead, tinted by state. */
    static void styleSwitch(Switch s, float density) {
        GradientDrawable t = new GradientDrawable();
        t.setShape(GradientDrawable.RECTANGLE);
        t.setColor(Color.WHITE);
        t.setCornerRadius(14 * density);
        t.setSize(Math.round(50 * density), Math.round(28 * density));
        s.setTrackDrawable(t);
        s.setTrackTintList(switchTrack());
        s.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        s.setThumbTintList(switchThumb());
    }
    /* 0.2.8: the yellow note under the FPS limit while it is below 60 and Steady game speed is off */
    TextView fpsWarn;
    void fpsWarnUpdate(Ini g) {
        if (fpsWarn == null || !g.file.getName().equals("graphics.ini")) return;
        float cap = parse(g.get("fps_cap", "60"), 60f);
        boolean st = "on".equalsIgnoreCase(g.get("steady_speed", "off")) || "on".equalsIgnoreCase(g.get("frame_generation", "off"));      /* frame generation keeps the speed itself */
        fpsWarn.setVisibility(cap > 0 && cap < 59.5f && !st ? View.VISIBLE : View.GONE);
    }

    static String size(int w, int h, float k) { return Math.round(w * k) + "x" + Math.round(h * k); }
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    /* Issue 9: the main APK is built for ARMv8.2 (LSE atomics) and an ARMv8.0 phone (Cortex-A53 / A73 cores: Snapdragon 680 and older)
     * crashed at start with SIGILL. The armv8.0 APK (SMO_ARCH=armv8.0, assets/arch.txt "armv8.0") runs there. */
    static String buildArch(android.content.Context c) {
        try (java.io.InputStream in = c.getAssets().open("arch.txt")) { byte[] b = new byte[32]; int n = in.read(b); return n > 0 ? new String(b, 0, n).trim() : "armv8.2"; }
        catch (Exception e) { return "armv8.2"; }
    }
    static boolean cpuHasAtomics() {               /* every core's Features line names "atomics"; true when it cannot be read */
        int lines = 0, with = 0;
        try (BufferedReader r = new BufferedReader(new java.io.FileReader("/proc/cpuinfo"))) {
            for (String l; (l = r.readLine()) != null; ) if (l.startsWith("Features")) { lines++; if ((" " + l + " ").contains(" atomics ")) with++; }
        } catch (Exception e) { return true; }
        return lines == 0 || with == lines;
    }
    boolean archOk() {
        if (!"armv8.2".equals(buildArch(this)) || cpuHasAtomics()) return true;
        new AlertDialog.Builder(this).setTitle("This phone needs the ARMv8.0 build")
            .setMessage("This phone's processor is ARMv8.0 (for example a Snapdragon 680 or older), and this APK needs a newer one: the game would close at once.\n\n"
                + "Download odyssey-" + versionName() + "-armv8.0.apk from the same release page and install it over this app. Your game files, settings and saves stay.")
            .setPositiveButton("OK", null).show();
        return false;
    }
    /* 0.4.3: the renderer needs Vulkan 1.3. A Retroid Pocket 4 Pro (Mali-G77, Vulkan 1.1.177) closed at once with only
     * "no usable Vulkan 1.3 device" in its log, which the player saw as a crash. With a custom driver installed and in use the
     * phone's own version says nothing, so the check is for the phone's own driver only; "Start anyway" in case the phone
     * declares less than its driver has. */
    void vulkanOk(Runnable start) {
        boolean custom = customDriverActive();
        boolean v13 = getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x403000);
        if (custom || v13) { start.run(); return; }
        String have = "an older Vulkan version";
        android.content.pm.FeatureInfo[] fs = getPackageManager().getSystemAvailableFeatures();
        if (fs != null) for (android.content.pm.FeatureInfo f : fs)
            if (android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(f.name)) have = "Vulkan " + (f.version >> 22) + "." + ((f.version >> 12) & 0x3ff);
        new AlertDialog.Builder(this).setTitle("This phone's graphics driver is too old")
            .setMessage("The game needs Vulkan 1.3, and this phone's own graphics driver offers " + have + ". The game will most likely close right after it starts.\n\n"
                + "A newer system update from the phone's maker may bring a newer driver. Snapdragon phones can also use a custom driver (Advanced, Graphics driver).\n\n"
                + "If you start it anyway and it closes, please send the logs (Advanced, Export logs): they list what the driver offers.")
            .setPositiveButton("Start anyway", (d, w) -> start.run()).setNegativeButton("Cancel", null).show();
    }
    /* 0.5.3, THE BENCHMARK (Advanced > Run benchmark; the game's side is runtime/android/smo_bench.c). Before: the save folder is
     * copied to bench_backup/save, an env.txt of the player's (rare) is kept as env.txt.bench, the benchmark's settings file is written
     * (a copy of graphics.ini with the fixed values added at the end: the last line of a key wins) and env.txt starts the game in
     * Cascade Kingdom with the scripted view. After (benchFinish, at every return to this screen while the marker is there and the
     * game's process is gone, so a crash or a reboot is covered too): the save folder is put back exactly, env.txt and the
     * benchmark's files are removed. */
    static final String BENCH_SEQ = "@draws:110-130/20 @until:0-100/30:Z/45 @draws:1000-1400/20";
    File benchMarker() { return new File(root, "bench_running"); }
    void benchStart() {
        new AlertDialog.Builder(this).setTitle("Run the benchmark?")
            .setMessage("The game starts in Cascade Kingdom and plays by itself for about 2 to 4 minutes, then returns here and shows the result. "
                + "Your save and settings are put back afterwards. Please don't touch the screen while it runs.")
            .setPositiveButton("Start", (d, w) -> {
                try {
                    File save = new File(root, "userdata/save"), bak = new File(root, "bench_backup/save");
                    deleteTree(new File(root, "bench_backup"));
                    bak.mkdirs();
                    File[] fs = save.listFiles();
                    if (fs != null) for (File f : fs) if (f.isFile()) copyFile(f, new File(bak, f.getName()));
                    File env = new File(config, "env.txt"), envKeep = new File(config, "env.txt.bench");
                    if (env.exists() && !envKeep.exists()) env.renameTo(envKeep);
                    File gi = new File(config, "graphics.ini"), bi = new File(config, "bench_graphics.ini");
                    String base = gi.exists() ? new String(readAll(new FileInputStream(gi)), StandardCharsets.UTF_8) : "";
                    try (FileOutputStream o = new FileOutputStream(bi)) {
                        o.write((base + "\n\n; the benchmark's fixed values (LauncherActivity.benchStart)\nresolution_scale = 1.00\nframe_generation = off\nfps_cap = 60\n"
                            + "steady_speed = off\nwidescreen = off\n").getBytes(StandardCharsets.UTF_8));
                    }
                    new File(root, "bench_result.txt").delete();
                    try (FileOutputStream o = new FileOutputStream(env)) {
                        o.write(("SMO_BENCH=1\nSMO_START_STAGE=WaterfallWorldHomeStage\nSMO_GRAPHICS_CONFIG=../config/bench_graphics.ini\nSMO_SEQ=" + BENCH_SEQ + "\n")
                            .getBytes(StandardCharsets.UTF_8));
                    }
                    try (FileOutputStream o = new FileOutputStream(benchMarker())) { o.write("1\n".getBytes(StandardCharsets.UTF_8)); }
                    startGame();
                } catch (Exception e) { toast("The benchmark could not start: " + e.getMessage()); benchFinishNow(); }
            }).setNegativeButton("Cancel", null).show();
    }
    private int benchTries;
    void benchFinish() {
        if (root == null || !benchMarker().exists()) return;
        if (gameProcessAlive()) {                         /* back here while the game's process is still ending: look again shortly */
            if (benchTries++ < 30) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::benchFinish, 1000);
            return;
        }
        benchTries = 0;
        benchFinishNow();
        if (new File(root, "bench_result.txt").exists()) benchShow();
        else toast("The benchmark ended without a result. Your save and settings are back.");
    }
    void benchFinishNow() {
        try {
            File save = new File(root, "userdata/save"), bak = new File(root, "bench_backup/save");
            if (bak.isDirectory()) {
                File[] cur = save.listFiles();
                if (cur != null) for (File f : cur) if (f.isFile()) f.delete();
                save.mkdirs();
                File[] fs = bak.listFiles();
                if (fs != null) for (File f : fs) copyFile(f, new File(save, f.getName()));
            }
            File env = new File(config, "env.txt"), envKeep = new File(config, "env.txt.bench");
            env.delete();
            if (envKeep.exists()) envKeep.renameTo(env);
            new File(config, "bench_graphics.ini").delete();
            deleteTree(new File(root, "bench_backup"));
        } catch (Exception e) { toast("Putting the save back failed: " + e.getMessage()); return; }
        benchMarker().delete();
    }
    void benchShow() {
        String s;
        try { s = new String(readAll(new FileInputStream(new File(root, "bench_result.txt"))), StandardCharsets.UTF_8); } catch (Exception e) { s = "No result."; }
        new AlertDialog.Builder(this).setTitle("Benchmark result").setMessage(s).setPositiveButton("OK", null)
            .setNeutralButton("Export…", (d, w) -> benchExportAsk()).show();
    }
    /* 0.5.3: the result as a file of its own to send (the user: easier than a screenshot of the dialog), with the phone's facts */
    void benchExportAsk() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, "odyssey-benchmark-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(new java.util.Date(new File(root, "bench_result.txt").lastModified())) + ".txt");
        startActivityForResult(i, REQ_BENCH);
    }
    void exportBench(Uri out) throws Exception {
        String r = new String(readAll(new FileInputStream(new File(root, "bench_result.txt"))), StandardCharsets.UTF_8);
        String info = "app " + appVersion() + "\nandroid " + android.os.Build.VERSION.RELEASE + " (api " + android.os.Build.VERSION.SDK_INT + ")\nphone "
            + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\nchip " + android.os.Build.SOC_MANUFACTURER + " " + android.os.Build.SOC_MODEL
            + "\ngraphics driver " + driverStatus() + "\nrun " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date(new File(root, "bench_result.txt").lastModified())) + "\n\n";
        try (OutputStream o = getContentResolver().openOutputStream(out)) { o.write((info + r).getBytes(StandardCharsets.UTF_8)); }
    }
    static void copyFile(File a, File b) throws java.io.IOException {
        try (InputStream in = new FileInputStream(a); OutputStream out = new FileOutputStream(b)) { pipe(in, out); }
    }
    String versionName() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }
    void confirm(String q, Runnable yes) { confirm(q, "Reset", yes); }
    void confirm(String q, String verb, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(q).setPositiveButton(verb, (d, w) -> yes.run()).setNegativeButton("Cancel", null).show();
    }

    /* 0.4.3: a dialog whose launcher screen was rebuilt (rotation, the system ending it) is no longer attached to a window, and
     * dismiss() then throws ("not attached to window manager"): a Retroid Pocket 4 Pro's launcher closed so after an import. */
    static void dismissSafely(AlertDialog d) { try { if (d.isShowing()) d.dismiss(); } catch (IllegalArgumentException ignored) { } }
    interface Work { void run() throws Exception; }
    void background(String what, Work w, Runnable done) {
        AlertDialog d = new AlertDialog.Builder(this).setMessage(what).setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            try { w.run(); } catch (Exception e) { err = e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> { dismissSafely(d); if (isFinishing() || isDestroyed()) return; if (fe != null) toast("Failed: " + fe); done.run(); });
        }).start();
    }

    static float parse(String s, float d) { try { return Float.parseFloat(s.trim()); } catch (Exception e) { return d; } }
    static void pipe(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }
    static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        try (InputStream i = in) { pipe(i, o); }
        return o.toByteArray();
    }
    static void deleteTree(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteTree(c);
        f.delete();
    }

    /* An ini file of the runtime: values read and set on their own lines, comments and order kept. */
    static class Ini {
        final File file;
        Ini(File f) { file = f; }
        List<String> lines() {
            List<String> l = new ArrayList<>();
            if (!file.exists()) return l;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                for (String s; (s = r.readLine()) != null; ) l.add(s);
            } catch (Exception ignored) { }
            return l;
        }
        static String keyOf(String line) {
            String t = line.trim();
            if (t.startsWith(";") || !t.contains("=")) return null;
            return t.substring(0, t.indexOf('=')).trim();
        }
        String get(String key, String def) {
            for (String s : lines()) if (key.equalsIgnoreCase(keyOf(s))) return s.substring(s.indexOf('=') + 1).trim();
            return def;
        }
        void remove(String key) {
            List<String> l = lines();
            if (!l.removeIf(s -> key.equalsIgnoreCase(keyOf(s)))) return;
            write(l);
        }
        void write(List<String> l) {
            file.getParentFile().mkdirs();
            try (OutputStream o = new FileOutputStream(file)) {
                for (String s : l) o.write((s + "\r\n").getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        }
        void set(String key, String value) {
            List<String> l = lines();
            boolean done = false;
            for (int i = 0; i < l.size(); i++) if (key.equalsIgnoreCase(keyOf(l.get(i)))) { l.set(i, key + " = " + value); done = true; }
            if (!done) l.add(key + " = " + value);
            write(l);
        }
    }
}
