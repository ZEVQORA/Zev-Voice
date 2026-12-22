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
    static final String EXTRA_FOCUS_ACCOUNT = "com.zevqora.zevvoice.FOCUS_ACCOUNT";
    private static final int MIC_REQUEST = 7;
    private Store store;
    private Account account;
    private LinearLayout accountCard;
    private String pendingEmail;
    private final java.util.concurrent.ExecutorService network = java.util.concurrent.Executors.newSingleThreadExecutor();
    private ZevUi ui;
    private TextView status, enableDot, selectDot, tryDot, micDot, micStatus;
    private Button enable, pick, mic;
    private LinearLayout micCard;
    private ScrollView screen;
    private boolean askedMic;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); ui=new ZevUi(this); store=new Store(this);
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
        add(page,ui.text("Дараад ярь, бичвэрээ шалгаж засаад өөрөө оруул. Монгол, англи гар болон латинаас кирилл хөрвүүлэлт офлайн.",15,ui.muted,false),6);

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

        accountCard=card(); add(page,accountCard,12); drawAccount();

        LinearLayout habits=card(); add(page,habits,12);
        TextView habitsTitle=ui.text("Миний бичдэг хэв маяг",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) habitsTitle.setAccessibilityHeading(true);
        habits.addView(habitsTitle);
        add(habits,ui.text("Монгол үгийг латинаар хэрхэн бичдэгийг тань (kh эсвэл h, bna эсвэл baina) утсан дотор чинь сурна. Дуугаар бичихэд яг таны хэв маягаар гарна.",14,ui.muted,false),5);
        toggle(habits,"Хэв маягийг минь сур","learn",false);
        add(habits,ui.text("Зөвхөн энэ гараар бичсэн үгийн хэлбэр, тоо хадгалагдана. Чатын бичвэр хадгалахгүй, бусдын мессежийг уншихгүй, утаснаас гаргахгүй. Нууц үг, incognito талбарт ажиллахгүй.",12,ui.muted,false),2);
        add(habits,action("Сурсныг арилгах",false,() -> {
            store.remove("style"); store.set("wipe",true);
            android.widget.Toast.makeText(this,"Арилгалаа",android.widget.Toast.LENGTH_SHORT).show();
        }),8);
        toggle(habits,"Товч дарахад чичрэх","haptics",true);
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0) toggle(habits,"QA жишээ товч (Mock)","qa",false);

        LinearLayout lab=card(); add(page,lab,12);
        TextView title=ui.text("Туршилтын талбар",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
        lab.addView(title);
        tryDot=ui.text("04  /  Шалгах",13,ui.accent,true); add(lab,tryDot,6);
        add(lab,ui.text("A талбарт микрофон дараад ярь, засаад «Оруулах». EN гараар «sainuu» гэж бичээд санал болгосныг дар. Нууц үгийн талбарт дуу унтарна.",14,ui.muted,false),5);
        field(lab,"A · Энд бичиж үз…",false);
        field(lab,"B · Хоёр дахь талбар",false);
        field(lab,"Нууц үгийн тест · Дуу унтраалттай",true);
        add(page,ui.text("Дуу зөвхөн микрофон дарсан үед бичигдэж, ZEV серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. «Цэгцлэх», «EN» дарвал тухайн бичвэр мөн адил очно. Апп, ZEV сервер дуу, бичвэр хадгалахгүй. Чат руу автоматаар илгээхгүй.\n\nҮгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0.",12,ui.muted,false),14);
        page.setFocusableInTouchMode(true); page.requestFocus(); setContentView(screen);
        if (getIntent().getBooleanExtra(EXTRA_FOCUS_ACCOUNT,false)) screen.post(() -> screen.smoothScrollTo(0,accountCard.getTop()));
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
    private void toggle(LinearLayout host,String caption,String name,boolean otherwise) {
        android.widget.Switch s=new android.widget.Switch(this); s.setText(caption); s.setTextSize(16); s.setTextColor(ui.fg); s.setMinHeight(ui.dp(48));
        s.setThumbTintList(tint(0xfff4f4f6,ui.accent)); s.setTrackTintList(tint(0xff8a8f9c,ui.accent)); s.setChecked(store.flag(name,otherwise)); s.setOnCheckedChangeListener((v,on) -> store.set(name,on)); add(host,s,6);
    }
    private static android.content.res.ColorStateList tint(int off,int on) {
        return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{on,off});
    }
    private String meta(String name) {
        try { Bundle b=getPackageManager().getApplicationInfo(getPackageName(),PackageManager.GET_META_DATA).metaData; return b==null?null:b.getString(name); }
        catch (PackageManager.NameNotFoundException e) { return null; }
    }
    /** Email, then the code from that email. Only voice needs an account; typing never does. */
    private void drawAccount() {
        account=new Account(meta("ZEV_SUPABASE_URL"),meta("ZEV_SUPABASE_KEY"),ZevKeyboard.vault(store));
        accountCard.removeAllViews();
        TextView title=ui.text("Бүртгэл",20,ui.fg,true); if (Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
        accountCard.addView(title);
        if (!account.configured()) { add(accountCard,ui.text("Энэ хувилбарт нэвтрэлт тохируулаагүй.",14,ui.muted,false),5); return; }
        if (account.signedIn()) {
            add(accountCard,ui.text("✓  "+account.email(),15,ui.fg,true),6);
            add(accountCard,action("Гарах",false,() -> { account.signOut(); drawAccount(); }),8); return;
        }
        add(accountCard,ui.text(pendingEmail==null?"Дуугаар бичихэд нэвтэрнэ. Нууц үг хэрэггүй, имэйлд код очно.":pendingEmail+" хаяг руу код илгээлээ.",14,ui.muted,false),5);
        EditText input=field(accountCard,pendingEmail==null?"Имэйл хаяг":"Имэйлээр ирсэн код",false);
        input.setInputType(pendingEmail==null?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:InputType.TYPE_CLASS_NUMBER); input.setMaxLines(1);
        TextView problem=ui.text("",14,ui.accent,false); problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Button go=action(pendingEmail==null?"Код авах":"Нэвтрэх",true,() -> {
            String value=input.getText().toString().trim(), email=pendingEmail; Account a=account;
            if (email==null ? !value.matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+") : !value.matches("[0-9]{6,10}")) { problem.setText(email==null?"Имэйл хаягаа шалгана уу":"Кодоо шалгана уу"); return; }
            problem.setText("Түр хүлээнэ үү…");
            network.execute(() -> {
                String error=email==null?a.sendCode(value):a.verify(email,value);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (error==null) { pendingEmail=email==null?value:null; drawAccount(); }
                    else problem.setText("wrong_code".equals(error)?"Код буруу эсвэл хугацаа нь дууссан":"rate_limited".equals(error)?"Хэт олон оролдлого. Түр хүлээнэ үү":"no_network".equals(error)?"Сүлжээний холболт алга":"Нэвтэрч чадсангүй");
                });
            });
        });
        add(accountCard,problem,4); add(accountCard,go,4);
        if (pendingEmail!=null) add(accountCard,action("Өөр имэйл",false,() -> { pendingEmail=null; drawAccount(); }),4);
    }
    @Override protected void onDestroy() { network.shutdown(); super.onDestroy(); }
    private EditText field(LinearLayout lab,String hint, boolean password) {
        EditText field=new EditText(this); field.setHint(hint); field.setTextSize(15);
        field.setTextColor(ui.fg); field.setHintTextColor(ui.muted); field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); field.setMaxLines(password ? 1 : 3); field.setMinHeight(ui.dp(48));
        field.setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8)); field.setBackground(ui.shape(ui.bg,12,true));
        add(lab,field,8); return field;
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
        micStatus.setText(granted?"Микрофон дарахад л бичигдэнэ.":"Зөвхөн микрофон дарсан үед дуу бичнэ. Зөвшөөрлөө хэзээ ч цуцалж болно.");
        mic.setText(granted?"Зөвшөөрсөн":askedMic&&!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)?"Тохиргоонд зөвшөөрөх":"Микрофон зөвшөөрөх");
        mic.setEnabled(!granted); mic.setAlpha(granted?.58f:1f);
    }
}
