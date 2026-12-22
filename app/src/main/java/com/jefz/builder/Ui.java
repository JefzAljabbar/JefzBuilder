package com.jefz.builder;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.View;
import android.widget.*;

class Ui {
    static final int BG = 0xFF0B1020, CARD = 0xFF151C32, MUTED = 0xFF8B9AB8, CYAN = 0xFF22D3EE, GREEN = 0xFF34D399, RED = 0xFFF87171;
    final Context c;
    Ui(Context c) { this.c = c; }

    int dp(int v) { return (int) (v * c.getResources().getDisplayMetrics().density); }

    GradientDrawable round(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    GradientDrawable gradient(int a, int b, int r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b}); g.setCornerRadius(dp(r)); return g;
    }

    Drawable ripple(Drawable d) { return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), d, null); }

    LinearLayout column() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    LinearLayout card(Drawable bg) { LinearLayout l = column(); l.setBackground(bg); l.setPadding(dp(18), dp(16), dp(18), dp(16)); return l; }

    TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(c); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    Button button(String s, Drawable bg, View.OnClickListener l) {
        Button b = new Button(c); b.setText(s); b.setTextColor(-1); b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setBackground(ripple(bg)); b.setStateListAnimator(null); b.setPadding(dp(12), dp(14), dp(12), dp(14)); b.setOnClickListener(l);
        return b;
    }

    LinearLayout.LayoutParams margin(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); return p; }
}
