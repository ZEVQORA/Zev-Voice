package com.zevqora.zevvoice;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** The app: one step per screen the first time, then the four main tabs. */
public final class SetupActivity extends Activity {
    static final String EXTRA_FOCUS_MIC = "com.zevqora.zevvoice.FOCUS_MIC";
    static final String EXTRA_FOCUS_ACCOUNT = "com.zevqora.zevvoice.FOCUS_ACCOUNT";
    private static final int MIC_REQUEST = 7, PICTURE_REQUEST = 8;
    enum Step { WELCOME, ENABLE, SELECT, MIC, ACCOUNT, TRY }
    private static final String[] TABS = {"Ярих", "Гар", "Хэв маяг", "Тохиргоо"};

    private Store store; private Account account; private ZevUi ui;
    private Scene.Sky sky; private FrameLayout stage; private Temuge temuge;
    /** Null once the set-up is finished. */
    Step step; int tab;
    private enum EntryPage { WELCOME, REGISTER, LOGIN, RESET }
    private EntryPage entry = EntryPage.WELCOME;
    private boolean single, askedMic; private String typedEmail = "";
    private Boolean wasReady; // what the open home screen was drawn with
    private final java.util.concurrent.ExecutorService network = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); ui = new ZevUi(this); store = new Store(this); account = account();
        FrameLayout root = new FrameLayout(this); sky = new Scene.Sky(ui); root.addView(sky, new FrameLayout.LayoutParams(-1, -1));
        stage = new FrameLayout(this); stage.setFocusableInTouchMode(true); root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                stage.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom));
            } else stage.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        getWindow().setStatusBarColor(0); getWindow().setNavigationBarColor(0);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | (ui.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        if (saved != null) {
            entry = EntryPage.valueOf(saved.getString("entry", "WELCOME"));
            typedEmail = saved.getString("email", ""); tab = saved.getInt("tab"); single = saved.getBoolean("single"); askedMic = saved.getBoolean("asked");
            String s = saved.getString("step"); step = s == null ? null : Step.valueOf(s);
        } else if (!asked(getIntent())) step = store.flag("welcomed", false) ? null : Step.WELCOME;
        show();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("entry", entry.name()); out.putString("email", typedEmail); out.putInt("tab", tab); out.putBoolean("single", single); out.putBoolean("asked", askedMic); out.putString("step", step == null ? null : step.name());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (asked(i)) show(); }
    /** The keyboard sends people here for one thing: the microphone or signing in. */
    private boolean asked(Intent i) {
        Step s = i.getBooleanExtra(EXTRA_FOCUS_MIC, false) ? Step.MIC : i.getBooleanExtra(EXTRA_FOCUS_ACCOUNT, false) ? Step.ACCOUNT : null;
        if (s == null || done(s)) return false;
        step = s; single = true; return true;
    }
    @Override protected void onDestroy() { stopSpeech(); network.shutdown(); if (answer != null) unregisterReceiver(answer); super.onDestroy(); }
    @SuppressWarnings("deprecation") @Override public void onBackPressed() {
        if (active) { stopSpeech(); return; }
        if ((step == Step.ACCOUNT || (step == null && tab == 3)) && !account.signedIn() && !account.waiting() && entry != EntryPage.WELCOME) {
            entry = entry == EntryPage.RESET ? EntryPage.LOGIN : EntryPage.WELCOME; show(); return;
        }
        if (step != null && !single && step != Step.WELCOME) { do step = Step.values()[step.ordinal() - 1]; while (step != Step.WELCOME && done(step)); show(); }
        else if (step == null && tab != 0) { tab = 0; show(); }
        else super.onBackPressed();
    }

    // ---- what is already set up ----

    private boolean enabled() {
        for (InputMethodInfo m : getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (getPackageName().equals(m.getPackageName()) && ZevKeyboard.class.getName().equals(m.getServiceName())) return true;
        return false;
    }
    private boolean selected() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return new ComponentName(this, ZevKeyboard.class).equals(id == null ? null : ComponentName.unflattenFromString(id));
    }
    private boolean systemVoice() { return SystemDictation.enabled(this); }
    private boolean microphone() { return (!systemVoice() || store.flag("systemVoiceConsent", false)) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    private boolean done(Step s) {
        switch (s) {
            case ENABLE: return enabled(); case SELECT: return selected(); case MIC: return microphone();
            case ACCOUNT: return TeamAuth.enabled(this) ? account.configured() && account.signedIn() : !account.configured() || account.signedIn(); default: return false;
        }
    }
    private void next() {
        if (single || step == Step.TRY) { finishSetup(); return; }
        do step = Step.values()[step.ordinal() + 1]; while (done(step));
        show();
    }
    private void finishSetup() { if (!single) store.set("welcomed", true); single = false; step = null; tab = 0; show(); }

    @Override protected void onResume() {
        super.onResume(); check(); share();
        if (account.waiting()) network.execute(() -> { String e = account.confirm(); if (e == null) runOnUiThread(this::entered); }); // back from the email
    }
    @Override protected void onPause() { stopSpeech(); super.onPause(); share(); }
    /** Takes over what the other devices changed, and gives them what changed here. */
    private void share() {
        if (account == null || !account.signedIn() || !Lists.due(store)) return;
        AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, account); network.execute(() -> Lists.sync(store, client::lists));
    }
    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if (focus) { check(); stage.postDelayed(this::check, 400); } } // the system may finish the switch a moment later
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { super.onRequestPermissionsResult(code, names, results); if (step == Step.MIC && !done(step)) show(); else check(); }
    /** Moves on by itself as soon as the system says the step is done. */
    private void check() {
        if (isDestroyed() || isFinishing()) return;
        if (step != null) { if (done(step)) { if (!single && temuge != null) temuge.cheer(); next(); } }
        else if (wasReady != null && wasReady != ready()) show();
    }
    private boolean ready() { return enabled() && selected() && microphone() && done(Step.ACCOUNT); }

    // ---- building blocks ----

    private LinearLayout stack() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private void add(LinearLayout host, View child, int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = ui.dp(top); host.addView(child, p); }
    private LinearLayout card(int radius) {
        LinearLayout v = stack(); v.setBackground(ui.shape(ui.panel, radius, false)); v.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20)); v.setElevation(ui.dp(3));
        if (Build.VERSION.SDK_INT >= 28) { v.setOutlineAmbientShadowColor(0xff022259); v.setOutlineSpotShadowColor(0xff022259); }
        return v;
    }
    private TextView title(String s, int size) {
        TextView t = ui.text(s, size, ui.fg, true); t.setTypeface(ui.bold); t.setLetterSpacing(-.035f); if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true); return t;
    }
    private TextView body(String s, int size) { TextView t = ui.text(s, size, ui.muted, false); t.setLineSpacing(0, 1.12f); return t; }
    private Button button(String caption, boolean main, Runnable click) {
        Button b = new Button(this); b.setText(caption); b.setTextSize(16); b.setAllCaps(false); b.setTypeface(ui.medium); b.setLetterSpacing(-.012f);
        b.setTextColor(main ? ui.onAccent : ui.fg); b.setMinimumHeight(ui.dp(main ? 56 : 50)); b.setMinHeight(0); b.setBackground(ui.touch(main ? ui.accent : ui.soft, 19, false));
        b.setOnClickListener(v -> click.run()); ui.springy(b); return b;
    }
    private Button quiet(String caption, Runnable click) { Button b = button(caption, false, click); b.setBackground(ui.touch(0, 19, false)); b.setTextColor(ui.link); return b; }
    private void toggle(LinearLayout host, String caption, String about, String name, boolean otherwise) { toggle(host, caption, about, name, otherwise, () -> {}); }
    private void toggle(LinearLayout host, String caption, String about, String name, boolean otherwise, Runnable then) {
        Switch s = new Switch(this); s.setText(caption); s.setTextSize(16); s.setTypeface(ui.medium); s.setTextColor(ui.fg); s.setMinHeight(ui.dp(52));
        s.setThumbTintList(tint(0xfff4f8ff, ui.dark ? ZevUi.BLUE : ui.link)); s.setTrackTintList(tint(0xff8299bd, ZevUi.BLUE)); s.setChecked(store.flag(name, otherwise)); s.setOnCheckedChangeListener((v, on) -> { store.set(name, on); then.run(); });
        add(host, s, 4); if (about != null) add(host, body(about, 13), 0);
    }
    private static android.content.res.ColorStateList tint(int off, int on) { return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{on, off}); }
    private EditText field(String hint) {
        EditText f = new EditText(this); f.setHint(hint); f.setTextSize(17); f.setTypeface(ui.regular); f.setTextColor(ui.fg); f.setHintTextColor(ui.muted); f.setSaveEnabled(false);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); f.setMinHeight(ui.dp(56)); f.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14)); f.setBackground(ui.shape(ui.soft, 18, false));
        f.setOnFocusChangeListener((v, on) -> { android.graphics.drawable.GradientDrawable g = ui.shape(ui.soft, 18, false); if (on) g.setStroke(ui.dp(2), ZevUi.BLUE); f.setBackground(g); });
        return f;
    }
    private EditText pad(String hint, int lines) {
        EditText f = field(hint); f.setGravity(Gravity.TOP); f.setMinLines(lines); f.setMaxLines(8);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); return f;
    }
    private LinearLayout brand(View end) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView badge = new ImageView(this); badge.setImageResource(R.drawable.zev_mark); badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); row.addView(badge, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
        TextView word = title("Zev Voice", 20); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = ui.dp(10); row.addView(word, p);
        if (end != null) row.addView(end); return row;
    }
    /** «Чөлөөтэй ярь. Хялбар бич.» with the second line in the site's blue. */
    private LinearLayout slogan(int size) {
        LinearLayout v = stack(); v.addView(title("Чөлөөтэй ярь.", size)); TextView two = title("Хялбар бич.", size); v.addView(two);
        two.setTextColor(ui.link); if (!ui.dark) two.addOnLayoutChangeListener((w, l, t, r, b, a, c, d, e) -> two.getPaint().setShader(new LinearGradient(0, 0, 0, b - t, 0xff1b8bf5, 0xff0759c4, Shader.TileMode.CLAMP)));
        return v;
    }

    // ---- screens ----

    private void show() {
        stopSpeech();
        if (result != null) draft = result.getText().toString();
        if (keyboardTrial != null) trial = keyboardTrial.getText().toString();
        result = keyboardTrial = null;
        sheet = null; preview = null; mic = null; elapsed = null;
        stage.setBackgroundColor(0);
        sky.setVisibility(step == null ? View.GONE : View.VISIBLE);
        account = account(); temuge = null; wasReady = null; stage.removeAllViews(); sky.scrolled(0);
        if (step == null) home(); else step();
        stage.requestFocus();
    }
    private ScrollView scroll(LinearLayout page) {
        ScrollView s = new ScrollView(this); s.setFillViewport(true); s.setClipToPadding(false); s.setVerticalScrollBarEnabled(false); s.addView(page); s.setOnScrollChangeListener((v, x, y, ox, oy) -> sky.scrolled(y)); return s;
    }
    private void step() {
        if (step == Step.ACCOUNT) {
            ImageView land = new ImageView(this);
            land.setImageResource(ui.dark ? R.drawable.sky_night : R.drawable.steppe);
            land.setScaleType(ImageView.ScaleType.CENTER_CROP);
            land.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            stage.addView(land, new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout page = stack(); page.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14)); stage.addView(scroll(page), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = brand(single || step == Step.WELCOME ? null : new Scene.Steps(ui, 5, step.ordinal())); top.setPadding(ui.dp(6), 0, ui.dp(6), 0); page.addView(top, new LinearLayout.LayoutParams(-1, ui.dp(44)));
        temuge = new Temuge(ui); LinearLayout.LayoutParams art = new LinearLayout.LayoutParams(-1, 0, 1);
        if (step == Step.WELCOME) {
            LinearLayout words = slogan(Math.min(43, getResources().getConfiguration().screenWidthDp / 9)); words.setPadding(ui.dp(6), ui.dp(18), 0, 0); page.addView(words);
            TextView lead = body(systemVoice() ? "Монгол, англиар шивээрэй. Яриа таних боломж нь таны утас болон сонгосон хэлнээс хамаарна." : "Ярьж эсвэл бичээд, шалгаад, өөрөө оруулна. Монгол, англи хольж болно.", 17); lead.setTextColor(ui.fg); lead.setPadding(ui.dp(6), ui.dp(10), ui.dp(24), 0); page.addView(lead);
            temuge.setMinimumHeight(ui.dp(110)); page.addView(temuge, art); page.addView(new Scene.Bubble(ui)); Button go = button("Эхлэх", true, this::next); add(page, go, 8);
            ZevUi.rise(words, ui.dp(26), 60); ZevUi.rise(lead, ui.dp(26), 150); ZevUi.rise(go, ui.dp(30), 320); return;
        }
        temuge.pose(step == Step.MIC ? Temuge.Pose.LISTEN : step == Step.TRY ? Temuge.Pose.HAPPY : step == Step.SELECT ? Temuge.Pose.THINK : Temuge.Pose.WINK);
        if (step == Step.ACCOUNT && entry != EntryPage.WELCOME) temuge.pose(Temuge.Pose.THINK);
        temuge.setMinimumHeight(ui.dp(step == Step.ACCOUNT ? 90 : 130)); page.addView(temuge, art);
        LinearLayout sheet = card(30); page.addView(sheet, new LinearLayout.LayoutParams(-1, -2)); String app = String.valueOf(getApplicationInfo().loadLabel(getPackageManager()));
        switch (step) {
            case ENABLE:
                explain(sheet, "Zev гараа асаая", "Нээгдэх жагсаалтаас «" + app + "»-ыг асаагаад буцаж ирээрэй. Android гар бүрт ижил анхааруулга гаргадаг. Zev бичсэнийг чинь хадгалахгүй.");
                add(sheet, button("Тохиргоо нээх", true, () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))), 18); break;
            case SELECT:
                explain(sheet, "Zev гараа сонгоё", "Гарч ирэх жагсаалтаас «" + app + "»-ыг сонго. Дараа нь хүссэн үедээ өөр гар руу сольж болно.");
                add(sheet, button("Гар сонгох", true, () -> getSystemService(InputMethodManager.class).showInputMethodPicker()), 18); break;
            case MIC:
                boolean refused = askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
                explain(sheet, "Микрофоноо асаая", refused ? "Зөвшөөрөл хаалттай байна. Тохиргооны Permissions хэсгээс Microphone-ыг зөвшөөрнө үү."
                        : systemVoice() ? "Zev товчийг дарахад утасны яриа таних үйлчилгээ ажиллана. Үйлчилгээ үзүүлэгч дууг өөрийн серверт илгээж болно. Хэлний дэмжлэг нь утаснаас хамаарна. Зөвшөөрөхгүй бол шивж болно."
                        : "Цэнхэр Zev товчийг дарсан үед л сонсоно. Дууг Zev серверээр дамжуулан Google Gemini боловсруулна. Багийн туршилтад зөвхөн хувийн мэдээлэлгүй жишээ ашиглаарай.");
                add(sheet, button(refused ? "Тохиргоо нээх" : "Зөвшөөрөх", true, this::askMicrophone), 18); add(sheet, quiet("Одоо биш", this::next), 4); break;
            case ACCOUNT:
                signIn(sheet); add(sheet, quiet("Нэвтрэхгүйгээр гар ашиглах", this::next), 4); break;
            case TRY:
                explain(sheet, "Одоо туршаад үз", "Талбар дээр дар. Цэнхэр товчоор ярь, эсвэл EN гараар «sainuu» гэж бичээд санал болгосныг сонго."); add(sheet, pad("Энд бичиж үз…", 2), 14);
                add(sheet, button("Бэлэн боллоо", true, this::next), 12); break;
            default:
        }
        ZevUi.rise(sheet, ui.dp(90), 0);
    }
    private void explain(LinearLayout sheet, String title, String text) { sheet.addView(title(title, 27)); add(sheet, body(text, 16), 8); }

    private static final int[] ICONS = {R.drawable.tab_voice, R.drawable.tab_keyboard,
            R.drawable.tab_style, R.drawable.tab_settings};
    private static final int KEYBOARD = 1, STYLE = 2, SETTINGS = 3;
    private AppDictation dictation;
    private LinearLayout sheet;
    private EditText result;
    private VoiceButton mic;
    private TextView elapsed;
    private String draft = "", trial = "";
    private boolean active;

    private void home() {
        wasReady = ready();
        int surface = ui.dark ? 0xff0a1d35 : 0xfff2f7fc;
        stage.setBackgroundColor(surface);
        LinearLayout page = stack();
        ScrollView list = scroll(page);
        FrameLayout.LayoutParams space = new FrameLayout.LayoutParams(-1, -1);
        space.bottomMargin = ui.dp(80);
        stage.addView(list, space);
        if (tab == 0) {
            homeTab(page, list);
        } else {
            page.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(20));
            LinearLayout header = new LinearLayout(this);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(title(TABS[tab], 30), new LinearLayout.LayoutParams(0, -2, 1));
            header.addView(help());
            add(page, header, 0);
            if (tab == KEYBOARD) keyboardTab(page);
            else if (tab == STYLE) styleTab(page);
            else settingsTab(page);
            ZevUi.rise(page, ui.dp(10), 0);
        }
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(ui.panel);
        nav.setElevation(ui.dp(2));
        nav.setPadding(ui.dp(5), ui.dp(8), ui.dp(5), ui.dp(6));
        stage.addView(nav, new FrameLayout.LayoutParams(-1, ui.dp(80), Gravity.BOTTOM));
        for (int i = 0; i < TABS.length; i++) {
            boolean selected = i == tab;
            int to = i, tint = selected ? ui.link : ui.muted;
            LinearLayout item = stack(); item.setGravity(Gravity.CENTER);
            ImageView glyph = new ImageView(this);
            glyph.setImageResource(ICONS[i]); glyph.setColorFilter(tint);
            glyph.setPadding(0, ui.dp(5), 0, ui.dp(5));
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (selected) glyph.setBackground(ui.shape(ui.soft, 18, false));
            item.addView(glyph, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(34)));
            TextView caption = ui.text(TABS[i], 14, tint, selected);
            if (selected) caption.setTypeface(ui.bold);
            caption.setGravity(Gravity.CENTER); caption.setSingleLine(true);
            caption.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            Runnable open = () -> {
                if (tab == to) return;
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(stage.getWindowToken(), 0);
                tab = to; show();
            };
            item.setContentDescription(TABS[i]); item.setSelected(selected); item.setFocusable(true);
            item.setOnClickListener(v -> open.run());
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            caption.setOnClickListener(v -> open.run());
            item.addView(caption, new LinearLayout.LayoutParams(-1, ui.dp(26)));
            nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    private View help() {
        android.widget.ImageButton b = new android.widget.ImageButton(this);
        b.setImageResource(R.drawable.tab_help); b.setColorFilter(ui.fg);
        b.setContentDescription("Заавар");
        b.setBackground(ui.touch(ui.dark ? ui.panel : 0xd9ffffff, 24, false));
        b.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        b.setOnClickListener(v -> {
            if (active) { toast("Эхлээд яриагаа дуусгаарай"); return; }
            new android.app.AlertDialog.Builder(this)
                .setTitle("Хэрхэн ашиглах вэ?")
                .setMessage("Цэнхэр микрофон дээр дарж ярина. Дуусаад улаан товчийг дараарай.\n\nБичвэрээ шалгаад «Хуулах» дээр дарна. Чат руу автоматаар илгээхгүй.\n\n«Гар» цэснээс Zev гарыг асааж, өнгө, байрлалыг нь сонгоорой.")
                .setPositiveButton("Ойлголоо", null).show();
        });
        return b;
    }

    private void homeTab(LinearLayout page, ScrollView list) {
        FrameLayout hero = new FrameLayout(this);
        ImageView land = new ImageView(this);
        land.setImageResource(ui.dark ? R.drawable.sky_night : R.drawable.steppe);
        land.setScaleType(ImageView.ScaleType.CENTER_CROP);
        land.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(land, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = brand(help());
        top.setPadding(ui.dp(21), ui.dp(10), ui.dp(21), 0);
        hero.addView(top, new FrameLayout.LayoutParams(-1, ui.dp(54)));
        temuge = new Temuge(ui);
        FrameLayout.LayoutParams art = new FrameLayout.LayoutParams(-1, -1);
        art.setMargins(ui.dp(44), ui.dp(64), ui.dp(44), ui.dp(53));
        hero.addView(temuge, art);
        page.addView(hero, new LinearLayout.LayoutParams(-1, ui.dp(340)));

        sheet = stack(); sheet.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg = ui.shape(ui.panel, 0, false);
        float r = ui.dp(36); bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        sheet.setBackground(bg); sheet.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.topMargin = -ui.dp(40);
        page.addView(sheet, at);
        LinearLayout controls = sheet;
        list.addOnLayoutChangeListener((v, l, t, right, bottom, ol, ot, or, ob) -> {
            int height = bottom - t;
            int scene = Math.max(ui.dp(174), Math.min(Math.round(height * .46f), height - ui.dp(322)));
            ViewGroup.LayoutParams p = hero.getLayoutParams();
            if (p.height != scene + ui.dp(40)) { p.height = scene + ui.dp(40); hero.setLayoutParams(p); }
            int minimum = Math.max(ui.dp(322), height - scene);
            if (controls.getMinimumHeight() != minimum) controls.setMinimumHeight(minimum);
        });
        idle();
        LinearLayout more = stack();
        more.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(22));
        page.addView(more);
        LinearLayout news = stack(); more.addView(news);
        if (updates == null) network.execute(() -> {
            Updater u = Updater.look(this, store);
            if (u != null) runOnUiThread(() -> {
                if (!isDestroyed()) { updates = u; if (news.isAttachedToWindow()) newVersion(news); }
            });
        }); else newVersion(news);
        if (!systemVoice() && account.configured() && account.signedIn()) month(more);
        if (!ready()) {
            LinearLayout left = card(24); add(more, left, 10); left.addView(title("Тохиргоогоо дуусгах", 20));
            String[] names = {"Гар асаах", "Гар сонгох", "Микрофон зөвшөөрөх", "Нэвтрэх"};
            for (int i = 0; i < names.length; i++) {
                Step next = Step.values()[i + 1];
                if (!done(next)) add(left, button(names[i], left.getChildCount() == 1, () -> setup(next)), 10);
            }
        }
        LinearLayout zev = card(24); add(more, zev, 14); zev.addView(title("Гар дээр «Зэв ээ» гэж хэлээрэй", 19));
        add(zev, body("«Зэв ээ, илүү зөөлөн болго»\n«Зэв ээ, англиар орчуул»\n«Зэв ээ, энэ юу гэсэн үг вэ?»", 15), 8);
    }

    private void setup(Step target) { step = target; single = true; show(); }

    private TextView center(TextView t, int margin) {
        t.setGravity(Gravity.CENTER); add(sheet, t, margin); return t;
    }

    private void idle() {
        active = false;
        sheet.removeAllViews();
        mic = null; elapsed = null;
        temuge.pose(draft.isEmpty() ? Temuge.Pose.WINK : Temuge.Pose.HAPPY);
        if (!draft.isEmpty()) {
            LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(title("Бичвэр бэлэн", 23), new LinearLayout.LayoutParams(0, -2, 1));
            Button clear = quiet("×", () -> { draft = ""; idle(); });
            clear.setContentDescription("Бичвэр арилгах"); clear.setTextSize(24);
            head.addView(clear, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            add(sheet, head, 0);
            result = pad("Бичвэр", 4); result.setText(draft); add(sheet, result, 10);
            LinearLayout actions = new LinearLayout(this); add(sheet, actions, 16);
            actions.addView(button("Дахин ярих", false, this::startSpeech), new LinearLayout.LayoutParams(0, ui.dp(54), 1));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, ui.dp(54), 1); gap.leftMargin = ui.dp(8);
            actions.addView(button("Хуулах", true, () -> copy(result)), gap);
            return;
        }
        result = null;
        center(title("Ярихад бэлэн", 27), 0);
        center(body("Микрофон дээр дараад яриарай", 16), 5);
        voiceButton(false);
        Button language = button(languageNames()[english() ? 1 : 0] + "   ⌄", false, this::languagePicker);
        language.setTextSize(16);
        language.setBackground(ui.touch(ui.panel, 24, true));
        language.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        sheet.addView(language, new LinearLayout.LayoutParams(-2, ui.dp(48)));
    }

    private void copy(EditText text) {
        if (text == null || text.length() == 0) { toast("Хуулах бичвэр алга"); return; }
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Zev Voice", text.getText().toString()));
        if (Build.VERSION.SDK_INT < 33) toast("Хууллаа");
        if (temuge != null) temuge.cheer();
    }

    private void voiceButton(boolean listening) {
        mic = new VoiceButton(ui, listening);
        mic.setOnClickListener(v -> {
            if (listening) { v.setEnabled(false); dictation.finish(); }
            else startSpeech();
        });
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, ui.dp(146));
        at.topMargin = at.bottomMargin = ui.dp(13);
        sheet.addView(mic, at);
    }

    private String[] languageNames() { return new String[]{"🇲🇳  Монгол хэл", "🇬🇧  Англи хэл"}; }
    private String languageKey() { return systemVoice() ? "speechEnglish" : "appEnglish"; }
    private boolean english() { return store.flag(languageKey(), false); }
    private void languagePicker() {
        new android.app.AlertDialog.Builder(this).setTitle(systemVoice() ? "Ярих хэл" : "Бичвэрийн хэл")
                .setSingleChoiceItems(languageNames(), english() ? 1 : 0, (d, index) -> {
                    store.set(languageKey(), index == 1); d.dismiss(); idle();
                }).show();
    }

    private void startSpeech() {
        if (active) return;
        if (!microphone()) { setup(Step.MIC); return; }
        boolean debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String base = meta("ZEV_API_BASE_URL");
        if (!systemVoice()) {
            if (!done(Step.ACCOUNT)) { setup(Step.ACCOUNT); return; }
            if (AsrClient.check(base, debug) != null || (!debug && !account.configured())) {
                toast("Энэ хувилбарт яриа таних сервер тохируулаагүй."); return;
            }
        }
        if (result != null) draft = result.getText().toString();
        result = null;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(stage.getWindowToken(), 0);
        active = true;
        sheet.removeAllViews();
        temuge.pose(Temuge.Pose.LISTEN);
        center(title("Сонсож байна…", 27), 0);
        elapsed = center(body("0:00", 16), 4);
        voiceButton(true);
        sheet.addView(quiet("Цуцлах", this::stopSpeech), new LinearLayout.LayoutParams(-2, ui.dp(48)));
        dictation = new AppDictation(store, new AppDictation.Screen() {
            public void meter(float level, long ms) {
                if (mic == null || elapsed == null) return;
                mic.push(level);
                int s = (int)(ms / 1000);
                elapsed.setText(s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60);
            }
            public void processing() {
                temuge.pose(Temuge.Pose.THINK); mic = null; elapsed = null;
                sheet.removeAllViews();
                center(title("Бичвэр болгож байна…", 22), 0);
                sheet.addView(new android.widget.ProgressBar(SetupActivity.this), new LinearLayout.LayoutParams(ui.dp(56), ui.dp(90)));
                sheet.addView(quiet("Цуцлах", SetupActivity.this::stopSpeech));
            }
            public void result(String value, String warning) {
                draft = value; idle();
                if (!warning.isEmpty()) toast(warning);
            }
            public void failed(String message) { idle(); toast(message); }
        });
        dictation.start(this, base, account.configured() ? account : null, debug, english());
    }

    private void stopSpeech() {
        if (dictation != null) { dictation.cancel(); dictation = null; }
        if (active) idle();
    }

    private EditText keyboardTrial;
    private void keyboardTab(LinearLayout page) {
        LinearLayout note = card(22); add(page, note, 14);
        note.addView(body("Доорх талбарт дарж, бичиж үзээрэй.", 16));
        keyboardTrial = pad("Энд бичээрэй…", 3); keyboardTrial.setText(trial);
        add(note, keyboardTrial, 12);
        LinearLayout tools = new LinearLayout(this); add(note, tools, 6);
        EditText test = keyboardTrial;
        tools.addView(quiet("Хуулах", () -> copy(test)), new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(quiet("Цэвэрлэх", () -> test.setText("")), new LinearLayout.LayoutParams(0, -2, 1));
        if (!enabled()) add(note, button("Гар асаах", true, () -> setup(Step.ENABLE)), 8);
        else add(note, button("Гар сонгох", false, () -> getSystemService(InputMethodManager.class).showInputMethodPicker()), 8);
        keyboardLook(page);
        keyboardOptions(page);
    }

    private Updater updates; private String updating = ""; private android.content.BroadcastReceiver answer;
    /** A new version is on our site: one tap puts it in. Settings, own words and the sign-in stay. */
    private void newVersion(LinearLayout place) {
        place.removeAllViews(); LinearLayout c = card(26); add(place, c, 6); c.addView(title("Шинэ хувилбар " + updates.version, 20));
        add(c, body("Тохиргоо, үгс, нэвтрэлт чинь хэвээр үлдэнэ. Дуусахад апп хаагдана, дахин нээгээрэй.", 14), 3); Button go = button(updating.isEmpty() ? "Шинэчлэх" : updating, true, () -> {}); add(c, go, 12);
        go.setOnClickListener(v -> {
            if (!updating.isEmpty()) return;
            if (!Updater.allowed(this)) { toast("Zev Voice-д зөвшөөрөл өгөөд буцаж ирээрэй"); Updater.allow(this); return; }
            Runnable failed = () -> { updating = ""; go.setText("Шинэчлэх"); toast("Шинэчилж чадсангүй. Дахин оролдоорой"); }; if (answer == null) answer = Updater.listen(this, failed);
            updating = "Татаж байна…"; go.setText(updating); Updater u = updates;
            network.execute(() -> { String wrong = u.install(this, n -> runOnUiThread(() -> { updating = "Татаж байна… " + n + "%"; go.setText(updating); })); runOnUiThread(() -> { if (wrong != null) { updating = ""; go.setText("Шинэчлэх"); toast(wrong); } else { updating = "Суулгаж байна…"; go.setText(updating); } }); });
        });
    }
    /** How full the month is: what we already know at once, then what the server says now. */
    private void month(LinearLayout page) {
        LinearLayout c = card(26); add(page, c, 14); LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); c.addView(top);
        top.addView(title("Энэ сарын хэрэглээ", 20), new LinearLayout.LayoutParams(0, -2, 1)); TextView plan = ui.text("", 13, ui.onAccent, true); plan.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(5)); plan.setBackground(ui.shape(ui.accent, 13, false)); top.addView(plan);
        TextView share = title("", 34); add(c, share, 6); FrameLayout bar = new FrameLayout(this); bar.setBackground(ui.shape(ui.soft, 5, false)); bar.setClipToOutline(true); LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, ui.dp(10)); at.topMargin = ui.dp(8); c.addView(bar, at);
        View full = new View(this); full.setPivotX(0); full.setScaleX(0); bar.addView(full, new FrameLayout.LayoutParams(-1, -1)); TextView line = body("", 14); add(c, line, 10);
        java.util.function.Consumer<Usage> draw = u -> {
            plan.setText(u == null ? "" : u.name()); plan.setVisibility(u == null ? View.INVISIBLE : View.VISIBLE); share.setText(u == null ? "–" : u.percent + "%"); line.setText(u == null ? "Интернэтэд холбогдоход харагдана." : u.line());
            if (u == null) return; full.setBackground(ui.shape(u.low() ? 0xffecbf5c : ZevUi.BLUE, 5, false)); float to = Math.max(.02f, u.percent / 100f);
            if (ZevUi.motion()) full.animate().scaleX(to).setDuration(700).setInterpolator(ZevUi.OUT); else full.setScaleX(to);
        };
        draw.accept(store.usage());
        String base = meta("ZEV_API_BASE_URL"); if (AsrClient.check(base, (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) != null) return;
        AsrClient client = new AsrClient(base, 10_000, 15_000, false, account);
        network.execute(() -> { Usage u = client.ask(); if (u != null) { store.usage(u); runOnUiThread(() -> { if (!isDestroyed() && c.isAttachedToWindow()) draw.accept(u); }); } });
    }
    private void styleTab(LinearLayout page) {
        LinearLayout options = card(22); add(page, options, 12);
        options.addView(title("Таны яриаг яаж бичих вэ?", 20));
        int tone = store.number("appTone", 0);
        boolean latin = store.flag("appLatin", false);
        String[] names = {"Өдөр тутмын", "Албан", "Дотно"};
        String[] captions = {"Ярьсан хэвээр нь бичнэ", "Өгүүлбэрийг цэгцэлнэ", "Төгсгөлийн цэгийг хасна"};
        for (int i = 0; i < names.length; i++) {
            if (systemVoice() && i == 1) continue;
            int index = i;
            android.widget.RadioButton item = new android.widget.RadioButton(this);
            item.setText(names[i]); item.setTypeface(ui.medium); item.setTextSize(17);
            item.setTextColor(ui.fg); item.setChecked(i == tone);
            item.setButtonTintList(tint(ui.muted, ui.link));
            item.setMinHeight(ui.dp(44));
            item.setOnClickListener(v -> { store.number("appTone", index, true); show(); });
            add(options, item, 6);
            TextView note = body(captions[i], 14); note.setPadding(ui.dp(32), 0, 0, 0);
            add(options, note, 0);
        }
        LinearLayout sample = stack(); sample.setBackground(ui.shape(ui.soft, 16, false));
        sample.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14)); add(options, sample, 18);
        sample.addView(ui.text("Жишээ", 14, ui.link, true));
        String phrase = tone == 1 ? "Маргааш 10 цагт уулзъя." : "Маргааш арван цагт уулзъя.";
        add(sample, ui.text(AppWriting.format(phrase, tone, latin), 17, ui.fg, false), 5);
        toggle(options, "Латин үсгээр бичих", "Энэ сонголт аппын «Ярих» хэсэгт үйлчилнэ.", "appLatin", false, this::show);

        LinearLayout c = card(26); add(page, c, 10); c.addView(title("Таны бичдэгээр", 20));
        add(c, body("Жишээ нь, «байна» гэдгийг bna эсвэл baina гэж бичдэгийг тань сурна.", 16), 8);
        toggle(c, "Хэв маягийг минь сур", "Утсан дотор шифрлэж хадгална. Чатын бичвэр хадгалахгүй, бусдын мессежийг уншихгүй. Нууц үг, incognito талбарт ажиллахгүй.", "learn", false);
        add(c, title("Чатын хэв маяг", 20), 18);
        add(c, body("Чиний өмнөөс хариу бичихдээ наснаас чинь эхэлнэ. «Минь сур» асаалттай бол явуулсан 5 мессежийн дараа чиний өөрийн хэв маяг орлоно.", 13), 2); ages(c);
        add(c, button("Сурсныг арилгах", false, () -> { store.remove("style"); store.set("wipe", true); toast("Арилгалаа"); }), 16);
        mySnippets(page);
        myWords(page);
        everywhere(page);
    }
    /** The user's age, for how a reply in their name begins. Another tap takes it back. It stays on the phone. */
    private void ages(LinearLayout c) {
        LinearLayout row = new LinearLayout(this); String[] names = {"13–17", "18–24", "25–39", "40+"}; Button[] all = new Button[names.length];
        Runnable draw = () -> { for (int i = 0; i < all.length; i++) { boolean on = store.number("age", 0) == i + 1; all[i].setSelected(on); all[i].setBackground(ui.shape(on ? ui.link : ui.soft, 18, false)); all[i].setTextColor(on ? (ui.dark ? 0xff022259 : 0xffffffff) : ui.fg); } };
        for (int i = 0; i < names.length; i++) {
            int n = i + 1; Button b = button(names[i], false, () -> { store.number("age", store.number("age", 0) == n ? 0 : n, false); draw.run(); }); b.setTextSize(15); b.setPadding(0, 0, 0, 0); all[i] = b;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(48), 1); if (i > 0) p.leftMargin = ui.dp(6); row.addView(b, p);
        }
        add(c, row, 8); draw.run();
    }
    /** Own words and short phrases on the user's other devices. Off until they say so. */
    private void everywhere(LinearLayout page) {
        if (account == null) return;
        LinearLayout c = card(26); add(page, c, 14); c.addView(title("Бүх төхөөрөмж дээрээ", 25));
        toggle(c, "Миний үгс, товч үгийг ижил байлгах", "Асаавал энэ хоёр жагсаалт таны бүртгэлд хадгалагдаж, зөвхөн таны төхөөрөмжүүдэд очно. Унтраавал серверээс арчина. Чат, ярьсан зүйл орохгүй.", "sync", false, () -> {
            boolean on = store.flag("sync", false); AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, account);
            network.execute(() -> {
                boolean done = on ? Lists.sync(store, client::lists) : client.lists(null) != null; if (!on || !done) store.remove("common");
                runOnUiThread(() -> { if (isDestroyed()) return; if (on && !done) store.set("sync", false); toast(!done ? "Одоо болсонгүй. Дараа дахин оролдоно уу" : on ? "Ижил боллоо" : "Серверээс арчлаа"); show(); });
            });
        });
    }
    /** Names and terms: the recognizer gets them as a hint, and what it still hears wrong is written the user's way. */
    private void myWords(LinearLayout page) {
        LinearLayout c = card(26); add(page, c, 14); c.addView(title("Миний үгс", 25));
        add(c, body("Нэр, нэр томьёогоо нэг удаа зааж өг. Ярихад чинь таних систем эдгээрийг анхаарна. Утсан дотор шифрлэж хадгална, ярих үед серверт зөвлөмж болгож явуулна.", 16), 8);
        EditText write = field("Зөв бичлэг: Claude"), heard = field("Буруу сонсдог бол: клауд"); add(c, write, 14); add(c, heard, 8);
        for (EditText f : new EditText[]{write, heard}) { f.setSingleLine(true); f.setInputType(InputType.TYPE_CLASS_TEXT); }
        LinearLayout list = stack(); Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            list.removeAllViews(); Words w = Words.decode(store.secret("words"));
            for (String[] p : w.pairs) { String shown = p[0].equals(p[1]) ? p[1] : p[0] + " → " + p[1]; Button b = button(shown + "   ✕", false, () -> { Words now = Words.decode(store.secret("words")); now.pairs.removeIf(q -> q[0].equals(p[0])); store.secret("words", now.encode()); store.number("synced", 0, false); draw[0].run(); }); b.setContentDescription(shown + ". Арилгах"); b.setTextSize(15); add(list, b, 6); }
        };
        add(c, button("Нэмэх", true, () -> { Words w = Words.decode(store.secret("words")); if (!w.add(heard.getText().toString(), write.getText().toString())) { toast("Зөв бичлэгээ бичээрэй"); return; } if (!store.secret("words", w.encode())) toast("Хадгалж чадсангүй"); store.number("synced", 0, false); write.setText(""); heard.setText(""); write.requestFocus(); draw[0].run(); }), 10);
        add(c, list, 6); draw[0].run();
    }
    /** Said for short, written in full. Kept on the phone, encrypted, and never sent to the recognizer. */
    private void mySnippets(LinearLayout page) {
        LinearLayout c = card(26); add(page, c, 14); c.addView(title("Товч үг", 25));
        add(c, body("Богинохон хэлэхэд бүтэн бичвэр орно: «миний хаяг» гэхэд хаяг чинь. Утсанд шифрлэж хадгална, таних системд явуулахгүй.", 16), 8);
        EditText say = field("Ингэж хэлнэ: миний хаяг"), full = field("Энэ орно: Сүхбаатар дүүрэг, 1-р хороо…"); add(c, say, 14); add(c, full, 8);
        say.setSingleLine(true); say.setInputType(InputType.TYPE_CLASS_TEXT); full.setSingleLine(false); full.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE); full.setMaxLines(5);
        LinearLayout list = stack(); Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            list.removeAllViews();
            for (String[] p : Snippets.decode(store.secret("snippets")).all) {
                String shown = p[0] + " → " + (p[1].length() > 40 ? p[1].substring(0, 40) + "…" : p[1]).replace('\n', ' ');
                Button b = button(shown + "   ✕", false, () -> { Snippets now = Snippets.decode(store.secret("snippets")); now.all.removeIf(q -> q[0].equals(p[0])); store.secret("snippets", now.encode()); store.number("synced", 0, false); draw[0].run(); });
                b.setContentDescription(shown + ", арилгах"); add(list, b, 8);
            }
        };
        add(c, button("Нэмэх", true, () -> { Snippets s = Snippets.decode(store.secret("snippets")); if (!s.add(say.getText().toString(), full.getText().toString())) { toast("Хоёуланг нь бөглөөрэй"); return; } if (!store.secret("snippets", s.encode())) toast("Хадгалж чадсангүй"); store.number("synced", 0, false); say.setText(""); full.setText(""); draw[0].run(); }), 10);
        add(c, list, 6); draw[0].run();
    }
    private void settingsTab(LinearLayout page) {
        LinearLayout a = card(26); add(page, a, 10); a.addView(title(systemVoice() ? "Яриа таних хэл" : "Бүртгэл", 20));
        if (systemVoice()) {
            toggle(a, "Англиар ярих", "Унтраасан үед монголоор танина. Хэлний дэмжлэг утаснаас хамаарна.", "speechEnglish", false);
        } else if (TeamAuth.enabled(this) && !account.configured()) signIn(a);
        else if (!account.configured()) add(a, body("Энэ хувилбарт нэвтрэлт тохируулаагүй.", 15), 5);
        else if (account.signedIn()) { add(a, body(account.email(), 16), 5); add(a, button("Гарах", false, () -> { account.signOut(); draft = trial = ""; store.remove("usage"); store.set("sync", false); store.remove("common"); show(); }), 12); }
        else signIn(a);
        LinearLayout look = card(26); add(page, look, 14); look.addView(title("Харагдац", 20)); LinearLayout row = new LinearLayout(this); add(look, row, 12);
        String[] names = {"Утастай ижил", "Өдөр", "Шөнө"}; int now = store.flag("day", false) ? 1 : store.flag("night", false) ? 2 : 0;
        for (int i = 0; i < 3; i++) {
            int to = i; Button b = button(names[i], i == now, () -> { store.set("day", to == 1); store.set("night", to == 2); recreate(); }); b.setTextSize(14); b.setPadding(0, 0, 0, 0); b.setSelected(i == now);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, ui.dp(50), i == 0 ? 1.5f : 1); if (i > 0) at.leftMargin = ui.dp(8); row.addView(b, at);
        }
        LinearLayout p = card(26); add(page, p, 14); p.addView(title("Нууцлал", 20));
        add(p, body(systemVoice() ? "Zev Voice Beta нь утасны яриа таних үйлчилгээг ашиглана. Таны дууг уг үйлчилгээ сервертээ боловсруулж болно. Zev-д бичлэг илгээхгүй. Бичвэрийг зөвхөн «Оруулах» дарахад оруулна." : "Дуу зөвхөн Zev товч дарсан үед бичигдэж, Zev серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. «Цэгцлэх», «EN» дарвал тухайн бичвэр мөн адил очно. Апп, Zev сервер дуу, бичвэр хадгалахгүй. Чат руу өөрөө илгээхгүй.", 15), 6);
        add(p, body("Үгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0. Фонт: Onest, SIL OFL 1.1.", 12), 12);
    }
    private void keyboardOptions(LinearLayout page) {
        LinearLayout k = card(26); add(page, k, 14); k.addView(title("Гар", 20));
        toggle(k, "Автомат засвар", "EN гар дээр «Кирилл» сонгосон үед зай дарахад sain → сайн болгоно. Унтраавал бичсэн үгэнд чинь огт хүрэхгүй.", "correct", true);
        toggle(k, "Аппдаа тохируулах", "Чатад төгсгөлийн цэггүй, имэйл, баримтад цэгцэлсэн. Зөвхөн аппын нэрийг харна.", "fit", false);
        toggle(k, "Ярьсныг шууд оруулах", "Бичвэр курсор дээр шууд орно. Гар дээрх «Устгах»-аар буцааж болно. Унтраавал эхлээд үзүүлнэ.", "direct", true); toggle(k, "Хуулсан мессежид хариу бичих", "Мессеж хуулаад хоосон талбар нээхэд товч гарна. Түүнийг дарсны дараа л уншина.", "copied", true); toggle(k, "Үг санал болгох", null, "suggest", true); toggle(k, "Том үсгээр эхлүүлэх", null, "capitals", true); toggle(k, "Товч дарахад чичрэх", null, "haptics", true); toggle(k, "Товч болон ярианы дуу", null, "sounds", true);
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) toggle(k, "QA жишээ товч (Mock)", null, "qa", false);
        add(k, button("Системийн гарын тохиргоо", false, () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))), 10);
        add(k, button(microphone() ? "Микрофоны зөвшөөрөл" : "Микрофон зөвшөөрөх", false, () -> { if (microphone()) appSettings(); else { step = Step.MIC; single = true; show(); } }), 8);
    }
    /** The keyboard's own look, with the real keyboard drawn live above the choices. */
    private void keyboardLook(LinearLayout page) {
        LinearLayout c = card(26); add(page, c, 14); c.addView(title("Гарын загвар", 20)); preview = new FrameLayout(this); add(c, preview, 12); drawPreview();
        add(c, body("Гар нь аль гар шиг байх вэ?", 14), 14); choice(c, Skin.MAKES, "make");
        android.widget.HorizontalScrollView side = new android.widget.HorizontalScrollView(this); side.setHorizontalScrollBarEnabled(false); LinearLayout row = new LinearLayout(this); side.addView(row); add(c, side, 14);
        int photo = store.number("photo", 0), chosen = photo > 0 ? -1 : store.number("theme", 0);
        row.addView(swatch("Зураг", null, chosen == -1, this::pickPicture));
        for (int i = 0; i < Skin.ALL.length; i++) { int n = i; row.addView(swatch(Skin.ALL[i].name, Skin.ALL[i], i == chosen, () -> { if (store.number("photo", 0) > 0) Skin.forget(this); store.number("theme", n, true); show(); })); }
        if (photo > 0) {
            slider(c, "Зургийг бүдгэрүүлэх", "dim", 20, 70); slider(c, "Товчны тод байдал", "solid", 60, 100);
            add(c, button("Өөр зураг сонгох", false, this::pickPicture), 10); add(c, body("Зураг зөвхөн энэ утсанд хадгалагдана. Үсэг үргэлж уншигдахаар товчны тод байдалд доод хязгаартай.", 13), 6);
        }
        add(c, body("Товчны хэлбэр", 14), 14); choice(c, Skin.SHAPES, "shape");
        toggle(c, "Хүрээгүй товч", null, "flat", false, this::drawPreview);
        add(c, body("Байрлал", 14), 8); choice(c, new String[]{"Энгийн", "Хуваасан", "Зүүн", "Баруун"}, "layout");
    }
    private FrameLayout preview;
    private void drawPreview() {
        if (preview == null) return; preview.removeAllViews(); ZevUi look = new ZevUi(this).wear(Skin.of(this));
        KeyboardView k = new KeyboardView(this, look, null); k.stripVisible = k.micOn = true; k.layout = store.number("layout", 0);
        k.show(java.util.Arrays.asList(new Typist.Suggestion("сайн", false), new Typist.Suggestion("байна", false), new Typist.Suggestion("уу", false)));
        android.graphics.drawable.Drawable back = look.skin.background(); k.setBackground(back != null ? back : new android.graphics.drawable.ColorDrawable(look.bg));
        k.setEnabled(false); k.setOnTouchListener((v, e) -> true); k.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        k.setClipToOutline(true); k.setOutlineProvider(new android.view.ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), ui.dp(18)); } });
        preview.addView(k, new FrameLayout.LayoutParams(-1, -2));
    }
    private View swatch(String name, Skin.Theme t, boolean on, Runnable click) {
        LinearLayout v = stack(); v.setGravity(Gravity.CENTER_HORIZONTAL); v.setPadding(0, 0, ui.dp(10), 0); TextView dot = ui.text(t == null ? "+" : "Аа", 17, t == null ? ui.fg : t.fg, true); dot.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = t == null ? ui.shape(ui.soft, 18, true) : new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{t.top, t.bottom});
        g.setCornerRadius(ui.dp(18)); if (on) g.setStroke(ui.dp(3), ZevUi.BLUE); dot.setBackground(g); v.addView(dot, new LinearLayout.LayoutParams(ui.dp(62), ui.dp(62)));
        TextView s = ui.text(name, 12, ui.fg, on); s.setGravity(Gravity.CENTER); add(v, s, 5); v.setContentDescription(name + (on ? ", сонгосон" : "")); v.setClickable(true); v.setOnClickListener(x -> click.run()); ui.springy(v); return v;
    }
    private void choice(LinearLayout host, String[] names, String key) {
        LinearLayout row = new LinearLayout(this); add(host, row, 6); int now = store.number(key, 0);
        for (int i = 0; i < names.length; i++) {
            int to = i; Button b = button(names[i], i == now, () -> { store.number(key, to, true); show(); }); b.setTextSize(13); b.setPadding(0, 0, 0, 0); b.setSelected(i == now); b.setSingleLine(true);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, ui.dp(46), 1); if (i > 0) at.leftMargin = ui.dp(6); row.addView(b, at);
        }
    }
    private void slider(LinearLayout host, String caption, String key, int otherwise, int max) {
        add(host, body(caption, 14), 12); android.widget.SeekBar s = new android.widget.SeekBar(this); s.setMax(max); s.setProgress(store.number(key, otherwise)); s.setContentDescription(caption); s.setMinimumHeight(ui.dp(44));
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(ZevUi.BLUE)); s.setThumbTintList(android.content.res.ColorStateList.valueOf(ZevUi.BLUE)); add(host, s, 0);
        s.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int v, boolean byUser) { if (byUser) { store.number(key, v, false); drawPreview(); } }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) {} @Override public void onStopTrackingTouch(android.widget.SeekBar b) {}
        });
    }
    /** The phone's own picker: the app sees only the picture that was chosen, so it needs no permission. */
    private void pickPicture() { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICTURE_REQUEST); }
    @SuppressWarnings("deprecation") @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data); if (request != PICTURE_REQUEST || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri from = data.getData(); network.execute(() -> { boolean ok; try { Skin.keep(this, from); ok = true; } catch (java.io.IOException | RuntimeException e) { ok = false; } boolean kept = ok; runOnUiThread(() -> { if (isDestroyed()) return; if (kept) show(); else toast("Энэ зургийг нээж чадсангүй"); }); });
    }
    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    // ---- microphone and sign-in ----

    private void appSettings() { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))); }
    /** The system dialog appears only after this tap. After a permanent denial, open app settings instead. */
    private void askMicrophone() {
        if (askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) { appSettings(); return; }
        if (systemVoice()) {
            store.set("systemVoiceConsent", true);
            if (microphone()) { check(); return; }
        }
        askedMic = true; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_REQUEST);
    }
    private String meta(String name) {
        try { Bundle b = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA).metaData; return b == null ? null : b.getString(name); }
        catch (PackageManager.NameNotFoundException e) { return null; }
    }
    private Account account() { return new Account(TeamAuth.client(this, store, meta("ZEV_FIREBASE_KEY")), ZevKeyboard.vault(store)).at(meta("ZEV_API_BASE_URL")); }
    private void entered() { if (isDestroyed()) return; account = account(); if (step == Step.ACCOUNT) check(); else show(); }
    /** Only voice needs an account; typing never does. A new account waits until its email is confirmed. */
    private void signIn(LinearLayout host) {
        TextView problem = ui.text("", 14, ui.link, true); problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); problem.setVisibility(View.GONE);
        if (TeamAuth.enabled(this) && !account.configured()) {
            add(host, body("Багийн туршилт. Зөвхөн жишээ өгүүлбэр ашиглаарай. Хувийн мэдээлэл бүү оруулаарай.", 15), 8);
            add(host, problem, 8);
            add(host, button("Firebase холболт шалгах", true, () -> {
                enable(host, false); problem.setVisibility(View.VISIBLE); problem.setText("Шалгаж байна…");
                network.execute(() -> {
                    boolean ok = TeamAuth.provision(store);
                    runOnUiThread(() -> {
                        if (isDestroyed() || isFinishing()) return;
                        if (ok) show();
                        else { enable(host, true); problem.setText("Firebase тохиргоо олдсонгүй. Дуу таних үйлчилгээнд холбогдоогүй байна."); }
                    });
                });
            }), 10);
            return;
        }
        if (account.waiting()) {
            add(host, title("Имэйлээ баталгаажуулъя", 23), 4);
            add(host, ui.text(account.email(), 16, ui.link, true), 8);
            add(host, body("Имэйл дэх холбоосыг нээгээд энд буцаж ирээрэй. Захидал ирээгүй бол спам хавтсаа шалгаарай.", 15), 8);
            add(host, problem, 8);
            add(host, button("Баталгаажуулсан", true, () -> ask(problem, a -> a.confirm(), null)), 14);
            add(host, quiet("Дахин илгээх", () -> ask(problem, a -> { String e = a.sendLink(); return e == null ? "sent" : e; }, null)), 4);
            add(host, quiet("Өөр имэйл ашиглах", () -> { entry = EntryPage.REGISTER; account.signOut(); store.set("sync", false); store.remove("common"); show(); }), 0); return;
        }
        if (entry == EntryPage.WELCOME) {
            TextView heading = title("Тавтай морил!", 29); heading.setGravity(Gravity.CENTER); add(host, heading, 4);
            TextView lead = body("Дуугаар бичихийн тулд нэвтэрнэ үү.", 15); lead.setGravity(Gravity.CENTER); add(host, lead, 8);
            add(host, entryButton("Имэйлээр бүртгүүлэх", () -> { entry = EntryPage.REGISTER; show(); }), 22);
            TextView or = body("эсвэл", 13); or.setGravity(Gravity.CENTER); add(host, or, 10);
            add(host, button("Нэвтрэх", false, () -> { entry = EntryPage.LOGIN; show(); }), 10);
            return;
        }
        boolean create = entry == EntryPage.REGISTER, reset = entry == EntryPage.RESET;
        EditText email = field("ner@example.com"), password = field("Нууц үг");
        email.setText(typedEmail); email.setSingleLine(); email.setContentDescription("Имэйл хаяг");
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS); email.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        Runnable keep = () -> typedEmail = email.getText().toString().trim();
        Button back = quiet("‹   Буцах", () -> { keep.run(); entry = reset ? EntryPage.LOGIN : EntryPage.WELCOME; show(); });
        back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); add(host, back, 0);
        add(host, title(create ? "Бүртгэл үүсгэх" : reset ? "Нууц үг сэргээх" : "Имэйлээр нэвтрэх", 24), 0);
        if (reset) add(host, body("Нууц үг солих холбоос авах имэйл хаягаа оруулна уу.", 15), 8);
        add(host, body("Имэйл хаяг", 14), 14); add(host, email, 6);
        if (!reset) {
            password.setSingleLine(); password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            password.setTypeface(ui.regular); password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
            password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
            add(host, body("Нууц үг", 14), 12);
            FrameLayout wrap = new FrameLayout(this);
            password.setPaddingRelative(ui.dp(16), ui.dp(14), ui.dp(68), ui.dp(14));
            wrap.addView(password, new FrameLayout.LayoutParams(-1, -2));
            Button eye = quiet("Харах", () -> {}); eye.setTextSize(13); eye.setContentDescription("Нууц үг харах");
            eye.setOnClickListener(v -> {
                boolean hidden = password.getTransformationMethod() != null;
                int cursor = password.getSelectionStart();
                password.setTransformationMethod(hidden ? null : android.text.method.PasswordTransformationMethod.getInstance());
                password.setSelection(Math.max(0, cursor));
                eye.setText(hidden ? "Нуух" : "Харах"); eye.setContentDescription(hidden ? "Нууц үг нуух" : "Нууц үг харах");
            });
            wrap.addView(eye, new FrameLayout.LayoutParams(ui.dp(66), ui.dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
            add(host, wrap, 6);
            if (create) add(host, body("Нууц үг 8-аас доошгүй тэмдэгттэй байна.", 14), 6);
            else add(host, quiet("Нууц үгээ мартсан уу?", () -> { keep.run(); entry = EntryPage.RESET; show(); }), 2);
        }
        add(host, problem, 8);
        add(host, entryButton(create ? "Бүртгүүлэх" : reset ? "Холбоос авах" : "Нэвтрэх", () -> {
            keep.run();
            if (!filled(problem, password, reset ? 0 : create ? 8 : 1)) return;
            String mail = typedEmail;
            if (reset) { ask(problem, a -> { String e = a.resetPassword(mail); return e == null ? "reset" : e; }, null); return; }
            String pass = password.getText().toString();
            ask(problem, a -> create ? a.create(mail, pass) : a.signIn(mail, pass), password);
        }), 12);
        if (!reset) add(host, quiet(create ? "Бүртгэлтэй юу?  Нэвтрэх" : "Шинээр бүртгүүлэх", () -> {
            keep.run(); entry = create ? EntryPage.LOGIN : EntryPage.REGISTER; show();
        }), 4);
    }
    private Button entryButton(String label, Runnable action) {
        Button b = button(label, true, action);
        b.setBackground(ui.touch(0xff0866d6, 18, false)); b.setTextColor(0xffffffff); b.setTypeface(ui.bold);
        return b;
    }
    private boolean filled(TextView problem, EditText password, int atLeast) {
        String wrong = !typedEmail.matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+") ? "bad_email" : password.length() < atLeast ? atLeast == 1 ? "no_password" : "weak_password" : null;
        if (wrong != null) { problem.setVisibility(View.VISIBLE); problem.setText(says(wrong)); } return wrong == null;
    }
    private void ask(TextView problem, java.util.function.Function<Account, String> work, EditText password) {
        Account a = account; problem.setVisibility(View.VISIBLE); problem.setText("Түр хүлээнэ үү…"); ViewGroup form = (ViewGroup) problem.getParent(); enable(form, false);
        network.execute(() -> {
            String error = work.apply(a);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (password != null && !"no_network".equals(error)) password.setText("");
                if (error == null) entered(); else if (password != null && a.waiting()) { account = account(); show(); }
                else { enable(form, true); problem.setText(says(error)); }
            });
        });
    }
    private static void enable(ViewGroup form, boolean on) { for (int i = 0; i < form.getChildCount(); i++) if (form.getChildAt(i) instanceof Button) form.getChildAt(i).setEnabled(on); }
    static String says(String code) {
        switch (code) {
            case "bad_email": return "Имэйл хаягаа шалгана уу";
            case "no_password": return "Нууц үгээ оруулна уу";
            case "weak_password": return "Нууц үг 8-аас доошгүй тэмдэгттэй байна";
            case "wrong_password": return "Имэйл эсвэл нууц үг буруу байна";
            case "exists": return "Энэ имэйл бүртгэлтэй. «Нэвтрэх» дарна уу";
            case "unconfirmed": return "Холбоосыг хараахан нээгээгүй байна. Спам хавтсаа бас шалгаарай";
            case "sent": return "Дахин илгээлээ";
            case "reset": return "Бүртгэлтэй бол нууц үг солих холбоос имэйлд очно";
            case "rate_limited": return "Хэт олон оролдлого. Түр хүлээнэ үү";
            case "no_network": return "Сүлжээний холболт алга";
            default: return "Нэвтэрч чадсангүй";
        }
    }
}
