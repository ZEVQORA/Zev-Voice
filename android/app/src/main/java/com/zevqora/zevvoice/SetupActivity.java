package com.zevqora.zevvoice;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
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
import java.util.ArrayList;
import java.util.List;

/** The app: one step per screen the first time, then four tabs. Speaking happens on the keyboard; here is what belongs to it. */
public final class SetupActivity extends Activity {
    static final String EXTRA_FOCUS_MIC = "com.zevqora.zevvoice.FOCUS_MIC";
    static final String EXTRA_FOCUS_PLANS = "com.zevqora.zevvoice.FOCUS_PLANS";
    static final String EXTRA_FOCUS_ACCOUNT = "com.zevqora.zevvoice.FOCUS_ACCOUNT";
    static final String EXTRA_FOCUS_HEAR = "com.zevqora.zevvoice.FOCUS_HEAR";
    private static final int MIC_REQUEST = 7, PICTURE_REQUEST = 8, FACE_REQUEST = 9, SOUND_REQUEST = 10;
    private static final String GOOGLE_PAGE = "https://zev-voice.xyz/auth/google";
    enum Step { WELCOME, AGE, LEARN, ENABLE, SELECT, MIC, ACCOUNT, TRY }
    private static final String[] TABS = {"Нүүр", "Гар", "Хэв маяг", "Тохиргоо"};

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
        super.onCreate(saved); if (getLastNonConfigurationInstance() instanceof Object[]) recording = (Recording) ((Object[]) getLastNonConfigurationInstance())[1];
        ZevKeyboard.version(this); ui = new ZevUi(this); store = new Store(this); account = account();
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
            String s = saved.getString("step"); step = s == null ? null : Step.valueOf(s); s = saved.getString("sub"); sub = s == null ? null : Sub.valueOf(s);
        } else if (!asked(getIntent())) step = store.flag("welcomed", false) ? null : Step.WELCOME;
        if (saved != null || !fromGoogle(getIntent())) show();
        if (getLastNonConfigurationInstance() instanceof Object[]) { String[] typed = (String[]) ((Object[]) getLastNonConfigurationInstance())[0]; List<EditText> all = typing(stage, new ArrayList<>()); if (all.size() == typed.length) for (int i = 0; i < typed.length; i++) if (typed[i] != null) all.get(i).setText(typed[i]); }
    }
    /** The phone was turned: what was being typed stays, and so does a recording that is being written down. Only in memory, and never a password. */
    @Override public Object onRetainNonConfigurationInstance() {
        List<EditText> all = typing(stage, new ArrayList<>()); String[] typed = new String[all.size()];
        for (int i = 0; i < typed.length; i++) if (!(all.get(i).getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod) && (all.get(i).getInputType() & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) typed[i] = all.get(i).getText().toString();
        return new Object[]{typed, recording};
    }
    private static List<EditText> typing(View v, List<EditText> all) { if (v instanceof EditText) all.add((EditText) v); else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) typing(((ViewGroup) v).getChildAt(i), all); return all; }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("entry", entry.name()); out.putString("email", typedEmail); out.putInt("tab", tab); out.putBoolean("single", single); out.putBoolean("asked", askedMic); out.putString("step", step == null ? null : step.name()); out.putString("sub", sub == null ? null : sub.name());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (fromGoogle(i)) return; if (asked(i)) show(); }
    /** Back from Google's page. Only an answer to a question this app asked in the last ten minutes counts. */
    private boolean fromGoogle(Intent i) {
        Uri u = i == null ? null : i.getData(); if (u == null || !"zevvoice".equals(u.getScheme()) || !"google".equals(u.getHost())) return false;
        i.setData(null); String kept = store.secret("google"), query = u.getEncodedQuery(); store.remove("google"); String[] p = kept == null ? new String[0] : kept.split("\n");
        if (query == null || p.length != 2 || System.currentTimeMillis() - Long.parseLong(p[1]) > 600_000) { toast("Дахин оролдоно уу"); return true; }
        if (step == null) { step = Step.ACCOUNT; single = true; } show(); Account a = account;
        network.execute(() -> { String wrong = a.enterGoogle(GOOGLE_PAGE, query, p[0]); runOnUiThread(() -> { if (isDestroyed()) return; if (wrong == null) entered(); else toast(says(wrong)); }); });
        return true;
    }
    private void askGoogle(TextView problem) {
        problem.setVisibility(View.VISIBLE); problem.setText("Google нээж байна…"); Account a = account;
        network.execute(() -> {
            String[] to = a.askGoogle(GOOGLE_PAGE); boolean kept = to != null && store.secret("google", to[1] + "\n" + System.currentTimeMillis());
            runOnUiThread(() -> {
                if (isDestroyed()) return; problem.setText("");
                try { if (kept) { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(to[0]))); return; } } catch (android.content.ActivityNotFoundException e) { /* no browser */ }
                problem.setText("Google-ээр нэвтэрч чадсангүй. Имэйлээр оролдоорой");
            });
        });
    }
    /** The keyboard sends people here for one thing: the microphone, signing in or the plans. */
    private boolean asked(Intent i) {
        if (Recording.shared(i)) { if (!records()) return false; bring(Recording.stream(i)); return true; }
        if (!Channel.STORE && i.getBooleanExtra(EXTRA_FOCUS_PLANS, false)) { i.removeExtra(EXTRA_FOCUS_PLANS); step = null; single = false; tab = SETTINGS; sub = Sub.PLANS; return true; }
        if (i.getBooleanExtra(EXTRA_FOCUS_HEAR, false) && hears()) { i.removeExtra(EXTRA_FOCUS_HEAR); step = null; single = false; tab = KEYBOARD; sub = Sub.HEAR; return true; }
        Step s = i.getBooleanExtra(EXTRA_FOCUS_MIC, false) ? Step.MIC : i.getBooleanExtra(EXTRA_FOCUS_ACCOUNT, false) ? Step.ACCOUNT : null;
        if (s == null || done(s)) return false;
        if (sub == Sub.FILE) sub = null; step = s; single = true; return true;
    }
    @Override protected void onDestroy() { if (isChangingConfigurations()) recording.show = () -> {}; else recording.stop(); unwatch(); network.shutdown(); if (answer != null) unregisterReceiver(answer); super.onDestroy(); }
    @SuppressWarnings("deprecation") @Override public void onBackPressed() {
        if (guide != null) { tour(false); return; }
        if (step == null && sub != null) { sub = null; show(); return; }
        if ((step == Step.ACCOUNT || (step == null && tab == 3)) && !account.signedIn() && !account.waiting() && entry != EntryPage.WELCOME) {
            entry = entry == EntryPage.RESET ? EntryPage.LOGIN : EntryPage.WELCOME; show(); return;
        }
        if (step != null && single && sub == Sub.FILE) { if (step == Step.MIC) recording.file = null; finishSetup(); return; }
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
            case AGE: return store.number("age", 0) > 0 || store.flag("ageAsked", false); case LEARN: return store.has("learn"); case ENABLE: return enabled(); case SELECT: return selected(); case MIC: return microphone() && may();
            case ACCOUNT: return TeamAuth.enabled(this) ? account.configured() && account.signedIn() : !account.configured() || account.signedIn(); default: return false;
        }
    }
    private void next() {
        if (single || step == Step.TRY) { finishSetup(); return; }
        do step = Step.values()[step.ordinal() + 1]; while (done(step));
        Getting.settle(getApplicationContext(), store); show(); // behind the next steps
    }
    private void finishSetup() { if (!single) store.set("welcomed", true); single = false; step = null; tab = sub == Sub.FILE ? KEYBOARD : 0; show(); }

    @Override protected void onResume() {
        super.onResume(); check(); share(); settle(false); if (store.flag("welcomed", false) && Getting.settle(getApplicationContext(), store) && step == null && tab == 0 && sub == null && (keyboardTrial == null || keyboardTrial.length() == 0)) show(); if (sub == Sub.ABOUT && seek != null) seek.run();
        if (account.waiting()) network.execute(() -> { String e = account.confirm(); if (e == null) runOnUiThread(this::entered); }); // back from the email
    }
    @Override protected void onPause() { super.onPause(); share(); }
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
    private LinearLayout card() {
        LinearLayout v = stack(); v.setBackground(new Glass(ui, ZevUi.CARD)); v.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20)); return v;
    }
    private TextView title(String s, int size) {
        TextView t = ui.text(s, size, ui.fg, true); t.setTypeface(ui.bold); t.setLetterSpacing(-.035f); if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true); return t;
    }
    private TextView body(String s, int size) { TextView t = ui.text(s, size, ui.muted, false); t.setLineSpacing(0, 1.12f); return t; }
    private Button button(String caption, boolean main, Runnable click) {
        Button b = new Button(this); b.setText(caption); b.setTextSize(16); b.setAllCaps(false); b.setTypeface(ui.medium); b.setLetterSpacing(-.012f);
        b.setTextColor(main ? ui.onAccent : ui.fg); b.setMinimumHeight(ui.dp(main ? 56 : 50)); b.setMinHeight(0); b.setBackground(ui.touch(main ? ui.accent : ui.soft, ZevUi.CONTROL, false));
        b.setOnClickListener(v -> click.run()); ui.springy(b); return b;
    }
    private Button quiet(String caption, Runnable click) { Button b = button(caption, false, click); b.setBackground(ui.touch(0, ZevUi.CONTROL, false)); b.setTextColor(ui.link); return b; }
    private Button back(String to, Runnable click) {
        Button b = quiet(to, click); android.graphics.drawable.Drawable d = getDrawable(R.drawable.back); d.setTint(ui.link); b.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null); b.setCompoundDrawablePadding(ui.dp(3)); return b;
    }
    /** What is in a plan or done already: a tick and the words. */
    private View ticked(String text) {
        LinearLayout v = new LinearLayout(this); v.setGravity(Gravity.CENTER_VERTICAL); v.addView(new Moves.Tick(ui, ui.link, 19, false)); TextView t = body(text, 16); t.setPadding(ui.dp(9), 0, 0, 0); v.addView(t); return v;
    }
    // Grouped lists, as in the phone's own settings: a quiet heading, rows with thin lines between them, a note below.
    private LinearLayout group(LinearLayout page, String heading) {
        if (heading != null) { TextView h = ui.text(heading, 14, ui.muted, true); h.setPadding(ui.dp(20), 0, ui.dp(20), 0); if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true); add(page, h, 26); }
        LinearLayout c = card(); c.setPadding(0, ui.dp(3), 0, ui.dp(3)); add(page, c, heading == null ? 26 : 8); return c;
    }
    private void foot(LinearLayout page, String text) { TextView v = body(text, 13); v.setPadding(ui.dp(20), 0, ui.dp(20), 0); add(page, v, 8); }
    private void put(LinearLayout group, View row) {
        if (group.getChildCount() > 0) { View l = new View(this); l.setBackgroundColor(ui.dark ? 0x24ffffff : 0x1a022259); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, ui.dp(.6f))); p.leftMargin = ui.dp(20); group.addView(l, p); }
        row.setPadding(ui.dp(20), row.getPaddingTop(), ui.dp(16), row.getPaddingBottom()); group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
    private static final int RED = 0xffc4242f, RED_NIGHT = 0xffff9a9a;
    private long picked;
    /** A row that opens a page: what it is, what is behind it in a few words, and how it is set now. */
    private View row(LinearLayout group, Sub to, String now) { return row(group, to.icon, to.name, to.about, now, () -> open(to)); }
    private View row(LinearLayout group, int icon, String caption, String about, String now, Runnable click) {
        LinearLayout v = (LinearLayout) row(group, caption, now + "›", click); TextView name = (TextView) v.getChildAt(0); v.setMinimumHeight(ui.dp(64)); v.setContentDescription(v.getContentDescription() + ". " + about);
        ImageView glyph = new ImageView(this); glyph.setImageResource(icon); glyph.setColorFilter(ui.link); glyph.setScaleType(ImageView.ScaleType.CENTER_INSIDE); glyph.setPadding(ui.dp(7), ui.dp(7), ui.dp(7), ui.dp(7)); glyph.setBackground(ui.shape(ui.dark ? 0x24ffdc8a : 0x170759c4, 11, false)); glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout words = stack(); words.setPadding(0, ui.dp(9), 0, ui.dp(10)); v.removeViewAt(0); words.addView(name, new LinearLayout.LayoutParams(-1, -2)); words.addView(body(about, 13)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = ui.dp(13); v.addView(glyph, 0, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36))); v.addView(words, 1, p);
        if (group.getChildCount() > 1) ((LinearLayout.LayoutParams) group.getChildAt(group.getChildCount() - 2).getLayoutParams()).leftMargin = ui.dp(20 + 36 + 13); return v;
    }
    /** One line that does something. `end`: what stands on its right; null for a plain action. */
    private View row(LinearLayout group, String caption, String end, Runnable click) {
        LinearLayout v = new LinearLayout(this); v.setGravity(Gravity.CENTER_VERTICAL); v.setMinimumHeight(ui.dp(52)); v.setBackground(ui.touch(0, 20, false));
        v.addView(ui.text(caption, 17, end == null ? ui.link : ui.fg, false), new LinearLayout.LayoutParams(0, -2, 1));
        boolean opens = end != null && end.endsWith("›"); String shown = opens ? end.substring(0, end.length() - 1).trim() : end;
        if ("✓".equals(shown)) v.addView(new Moves.Tick(ui, ui.link, 23, SystemClock.uptimeMillis() - picked < 400));
        else if (shown != null && !shown.isEmpty()) { TextView e = ui.text(shown, 17, ui.muted, false); e.setPadding(ui.dp(10), 0, ui.dp(4), 0); v.addView(e); }
        if (opens) { ImageView go = new ImageView(this); go.setImageResource(R.drawable.next); go.setColorFilter(ui.muted); go.setAlpha(.6f); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)); p.leftMargin = ui.dp(6); v.addView(go, p); }
        v.setContentDescription(caption + (shown == null || shown.isEmpty() || shown.equals("✓") ? "" : ", " + shown) + ("✓".equals(end) ? ", сонгосон" : "")); v.setFocusable(true); v.setOnClickListener(x -> { picked = SystemClock.uptimeMillis(); click.run(); }); put(group, v); return v;
    }
    /** One of a few, side by side. */
    private void segments(LinearLayout group, String caption, String[] names, java.util.function.IntSupplier now, java.util.function.IntConsumer pick) {
        LinearLayout box = stack(); box.setPadding(0, ui.dp(caption == null ? 10 : 13), 0, ui.dp(12)); if (caption != null) box.addView(ui.text(caption, 17, ui.fg, false));
        Moves.Slide row = new Moves.Slide(ui, ui.dark ? 0xff4f8ad6 : 0xffffffff, 11); row.setBackground(ui.shape(ui.dark ? 0x29ffffff : 0x14022259, ZevUi.CONTROL, false)); row.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3)); Button[] all = new Button[names.length];
        Runnable draw = () -> { for (int i = 0; i < all.length; i++) { boolean on = i == now.getAsInt(); all[i].setSelected(on); all[i].setTypeface(on ? ui.bold : ui.medium); all[i].setTextColor(on && ui.dark ? 0xffffffff : ui.fg); all[i].setBackground(on ? ui.shape(ui.dark ? 0xff4f8ad6 : 0xffffffff, 12, false) : ui.touch(0, 12, false)); } };
        for (int i = 0; i < names.length; i++) { int to = i; Button b = button(names[i], false, () -> { int before = now.getAsInt(); pick.accept(to); draw.run(); row.choose(now.getAsInt(), before); }); b.setTextSize(14); b.setPadding(0, 0, 0, 0); b.setSingleLine(true); all[i] = b; row.addView(b, new LinearLayout.LayoutParams(0, ui.dp(44), names[i].length() > 9 ? 1.4f : 1)); }
        add(box, row, caption == null ? 0 : 10); draw.run(); row.choose(now.getAsInt(), now.getAsInt()); put(group, box);
    }
    private void toggle(LinearLayout group, String caption, String about, String name, boolean otherwise) { toggle(group, caption, about, name, otherwise, () -> {}); }
    private void toggle(LinearLayout group, String caption, String about, String name, boolean otherwise, Runnable then) { toggle(group, caption, about, store.flag(name, otherwise), now -> { store.set(name, now); then.run(); }); }
    private Switch toggle(LinearLayout group, String caption, boolean now, java.util.function.Consumer<Boolean> then) { return toggle(group, caption, null, now, then); }
    private Switch toggle(LinearLayout group, String caption, String about, boolean was, java.util.function.Consumer<Boolean> then) {
        Switch s = new Switch(this); s.setText(caption); s.setTextSize(17); s.setTypeface(ui.regular); s.setTextColor(ui.fg); s.setMinHeight(ui.dp(52)); s.setSwitchPadding(ui.dp(12));
        android.graphics.drawable.GradientDrawable off = ui.shape(ui.dark ? 0x47ffffff : 0x2b022259, 16, false), on = ui.shape(ui.dark ? 0xff2f8df0 : 0xff0a74e8, 16, false), knob = ui.shape(0xffffffff, 16, false); for (android.graphics.drawable.GradientDrawable g : new android.graphics.drawable.GradientDrawable[]{off, on}) g.setSize(ui.dp(51), ui.dp(31)); knob.setSize(ui.dp(27), ui.dp(27));
        android.graphics.drawable.StateListDrawable track = new android.graphics.drawable.StateListDrawable(); track.addState(new int[]{android.R.attr.state_checked}, on); track.addState(new int[0], off); s.setTrackDrawable(track); s.setThumbDrawable(new android.graphics.drawable.InsetDrawable(knob, ui.dp(2))); s.setSwitchMinWidth(ui.dp(51)); s.setShowText(false);
        s.setChecked(was); s.setOnCheckedChangeListener((v, now) -> then.accept(now));
        LinearLayout box = stack(); box.addView(s, new LinearLayout.LayoutParams(-1, -2)); if (about != null) { TextView note = body(about, 13); note.setPadding(0, 0, ui.dp(66), 0); box.addView(note); box.setPadding(0, 0, 0, ui.dp(13)); } put(group, box); return s;
    }
    private EditText field(String hint) {
        EditText f = new EditText(this); f.setHint(hint); f.setTextSize(17); f.setTypeface(ui.regular); f.setTextColor(ui.fg); f.setHintTextColor(ui.muted); f.setSaveEnabled(false);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); f.setMinHeight(ui.dp(56)); f.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14)); f.setBackground(ui.shape(ui.soft, ZevUi.CONTROL, false));
        f.setOnFocusChangeListener((v, on) -> { android.graphics.drawable.GradientDrawable g = ui.shape(ui.soft, ZevUi.CONTROL, false); if (on) g.setStroke(ui.dp(2), ZevUi.BLUE); f.setBackground(g); });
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
        two.setTextColor(ui.link);
        return v;
    }

    /** What Zev is for, one line each, the same three on every device. */
    private void worth(LinearLayout host, String first, String rest) {
        android.text.SpannableString s = new android.text.SpannableString(first + "  " + rest); TextView t = body("", 17); s.setSpan(new android.text.style.ForegroundColorSpan(ui.fg), 0, first.length(), 0); if (Build.VERSION.SDK_INT >= 28) s.setSpan(new android.text.style.TypefaceSpan(ui.bold), 0, first.length(), 0); else s.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, first.length(), 0);
        t.setText(s); add(host, t, host.getChildCount() == 0 ? 0 : 6);
    }

    // ---- screens ----

    private String where = ""; private int way; private ScrollView list; private final java.util.Map<String, Integer> read = new java.util.HashMap<>(); private int lastTab;
    /** Which page is open, so that opening it again changes nothing for the eye. */
    private String place() { return step != null ? "step" + step.ordinal() + entry : tab + "/" + (sub == null ? "" : sub.name()) + (tab == SETTINGS || sub == Sub.PLANS ? entry : ""); }
    private void show() {
        if (sub != Sub.FILE) { recording.stop(); stage.setKeepScreenOn(false); }
        guide = null; String to = place(), from = where; boolean same = to.equals(from), deeper = to.startsWith(from) && !from.startsWith("step"), back = !from.isEmpty() && from.startsWith(to);
        if (list != null) read.put(from, list.getScrollY()); where = to; list = null; stage.getOverlay().clear();
        way = same || from.isEmpty() ? 0 : step != null || from.startsWith("step") ? 0 : deeper ? 1 : back ? -1 : from.charAt(0) == to.charAt(0) ? 1 : Integer.signum(to.charAt(0) - from.charAt(0));
        moves = !same; if (moves) for (int i = stage.getChildCount() - 1; i >= 0; i--) if (stage.getChildAt(i) instanceof ScrollView || "page".equals(stage.getChildAt(i).getTag())) Moves.leave(ui, stage, stage.getChildAt(i), way);
        if (keyboardTrial != null) trial = keyboardTrial.getText().toString();
        keyboardTrial = null; preview = null;
        stage.setBackgroundColor(0);
        sky.setVisibility(step == null ? View.GONE : View.VISIBLE);
        account = account(); temuge = null; wasReady = null; stage.removeAllViews(); sky.scrolled(0);
        if (step == null) home(); else step();
        Integer y = same || back ? read.get(to) : null; ScrollView now = list; if (y != null && y > 0 && now != null) now.post(() -> now.scrollTo(0, y));
        stage.requestFocus();
    }
    private boolean moves;
    private ScrollView scroll(LinearLayout page) {
        ScrollView s = new ScrollView(this); list = s; s.setFillViewport(true); s.setClipToPadding(false); s.setVerticalScrollBarEnabled(false); s.addView(page); s.setOnScrollChangeListener((v, x, y, ox, oy) -> sky.scrolled(y)); return s;
    }
    private void step() {
        if (step == Step.ACCOUNT) {
            stage.setBackground(new Glass.Land(ui)); stage.addView(new Glass.Melting(ui, .32f, .56f), new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout page = stack(); page.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(14)); stage.addView(scroll(page), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = brand(single || step == Step.WELCOME ? null : new Scene.Steps(ui, 8, step.ordinal())); top.setPadding(ui.dp(6), 0, ui.dp(6), 0); page.addView(top, new LinearLayout.LayoutParams(-1, ui.dp(44)));
        temuge = new Temuge(ui); LinearLayout.LayoutParams art = new LinearLayout.LayoutParams(-1, 0, 1);
        if (step == Step.WELCOME) {
            LinearLayout words = slogan(Math.min(43, getResources().getConfiguration().screenWidthDp / 9)); words.setPadding(ui.dp(6), ui.dp(18), 0, 0); page.addView(words);
            LinearLayout lead = stack(); lead.setPadding(ui.dp(6), ui.dp(12), ui.dp(12), 0); page.addView(lead);
            if (systemVoice()) { TextView t = body("Монгол, англиар шивээрэй. Яриа таних боломж нь таны утас болон сонгосон хэлнээс хамаарна.", 17); t.setTextColor(ui.fg); lead.addView(t); }
            else { worth(lead, "Ярь.", "Хэлснийг чинь бичнэ"); worth(lead, "Шив.", "Интернэтгүй ч ажиллана"); worth(lead, "«Зэв ээ».", "Засна, орчуулна, хариулна"); }
            temuge.setMinimumHeight(ui.dp(110)); page.addView(temuge, art); page.addView(new Scene.Bubble(ui)); Button go = button("Эхлэх", true, this::next); add(page, go, 8);
            ZevUi.rise(words, ui.dp(26), 60); ZevUi.rise(lead, ui.dp(26), 150); ZevUi.rise(go, ui.dp(30), 320); return;
        }
        temuge.pose(step == Step.MIC ? Temuge.Pose.LISTEN : step == Step.TRY ? Temuge.Pose.HAPPY : step == Step.SELECT ? Temuge.Pose.THINK : Temuge.Pose.WINK);
        if (step == Step.ACCOUNT && entry != EntryPage.WELCOME) temuge.pose(Temuge.Pose.THINK);
        if (step == Step.ENABLE || step == Step.SELECT) { // the screen that comes next, before it comes
            Guide film = new Guide(ui); film.show(step == Step.ENABLE ? 0 : 1); film.setMinimumHeight(ui.dp(230)); art.topMargin = ui.dp(6); art.bottomMargin = ui.dp(12); page.addView(film, art);
        } else { temuge.setMinimumHeight(ui.dp(step == Step.ACCOUNT ? 90 : 130)); page.addView(temuge, art); }
        LinearLayout sheet = card(); page.addView(sheet, new LinearLayout.LayoutParams(-1, -2)); String app = String.valueOf(getApplicationInfo().loadLabel(getPackageManager()));
        switch (step) {
            case AGE:
                explain(sheet, "Чи хэдэн настай вэ?", "Эможи, тэмдэг, Зэвийн бичих өнгө насанд чинь таарна. Зөвхөн энэ утсанд үлдэнэ.");
                for (int i = YOUNGEST; i < AGES.length; i += 2) { LinearLayout row = new LinearLayout(this); add(sheet, row, i == YOUNGEST ? 18 : 8); for (int k = i; k < Math.min(AGES.length, i + 2); k++) { int n = k + 1; Button b = button(AGES[k], false, () -> { store.number("age", n, true); next(); }); b.setTextSize(18); LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, ui.dp(58), 1); if (k > i) at.leftMargin = ui.dp(8); row.addView(b, at); } }
                add(sheet, quiet("Алгасах", () -> { store.set("ageAsked", true); next(); }), 4); break;
            case LEARN: // on when they come here, and nothing is learned before they go on
                explain(sheet, "Бичдэг маягийг чинь сурах уу?", LEARNS);
                LinearLayout box = stack(); add(sheet, box, 10); boolean[] on = {store.flag("learn", true)}; toggle(box, "Хэв маягийг минь сур", on[0], now -> on[0] = now); box.getChildAt(0).setPadding(0, 0, 0, 0);
                add(sheet, body("Зөвхөн энэ утсанд шифрлэгдэж үлдэнэ. Чат хадгалахгүй, бусдын мессеж, нууц үг уншихгүй. Хүссэн үедээ «Хэв маяг» хэсгээс унтраана.", 14), 6);
                add(sheet, button("Үргэлжлүүлэх", true, () -> { store.set("learn", on[0]); next(); }), 18); break;
            case ENABLE:
                sheet.addView(title("Zev гараа асаая", 27)); steps(sheet, "Доорх товчийг дар", "«" + app + "»-ын ард байгаа товчлуурыг асаа", "Анхааруулга гарвал «OK» дар. Бүх гарт ижил гардаг. Zev бичсэнийг чинь хадгалахгүй");
                add(sheet, button("Тохиргоо нээх", true, this::openKeyboards), 18); break;
            case SELECT:
                sheet.addView(title("Үндсэн гараа болгоё", 27)); steps(sheet, "Доорх товчийг дар", "Жагсаалтаас «" + app + "»-ыг сонго");
                add(sheet, button("Гар сонгох", true, this::pickKeyboard), 18); if (moves) stage.postDelayed(() -> { if (step == Step.SELECT && hasWindowFocus() && !selected()) pickKeyboard(); }, 900); break; // the list opens by itself: one tap less
            case MIC:
                boolean refused = askedMic && sub != Sub.FILE && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
                explain(sheet, systemVoice() || refused || alone() ? "Микрофоноо асаая" : "Дуу, бичвэрээ илгээхийг зөвшөөрөх үү?", refused ? "Зөвшөөрөл хаалттай байна. Тохиргооны Permissions хэсгээс Microphone-ыг зөвшөөрнө үү."
                        : systemVoice() ? "Zev товчийг дарахад утасны яриа таних үйлчилгээ ажиллана. Үйлчилгээ үзүүлэгч дууг өөрийн серверт илгээж болно. Хэлний дэмжлэг нь утаснаас хамаарна. Зөвшөөрөхгүй бол шивж болно."
                        : alone() ? "Зөвхөн товч дарсан үед сонсоно. Дуу чинь утаснаас гарахгүй."
                        : "Зөвхөн товч дарсан үед чинь: ярьсан дуу, сонгосон бичлэг Google-ийн Gemini хиймэл оюунд, Зэвд өгсөн бичвэр, зураг Gemini эсвэл Anthropic-ийн Claude-д очно. Zev хадгалахгүй, Google үйлчилгээгээ сайжруулахад ашиглаж болно. Нууц зүйл бүү ярь.");
                add(sheet, button(refused ? "Тохиргоо нээх" : "Зөвшөөрөх", true, this::askMicrophone), 18); add(sheet, quiet("Одоо биш", () -> { recording.file = null; if (!systemVoice() && !alone()) store.number("agreed", 2, true); next(); }), 4); break;
            case ACCOUNT:
                signIn(sheet); add(sheet, quiet("Нэвтрэхгүйгээр гар ашиглах", this::next), 4); break;
            case TRY:
                sheet.addView(title("Одоо туршаад үз", 27)); if (ready()) steps(sheet, "Доорх талбар дээр дар", "Цэнхэр товч дараад «Сайн байна уу» гэж хэл", "Дахин дар. Бичвэр чинь орно"); else steps(sheet, "Доорх талбар дээр дар", "«Сайн байна уу» гэж бич"); add(sheet, pad("Энд бичиж үз…", 2), 14);
                add(sheet, button("Бэлэн боллоо", true, this::next), 12); break;
            default:
        }
        if (moves) ZevUi.rise(sheet, ui.dp(90), 0);
    }
    /** What to do, one short line for each tap, in letters that are easy to read. */
    private void steps(LinearLayout sheet, String... all) {
        for (int i = 0; i < all.length; i++) {
            LinearLayout row = new LinearLayout(this); add(sheet, row, i == 0 ? 14 : 10); TextView n = ui.text(String.valueOf(i + 1), 15, ui.onAccent, true); n.setGravity(Gravity.CENTER); n.setBackground(ui.shape(ui.accent, 14, false)); row.addView(n, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
            TextView what = body(all[i], 17); what.setTextColor(ui.fg); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = ui.dp(12); p.topMargin = ui.dp(2); row.addView(what, p);
        }
    }
    private android.database.ContentObserver watching;
    /** The system's list of keyboards. The moment ours is on, this app comes back by itself: nobody has to find the way. */
    private void openKeyboards() {
        unwatch(); watching = new android.database.ContentObserver(stage.getHandler()) { @Override public void onChange(boolean self) {
            if (!enabled()) return; unwatch(); startActivity(new Intent(SetupActivity.this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } };
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, watching); startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }
    private void unwatch() { if (watching != null) getContentResolver().unregisterContentObserver(watching); watching = null; }
    private void pickKeyboard() { getSystemService(InputMethodManager.class).showInputMethodPicker(); }
    private void explain(LinearLayout sheet, String title, String text) { sheet.addView(title(title, 27)); add(sheet, body(text, 16), 8); }

    private static final int[] ICONS = {R.drawable.tab_home, R.drawable.tab_keyboard, R.drawable.tab_style, R.drawable.tab_settings};
    private static final int HOME = 0, KEYBOARD = 1, STYLE = 2, SETTINGS = 3;
    private static final String[] AGES = {"13–17", "18–24", "25–39", "40+"};
    /** In Google Play the app is for people of 18 and more, as Google asks of an app that uses Gemini. */
    private static final int YOUNGEST = Channel.STORE ? 1 : 0;
    private String trial = "";
    /** Each tab is a short menu; one subject is behind each row. */
    private enum Sub {
        LOOK("Загвар", R.drawable.row_look, "Өнгө, өөрийн зураг"), KEYS("Товч ба байрлал", R.drawable.row_keys, "Хэлбэр, өндөр, байрлал"), TYPE("Бичих", R.drawable.row_type, "Автомат засвар, үгийн санал"),
        VOICE("Ярих", R.drawable.row_voice, "Шууд оруулах, микрофон"), FEEL("Дуу, чичиргээ", R.drawable.row_feel, "Товч дарах, ярих үед"), ABOUT("Миний тухай", R.drawable.row_about, "Zev чамайг таньж бичнэ"), OWN("Бичдэгээс минь сур", R.drawable.row_own, "Чиний чатын хэв маягаар бичнэ"),
        SNIPPETS("Товч үг", R.drawable.row_snippets, "Цөөн үг хэлэхэд бүтэн бичвэр орно"), WORDS("Миний үгс", R.drawable.row_words, "Нэр, нэр томьёог зөв бичнэ"), ACCOUNT("Бүртгэл", 0, null), PRIVACY("Нууцлал", R.drawable.row_privacy, "Юу хадгалдаг, юу хадгалдаггүй"), PLANS("Багц", R.drawable.row_plans, "Ярих хугацаа, үнэ"),
        HEAR("Яриа таних горим", R.drawable.row_hear, "Онлайн, офлайн, хэл"), FILE("Бичлэгийг бичвэр болгох", R.drawable.row_file, "Дуут мессеж, бичлэгийн файл");
        final String name, about; final int icon; Sub(String name, int icon, String about) { this.name = name; this.icon = icon; this.about = about; }
    }
    private Sub sub;
    private void open(Sub to) { sub = to; asked = false; came = null; show(); }

    private void home() {
        wasReady = ready();
        stage.setBackground(new Glass.Land(ui));
        LinearLayout page = stack(); ScrollView list = scroll(page); if (!ui.dark) { list.setVerticalFadingEdgeEnabled(true); list.setFadingEdgeLength(ui.dp(26)); } // nothing fades at night
        FrameLayout.LayoutParams space = new FrameLayout.LayoutParams(-1, -1); space.bottomMargin = ui.dp(92); LinearLayout low = stack();
        if (sub == Sub.FILE) { LinearLayout both = stack(); both.setTag("page"); both.addView(list, new LinearLayout.LayoutParams(-1, 0, 1)); both.addView(low, new LinearLayout.LayoutParams(-1, -2)); stage.addView(both, space); } // its buttons stay in sight below a long text
        else stage.addView(list, space);
        if (tab == HOME) homeTab(page);
        else {
            page.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(20));
            LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
            if (sub != null) { Button back = back(TABS[tab], () -> { sub = null; show(); }); back.setPadding(ui.dp(4), 0, ui.dp(16), 0); back.setMinWidth(0); back.setMinimumWidth(0); page.addView(back, new LinearLayout.LayoutParams(-2, ui.dp(44))); }
            TextView name = title(sub != null ? sub.name : TABS[tab], 34); name.setPadding(ui.dp(4), 0, 0, 0); header.addView(name, new LinearLayout.LayoutParams(0, -2, 1)); add(page, header, sub != null ? 0 : 14);
            if (sub != null) switch (sub) {
                case LOOK: keyboardLook(page); break; case KEYS: keyboardKeys(page); break; case TYPE: typing(page); break; case VOICE: speaking(page); break; case HEAR: hearing(page); break; case FEEL: feeling(page); break;
                case ABOUT: aboutMe(page); break; case OWN: ownStyle(page); break; case SNIPPETS: mySnippets(page); break; case WORDS: myWords(page); break; case ACCOUNT: accountPage(page); break; case PLANS: plansPage(page); break; case FILE: recordingPage(page, low); break; default: privacy(page);
            }
            else if (tab == KEYBOARD) keyboardTab(page); else if (tab == STYLE) styleTab(page); else { settingsTab(page); made(page); }
            if (moves) Moves.enter(ui, page, 0, way);
        }
        Moves.Slide nav = new Moves.Slide(ui, ui.soft, 17) { @Override void spot(int i, android.graphics.RectF r) { View item = getChildAt(i), glyph = ((ViewGroup) item).getChildAt(0); r.set(item.getLeft() + glyph.getLeft(), item.getTop() + glyph.getTop(), item.getLeft() + glyph.getRight(), item.getTop() + glyph.getBottom()); } };
        nav.setBackground(new Glass(ui, ZevUi.CARD)); nav.setPadding(ui.dp(5), ui.dp(7), ui.dp(5), ui.dp(5));
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(-1, ui.dp(76), Gravity.BOTTOM); dock.setMargins(ui.dp(12), 0, ui.dp(12), ui.dp(10)); stage.addView(nav, dock);
        for (int i = 0; i < TABS.length; i++) {
            boolean selected = i == tab; int to = i, tint = selected ? ui.link : ui.muted;
            LinearLayout item = stack(); item.setGravity(Gravity.CENTER);
            ImageView glyph = new ImageView(this); glyph.setImageResource(ICONS[i]); glyph.setColorFilter(tint); glyph.setPadding(0, ui.dp(5), 0, ui.dp(5));
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); if (selected && lastTab != tab && ZevUi.motion()) { glyph.setScaleX(.78f); glyph.setScaleY(.78f); glyph.animate().scaleX(1).scaleY(1).setDuration(460).setInterpolator(ZevUi.VOICE); }
            item.addView(glyph, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(34)));
            TextView caption = ui.text(TABS[i], 14, tint, selected); if (selected) caption.setTypeface(ui.bold);
            caption.setGravity(Gravity.CENTER); caption.setMaxLines(1); caption.setPadding(ui.dp(3), 0, ui.dp(3), 0); // the words stay apart when the phone's letters are large
            caption.setAutoSizeTextTypeUniformWithConfiguration(ui.dp(11), Math.round(14 * getResources().getDisplayMetrics().scaledDensity), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
            Runnable open = () -> { if (tab == to && sub == null) return; getSystemService(InputMethodManager.class).hideSoftInputFromWindow(stage.getWindowToken(), 0); tab = to; sub = null; show(); };
            item.setContentDescription(TABS[i]); item.setSelected(selected); item.setFocusable(true); item.setOnClickListener(v -> open.run());
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); caption.setOnClickListener(v -> open.run());
            item.addView(caption, new LinearLayout.LayoutParams(-1, ui.dp(26))); nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
        }
        nav.choose(tab, lastTab); lastTab = tab;
    }
    private View help() {
        android.widget.ImageButton b = new android.widget.ImageButton(this); b.setImageResource(R.drawable.tab_help); b.setColorFilter(ui.fg); b.setContentDescription("Заавар");
        b.setBackground(new Glass(ui, 22)); ui.springy(b); b.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))); b.setOnClickListener(v -> tour(true)); return b;
    }

    /** Who is signed in, what is left, what is still to be set up, a field to try the keyboard, and how it is done. */
    private void homeTab(LinearLayout page) {
        FrameLayout hero = new FrameLayout(this); hero.addView(new Glass.Melting(ui, .5f, 1), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = brand(help()); top.setPadding(ui.dp(21), ui.dp(10), ui.dp(21), 0); hero.addView(top, new FrameLayout.LayoutParams(-1, ui.dp(54)));
        temuge = new Temuge(ui); temuge.pose(ready() ? Temuge.Pose.HAPPY : Temuge.Pose.WINK); FrameLayout.LayoutParams art = new FrameLayout.LayoutParams(-1, -1); art.setMargins(ui.dp(60), ui.dp(56), ui.dp(60), ui.dp(44)); hero.addView(temuge, art);
        page.addView(hero, new LinearLayout.LayoutParams(-1, ui.dp(262)));

        LinearLayout sheet = stack(); sheet.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2); at.topMargin = -ui.dp(36); page.addView(sheet, at);

        LinearLayout news = stack(); sheet.addView(news);
        if (updates == null) network.execute(() -> { Updater u = Updater.look(this, store); if (u != null) runOnUiThread(() -> { if (!isDestroyed()) { updates = u; if (news.isAttachedToWindow()) newVersion(news); } }); });
        else newVersion(news);

        if (!systemVoice() && account.configured()) {
            LinearLayout who = card(); add(sheet, who, 0); who.addView(person(false)); if (account.signedIn()) month(who); 
            else add(who, button("Нэвтрэх", true, () -> setup(Step.ACCOUNT)), 14);
        }
        if (!ready()) {
            LinearLayout left = card(); add(sheet, left, 12); boolean other = enabled() && !selected(); left.addView(title(other ? "Одоо өөр гар сонгоотой байна" : "Үлдсэн алхам", 20));
            Object[][] steps = {{Step.ENABLE, "Гараа асаах"}, {Step.SELECT, "Zev-ийг үндсэн гар болгох"}, {Step.MIC, "Микрофон зөвшөөрөх"}}; boolean first = true;
            for (Object[] s : steps) { Step next = (Step) s[0]; if (done(next)) add(left, ticked((String) s[1]), 10); else if (first) { add(left, button((String) s[1], true, next == Step.SELECT ? this::pickKeyboard : () -> setup(next)), 10); first = false; } else add(left, body((String) s[1], 16), 10); }
        }
        showing(sheet);
        LinearLayout note = card(); add(sheet, note, 12); note.addView(title("Гараа шалгах", 20));
        keyboardTrial = pad("Энд дараад бич, эсвэл ярь…", 2); keyboardTrial.setText(trial); add(note, keyboardTrial, 12);
        if (!done(Step.LEARN)) { LinearLayout ask = card(); add(sheet, ask, 12); ask.addView(title("Бичдэг маягийг чинь сурах уу?", 20)); add(ask, body(LEARNS, 16), 6); add(ask, body("Зөвхөн энэ утсанд үлдэнэ.", 14), 4); add(ask, button("Тийм, сур", true, () -> { store.set("learn", true); show(); }), 12); add(ask, quiet("Үгүй", () -> { store.set("learn", false); show(); }), 4); }
        if (done(Step.LEARN)) better(sheet);
        if (!done(Step.AGE)) { ages(group(sheet, null)); foot(sheet, "Эможи, тэмдэг насанд чинь таарна. Зөвхөн энэ утсанд үлдэнэ."); }
        made(sheet); if (moves) Moves.enter(ui, sheet, 0, way);
    }
    private static final String HEARS = "Zev хоёр загвараар зэрэг сонсож, хэлснийг чинь илүү зөв бичнэ. Интернэтгүй ч ажиллана.";
    /** Mongolian comes by itself on Wi-Fi: here is how far it is. Where every megabyte is paid for, it waits or comes after a tap. */
    private void better(LinearLayout sheet) {
        Getting.settle(getApplicationContext(), store); Voices v = Offline.of(this); boolean coming = "mn".equals(Getting.pack); if (!hears() || !coming && (!Getting.wanted(store) || v.ready("mn"))) return;
        LinearLayout c = card(); add(sheet, c, 12); c.addView(title("Чамайг илүү зөв ойлгоё", 20)); add(c, body(HEARS, 16), 6);
        if (!coming) {
            add(c, body("Wi-Fi дээр монгол хэл өөрөө татагдана.", 14), 6); add(c, button("Одоо татах, " + Voices.megabytes(v.size("mn")), true, () -> getVoice(v, "mn")), 12); add(c, quiet("Үгүй", () -> { store.set("hearAsked", true); show(); }), 4); return;
        }
        TextView line = body(Getting.line(), 14); add(c, line, 6); // nothing is drawn anew when it is here: somebody may be writing in the field above
        Getting.show = () -> runOnUiThread(() -> { if (!isDestroyed() && line.isAttachedToWindow()) line.setText(Getting.pack != null ? Getting.line() : "mn".equals(Getting.failed) ? Voices.why(Getting.why) : "Монгол хэл бэлэн боллоо."); });
    }
    private static final String LEARNS = "«байна» гэдгийг bna гэж бичдэг бол Zev ч бас тэгж бичдэг болно.";
    private static final int[] DAILY = {2, 3, 4, 1};
    /** How it is used, right on the first page: one film after another, by itself. A tap opens the whole guide there. */
    private void showing(LinearLayout sheet) {
        LinearLayout card = card(); add(sheet, card, 12); card.addView(title("Яаж ашиглах вэ?", 20)); Guide film = new Guide(ui); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, ui.dp(230)); p.topMargin = ui.dp(12); card.addView(film, p);
        TextView name = title("", 18), say = body("", 16); say.setMinLines(3); add(card, name, 12); add(card, say, 4); int[] now = {0};
        Runnable tell = () -> { film.show(DAILY[now[0]]); name.setText(Guide.SCENES[DAILY[now[0]]][0]); say.setText(Guide.SCENES[DAILY[now[0]]][1]); };
        film.ended = () -> { now[0] = (now[0] + 1) % DAILY.length; tell.run(); }; tell.run();
        card.setOnClickListener(v -> { tour(true); film(DAILY[now[0]]); }); ui.springy(card);
    }
    /** The company's own mark, unchanged. */
    private void made(LinearLayout page) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER); row.setContentDescription("ZEVQORA бүтээв"); row.setFocusable(true); ImageView mark = new ImageView(this); mark.setImageResource(ui.dark ? R.drawable.zevqora_night : R.drawable.zevqora_day); mark.setAdjustViewBounds(true);
        row.addView(mark, new LinearLayout.LayoutParams(-2, ui.dp(22))); TextView by = ui.text("бүтээв", 14, ui.fg, true); by.setPadding(ui.dp(9), 0, 0, 0); by.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); row.addView(by); add(page, row, 20);
    }
    private void setup(Step target) { step = target; single = true; show(); }

    /** The picture, the address and the plan. A tap leads to where they are changed. */
    private View person(boolean large) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); String email = account.signedIn() ? account.email() : ""; int side = ui.dp(large ? 72 : 52);
        row.addView(new Face(ui, email), new LinearLayout.LayoutParams(side, side)); LinearLayout text = stack(); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = ui.dp(14); row.addView(text, p);
        TextView name = title(email.isEmpty() ? "Нэвтрээгүй байна" : email.substring(0, Math.max(1, email.indexOf('@'))), 19); name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END); text.addView(name);
        TextView more = body(email.isEmpty() ? "Дуугаар бичихэд бүртгэл хэрэгтэй" : email, 14); if (!email.isEmpty()) { more.setSingleLine(true); more.setEllipsize(android.text.TextUtils.TruncateAt.END); } text.addView(more); if (!large && !email.isEmpty()) { ImageView to = new ImageView(this); to.setImageResource(R.drawable.next); to.setColorFilter(ui.muted); to.setAlpha(.6f); row.addView(to, new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20))); }
        if (!large && !email.isEmpty()) { row.setOnClickListener(v -> { tab = SETTINGS; sub = Sub.ACCOUNT; show(); }); row.setContentDescription(email + ". Бүртгэл нээх"); ui.springy(row); }
        return row;
    }

    // ---- how it is done ----

    private View guide; private Runnable[] turn; private int at;
    private void tour(boolean open) {
        if (guide != null) { stage.removeView(guide); guide = null; } if (!open) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(stage.getWindowToken(), 0);
        LinearLayout page = stack(); page.setClickable(true); page.setBackground(new Glass.Land(ui)); page.setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(18));
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.addView(title("Заавар", 24), new LinearLayout.LayoutParams(0, -2, 1)); top.addView(quiet("Хаах", () -> tour(false)), new LinearLayout.LayoutParams(-2, ui.dp(46))); page.addView(top);
        Guide film = new Guide(ui); page.addView(film, new LinearLayout.LayoutParams(-1, 0, 1)); LinearLayout words = card(); LinearLayout.LayoutParams low = new LinearLayout.LayoutParams(-1, -2); low.topMargin = ui.dp(14); page.addView(words, low);
        turn = new Runnable[]{() -> {
            words.removeAllViews(); film.show(at); words.addView(ui.text((at + 1) + " / " + Guide.SCENES.length, 14, ui.link, true)); add(words, title(Guide.SCENES[at][0], 24), 4); TextView say = body(Guide.SCENES[at][1], 16); say.setMinLines(2); add(words, say, 6);
            LinearLayout row = new LinearLayout(this); add(words, row, 16); boolean last = at == Guide.SCENES.length - 1;
            if (at > 0) row.addView(button("Өмнөх", false, () -> film(at - 1)), new LinearLayout.LayoutParams(0, ui.dp(54), 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(54), 1); if (at > 0) p.leftMargin = ui.dp(8); row.addView(button(last ? "Ойлголоо" : "Дараах", true, () -> { if (last) tour(false); else film(at + 1); }), p);
        }};
        guide = page; page.setElevation(ui.dp(12)); page.setOutlineProvider(null); stage.addView(page, new FrameLayout.LayoutParams(-1, -1)); film(0); ZevUi.rise(page, ui.dp(30), 0);
    }
    private void film(int n) { at = n; turn[0].run(); }

    private EditText keyboardTrial;
    private void keyboardTab(LinearLayout page) {
        preview = new FrameLayout(this); preview.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND); preview.setBackground(ui.shape(0, ZevUi.CARD, false)); preview.setClipToOutline(true); add(page, preview, 18); drawPreview();
        LinearLayout look = group(page, null); int theme = store.number("theme", 0);
        row(look, Sub.LOOK, store.number("photo", 0) > 0 ? "Зураг" : Skin.ALL[theme].name); row(look, Sub.KEYS, "");
        LinearLayout use = group(page, null); for (Sub s : new Sub[]{Sub.TYPE, Sub.VOICE, Sub.HEAR, Sub.FILE, Sub.FEEL}) if (s == Sub.HEAR ? hears() : s != Sub.FILE || records()) row(use, s, s == Sub.HEAR ? MODES[hear()] : "");
    }

    // Speech without the internet: how it is heard, in which language, and what is on this phone.
    private static final String[] MODES = {"Автомат", "Зөвхөн офлайн", "Үүлэн үйлчилгээ"};
    private boolean hears() { return !systemVoice() && Offline.fits(); }
    private int hear() { return Math.max(0, Math.min(2, store.number("hear", Voices.AUTO))); }
    /** Nothing that is said leaves the phone, so there is nothing to agree to. */
    private boolean alone() { return hears() && hear() == Voices.PHONE; }
    private boolean may() { return alone() || ZevKeyboard.agreed(this, store); }
    private void hearing(LinearLayout page) {
        String[] about = {"Хэл татвал илүү зөв танина, интернэтгүй ч ажиллана.", "Таны яриа төхөөрөмжөөс гарахгүй.", "Интернэт ашиглан яриаг танина."}; Voices v = Offline.of(this); LinearLayout how = group(page, null);
        for (int i = 0; i < MODES.length; i++) { int to = i; option(how, MODES[i], about[i], i == hear() ? "✓" : "", () -> { store.number("hear", to, true); show(); }); }
        List<String> langs = v.langs(); if (alone() && langs.isEmpty()) foot(page, "Офлайн ярихын тулд доороос хэлээ татна уу.");
        if (langs.size() > 1) {
            LinearLayout which = group(page, "Хэл"); String now = store.text("hearLang"); if (!langs.contains(now)) now = "";
            for (int i = -1; i < langs.size(); i++) { String code = i < 0 ? "" : langs.get(i); row(which, i < 0 ? "Автоматаар таних" : Voices.name(code), code.equals(now) ? "✓" : "", () -> { store.text("hearLang", code); show(); }); }
        }
        LinearLayout here = group(page, "Төхөөрөмж дээрх хэлнүүд");
        for (String p : v.packs()) {
            boolean ready = v.ready(p), coming = p.equals(Getting.pack), wrong = p.equals(Getting.failed);
            TextView[] note = new TextView[1]; note[0] = option(here, v.title(p), coming ? Getting.line() : ready ? "Бэлэн" : wrong ? Voices.why(Getting.why) : Voices.megabytes(v.size(p)), coming ? "Болих" : ready ? "Устгах" : wrong ? "Дахин" : "Татах", () -> {
                if (coming) { left(p); Getting.stop(); } else if (ready) new android.app.AlertDialog.Builder(this).setTitle(v.title(p) + " хэлийг устгах уу?").setMessage("Дараа дахин татаж болно.").setPositiveButton("Устгах", (d, w) -> { left(p); v.remove(p); show(); }).setNegativeButton("Болих", null).show();
                else if (Getting.pack != null) toast("Нэг хэл татаж байна"); else if (Offline.online(this) && Offline.metered(this)) new android.app.AlertDialog.Builder(this).setTitle("Мобайл дата ашиглах уу?").setMessage(Voices.megabytes(v.size(p)) + " татна. Wi-Fi-д холбогдоод татаж болно.").setPositiveButton("Татах", (d, w) -> getVoice(v, p)).setNegativeButton("Болих", null).show();
                else getVoice(v, p);
            });
            if (coming) { note[0].setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE); Getting.show = () -> runOnUiThread(() -> { if (isDestroyed() || sub != Sub.HEAR) return; if (Getting.pack == null) show(); else note[0].setText(Getting.line()); }); }
        }
        foot(page, "Офлайн яриа ч ярих хугацаанаас хасагдана. Монгол яриан дунд англи үг олон бол онлайн нь илүү зөв бичнэ.");
    }
    /** Who took Mongolian off does not get it again by itself. */
    private void left(String pack) { if (pack.equals("mn")) store.set("hearAsked", true); }
    private void getVoice(Voices v, String pack) { Getting.start(getApplicationContext(), v, pack); show(); }
    /** The one download at a time. It goes on when the page is left, and from where it was after a break. */
    static final class Getting {
        static volatile String pack, failed, why; static volatile long done, all; static volatile Runnable show = () -> {}; private static Voices from;
        static String line() { return "Татаж байна… " + (all > 0 ? 100 * done / all : 0) + "%"; }
        static void stop() { if (from != null) from.cancel(); }
        /** The person neither said no nor took it off, and the phone listens at all. */
        static boolean wanted(Store s) { return Offline.fits() && !s.flag("hearAsked", false) && s.number("hear", Voices.AUTO) != Voices.CLOUD; }
        /** Mongolian is there from the start: on Wi-Fi it comes without a question, from where it was after a break. */
        static boolean settle(android.content.Context app, Store s) {
            if (pack != null || !wanted(s) || SystemDictation.enabled(app) || !Offline.online(app) || Offline.metered(app)) return false;
            Voices v = Offline.of(app); if (v.ready("mn")) return false; start(app, v, "mn"); return true;
        }
        static synchronized void start(android.content.Context app, Voices v, String p) { // the page and the keyboard may both ask
            if (pack != null) return; pack = p; failed = null; done = 0; all = v.size(p); from = v; Here to = new Here(app);
            new Thread(() -> { String wrong = v.fetch(p, (dir, name, got) -> to.install(name, got), (n, of) -> { done = n; show.run(); }); to.close(); if (wrong != null && !wrong.equals("canceled")) { failed = p; why = wrong; } pack = null; show.run(); }, "zev-voices").start();
        }
    }
    /** A row of two lines. What it returns is the second one. */
    private TextView option(LinearLayout group, String caption, String about, String end, Runnable click) {
        LinearLayout v = (LinearLayout) row(group, caption, end, click); TextView name = (TextView) v.getChildAt(0), note = body(about, 13); v.setMinimumHeight(ui.dp(64)); v.setContentDescription(v.getContentDescription() + ". " + about);
        LinearLayout words = stack(); words.setPadding(0, ui.dp(9), 0, ui.dp(10)); v.removeViewAt(0); words.addView(name, new LinearLayout.LayoutParams(-1, -2)); words.addView(note); v.addView(words, 0, new LinearLayout.LayoutParams(0, -2, 1)); return note;
    }

    // A voice message or a recording from a file becomes text (Recording).
    private Recording recording = new Recording();
    private boolean records() { return !systemVoice() && (account.configured() || alone()); }
    /** Chosen here or shared by another app. It is read once the page is there, the user is signed in and said yes. */
    private void bring(Uri from) { recording.stop(); recording.file = from; step = null; single = false; tab = KEYBOARD; sub = Sub.FILE; }
    private void begin() {
        if (recording.file == null || sub != Sub.FILE || step != null || isDestroyed()) return;
        if (!may()) setup(Step.MIC); else if (account.signedIn() || alone()) recording.start(this, meta("ZEV_API_BASE_URL"), debuggable(), account);
    }
    private boolean debuggable() { return (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0; }
    private void chooseSound() {
        if (!may()) { setup(Step.MIC); return; }
        try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "application/ogg", "video/*"}), SOUND_REQUEST); } catch (android.content.ActivityNotFoundException e) { toast("Файл сонгох апп олдсонгүй"); }
    }
    private void recordingPage(LinearLayout page, LinearLayout low) {
        LinearLayout c = card(); add(page, c, 18); low.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(10));
        TextView lead = body("", 17), text = ui.text("", 17, ui.fg, false), problem = body("", 16); text.setLineSpacing(0, 1.12f); text.setTextIsSelectable(true); problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(1000); bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ZevUi.BLUE)); bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(c, lead, 0); add(c, bar, 8); add(c, text, 0); add(c, problem, 0); String[] drawn = {""};
        recording.show = () -> {
            Recording r = recording; boolean working = r.step == Recording.Step.WORKING, empty = r.step == Recording.Step.EMPTY, failed = r.step == Recording.Step.FAILED, words = !r.text.isEmpty(), out = !account.signedIn() && !alone();
            lead.setText(empty ? "Дуут мессеж эсвэл бичлэгээ сонгоно уу. 10 минут хүртэл." : r.whole > 0 ? "Сонсож байна… " + clock(r.at) + " / " + clock(r.whole) : "Сонсож байна…"); lead.setTextColor(ui.fg); see(lead, empty || working); see(bar, working); bar.setProgress((int) (1000 * r.at / Math.max(1, r.whole)));
            if (!r.shown().contentEquals(text.getText())) text.setText(r.shown()); see(text, words); if (!r.problem.contentEquals(problem.getText())) problem.setText(r.problem); see(problem, !r.problem.isEmpty());
            ((LinearLayout.LayoutParams) text.getLayoutParams()).topMargin = working ? ui.dp(12) : 0; ((LinearLayout.LayoutParams) problem.getLayoutParams()).topMargin = words ? ui.dp(12) : 0; stage.setKeepScreenOn(working); // a phone that falls asleep would cut the connection
            String now = r.step + (failed && words ? "+" : "") + r.again + out + r.brief + r.making; if (now.equals(drawn[0])) return; drawn[0] = now; low.removeAllViews();
            Runnable enter = () -> setup(Step.ACCOUNT);
            if (empty && out) { TextView why = body("Дуугаар бичихэд бүртгэл хэрэгтэй", 14); why.setGravity(Gravity.CENTER); add(low, why, 0); add(low, button("Нэвтрэх", true, enter), 8); }
            else if (empty) add(low, button("Файл сонгох", true, this::chooseSound), 0);
            else if (working) add(low, button("Болих", false, () -> { recording.stop(); recording.show.run(); }), 0);
            else if (!failed) {
                if (r.isLong() && !alone()) { Button less = button(r.making ? "Товчилж байна…" : r.brief ? "Бүтнээр нь харах" : "Гол санааг нь харах", false, () -> r.shorten(meta("ZEV_API_BASE_URL"), debuggable(), account)); less.setEnabled(!r.making); add(low, less, 0); }
                pair(low, button("Өөр файл", false, this::chooseSound), copying(true));
            }
            else {
                if (out) add(low, button("Нэвтрэх", true, enter), 0); else if (r.again) add(low, button("Дахин оролдох", true, () -> recording.retry(meta("ZEV_API_BASE_URL"), debuggable(), account)), 0);
                boolean first = !out && !r.again; Button other = button(first ? "Файл сонгох" : "Өөр файл", first, this::chooseSound); if (words) pair(low, first ? copying(false) : other, first ? other : copying(false)); else add(low, other, 0);
            }
        };
        recording.show.run(); if (recording.file != null) stage.post(this::begin);
    }
    private static void see(View v, boolean on) { v.setVisibility(on ? View.VISIBLE : View.GONE); }
    private void pair(LinearLayout low, Button left, Button right) {
        LinearLayout row = new LinearLayout(this); add(low, row, low.getChildCount() > 0 ? 8 : 0); row.addView(left, new LinearLayout.LayoutParams(0, ui.dp(56), 1)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(56), 1); p.leftMargin = ui.dp(8); row.addView(right, p);
    }
    private Button copying(boolean main) {
        Button b = button("Хуулах", main, () -> {}); b.setOnClickListener(v -> { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", recording.shown())); b.setText("Хуулсан"); b.postDelayed(() -> b.setText("Хуулах"), 2000); }); return b;
    }
    private static String clock(double seconds) { int s = (int) seconds; return s / 60 + (s % 60 < 10 ? ":0" : ":") + s % 60; }

    private Updater updates; private String updating = ""; private android.content.BroadcastReceiver answer;
    /** A new version is on our site: one tap puts it in. Settings, own words and the sign-in stay. */
    private void newVersion(LinearLayout place) {
        place.removeAllViews(); LinearLayout c = card(); add(place, c, 6); c.addView(title("Шинэ хувилбар " + updates.version, 20));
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
        LinearLayout c = stack(); add(page, c, 16); LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); c.addView(top);
        TextView left = title("", 30); top.addView(left, new LinearLayout.LayoutParams(0, -2, 1)); TextView plan = ui.text("", 14, ui.onAccent, true); plan.setPadding(ui.dp(13), ui.dp(5), ui.dp(13), ui.dp(6)); plan.setBackground(ui.shape(ui.accent, 14, false)); top.addView(plan);
        Amount wave = new Amount(ui); add(c, wave, 8); TextView line = body("", 14); add(c, line, 8);
        TextView zev = body("", 14); add(c, zev, 4); Button more = button("", false, () -> { tab = SETTINGS; sub = Sub.PLANS; show(); }); add(c, more, 14);
        java.util.function.Consumer<Usage> draw = u -> {
            plan.setText(u == null ? "" : u.name()); plan.setVisibility(u == null || Channel.STORE ? View.INVISIBLE : View.VISIBLE); left.setText(u == null ? "–" : u.brief()); line.setText(u == null ? "Интернэтэд холбогдоход харагдана." : u.rest()); wave.set(u);
            String taste = u == null ? null : Channel.STORE && u.zev == 0 ? "Энэ сарын «Зэв ээ» дууссан." : u.zevLine(), next = u == null || Channel.STORE ? null : u.next(); boolean offer = next != null && (taste != null || u.low());
            zev.setText(taste); zev.setVisibility(taste == null ? View.GONE : View.VISIBLE); more.setText(next + " үзэх"); more.setVisibility(offer ? View.VISIBLE : View.GONE);
        };
        draw.accept(store.usage());
        String base = meta("ZEV_API_BASE_URL"); if (AsrClient.check(base, (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) != null) return;
        AsrClient client = new AsrClient(base, 10_000, 15_000, false, account);
        network.execute(() -> { store.tell(() -> client); Usage u = client.ask(); if (u != null) { store.usage(u); runOnUiThread(() -> { if (!isDestroyed() && c.isAttachedToWindow()) draw.accept(store.usage()); }); } });
    }
    private void styleTab(LinearLayout page) {
        LinearLayout how = group(page, "Таны яриаг яаж бичих вэ?"); int tone = store.number("appTone", 0);
        String[] names = {"Ярьсан хэвээр", "Цэгцэлсэн", "Төгсгөлийн цэггүй"};
        for (int i = 0; i < names.length; i++) { if (systemVoice() && i == 1) continue; int to = i; row(how, names[i], i == tone ? "✓" : "", () -> { store.number("appTone", to, true); show(); }); }
        foot(page, "Жишээ: " + (tone == 1 ? "Маргааш 10 цагт уулзъя." : tone == 2 ? "Маргааш арван цагт уулзъя" : "Маргааш арван цагт уулзъя."));

        LinearLayout more = group(page, null); int shorts = Snippets.decode(store.secret("snippets")).all.size(), mine = Words.decode(store.secret("words")).pairs.size();
        row(more, Sub.ABOUT, store.text("about").isEmpty() ? "" : "✓"); row(more, Sub.OWN, store.flag("learn", false) ? "Асаалттай" : "");
        row(more, Sub.SNIPPETS, shorts > 0 ? String.valueOf(shorts) : ""); row(more, Sub.WORDS, mine > 0 ? String.valueOf(mine) : "");
    }
    /** When a second letter makes sense: one has just gone. */
    private long again;
    /** The question was taken to the user's assistant; they come back with the answer. */
    private boolean asked;
    /** What their assistant sent through the link. Null: not looked yet since the page was opened. */
    private String came;
    /** Looks again when they come back from their assistant. */
    private Runnable seek;
    private void cameRead() { came = ""; AsrClient client = asker(); if (client != null) network.execute(client::cameRead); }
    /** Null: nobody is signed in. */
    private AsrClient asker() {
        String base = meta("ZEV_API_BASE_URL"); Account a = account; if (a == null || !a.signedIn() || a.waiting() || AsrClient.check(base, (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) != null) return null;
        return new AsrClient(base, 10_000, 15_000, false, a);
    }
    /** Who the user is and how they write: typed here, or brought from the assistant that knows them. It goes along only when Zev writes. */
    private void aboutMe(LinearLayout page) {
        String kept = store.secret("about"), known = kept == null ? "" : kept; LinearLayout c = card(), low = stack(); add(page, c, 18);
        TextView lead = body("", 16); add(c, lead, 0); EditText text = pad(About.HINT, 5); text.setMaxLines(14); text.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(About.LONGEST)}); boolean sent = came != null && !came.isEmpty(); text.setText(sent ? came : known);
        seek = () -> { if (came != null && !came.isEmpty()) return; came = ""; AsrClient client = asker(); if (client != null) network.execute(() -> { String got = About.brought(client.came()); runOnUiThread(() -> { if (isDestroyed() || got == null) return; if (!text.isAttachedToWindow()) { came = null; if (sub == Sub.ABOUT) show(); return; } if (!text.getText().toString().trim().equals(known)) return; if (got.equals(known)) cameRead(); else { came = got; show(); } }); }); };
        if (came == null) seek.run();
        add(c, low, 14); add(c, text, 14); LinearLayout end = stack(); add(c, end, 0); String[] drawn = {null};
        Runnable draw = () -> {
            String now = text.getText().toString().trim(), state = now.isEmpty() ? asked ? "asked" : "empty" : now.equals(known) ? "kept" : "new"; if (state.equals(drawn[0])) return; drawn[0] = state; low.removeAllViews(); end.removeAllViews();
            lead.setText(now.isEmpty() ? asked ? About.COPIED : About.WHY : sent ? About.CAME : About.WHY); see(low, now.isEmpty());
            if (state.equals("asked")) add(low, button(About.PASTE, true, () -> {
                ClipData copied = getSystemService(ClipboardManager.class).getPrimaryClip(); String brought = About.brought(copied == null || copied.getItemCount() == 0 ? null : copied.getItemAt(0).coerceToText(this));
                if (brought == null) toast("Эхлээд хариугаа хуулаарай"); else text.setText(brought);
            }), 0);
            else if (state.equals("empty")) {
                LinearLayout line = new LinearLayout(this); add(low, line, 0);
                for (String[] who : About.WHO) { Button b = button(who[0], false, () -> takeTo(who[1])); b.setPadding(0, 0, 0, 0); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(56), 1); if (line.getChildCount() > 0) p.leftMargin = ui.dp(8); line.addView(b, p); }
            }
            else if (state.equals("new")) add(end, button("Хадгалах", true, () -> { if (store.secret("about", text.getText().toString().trim())) { asked = false; if (sent) cameRead(); toast("Хадгаллаа"); show(); } else toast("Хадгалж чадсангүй"); }), 10);
            if (sent && state.equals("new")) add(end, button("Болих", false, () -> { cameRead(); show(); }), 10);
            if (!known.isEmpty() && !state.equals("new")) add(end, button("Устгах", false, () -> { store.remove("about"); toast("Устгалаа"); show(); }), 10);
        };
        text.addTextChangedListener(new android.text.TextWatcher() { @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {} @Override public void onTextChanged(CharSequence s, int a, int b, int n) {} @Override public void afterTextChanged(android.text.Editable s) { draw.run(); } });
        draw.run(); foot(page, About.WHERE);
    }
    private void takeTo(String where) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", About.ASK)); asked = true; show();
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(where))); } catch (android.content.ActivityNotFoundException e) { toast("Хөтөч олдсонгүй"); }
    }
    private void ownStyle(LinearLayout page) {
        LinearLayout own = group(page, null); toggle(own, "Хэв маягийг минь сур", null, "learn", false); row(own, "Сурсныг арилгах", null, () -> { store.remove("style"); store.set("wipe", true); toast("Арилгалаа"); });
        foot(page, "«байна» гэдгийг bna эсвэл baina гэж бичдэгийг тань сурна. Утсанд чинь шифрлэгдэж үлдэнэ. Чат хадгалахгүй, бусдын мессежийг уншихгүй, нууц үгийн талбарт ажиллахгүй.");
        ages(group(page, null)); foot(page, "Эможи, тэмдэг, Зэвийн бичих хариу насанд чинь тохирно.");
    }
    /** The user's age. Another tap takes it back. It stays on the phone. */
    private void ages(LinearLayout group) { segments(group, "Нас", java.util.Arrays.copyOfRange(AGES, YOUNGEST, AGES.length), () -> store.number("age", 0) - 1 - YOUNGEST, n -> { int to = n + 1 + YOUNGEST; store.number("age", store.number("age", 0) == to ? 0 : to, false); }); }
    /** Own words and short phrases on the user's other devices. Off until they say so. */
    private void everywhere(LinearLayout group) {
        toggle(group, "Үгсээ бүх төхөөрөмж дээрээ", null, "sync", false, () -> {
            boolean on = store.flag("sync", false); AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, account);
            network.execute(() -> {
                boolean done = on ? Lists.sync(store, client::lists) : client.lists(null) != null; if (!on || !done) store.remove("common");
                runOnUiThread(() -> { if (isDestroyed()) return; if (on && !done) store.set("sync", false); toast(!done ? "Одоо болсонгүй. Дараа дахин оролдоно уу" : on ? "Ижил боллоо" : "Серверээс арчлаа"); show(); });
            });
        });
    }
    /** Names and terms: the recognizer gets them as a hint, and what it still hears wrong is written the user's way. */
    private void myWords(LinearLayout page) {
        LinearLayout c = card(); add(page, c, 18);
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
        LinearLayout c = card(); add(page, c, 18);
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
        if (systemVoice()) toggle(group(page, "Яриа таних хэл"), "Англиар ярих", "Унтраасан үед монголоор танина. Хэлний дэмжлэг утаснаас хамаарна.", "speechEnglish", false);
        else if (TeamAuth.enabled(this) && !account.configured()) { LinearLayout a = card(); add(page, a, 18); signIn(a); }
        else if (!account.configured()) foot(page, "Энэ хувилбарт нэвтрэлт тохируулаагүй.");
        else if (account.signedIn()) {
            LinearLayout a = card(); add(page, a, 18); a.addView(person(false)); month(a); Usage u = store.usage(); if (!Channel.STORE) row(group(page, null), Sub.PLANS, u == null ? "" : u.name());
        }
        else { LinearLayout a = card(); add(page, a, 18); signIn(a); }
        int now = store.flag("day", false) ? 1 : store.flag("night", false) ? 2 : 0;
        segments(group(page, "Харагдац"), null, new String[]{"Утастай ижил", "Өдөр", "Шөнө"}, () -> now, to -> { if (to != now) { store.set("day", to == 1); store.set("night", to == 2); recreate(); } });
        LinearLayout help = group(page, null); row(help, R.drawable.tab_help, "Яаж ашиглах вэ?", "Алхам алхмаар, хөдөлгөөнтэй", "", () -> tour(true)); row(help, Sub.PRIVACY, "");
    }
    private void accountPage(LinearLayout page) {
        if (!account.signedIn()) { sub = null; show(); return; }
        LinearLayout who = card(); add(page, who, 18); who.addView(person(true));
        LinearLayout more = group(page, null); row(more, Face.has(this) ? "Профайл зураг солих" : "Профайл зураг тавих", "›", () -> pick(FACE_REQUEST)); everywhere(more);
        foot(page, "Зураг зөвхөн энэ утсанд үлдэнэ. Үгсээ бүх төхөөрөмж дээрээ гэж асаавал бүртгэлд чинь хадгалагдаж, зөвхөн таны төхөөрөмжүүдэд очно. Унтраавал серверээс арчина.");
        LinearLayout end = group(page, null); row(end, "Гарах", null, this::askLeave); View gone = row(end, "Бүртгэлээ устгах", null, this::askDelete); ((TextView) ((LinearLayout) gone).getChildAt(0)).setTextColor(ui.dark ? RED_NIGHT : RED);
    }
    /** Free, Plus, Pro: what each gives and costs, and the way to have it. */
    private void plansPage(LinearLayout page) {
        LinearLayout all = stack(); add(page, all, 4); int[][] prices = {null}; boolean[] asked = {false};
        Runnable draw = () -> {
            all.removeAllViews(); Usage u = store.usage(); boolean in = account.signedIn(); int mine = in && u != null ? Plans.at(u.plan) : -1;
            for (int i = 0; i < Plans.IDS.length; i++) {
                LinearLayout c = card(); add(all, c, 12); LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); c.addView(top);
                top.addView(title(Plans.NAMES[i], 24), new LinearLayout.LayoutParams(0, -2, 1));
                if (i == mine) { TextView now = ui.text("Одоогийн багц", 13, ui.onAccent, true); now.setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(6)); now.setBackground(ui.shape(ui.accent, 14, false)); top.addView(now); }
                int price = (prices[0] == null ? Plans.PRICES : prices[0])[i]; TextView cost = title(Plans.money(price), 20); add(c, cost, 4); if (price > 0) { cost.append(small(" / 30 хоног")); }
                add(c, ticked(Plans.TIME[i]), 10); add(c, ticked(Plans.ZEV[i]), 5);
                if (i == mine && u.until > 0) add(c, body(Plans.until(u.until), 14), 8);
                String caption = Plans.button(i, Math.max(0, mine)); if (prices[0] == null || !in || caption == null) continue; int plan = i;
                Button go = button(caption, i == Math.max(1, mine), () -> {}); add(c, go, 14); go.setOnClickListener(v -> buy(Plans.IDS[plan], go, caption));
            }
            if (!in) add(all, button("Нэвтрэх", true, () -> setup(Step.ACCOUNT)), 14);
            if (Plans.waiting(store.text("paying"), System.currentTimeMillis()) > 0) add(all, quiet("Төлбөрөө шалгах", () -> settle(true)), 8);
            foot(all, prices[0] != null ? Plans.OPEN : asked[0] ? Plans.SHUT : ""); add(all, quiet("Цуцлалт, буцаалт", () -> site("refund")), 2);
        };
        draw.run(); AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, account);
        network.execute(() -> { int[] p = Plans.prices(client.config()); Usage u = account.signedIn() ? client.ask() : null; store.usage(u); runOnUiThread(() -> { if (isDestroyed() || all.getRootView() != stage.getRootView()) return; prices[0] = p; asked[0] = true; draw.run(); }); });
    }
    private CharSequence small(String s) { android.text.SpannableString t = new android.text.SpannableString(s); t.setSpan(new android.text.style.RelativeSizeSpan(.7f), 0, s.length(), 0); t.setSpan(new android.text.style.ForegroundColorSpan(ui.muted), 0, s.length(), 0); return t; }
    /** The payment page opens in the browser. Nothing about cards or banks passes through this app. */
    private void buy(String plan, Button go, String caption) {
        go.setEnabled(false); go.setText("Нээж байна…"); AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, account);
        network.execute(() -> {
            String[] to = client.checkout(plan);
            runOnUiThread(() -> {
                if (isDestroyed()) return; go.setEnabled(true); go.setText(caption);
                try { if (to != null) { store.text("paying", Plans.begun(Long.parseLong(to[0]), System.currentTimeMillis())); startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(to[1]))); return; } } catch (android.content.ActivityNotFoundException e) { /* no browser */ }
                toast("Төлбөрийн хуудас нээгдсэнгүй. Дахин оролдоорой");
            });
        });
    }
    /** Back from the payment page: the server asks the payment service. Then a new sign-in token brings the plan. */
    private void settle(boolean tell) {
        long number = Plans.waiting(store.text("paying"), System.currentTimeMillis()); Account a = account; if (number == 0 || a == null || !a.signedIn()) return;
        AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, a);
        network.execute(() -> {
            String plan = client.paid(number); if (plan != null && !plan.isEmpty() && a.confirm() != null) plan = null; // no new token yet: asked again next time
            String got = plan; boolean paid = got != null && !got.isEmpty(); if (paid) { store.remove("paying"); store.usage(client.ask()); }
            runOnUiThread(() -> { if (isDestroyed()) return; if (paid) { toast(Plans.NAMES[Plans.at(got)] + " нээгдлээ. Баярлалаа!"); if (step == null) show(); } else if (tell) toast(got == null ? says("no_network") : "Төлбөр хараахан ороогүй байна"); });
        });
    }
    /** A page of our own site, in the browser. */
    private void site(String page) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://zev-voice.xyz/" + page))); } catch (android.content.ActivityNotFoundException e) { toast("Хөтөч олдсонгүй"); } }
    private void privacy(LinearLayout page) {
        LinearLayout p = card(); add(page, p, 18);
        p.addView(body(systemVoice() ? "Zev Voice Beta нь утасны яриа таних үйлчилгээг ашиглана. Таны дууг уг үйлчилгээ сервертээ боловсруулж болно. Zev-д бичлэг илгээхгүй. Бичвэрийг зөвхөн «Оруулах» дарахад оруулна." : "Дуу зөвхөн Zev товч дарсан үед бичигдэж, Zev серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. " + (hears() ? "«Зөвхөн офлайн» горимд дуу чинь утаснаас гарахгүй. " : "") + "«Цэгцлэх», «Англиар» дарах, Зэвээс асуухад зөвхөн тухайн бичвэр, зураг, асуулт Gemini эсвэл Anthropic-ийн Claude-д очно. Google үйлчилгээгээ сайжруулахад ашиглаж болох тул нууц зүйл бүү ярь. Чат руу өөрөө илгээхгүй.\n\nZev сервер имэйл, багц, төхөөрөмжийн төрөл, аппын хувилбар, функц бүрийг хэдэн удаа ашигласныг хадгална. Хэлсэн, бичсэнийг чинь хадгалахгүй. Зэвийн буруу хариуг өөрөө мэдэгдвэл зөвхөн тэр хариултыг хүн уншаад устгана. «Үгсээ бүх төхөөрөмж дээрээ» асаавал зөвхөн тэр үгс хадгалагдана.\n\n«Миний тухай» энэ утсанд түгжээтэй хадгалагдаж, зөвхөн Зэвээр бичүүлэх, асуухад хамт очно. Нас, профайл зураг, сурсан хэв маяг чинь зөвхөн энэ утсанд үлдэнэ.", 16));
        LinearLayout c = group(page, null); row(c, "Нууцлалын бодлого", "›", () -> site(Channel.STORE ? "legal/privacy" : "privacy")); row(c, "Үйлчилгээний нөхцөл", "›", () -> site(Channel.STORE ? "legal/terms" : "terms")); if (!Channel.STORE) row(c, "Цуцлалт, буцаалт", "›", () -> site("refund"));
        if (!systemVoice()) {
            boolean may = ZevKeyboard.agreed(this, store); LinearLayout g = group(page, null);
            row(g, "Дуу, бичвэр илгээх", may ? "Зөвшөөрсөн" : "Зөвшөөрөөгүй", () -> { if (may) { store.number("agreed", 2, true); show(); } else { step = Step.MIC; single = true; show(); } });
            foot(page, may ? "Дарвал болино. Гараар бичих хэвээр ажиллана." : "Ярих, Зэвээс асуухад зөвшөөрөл хэрэгтэй.");
        }
        foot(page, "Үгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0. Фонт: Onest, SIL OFL 1.1.");
    }
    private void leave() { account.signOut(); trial = ""; store.remove("usage"); store.remove("paying"); store.set("sync", false); store.remove("common"); Face.forget(this); entry = EntryPage.WELCOME; sub = null; show(); }
    /** The next person on this phone must not find these, let alone send them to their own account. */
    private void clearOwn() { store.remove("words"); store.remove("snippets"); store.remove("clips"); store.remove("style"); store.remove("about"); store.set("wipe", true); ZevKeyboard.forgetPins(); }
    private boolean own() { for (String kept : new String[]{"words", "snippets", "style", "clips", "about"}) if (!store.text(kept).isEmpty()) return true; return false; }
    private void askLeave() {
        if (!own()) { leave(); return; }
        new android.app.AlertDialog.Builder(this).setTitle("Гарах уу?").setMessage("Миний тухай, миний үгс, товч үг, сурсан хэв маяг, тогтоосон бичвэр энэ утсанд үлдэнэ. Утсаа өөр хүнд өгөх бол арилгаарай.")
                .setPositiveButton("Гарах", (d, w) -> leave()).setNegativeButton("Арилгаад гарах", (d, w) -> { clearOwn(); leave(); }).setNeutralButton("Болих", null).show();
    }
    /** Deletes the account for good, after the password and in plain words about what goes. */
    private void askDelete() {
        boolean google = account.google(); LinearLayout box = stack(); box.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0);
        box.addView(body("Бүртгэл, серверт болон энэ утсанд хадгалсан миний тухай, үгс, товч үг, хэв маяг бүрмөсөн устана. Үлдсэн хугацаа, багц сэргэхгүй.", 15)); EditText password = field("Нууц үг");
        password.setSingleLine(); password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); password.setTypeface(ui.regular); if (!google) add(box, password, 12);
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this).setTitle("Бүртгэлээ устгах уу?").setView(box).setNegativeButton("Болих", null).setPositiveButton("Устгах", null).show();
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pass = password.getText().toString(); if (!google && pass.isEmpty()) { toast(says("no_password")); return; }
            v.setEnabled(false); Account a = account; AsrClient client = new AsrClient(meta("ZEV_API_BASE_URL"), 10_000, 15_000, false, a);
            network.execute(() -> { String wrong = a.delete(pass, () -> client.lists(null) != null); runOnUiThread(() -> { if (isDestroyed()) return; if (wrong == null) { d.dismiss(); clearOwn(); leave(); toast("Бүртгэл устлаа"); } else { v.setEnabled(true); toast(says(wrong)); } }); });
        });
    }
    private void typing(LinearLayout page) {
        LinearLayout c = group(page, null); toggle(c, "Автомат засвар", null, "correct", true); toggle(c, "Гулсуулж бичих", "Хуруугаа авалгүй үсгүүдээр нь гулсуулахад үг гарна.", "slide", true); toggle(c, "Үг санал болгох", null, "suggest", true); toggle(c, "Том үсгээр эхлүүлэх", null, "capitals", true); toggle(c, "Хуулсныг санах", "Сүүлд хуулсан 20 бичвэр гар дээр 1 цаг харагдана. Зөвхөн энэ утсанд.", "copied", true, ZevKeyboard::forgetClips);
        foot(page, "Автомат засвар: EN гар дээр «Кирилл» сонгосон үед зай дарахад sain → сайн болно.");
    }
    private void speaking(LinearLayout page) {
        LinearLayout c = group(page, null); toggle(c, "Шууд оруулах", "Унтраавал бичвэрийг эхлээд үзүүлнэ.", "direct", true); toggle(c, "Аппдаа тохируулах", "Чатад цэггүй, имэйлд цэгцэлсэн. Зөвхөн аппын нэрийг харна.", "fit", false);
        row(group(page, null), "Микрофон", microphone() ? "Зөвшөөрсөн  ›" : "›", () -> { if (microphone()) appSettings(); else { step = Step.MIC; single = true; show(); } });
    }
    private void feeling(LinearLayout page) {
        LinearLayout c = group(page, null); toggle(c, "Товч дарахад чичрэх", null, "haptics", true); toggle(c, "Товч болон ярианы дуу", null, "sounds", true);
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) toggle(c, "QA жишээ товч (Mock)", null, "qa", false);
    }
    /** The keyboard's own look, with the real keyboard drawn live above the choices. */
    private void keyboardLook(LinearLayout page) {
        preview = new FrameLayout(this); preview.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND); preview.setBackground(ui.shape(0, ZevUi.CARD, false)); preview.setClipToOutline(true); add(page, preview, 18); drawPreview();
        LinearLayout c = group(page, null); choice(c, Channel.STORE ? "Ямар гар байх вэ?" : "Аль гар шиг байх вэ?", Skin.MAKES, "make", Skin.usual()); choice(c, "Үсгийн фонт", Skin.FONTS, "font", 0);
        android.widget.HorizontalScrollView side = new android.widget.HorizontalScrollView(this); side.setHorizontalScrollBarEnabled(false); side.setClipToPadding(false); LinearLayout row = new LinearLayout(this); side.addView(row); side.setPadding(0, ui.dp(14), 0, ui.dp(12)); put(c, side);
        int photo = store.number("photo", 0), chosen = photo > 0 ? -1 : store.number("theme", 0);
        row.addView(swatch("Зураг", null, chosen == -1, this::pickPicture));
        for (int i = 0; i < Skin.ALL.length; i++) { int n = i; row.addView(swatch(Skin.ALL[i].name, Skin.ALL[i], i == chosen, () -> { if (store.number("photo", 0) > 0) Skin.forget(this); store.number("theme", n, true); show(); })); }
        if (photo > 0) {
            LinearLayout how = stack(); how.setPadding(0, 0, 0, ui.dp(8)); slider(how, "Зургийг бүдгэрүүлэх", "dim", 20, 70); slider(how, "Товчны тод байдал", "solid", 60, 100); put(c, how);
            row(c, "Өөр зураг сонгох", "›", this::pickPicture); foot(page, "Зураг зөвхөн энэ утсанд хадгалагдана. Үсэг үргэлж уншигдана.");
        }
    }
    private void keyboardKeys(LinearLayout page) {
        preview = new FrameLayout(this); preview.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND); preview.setBackground(ui.shape(0, ZevUi.CARD, false)); preview.setClipToOutline(true); add(page, preview, 18); drawPreview();
        LinearLayout c = group(page, null); choice(c, "Хэлбэр", Skin.SHAPES, "shape", 0); choice(c, "Байрлал", new String[]{"Энгийн", "Хуваасан", "Зүүн", "Баруун"}, "layout", 0); choice(c, "Өндөр", new String[]{"Намхан", "Энгийн", "Өндөр"}, "tall", 1); toggle(c, "Хүрээгүй товч", null, "flat", false, this::drawPreview); toggle(c, "Хөвдөг гар", "Доод зураасаар нь чирж байрлуулна", "loose", false);
    }
    private FrameLayout preview;
    private void drawPreview() {
        if (preview == null) return; preview.removeAllViews(); ZevUi look = new ZevUi(this).wear(Skin.of(this));
        KeyboardView k = new KeyboardView(this, look, null); k.stripVisible = k.micOn = true; k.layout = store.number("layout", 0); k.tall = store.number("tall", 1);
        k.show(java.util.Arrays.asList(new Typist.Suggestion("сайн", false), new Typist.Suggestion("байна", false), new Typist.Suggestion("уу", false)), java.util.Collections.<KeyboardView.Tool>emptyList());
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
    private void choice(LinearLayout group, String caption, String[] names, String key, int otherwise) { segments(group, caption, names, () -> store.number(key, otherwise), n -> { store.number(key, n, true); drawPreview(); }); }
    private void slider(LinearLayout host, String caption, String key, int otherwise, int max) {
        add(host, body(caption, 14), 12); android.widget.SeekBar s = new android.widget.SeekBar(this); s.setMax(max); s.setProgress(store.number(key, otherwise)); s.setContentDescription(caption); s.setMinimumHeight(ui.dp(44));
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(ZevUi.BLUE)); s.setThumbTintList(android.content.res.ColorStateList.valueOf(ZevUi.BLUE)); add(host, s, 0);
        s.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int v, boolean byUser) { if (byUser) { store.number(key, v, false); drawPreview(); } }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) {} @Override public void onStopTrackingTouch(android.widget.SeekBar b) {}
        });
    }
    /** The phone's own picker: the app sees only the picture that was chosen, so it needs no permission. */
    private void pickPicture() { pick(PICTURE_REQUEST); }
    private void pick(int why) { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), why); }
    @SuppressWarnings("deprecation") @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data); if (request == SOUND_REQUEST) { if (result == RESULT_OK && data != null && data.getData() != null) { bring(data.getData()); show(); } return; }
        if (request != PICTURE_REQUEST && request != FACE_REQUEST || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri from = data.getData(); network.execute(() -> { boolean ok; try { if (request == FACE_REQUEST) Face.keep(this, from); else Skin.keep(this, from); ok = true; } catch (java.io.IOException | RuntimeException e) { ok = false; } boolean kept = ok; runOnUiThread(() -> { if (isDestroyed()) return; if (kept) show(); else toast("Энэ зургийг нээж чадсангүй"); }); });
    }
    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    // ---- microphone and sign-in ----

    private void appSettings() { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))); }
    /** The system dialog appears only after this tap. After a permanent denial, open app settings instead. */
    private void askMicrophone() {
        if (!systemVoice() && !alone()) { store.number("agreed", 1, true); if (sub == Sub.FILE) { next(); return; } /* a file needs no microphone */ if (done(Step.MIC)) { check(); return; } }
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
            Button more = quiet("Дахин илгээх", () -> { again = android.os.SystemClock.elapsedRealtime() + 30_000; ask(problem, a -> { String e = a.sendLink(); return e == null ? "sent" : e; }, null); }); add(host, more, 4);
            new Runnable() { @Override public void run() {
                long left = (again - android.os.SystemClock.elapsedRealtime() + 999) / 1000; more.setText(left > 0 ? "Дахин илгээх (" + left + ")" : "Дахин илгээх"); more.setTextColor(left > 0 ? ui.muted : ui.link);
                if (left > 0) { more.setEnabled(false); more.postDelayed(this, 1000); } else if (waited) more.setEnabled(true); waited = left > 0;
            } boolean waited; }.run();
            add(host, quiet("Өөр имэйл ашиглах", () -> { entry = EntryPage.REGISTER; account.signOut(); store.set("sync", false); store.remove("common"); show(); }), 0); return;
        }
        if (entry == EntryPage.WELCOME) {
            TextView heading = title("Бүртгэл", 26); heading.setGravity(Gravity.CENTER); add(host, heading, 4);
            TextView lead = body("Ярьж бичихэд хэрэгтэй.\nГараар бичихэд хэрэггүй.", 15); lead.setGravity(Gravity.CENTER); add(host, lead, 6);
            add(host, problem, 6); boolean google = store.flag("google", false);
            if (google) add(host, googleButton(() -> askGoogle(problem)), 18);
            else network.execute(() -> { if (new AsrClient(meta("ZEV_API_BASE_URL"), 8_000, 8_000, false, null).google()) { store.set("google", true); runOnUiThread(() -> { if (!isDestroyed() && host.isAttachedToWindow() && entry == EntryPage.WELCOME) show(); }); } });
            add(host, entryButton("Имэйлээр бүртгүүлэх", () -> { entry = EntryPage.REGISTER; show(); }), google ? 10 : 20);
            add(host, quiet("Бүртгэлтэй юу?  Нэвтрэх", () -> { entry = EntryPage.LOGIN; show(); }), 6);
            return;
        }
        boolean create = entry == EntryPage.REGISTER, reset = entry == EntryPage.RESET;
        EditText email = field("ner@example.com"), password = field("Нууц үг");
        email.setText(typedEmail); email.setSingleLine(); email.setContentDescription("Имэйл хаяг");
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setAutofillHints(View.AUTOFILL_HINT_USERNAME, View.AUTOFILL_HINT_EMAIL_ADDRESS); email.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        Runnable keep = () -> typedEmail = email.getText().toString().trim();
        Button back = back("Буцах", () -> { keep.run(); entry = reset ? EntryPage.LOGIN : EntryPage.WELCOME; show(); });
        back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); back.setPadding(0, 0, 0, 0); add(host, back, 0);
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
    /** Google's own rules for this button: white (its near black is too dark on our evening blue), a thin grey line, its mark untouched, beside the words. */
    private Button googleButton(Runnable click) {
        Button b = button("Google-ээр үргэлжлүүлэх", false, click); b.setMinimumHeight(ui.dp(56)); b.setTextColor(0xff1f1f1f); String said = String.valueOf(b.getText());
        android.graphics.drawable.GradientDrawable face = new android.graphics.drawable.GradientDrawable(); face.setColor(0xffffffff); face.setCornerRadius(ui.dp(ZevUi.CONTROL)); face.setStroke(Math.max(1, ui.dp(1)), 0xff747775);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x14000000), face, null));
        android.graphics.drawable.Drawable mark = getDrawable(R.drawable.google); mark.setBounds(0, 0, ui.dp(20), ui.dp(20)); android.text.SpannableString words = new android.text.SpannableString("G   " + said);
        words.setSpan(new android.text.style.ReplacementSpan() {
            @Override public int getSize(android.graphics.Paint p, CharSequence t, int from, int to, android.graphics.Paint.FontMetricsInt m) { return mark.getBounds().width(); }
            @Override public void draw(android.graphics.Canvas c, CharSequence t, int from, int to, float x, int top, int y, int bottom, android.graphics.Paint p) { android.graphics.Paint.FontMetrics m = p.getFontMetrics(); c.save(); c.translate(x, y + (m.ascent + m.descent) / 2 - mark.getBounds().height() / 2f); mark.draw(c); c.restore(); }
        }, 0, 1, 0);
        b.setText(words); b.setContentDescription(said); return b;
    }
    private Button entryButton(String label, Runnable action) {
        return button(label, true, action);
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
                if (error == null) entered(); else if (password != null && a.waiting()) { again = android.os.SystemClock.elapsedRealtime() + 30_000; account = account(); show(); }
                else { enable(form, true); problem.setText(says(error)); }
            });
        });
    }
    private static void enable(ViewGroup form, boolean on) { for (int i = 0; i < form.getChildCount(); i++) if (form.getChildAt(i) instanceof Button) form.getChildAt(i).setEnabled(on); }
    static String says(String code) {
        switch (code) {
            case "bad_email": return "Имэйл хаягаа шалгана уу";
            case "gmail": return "Имэйлийн төгсгөлийг @gmail.com гэж бичээрэй";
            case "no_password": return "Нууц үгээ оруулна уу";
            case "weak_password": return "Нууц үг 8-аас доошгүй тэмдэгттэй байна";
            case "wrong_password": return "Имэйл эсвэл нууц үг буруу байна";
            case "exists": return "Энэ имэйл бүртгэлтэй. «Нэвтрэх» дарна уу";
            case "unconfirmed": return "Холбоосыг хараахан нээгээгүй байна. Спам хавтсаа бас шалгаарай";
            case "sent": return "Дахин илгээлээ";
            case "reset": return "Бүртгэлтэй бол нууц үг солих холбоос имэйлд очно";
            case "not_deleted": return "Устгаж чадсангүй. Дахин оролдоно уу";
            case "sign_in_again": return "Аюулгүй байдлын үүднээс гараад, дахин нэвтэрч байж устгана уу";
            case "rate_limited": return "Хэт олон оролдлого. Түр хүлээнэ үү";
            case "no_network": return "Сүлжээний холболт алга";
            default: return "Нэвтэрч чадсангүй";
        }
    }
}
