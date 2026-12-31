package com.zevqora.zevvoice;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.inline.InlinePresentationSpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Saved passwords, names, addresses and codes from the password manager the user chose in Android's settings (Google's, usually), in one
 * row over the keys. Android draws them and puts the chosen one into the field: what they say is never known to this keyboard. Android 11+.
 */
final class Fill extends LinearLayout {
    static final int HEIGHT = 52; private static final int CHIP = 38, MOST = 6;
    private final LinearLayout row; private final HorizontalScrollView all; private final TextView close; private final ZevUi ui;
    private int turn; // an answer that comes after the next one is late

    Fill(Context c, ZevUi ui, Runnable closed) {
        super(c); this.ui = ui; setGravity(Gravity.CENTER_VERTICAL); setPadding(ui.dp(5), 0, ui.dp(5), 0);
        row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL); all = new HorizontalScrollView(c); all.setHorizontalScrollBarEnabled(false); all.setFillViewport(false); all.addView(row, new ViewGroup.LayoutParams(-2, -1));
        addView(all, new LayoutParams(0, -1, 1));
        close = ui.text("✕", 15, ui.fg, false); close.setGravity(Gravity.CENTER); close.setContentDescription("Хадгалсан мэдээллийг хаах"); close.setOnClickListener(v -> { clear(); closed.run(); }); addView(close, new LayoutParams(ui.dp(44), -1));
        // They are surfaces of their own: without this they would be drawn over the edge of the row.
        all.setOnScrollChangeListener((v, x, y, a, b) -> cut()); all.addOnLayoutChangeListener((v, a, b, x, y, e, f, g, h) -> cut()); setVisibility(GONE);
    }
    private void cut() {
        for (int i = 0; i < row.getChildCount(); i++) { View v = row.getChildAt(i); int from = all.getScrollX() - v.getLeft(); Rect r = new Rect(0, 0, v.getWidth(), v.getHeight()); if (!r.intersect(from, 0, from + all.getWidth(), v.getHeight())) r.setEmpty(); v.setClipBounds(r); }
    }
    boolean full() { return row.getChildCount() > 0; }
    void clear() { turn++; row.removeAllViews(); }
    /** `closing`: the row stands where the words and the voice key were, so there is a way back to them. */
    void closing(boolean on) { close.setVisibility(on ? VISIBLE : GONE); }
    void put(List<View> views) {
        row.removeAllViews(); all.scrollTo(0, 0);
        for (View v : views) { LayoutParams room = new LayoutParams(-2, ui.dp(CHIP)); room.setMargins(ui.dp(3), 0, ui.dp(3), 0); row.addView(v, room); }
    }

    /** Android asks how the row looks. The names are those of androidx.autofill's first style, written out: the keyboard has no libraries. */
    @TargetApi(30) static InlineSuggestionsRequest request(Context c, ZevUi ui) {
        Bundle all = new Bundle(), style = new Bundle(), chip = new Bundle(), title = new Bundle(), under = new Bundle(), lone = new Bundle();
        Icon back = Icon.createWithResource(c, R.drawable.chip).setTint(ui.control); int side = ui.dp(12), none = 0;
        chip.putBoolean("view_style", true); chip.putParcelable("background", back); chip.putIntArray("padding", new int[]{side, none, side, none});
        lone.putBoolean("view_style", true); lone.putParcelable("background", back); lone.putIntArray("padding", new int[]{side, none, side, none});
        title.putBoolean("text_view_style", true); title.putInt("text_color", ui.fg); title.putInt("text_size_unit", 2); title.putFloat("text_size", 14.5f);
        under.putBoolean("text_view_style", true); under.putInt("text_color", ui.muted); under.putInt("text_size_unit", 2); under.putFloat("text_size", 12);
        style.putBoolean("style_v1", true); style.putBundle("chip_style", chip); style.putBundle("single_icon_chip_style", lone); style.putBundle("title_style", title); style.putBundle("subtitle_style", under);
        String v1 = "androidx.autofill.inline.ui.version:v1"; all.putStringArrayList("androidx.autofill.inline.ui.version:key", new ArrayList<>(Collections.singletonList(v1))); all.putBundle(v1, style);
        InlinePresentationSpec one = new InlinePresentationSpec.Builder(new Size(ui.dp(48), ui.dp(CHIP)), new Size(ui.dp(260), ui.dp(CHIP))).setStyle(all).build();
        return new InlineSuggestionsRequest.Builder(Collections.singletonList(one)).setMaxSuggestionCount(MOST).build();
    }
    /** Each is made by Android in its own time; the row comes when all of them are there. */
    @TargetApi(30) void offer(InlineSuggestionsResponse from, Runnable then) {
        List<InlineSuggestion> found = from.getInlineSuggestions(); int now = ++turn, n = Math.min(MOST, found.size()); if (n == 0) { row.removeAllViews(); then.run(); return; }
        View[] made = new View[n]; int[] left = {n};
        for (int i = 0; i < n; i++) { int at = i; found.get(i).inflate(getContext(), new Size(-2, ui.dp(CHIP)), getContext().getMainExecutor(), v -> {
            if (now != turn) return; made[at] = v; if (--left[0] > 0) return;
            List<View> all = new ArrayList<>(); for (View x : made) if (x != null) all.add(x); put(all); then.run();
        }); }
    }
}
