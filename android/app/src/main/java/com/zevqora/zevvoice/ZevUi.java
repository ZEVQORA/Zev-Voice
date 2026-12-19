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
    final boolean dark;
    final int bg, panel, fg, muted, line, key, control, accent, onAccent, soft;
    ZevUi(Context c) {
        this.c=c;
        dark=(c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xff121419:0xfff4f5f8; panel=dark?0xff1d2027:Color.WHITE;
        fg=dark?0xfff4f5f8:0xff161820; muted=dark?0xffaeb4c2:0xff555c6d;
        line=dark?0xff383c47:0xffdce0e9; key=dark?0xff2c303a:Color.WHITE;
        control=dark?0xff363b47:0xffe3e6ee; soft=dark?0xff282447:0xffebe9ff;
        accent=dark?0xffbdb5ff:0xff4e3cdb; onAccent=dark?0xff17122c:Color.WHITE;
    }
    int dp(float amount) { return Math.round(amount*c.getResources().getDisplayMetrics().density); }
    GradientDrawable shape(int color, int radius, boolean outline) {
        GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        if(outline) g.setStroke(dp(1),line); return g;
    }
    android.graphics.drawable.Drawable touch(int color, int radius, boolean outline) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return shape(color,radius,outline);
        return new RippleDrawable(ColorStateList.valueOf(dark?0x24ffffff:0x1a141549),shape(color,radius,outline),null);
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(c); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL)); return t;
    }
}
