package com.zevqora.zevvoice;

import android.Manifest;
import android.inputmethodservice.InputMethodService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ZevKeyboard extends InputMethodService {
    private static final String[] MN = {"фцужэнгшүзкъ","йыбөахролдпе","ячёсмитьвющ"};
    private static final String[] EN = {"qwertyuiop","asdfghjkl","zxcvbnm"};
    private final DraftFlow flow = new DraftFlow();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MockProvider provider = new MockProvider(new MockProvider.Scheduler() {
        public void after(long ms, Runnable task) { handler.postDelayed(task, ms); }
        public void clear() { handler.removeCallbacksAndMessages(null); }
    });
    private final Recorder recorder = new Recorder(handler);
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private volatile AsrClient request;
    private byte[] lastAudio; // RAM only, kept for "Дахин илгээх"; cleared on cancel, insert and field change
    private boolean demoRun, stopping, debuggable;
    private MockProvider.Case scenario = MockProvider.Case.OK;
    private EditorInfo editor;
    private int generation;
    private long ignoreStartUntil;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent event) { reset(null); }
    };
    private LinearLayout root;
    private TextView label;
    private LevelView levels;
    private boolean english, shift, symbols, voiceAllowed;
    private static final String[] SYMBOLS={"1234567890","@#$%&-+()","!?;:\"" + "'" + "/_="};
    private ZevUi ui;
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public View onCreateInputView() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(6),dp(7),dp(6),dp(7)); draw(); return root;
    }
    @Override public void onCreate() {
        super.onCreate();
        debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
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
        root = null; reset(null); network.shutdownNow(); super.onDestroy();
    }
    private boolean unlocked() {
        return getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    /** Any field change, hide, lock or screen-off drops recording, request and preview. */
    private void reset(EditorInfo info) {
        stopWork();
        editor = info;
        InputConnection ic = info == null ? null : getCurrentInputConnection();
        voiceAllowed = ic != null && safe(info) && unlocked();
        flow.bind(voiceAllowed ? ic : null);
        draw();
    }
    private void stopWork() {
        provider.cancel();
        recorder.stopAndDiscard();
        AsrClient pending = request; request = null;
        if (pending != null) new Thread(pending::cancel, "zev-cancel").start();
        lastAudio = null; demoRun = false; stopping = false;
    }
    private boolean valid() {
        return voiceAllowed && isInputViewShown() && editor == getCurrentInputEditorInfo()
                && safe(editor) && unlocked() && flow.matches(getCurrentInputConnection());
    }
    /** Voice is off in password, incognito and non-text fields; only plain keys work there. */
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
    private String baseUrl() {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA);
            return ai.metaData == null ? null : ai.metaData.getString("ZEV_API_BASE_URL");
        } catch (PackageManager.NameNotFoundException e) { return null; }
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
        view.setPadding(0,0,0,0); view.setTextSize(kind==0?16:kind==2?15:13); view.setGravity(Gravity.CENTER);
        view.setTextColor(kind==2?ui.onAccent:ui.fg); view.setSingleLine(kind == 0);
        if (kind != 0) view.setMaxLines(2);
        view.setAutoSizeTextTypeUniformWithConfiguration(dp(10), Math.max(dp(10)+1, Math.round((kind==0?16:13)
                * getResources().getDisplayMetrics().scaledDensity)), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        view.setBackground(ui.touch(kind==2?ui.accent:kind==1?ui.control:ui.key,kind==2?12:8,false));
        view.setStateListAnimator(null);
        int whenDrawn = generation;
        view.setOnClickListener(v -> {
            if (whenDrawn != generation || !isInputViewShown()) return;
            if (voiceAllowed && !valid()) { reset(null); return; }
            click.run();
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,dp(kind==0?45:kind==2?52:48),weight);
        size.setMargins(dp(1.5f),dp(2),dp(1.5f),dp(2)); row.addView(view,size);
    }
    private void draw() {
        if (root == null) return;
        generation++;
        label = null; levels = null;
        root.removeAllViews();
        ui=new ZevUi(this); root.setBackgroundColor(ui.bg);
        if (voiceAllowed) {
            label=ui.text("",14,ui.fg,flow.state!=DraftFlow.State.READY);
            label.setPadding(dp(12),dp(7),dp(12),dp(7)); label.setMaxLines(3); label.setVerticalScrollBarEnabled(true);
            label.setMovementMethod(new android.text.method.ScrollingMovementMethod());
            label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            label.setBackground(ui.shape(ui.panel,12,true));
            LinearLayout.LayoutParams labelBox=new LinearLayout.LayoutParams(-1,-2);
            labelBox.setMargins(dp(1),0,dp(1),dp(4)); root.addView(label,labelBox);
            if (flow.state == DraftFlow.State.RECORDING && !demoRun) {
                levels = new LevelView(this, ui.accent);
                LinearLayout.LayoutParams wave = new LinearLayout.LayoutParams(-1, dp(36));
                wave.setMargins(dp(8),0,dp(8),dp(4)); root.addView(levels, wave);
            }
            LinearLayout actions=row();
            switch (flow.state) {
                case IDLE:
                    key(actions,"● Ярих","Дуу бичиж эхлэх",2.4f,2,this::startVoice);
                    if (debuggable) {
                        key(actions,"Жишээ","QA жишээ бичвэр, микрофонгүй",1,1,this::startDemo);
                        key(actions,scenario.title,"Жишээний төлөв солих · "+scenario.title,1,1,() -> {
                            scenario = scenario.next(); draw();
                        });
                    }
                    break;
                case RECORDING:
                    key(actions,"Дуусгах","Бичлэгийг дуусгаад бичвэр болгох",2,2,this::process);
                    cancelKey(actions); break;
                case PROCESSING: cancelKey(actions); break;
                case READY:
                    if (!flow.original.equals(flow.draft))
                        key(actions,"Эх рүү","Эх бичвэрийг сэргээх",1,1,() -> { flow.restore(); draw(); });
                    key(actions,"Оруулах","Идэвхтэй талбарт бичвэр оруулах",1.4f,2,this::insert);
                    cancelKey(actions); break;
                case ERROR:
                    if ("permission_denied".equals(flow.errorCode))
                        key(actions,"Зөвшөөрөл өгөх","Микрофоны зөвшөөрлийн тохиргоо нээх",1.6f,2,this::openPermission);
                    else if (lastAudio != null && DraftFlow.retryable(flow.errorCode))
                        key(actions,"Дахин илгээх","Ижил бичлэгийг дахин илгээх",1.6f,2,this::retry);
                    else if (!"not_configured".equals(flow.errorCode) && !"insecure_url".equals(flow.errorCode))
                        key(actions,"Дахин бичих","Шинээр бичиж эхлэх",1.6f,2,demoRun ? this::startDemo : this::startVoice);
                    cancelKey(actions); break;
            }
            updateLabel(0);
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
        key(row,"Цуцлах","Цуцлах",1,1,this::cancel);
    }
    private void cancel() { stopWork(); flow.cancel(); draw(); }
    private boolean beginAllowed() {
        if (android.os.SystemClock.uptimeMillis() < ignoreStartUntil) return false;
        if (flow.state == DraftFlow.State.ERROR) { stopWork(); flow.cancel(); }
        return valid();
    }
    /** Microphone starts only from this tap. Permission is never requested from the keyboard itself. */
    private void startVoice() {
        if (!beginAllowed()) return;
        InputConnection ic = getCurrentInputConnection();
        String config = AsrClient.check(baseUrl(), debuggable);
        if (config != null) { flow.refuse(ic, config); draw(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            flow.refuse(ic, "permission_denied"); draw(); return;
        }
        if (!flow.start(ic)) return;
        demoRun = false; stopping = false; lastAudio = null;
        draw();
        recorder.start(new Recorder.Listener() {
            public void level(float value, long elapsedMs) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                if (levels != null) levels.push(value);
                updateLabel(elapsedMs);
            }
            public void finished(byte[] wav) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                if (!valid()) { reset(null); return; }
                long id = flow.process();
                if (id < 0) return;
                lastAudio = wav; stopping = false;
                draw();
                send(id, wav);
            }
            public void failed(String code) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                stopping = false;
                if (flow.refuse(getCurrentInputConnection(), code)) draw();
            }
        });
    }
    private void send(long id, byte[] wav) {
        AsrClient client = new AsrClient(baseUrl(), 10_000, 30_000, debuggable);
        request = client;
        network.execute(() -> {
            AsrClient.Result r = client.transcribe(wav, null);
            handler.post(() -> {
                if (request != client) return;
                request = null;
                if (!flow.current(id)) return;
                if (!valid()) { reset(null); return; }
                if (flow.receive(id, getCurrentInputConnection(), r.raw, r.cleaned, r.code)) draw();
            });
        });
    }
    private void retry() {
        byte[] wav = lastAudio;
        if (wav == null || !valid()) return;
        long id = flow.retry(getCurrentInputConnection());
        if (id < 0) return;
        draw();
        send(id, wav);
    }
    private void openPermission() {
        cancel();
        startActivity(new Intent(this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(SetupActivity.EXTRA_FOCUS_MIC, true));
    }
    /** QA builds only: offline fixtures, clearly labelled, never in release. */
    private void startDemo() {
        if (!debuggable || !beginAllowed()) return;
        if (flow.start(getCurrentInputConnection())) { demoRun = true; draw(); }
    }
    private void process() {
        if (flow.state != DraftFlow.State.RECORDING || stopping) return;
        if (!demoRun) { stopping = true; recorder.finish(); updateLabel(0); return; }
        long request = flow.process();
        if (request < 0) return;
        draw();
        provider.process(request, scenario, (id, raw, cleaned, code) -> {
            if (!flow.current(id)) return;
            if (!valid()) { reset(null); return; }
            if (flow.receive(id,getCurrentInputConnection(),raw,cleaned,code)) draw();
        });
    }
    private void updateLabel(long elapsedMs) {
        if (label == null) return;
        String tag = demoRun ? "Mock · " : "";
        switch (flow.state) {
            case IDLE: label.setText(debuggable ? "Ярих дээр дарж бичнэ · QA: «Жишээ» микрофонгүй" : "Ярих дээр дарж бичнэ"); break;
            case RECORDING:
                if (demoRun) label.setText("Mock · Бичлэгийн туршилт, микрофон идэвхгүй");
                else if (stopping) label.setText("Бичлэгийг дуусгаж байна…");
                else { long s = elapsedMs / 1000; label.setText(String.format(Locale.ROOT, "Бичиж байна · %d:%02d / 0:30", s / 60, s % 60)); }
                break;
            case PROCESSING: label.setText(tag + "Бичвэр болгож байна…"); break;
            case READY:
                label.setText(tag + (flow.original.equals(flow.draft) && flow.warning.isEmpty() ? flow.draft
                        : (flow.warning.isEmpty() ? "Эх" : flow.warning) + " — " + flow.original + "\nЗасвар — " + flow.draft));
                label.post(() -> {
                    if (label != null && label.getLayout() != null && flow.state == DraftFlow.State.READY)
                        label.scrollTo(0,Math.max(0,label.getLayout().getHeight()-label.getHeight()
                                +label.getPaddingTop()+label.getPaddingBottom()));
                });
                break;
            case ERROR: label.setText(tag + flow.error); break;
        }
    }
    /** Commits text only; never presses send/enter, so nothing is auto-sent to a chat. */
    private void insert() {
        InputConnection ic = getCurrentInputConnection();
        if (!valid()) { reset(null); return; }
        if (flow.insert(ic, value -> valid() && ic == getCurrentInputConnection() && ic.commitText(value,1))) {
            lastAudio = null; demoRun = false;
            ignoreStartUntil = android.os.SystemClock.uptimeMillis() + android.view.ViewConfiguration.getDoubleTapTimeout();
            draw();
        }
        else if (label != null) label.setText("Оруулж чадсангүй. Бичвэрээ шалгана уу.\n"+flow.draft);
    }
    private void type(String value) {
        if (flow.state == DraftFlow.State.READY) { flow.append(value); updateLabel(0); return; }
        if (flow.state != DraftFlow.State.IDLE) return;
        InputConnection ic = getCurrentInputConnection(); if (ic != null) ic.commitText(value,1);
    }
    private void erase() {
        if (flow.state == DraftFlow.State.READY) { flow.erase(); updateLabel(0); return; }
        if (flow.state != DraftFlow.State.IDLE) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence selection = ic.getSelectedText(0);
            if (selection != null && selection.length() > 0) ic.commitText("",1);
            else ic.deleteSurroundingTextInCodePoints(1,0);
        }
    }
}
