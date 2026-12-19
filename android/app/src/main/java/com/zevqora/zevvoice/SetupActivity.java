package com.zevqora.zevvoice;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

public final class SetupActivity extends Activity {
    static final String EXTRA_FOCUS_MIC = "com.zevqora.zevvoice.FOCUS_MIC";
    private static final int MIC_REQUEST = 7;
    private ZevUi ui;
    private TextView status, enableDot, selectDot, tryDot, micDot, micStatus;
    private Button enable, pick, mic;
    private LinearLayout micCard;
    private ScrollView screen;
    private boolean askedMic;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); ui=new ZevUi(this);
        if (Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(ui.bg); getWindow().setNavigationBarColor(ui.bg);
        getWindow().getDecorView().setSystemUiVisibility(ui.dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        screen=new ScrollView(this); screen.setFillViewport(true); screen.setBackgroundColor(ui.bg);
        screen.setOnApplyWindowInsetsListener((v, insets) -> {
            if(Build.VERSION.SDK_INT>=30) {
                var bars=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard=insets.getInsets(WindowInsets.Type.ime()).bottom;
                screen.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,keyboard));
            }
            return insets;
        });
        LinearLayout page=stack(); page.setPadding(ui.dp(20),ui.dp(18),ui.dp(20),ui.dp(26));
        screen.addView(page);
        LinearLayout brand=new LinearLayout(this); brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView badge=new ImageView(this);
        badge.setImageResource(getApplicationInfo().icon);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(badge,new LinearLayout.LayoutParams(ui.dp(42),ui.dp(42)));
        TextView word=ui.text("ZEV Voice",22,ui.fg,true);
        LinearLayout.LayoutParams wordBox=new LinearLayout.LayoutParams(-2,-2); wordBox.leftMargin=ui.dp(12);
        brand.addView(word,wordBox);
        TextView by=ui.text("by ZEVQORA",12,ui.muted,false);
        LinearLayout.LayoutParams byBox=new LinearLayout.LayoutParams(-2,-2); byBox.leftMargin=ui.dp(8);
        brand.addView(by,byBox); page.addView(brand);
        TextView edition=ui.text("ANDROID  /  EARLY BUILD",11,ui.accent,true); edition.setLetterSpacing(.11f);
        add(page,edition,24);
        add(page,ui.text("Яриад бич. Өөрийнхөөрөө.",32,ui.fg,true),6);
        add(page,ui.text("Дараад ярь, бичвэрээ шалгаж засаад өөрөө оруул. Монгол, англи гар офлайн.",15,ui.muted,false),6);

        LinearLayout setup=card();
        add(page,setup,20);
        TextView setupTitle=ui.text("Гараа тохируулъя",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) setupTitle.setAccessibilityHeading(true);
        setup.addView(setupTitle);
        status=ui.text("",14,ui.muted,false); add(setup,status,4);
        enableDot=ui.text("",13,ui.accent,true); add(setup,enableDot,14);
        enable=action("ZEV гарыг идэвхжүүлэх",true,() -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        add(setup,enable,4);
        selectDot=ui.text("",13,ui.accent,true); add(setup,selectDot,10);
        pick=action("Ашиглах гараа сонгох",false,() -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        add(setup,pick,4);

        micCard=card(); add(page,micCard,12);
        TextView micTitle=ui.text("Микрофон",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) micTitle.setAccessibilityHeading(true);
        micCard.addView(micTitle);
        micDot=ui.text("",13,ui.accent,true); add(micCard,micDot,6);
        micStatus=ui.text("",14,ui.muted,false); add(micCard,micStatus,4);
        mic=action("Микрофон зөвшөөрөх",true,this::askMicrophone); add(micCard,mic,8);

        LinearLayout lab=card(); add(page,lab,12);
        TextView title=ui.text("Туршилтын талбар",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
        lab.addView(title);
        tryDot=ui.text("04  /  Шалгах",13,ui.accent,true); add(lab,tryDot,6);
        add(lab,ui.text("A талбарт «Ярих» дараад ярь, засаад «Оруулах». Нууц үгийн талбарт дуу унтарна.",14,ui.muted,false),5);
        field(lab,"A · Энд бичиж үз…",false);
        field(lab,"B · Хоёр дахь талбар",false);
        field(lab,"Нууц үгийн тест · Дуу унтраалттай",true);
        add(page,ui.text("Дуу зөвхөн «Ярих» дарсан үед бичигдэж, ZEV ASR сервер рүү илгээгдэнэ. Аппад дуу, бичвэр хадгалахгүй. Чат руу автоматаар илгээхгүй.",12,ui.muted,false),14);
        page.setFocusableInTouchMode(true); page.requestFocus(); setContentView(screen);
        if (getIntent().getBooleanExtra(EXTRA_FOCUS_MIC,false)) screen.post(() -> screen.smoothScrollTo(0,micCard.getTop()));
    }
    private LinearLayout stack() { LinearLayout v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout card() { LinearLayout v=stack(); v.setBackground(ui.shape(ui.panel,20,true)); v.setPadding(ui.dp(16),ui.dp(15),ui.dp(16),ui.dp(15)); return v; }
    private void add(LinearLayout host, View child, int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=ui.dp(top); host.addView(child,p);
    }
    private Button action(String caption,boolean main,Runnable click) {
        Button b=new Button(this); b.setText(caption); b.setTextSize(15); b.setAllCaps(false);
        b.setTextColor(main?ui.onAccent:ui.fg); b.setMinimumHeight(ui.dp(48));
        b.setBackground(ui.touch(main?ui.accent:ui.bg,12,!main)); b.setOnClickListener(v -> click.run()); return b;
    }
    private void field(LinearLayout lab,String hint, boolean password) {
        EditText field=new EditText(this); field.setHint(hint); field.setTextSize(15);
        field.setTextColor(ui.fg); field.setHintTextColor(ui.muted); field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); field.setMaxLines(password ? 1 : 3); field.setMinHeight(ui.dp(48));
        field.setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8)); field.setBackground(ui.shape(ui.bg,12,true));
        add(lab,field,8);
    }
    /** The system dialog appears only after this tap. After a permanent denial, open app settings instead. */
    private void askMicrophone() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) return;
        if (askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package",getPackageName(),null)));
            return;
        }
        askedMic=true;
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_REQUEST);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code,permissions,results); updateStatus();
    }
    @Override protected void onResume() { super.onResume(); updateStatus(); }
    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if(focus && status!=null) updateStatus(); }
    private void updateStatus() {
        boolean enabled=false;
        for (InputMethodInfo m:getSystemService(InputMethodManager.class).getEnabledInputMethodList()) {
            if (getPackageName().equals(m.getPackageName()) && ZevKeyboard.class.getName().equals(m.getServiceName())) enabled=true;
        }
        String id=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = new ComponentName(this,ZevKeyboard.class).equals(id==null?null:ComponentName.unflattenFromString(id));
        status.setText(selected?"ZEV гар сонгогдлоо. Доор бичиж үз.":enabled?"Идэвхтэй. Одоо ZEV гарыг сонго.":"Доорх хоёр алхмыг дарааллаар нь хийгээрэй.");
        enableDot.setText(enabled?"✓  Идэвхтэй":"01  /  Идэвхжүүлэх"); selectDot.setText(selected?"✓  Сонгосон":"02  /  Сонгох");
        enable.setText(enabled?"Гарын тохиргоо":"ZEV гарыг идэвхжүүлэх"); pick.setEnabled(enabled);
        pick.setAlpha(enabled?1f:.58f);
        boolean granted=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
        micDot.setText(granted?"✓  Зөвшөөрсөн":"03  /  Зөвшөөрөх");
        micStatus.setText(granted?"«Ярих» дарахад л бичигдэнэ.":"Зөвхөн «Ярих» дарсан үед дуу бичнэ. Зөвшөөрлөө хэзээ ч цуцалж болно.");
        mic.setText(granted?"Зөвшөөрсөн":askedMic&&!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)?"Тохиргоонд зөвшөөрөх":"Микрофон зөвшөөрөх");
        mic.setEnabled(!granted); mic.setAlpha(granted?.58f:1f);
    }
}
