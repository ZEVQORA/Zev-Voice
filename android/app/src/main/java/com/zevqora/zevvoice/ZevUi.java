package com.zevqora.zevvoice;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.TextView;

final class ZevUi {
    final Context c;
    boolean dark;
    int bg, panel, fg, muted, line, key, control, accent, onAccent, soft, link;
    /** Only the keyboard uses these: the lower edge of a key, a key's opaque bubble, the voice key, corner and look. */
    int edge, bubble, voice=BLUE; float radius=8; Skin skin;
    /** The voice key and level bars. Too light for text on white; use link for that. */
    static final int BLUE=0xff179bfc;
    /** The site's two curves: OUT settles softly, VOICE overshoots a little and springs back. */
    static final android.view.animation.Interpolator OUT=new android.view.animation.PathInterpolator(.16f,1f,.3f,1f), VOICE=new android.view.animation.PathInterpolator(.2f,1.25f,.35f,1f);
    /** Two corners, everywhere: what holds things, and what is pressed or written in. */
    static final int CARD=22, CONTROL=15;
    private static Typeface[] onest;
    /** The site's font. */
    final Typeface regular, medium, bold;
    ZevUi(Context c) {
        this.c=c;
        if(onest==null) onest=new Typeface[]{face(c,"Regular"),face(c,"Medium"),face(c,"Bold")};
        regular=onest[0]; medium=onest[1]; bold=onest[2];
        dark=night(c);
        // Day: the colours of the site (site/app/globals.css), navy, sky, ice. Night: the blue of the evening, never black; sky blue buttons and the yellow of a lit ger.
        bg=dark?0xff263850:0xffd3e2f6; panel=dark?0xff31465f:Color.WHITE;
        fg=dark?0xfff4f8fd:0xff022259; muted=dark?0xffbccbde:0xff33507f;
        line=dark?0xff47607e:0xffbdd2ee; key=dark?0xff4e6785:Color.WHITE;
        control=dark?0xff384f6b:0xffb9cde9; soft=dark?0xff3d5571:0xffe8f1fe;
        accent=dark?0xff8fd0ff:0xff022259; onAccent=dark?0xff022259:Color.WHITE;
        link=dark?0xfff6d28e:0xff0759c4;
        edge=dark?0xff1a283b:0xff9db4d6; bubble=key;
    }
    /** The look the user chose for the keyboard. The app's own screens keep the brand's colours. */
    ZevUi wear(Skin s) {
        skin=s; radius=s.radius;
        if(s.make!=Keys.ZEV && s.theme==null && s.photo==null) {
            boolean phone=s.make==Keys.IPHONE; edge=0; fg=muted=dark?0xffffffff:0xff000000; line=dark?0xff4a4a4d:0xffb4b8c0;
            bg=phone?(dark?0xff202022:0xffd1d4db):(dark?0xff17181b:0xffeceef2); key=dark?(phone?0xff5a5a5e:0xff3b3d42):0xffffffff; control=phone?(dark?0xff3c3c3f:0xffb0b5bf):(dark?0xff282a2e:0xffd9dde4);
            bubble=dark?(phone?0xff5a5a5e:0xff3b3d42):0xffffffff; panel=bg; soft=key; accent=dark?0xffffffff:0xff1c1c1e; onAccent=dark?0xff1c1c1e:0xffffffff; link=dark?0xff8ec5ff:0xff0759c4;
        }
        if(s.theme!=null) {
            Skin.Theme t=s.theme; dark=t.dark; bg=t.bottom; key=bubble=t.key; control=t.side; panel=t.key; soft=t.side; fg=t.fg; muted=t.fg; link=t.accent;
            accent=t.accent; onAccent=t.on; voice=t.voice; line=mix(t.fg,t.key,.18f); edge=mix(0xff000000,t.bottom,dark?.5f:.22f);
        }
        if(s.photo!=null) {
            int see=Math.round(255*s.solid)<<24, more=Math.round(255*Math.min(1,s.solid+.16f))<<24; dark=s.darkKeys; int base=dark?0x000000:0xffffff;
            fg=muted=link=dark?0xffffffff:0xff022259; key=see|base; control=more|base; panel=more|base; soft=(dark?0x38ffffff:0x24022259); line=dark?0x40ffffff:0x40022259;
            bubble=dark?0xff20242c:0xffffffff; bg=dark?0xff20242c:0xffd3e2f6; edge=0; accent=dark?0xffffffff:0xff022259; onAccent=dark?0xff022259:0xffffffff;
        }
        return this;
    }
    private static int mix(int a,int b,float k) {
        int out=0xff; for(int s=16;s>=0;s-=8) out=out<<8|Math.round((a>>s&255)*k+(b>>s&255)*(1-k)); return out;
    }
    /** The theme chosen in the settings, otherwise the phone's. */
    static boolean night(Context c) {
        Store s=new Store(c); if(s.flag("day",false)) return false; if(s.flag("night",false)) return true;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private static Typeface face(Context c,String name) {
        try { return Typeface.createFromAsset(c.getAssets(),"fonts/Onest-"+name+".ttf"); }
        catch(RuntimeException e) { return Typeface.create("Regular".equals(name)?"sans-serif":"sans-serif-medium",Typeface.NORMAL); }
    }
    /** False when the person turned animations off on the phone. Then everything is simply there. */
    static boolean motion() { return android.animation.ValueAnimator.areAnimatorsEnabled(); }
    /** How far an animation is, 0 to 1 (VOICE passes 1 for a moment). */
    static float at(long since,long now,long ms,android.view.animation.Interpolator curve) {
        float f=(now-since)/(float)ms; return f>=1?1:curve.getInterpolation(Math.max(0,f));
    }
    /** Gives under the finger and springs back. */
    void springy(android.view.View v) {
        if(!motion()) { v.setStateListAnimator(null); return; }
        android.animation.StateListAnimator s=new android.animation.StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed},scale(v,.955f,110,OUT)); s.addState(new int[]{},scale(v,1f,420,VOICE)); v.setStateListAnimator(s);
    }
    private static android.animation.Animator scale(android.view.View v,float to,long ms,android.view.animation.Interpolator curve) {
        android.animation.ObjectAnimator a=android.animation.ObjectAnimator.ofPropertyValuesHolder(v,
                android.animation.PropertyValuesHolder.ofFloat("scaleX",to),android.animation.PropertyValuesHolder.ofFloat("scaleY",to));
        a.setDuration(ms); a.setInterpolator(curve); return a;
    }
    /** Rises into place, as sections do on the site. */
    static void rise(android.view.View v,float from,long delay) {
        if(!motion()) return;
        v.setAlpha(0); v.setTranslationY(from); v.animate().alpha(1).translationY(0).setStartDelay(delay).setDuration(620).setInterpolator(OUT);
    }
    int dp(float amount) { return Math.round(amount*c.getResources().getDisplayMetrics().density); }
    GradientDrawable shape(int color, int radius, boolean outline) {
        GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        if(outline) g.setStroke(dp(1),line); return g;
    }
    android.graphics.drawable.Drawable touch(int color, int radius, boolean outline) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return shape(color,radius,outline);
        return new RippleDrawable(ColorStateList.valueOf(dark?0x24ffffff:0x1a022259),shape(color,radius,outline),null);
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(c); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(bold?medium:regular); t.setLetterSpacing(-.012f); return t;
    }
}
