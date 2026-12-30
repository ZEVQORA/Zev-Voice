package com.zevqora.zevvoice;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Text selected in any app: «Зэвээс асуух» stands in the phone's own menu beside "Copy". The same three buttons as on the
 * computer (spot.rs). Nothing goes to the server before one of them is tapped, and the answer is only shown: it is never
 * handed back to the app the text came from.
 */
public final class ReadActivity extends Activity {
    /** The longest text the server explains, and the longest it translates or answers about. */
    static final int READ = 16_000, LONGEST = 2000;
    private static final int CHOOSE = 0, ASK = 1, WAIT = 2, ANSWER = 3, WRONG = 4;
    private ZevUi ui; private Store store; private Account account; private AsrClient request; private LinearLayout card; private Sfx sfx;
    private String text = "", answer = "", code = "", typed = ""; private int now = CHOOSE; private boolean flagging;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); overridePendingTransition(0, 0); store = new Store(this); ui = new ZevUi(this); sfx = new Sfx(this); sfx.on = store.flag("sounds", true);
        account = new Account(TeamAuth.client(this, store, meta("ZEV_FIREBASE_KEY")), ZevKeyboard.vault(store)).at(meta("ZEV_API_BASE_URL"));
        FrameLayout all = new FrameLayout(this); all.setBackgroundColor(0x73000f28); all.setOnClickListener(v -> finish()); all.setFitsSystemWindows(true);
        card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setClickable(true); card.setBackground(ui.shape(ui.panel, ZevUi.CARD, false)); card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(18));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(Math.min(getResources().getDisplayMetrics().widthPixels - ui.dp(24), ui.dp(520)), -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); at.bottomMargin = ui.dp(12); all.addView(card, at); setContentView(all);
        take(getIntent());
        if (ZevUi.motion()) { card.setTranslationY(ui.dp(60)); card.setAlpha(0); card.animate().translationY(0).alpha(1).setDuration(380).setInterpolator(ZevUi.OUT); }
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); stop(); take(i); }
    @Override protected void onDestroy() { stop(); sfx.release(); super.onDestroy(); }
    @Override public void finish() { super.finish(); overridePendingTransition(0, 0); }
    private void take(Intent i) { CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT); text = t == null ? "" : t.toString().trim(); typed = answer = ""; if (text.isEmpty()) finish(); else show(CHOOSE); }
    private void stop() { AsrClient r = request; request = null; if (r != null) { r.markCanceled(); new Thread(r::disconnectActive, "zev-cancel").start(); } }
    private String meta(String name) { try { return getPackageManager().getApplicationInfo(getPackageName(), android.content.pm.PackageManager.GET_META_DATA).metaData.getString(name); } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) { return null; } }

    private void show(int next) {
        now = next; card.removeAllViews(); flagging &= now == ANSWER;
        LinearLayout top = row(); ImageView face = new ImageView(this); face.setImageResource(R.drawable.temuge_wink); face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); top.addView(face, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(36)));
        TextView said = ui.text(Clips.brief(text, 160), 15, ui.muted, false); said.setMaxLines(2); said.setEllipsize(android.text.TextUtils.TruncateAt.END); LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1); wide.leftMargin = ui.dp(12); top.addView(said, wide); card.addView(top);
        LinearLayout under = row();
        if (now == CHOOSE) {
            action(under, "Тайлбарлах", true, () -> ask("explain", null)); action(under, "Орчуулах", false, () -> ask(Translit.hasCyrillic(text) ? "translate" : "mongolian", null)); action(under, "Асуух", false, () -> show(ASK));
        } else if (now == ASK) {
            EditText f = new EditText(this); f.setHint("Энэ тухай юу мэдмээр байна?"); f.setText(typed); f.setSelection(typed.length()); f.setTextSize(17); f.setTypeface(ui.regular); f.setTextColor(ui.fg); f.setHintTextColor(ui.muted); f.setMaxLines(4); f.setMinHeight(ui.dp(54)); f.setPadding(ui.dp(15), ui.dp(12), ui.dp(15), ui.dp(12)); f.setBackground(ui.shape(ui.soft, ZevUi.CONTROL, false));
            f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE); f.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)}); f.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI); below(f, 14); f.requestFocus();
            action(under, "Асуух", true, () -> { typed = f.getText().toString().trim(); if (!typed.isEmpty()) ask("edit", typed); }); action(under, "Буцах", false, () -> { typed = f.getText().toString().trim(); show(CHOOSE); });
        } else if (now == WAIT) { TextView w = ui.text("Уншиж байна…", 17, ui.fg, false); w.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); below(w, 16); action(under, "Болих", false, () -> { stop(); show(CHOOSE); }); }
        else if (now == ANSWER) {
            TextView a = ui.text(answer, 17, ui.fg, false); a.setLineSpacing(0, 1.16f); a.setTextIsSelectable(true); a.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            ScrollView s = new ScrollView(this) { @Override protected void onMeasure(int w, int h) { super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().heightPixels / 2, View.MeasureSpec.AT_MOST)); } }; s.addView(a); below(s, 14);
            if (flagging) { action(under, "Буруу гэж илгээх", true, this::report); action(under, "Болих", false, () -> { flagging = false; show(ANSWER); }); }
            else {
                action(under, "Хуулах", true, () -> { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", answer)); finish(); }); action(under, "Хаах", false, this::finish);
                ImageView flag = new ImageView(this); flag.setImageResource(R.drawable.flag); flag.setColorFilter(ui.muted); flag.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13)); flag.setContentDescription("Хариу буруу байна"); flag.setBackground(ui.touch(0, ZevUi.CONTROL, false)); flag.setOnClickListener(v -> { flagging = true; show(ANSWER); }); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)); p.leftMargin = ui.dp(6); under.addView(flag, p);
            }
        } else {
            boolean app = "unauthorized".equals(code) || "not_agreed".equals(code), plan = !Channel.STORE && ("plan_required".equals(code) || "quota_exceeded".equals(code)); TextView w = ui.text(why(code), 17, ui.fg, false); w.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE); below(w, 16);
            if (app || plan) action(under, plan ? "Багц харах" : "Апп нээх", true, () -> { startActivity(new Intent(this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(plan ? SetupActivity.EXTRA_FOCUS_PLANS : "unauthorized".equals(code) ? SetupActivity.EXTRA_FOCUS_ACCOUNT : SetupActivity.EXTRA_FOCUS_MIC, true)); finish(); });
            else action(under, "Буцах", true, () -> show(CHOOSE));
            action(under, "Хаах", false, this::finish);
        }
        below(under, 16);
    }
    private static String why(String code) { return "text_long".equals(code) ? "Хэт урт байна. Багасгаж сонгоорой" : code.isEmpty() || "edit_failed".equals(code) ? "Уншиж чадсангүй. Дахин оролдоорой" : DraftFlow.why(code); }
    private LinearLayout row() { LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); return r; }
    private void below(View v, int gap) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = ui.dp(gap); card.addView(v, p); }
    private void action(ViewGroup row, String caption, boolean main, Runnable click) {
        Button b = new Button(this); b.setText(caption); b.setTextSize(15); b.setAllCaps(false); b.setTypeface(ui.medium); b.setSingleLine(true); b.setPadding(ui.dp(4), 0, ui.dp(4), 0); b.setMinWidth(0); b.setMinimumWidth(0); b.setStateListAnimator(null); b.setTextColor(main ? ui.onAccent : ui.fg); b.setBackground(ui.touch(main ? ui.accent : ui.soft, ZevUi.CONTROL, false)); b.setOnClickListener(v -> click.run()); ui.springy(b);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(50), caption.length() > 8 ? 1.25f : 1); if (row.getChildCount() > 0) p.leftMargin = ui.dp(8); row.addView(b, p);
    }

    private void wrong(String why) { code = why == null ? "" : why; show(WRONG); }
    private void ask(String task, String question) {
        boolean debuggable = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0; String base = meta("ZEV_API_BASE_URL"), no = AsrClient.check(base, debuggable); int length = text.codePointCount(0, text.length());
        if (no == null && !ZevKeyboard.agreed(this, store)) no = "not_agreed"; if (no == null && !account.signedIn()) no = "unauthorized";
        if (no == null && length > ("explain".equals(task) ? READ : LONGEST)) no = "explain".equals(task) ? "text_long" : "selection_long"; if (no != null) { wrong(no); return; }
        AsrClient client = new AsrClient(base, 10_000, 30_000, debuggable, account); if (question != null) { client.about = () -> store.secret("about"); client.talk = new java.util.ArrayList<>(); } request = client; show(WAIT);
        new Thread(() -> {
            AsrClient.Result r = question == null ? client.rewrite(text, task) : client.edit(text, question); store.usage(client.usage);
            runOnUiThread(() -> { if (request != client) return; request = null; if (r.cleaned == null) { wrong(r.code); return; } answer = r.cleaned; sfx.play(sfx.ready); show(ANSWER); });
        }, "zev-read").start();
    }
    private void report() {
        String said = answer; Account a = account; String base = meta("ZEV_API_BASE_URL"); flagging = false; show(ANSWER);
        new Thread(() -> { boolean ok = new AsrClient(base, 10_000, 30_000, (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0, a).report(said); runOnUiThread(() -> android.widget.Toast.makeText(this, ok ? "Илгээлээ. Баярлалаа" : "Болсонгүй. Дараа дахин оролдоорой", android.widget.Toast.LENGTH_SHORT).show()); }, "zev-report").start();
    }
}
