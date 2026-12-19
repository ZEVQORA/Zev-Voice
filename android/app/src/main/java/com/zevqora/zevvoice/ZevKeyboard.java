package com.zevqora.zevvoice;

import android.inputmethodservice.InputMethodService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Button;
import java.util.Locale;

public final class ZevKeyboard extends InputMethodService {
    private static final String[] MN = {"фцужэнгшүзкъ","йыбөахролдпе","ячёсмитьвющ"};
    private static final String[] EN = {"qwertyuiop","asdfghjkl","zxcvbnm"};
    private final DraftFlow flow = new DraftFlow();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MockProvider provider = new MockProvider(new MockProvider.Scheduler() {
        public void after(long ms, Runnable task) { handler.postDelayed(task, ms); }
        public void clear() { handler.removeCallbacksAndMessages(null); }
    });
    private MockProvider.Case scenario = MockProvider.Case.OK;
    private EditorInfo editor;
    private int generation;
    private long ignoreStartUntil;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent event) { reset(null); }
    };
    private LinearLayout root;
    private TextView label;
    private boolean english, shift, symbols, demoAllowed;
    private static final String[] SYMBOLS={"1234567890","@#$%&-+()","!?;:\"" + "\u0027" + "/_="};
    private ZevUi ui;
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public View onCreateInputView() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(6),dp(7),dp(6),dp(7)); draw(); return root;
    }
    @Override public void onCreate() {
        super.onCreate();
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,filter);
    }
    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info,restarting);
        reset(info);
    }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting);
        reset(info);
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        reset(null); super.onFinishInputView(finishingInput);
    }
    @Override public void onFinishInput() { reset(null); super.onFinishInput(); }
    @Override public void onWindowHidden() { reset(null); super.onWindowHidden(); }
    @Override public void onUnbindInput() { reset(null); super.onUnbindInput(); }
    @Override public void onDestroy() {
        unregisterReceiver(screenOff);
        root = null; reset(null); super.onDestroy();
    }
    private boolean unlocked() {
        return getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private void reset(EditorInfo info) {
        provider.cancel();
        editor = info;
        InputConnection ic = info == null ? null : getCurrentInputConnection();
        demoAllowed = ic != null && safe(info) && unlocked();
        flow.bind(demoAllowed ? ic : null);
        draw();
    }
    private boolean valid() {
        return demoAllowed && isInputViewShown() && editor == getCurrentInputEditorInfo()
                && safe(editor) && unlocked() && flow.matches(getCurrentInputConnection());
    }
    private static boolean safe(EditorInfo info) {
        if (info == null) return false;
        int type = info.inputType;
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int value = type & InputType.TYPE_MASK_VARIATION;
        return value != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
               value != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
               value != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
               (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }
    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this); root.addView(row); return row;
    }
    private void key(LinearLayout row, String text, float weight, Runnable click) {
        key(row,text,text,weight,0,click);
    }
    private void key(LinearLayout row, String text, String hint, float weight, int kind, Runnable click) {
        Button view=new Button(this); view.setText(text); view.setContentDescription(hint);
        view.setAllCaps(false); view.setMinWidth(0); view.setMinimumWidth(0); view.setMinHeight(0); view.setMinimumHeight(0);
        view.setPadding(0,0,0,0); view.setTextSize(kind==0?16:13); view.setGravity(Gravity.CENTER);
        view.setTextColor(kind==2?ui.onAccent:ui.fg); view.setSingleLine(kind == 0);
        if (kind != 0) view.setMaxLines(2);
        view.setAutoSizeTextTypeUniformWithConfiguration(dp(10), Math.max(dp(10)+1, Math.round((kind==0?16:13)
                * getResources().getDisplayMetrics().scaledDensity)), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        view.setBackground(ui.touch(kind==2?ui.accent:kind==1?ui.control:ui.key,8,false));
        view.setStateListAnimator(null);
        int whenDrawn = generation;
        view.setOnClickListener(v -> {
            if (whenDrawn != generation || !isInputViewShown()) return;
            if (demoAllowed && !valid()) { reset(null); return; }
            click.run();
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,dp(kind==0?45:44),weight);
        size.setMargins(dp(1.5f),dp(2),dp(1.5f),dp(2)); row.addView(view,size);
    }
    private void draw() {
        if (root == null) return;
        generation++;
        label = null;
        root.removeAllViews();
        ui=new ZevUi(this); root.setBackgroundColor(ui.bg);
        if (demoAllowed) {
            label=ui.text("",14,ui.fg,flow.state!=DraftFlow.State.READY);
            label.setPadding(dp(12),dp(7),dp(12),dp(7)); label.setMaxLines(3); label.setVerticalScrollBarEnabled(true);
            label.setMovementMethod(new android.text.method.ScrollingMovementMethod());
            label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            label.setBackground(ui.shape(ui.panel,12,true));
            LinearLayout.LayoutParams labelBox=new LinearLayout.LayoutParams(-1,-2);
            labelBox.setMargins(dp(1),0,dp(1),dp(4)); root.addView(label,labelBox);
            LinearLayout actions=row();
            switch (flow.state) {
                case IDLE:
                    key(actions,"Жишээ бичвэр","Жишээ бичвэр эхлүүлэх",2,2,this::startDemo);
                    key(actions,scenario.title,"Жишээний төлөв солих · "+scenario.title,1,1,() -> {
                        scenario = scenario.next(); draw();
                    });
                    break;
                case RECORDING_DEMO:
                    key(actions,"Дуусгах","Жишээ бичвэр бэлдэх",2,2,this::process);
                    cancelKey(actions); break;
                case PROCESSING_DEMO: cancelKey(actions); break;
                case READY:
                    key(actions,"Эх рүү","Эх бичвэрийг сэргээх",1,1,() -> { flow.restore(); updateLabel(); });
                    key(actions,"Оруулах","Идэвхтэй талбарт бичвэр оруулах",1.2f,2,this::insert);
                    cancelKey(actions); break;
                case ERROR:
                    key(actions,"Дахин оролдох",1,this::startDemo);
                    cancelKey(actions); break;
            }
            updateLabel();
        }
        for (String line : symbols ? SYMBOLS : english ? EN : MN) {
            LinearLayout letters = row();
            for (int i=0;i<line.length();i++) {
                String value = String.valueOf(line.charAt(i));
                String cap = shift ? value.toUpperCase(Locale.ROOT) : value;
                key(letters,cap,1,() -> { type(cap); if (shift) { shift = false; draw(); } });
            }
        }
        LinearLayout controls = row();
        key(controls,symbols?(english?"ABC":"АБВ"):"123","Тоо, тэмдэг солих",1.2f,1,() -> { symbols = !symbols; shift = false; draw(); });
        key(controls,shift?"⬆":"⇧","Том үсэг",.8f,1,() -> { if(!symbols) { shift = !shift; draw(); } });
        key(controls,english ? "EN" : "МН","Бичих хэл солих",1,1,() -> { english = !english; symbols = shift = false; draw(); });
        key(controls,"◎","Өөр гар сонгох",1,1,() -> { cancel(); getSystemService(InputMethodManager.class).showInputMethodPicker(); });
        key(controls,",",1,() -> type(","));
        key(controls,english?"English":"Монгол","Зай",3,0,() -> type(" "));
        key(controls,".",1,() -> type("."));
        key(controls,"⌫","Арилгах",1,1,this::erase);
        key(controls,"↵","Шинэ мөр",1,1,() -> type("\n"));
    }
    private void cancelKey(LinearLayout row) {
        key(row,"Цуцлах","Туршилтыг цуцлах",1,1,this::cancel);
    }
    private void cancel() { provider.cancel(); flow.cancel(); draw(); }
    private void startDemo() {
        if (android.os.SystemClock.uptimeMillis() < ignoreStartUntil) return;
        if (flow.state == DraftFlow.State.ERROR) flow.cancel();
        if (valid() && flow.start(getCurrentInputConnection())) draw();
    }
    private void process() {
        long request = flow.process();
        if (request < 0) return;
        draw();
        provider.process(request, scenario, (id, raw, cleaned, code) -> {
            if (!flow.current(id)) return;
            if (!valid()) { reset(null); return; }
            if (flow.receive(id,getCurrentInputConnection(),raw,cleaned,code)) draw();
        });
    }
    private void updateLabel() {
        if (label == null) return;
        switch (flow.state) {
            case IDLE: label.setText("Жишээ бичвэр, микрофон холбоогүй"); break;
            case RECORDING_DEMO: label.setText("Mock · Бичлэгийн туршилт, микрофон идэвхгүй"); break;
            case PROCESSING_DEMO: label.setText("Mock · Бичвэр бэлдэж байна…"); break;
            case READY:
                label.setText("Mock · "+(flow.warning.isEmpty() ? "Эх" : flow.warning)
                        +" — "+flow.original+"\nЗасвар — "+flow.draft);
                label.post(() -> {
                    if (label != null && label.getLayout() != null && flow.state == DraftFlow.State.READY)
                        label.scrollTo(0,Math.max(0,label.getLayout().getHeight()-label.getHeight()
                                +label.getPaddingTop()+label.getPaddingBottom()));
                });
                break;
            case ERROR: label.setText("Mock · "+flow.error); break;
        }
    }
    private void insert() {
        InputConnection ic = getCurrentInputConnection();
        if (!valid()) { reset(null); return; }
        if (flow.insert(ic, value -> valid() && ic == getCurrentInputConnection() && ic.commitText(value,1))) {
            ignoreStartUntil = android.os.SystemClock.uptimeMillis() + android.view.ViewConfiguration.getDoubleTapTimeout();
            draw();
        }
        else if (label != null) label.setText("Оруулж чадсангүй. Бичвэрээ шалгана уу.\n"+flow.draft);
    }
    private void type(String value) {
        if (flow.state == DraftFlow.State.READY) { flow.append(value); updateLabel(); return; }
        if (flow.state != DraftFlow.State.IDLE) return;
        InputConnection ic = getCurrentInputConnection(); if (ic != null) ic.commitText(value,1);
    }
    private void erase() {
        if (flow.state == DraftFlow.State.READY) { flow.erase(); updateLabel(); return; }
        if (flow.state != DraftFlow.State.IDLE) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence selection = ic.getSelectedText(0);
            if (selection != null && selection.length() > 0) ic.commitText("",1);
            else ic.deleteSurroundingTextInCodePoints(1,0);
        }
    }
}
