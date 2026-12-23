package com.jefz.builder;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.Random;

// tema Material You, warna aksen berubah acak & halus
class Ui {
    static final int BG = 0, CARD = 1, BOX = 2, PRIMARY = 3, ON = 4, MUTED = 5, WHITE = 6, SOFT = 7;
    static final Random rnd = new Random();
    static float hue = rnd.nextInt(360), from = hue, to = hue;
    static long t0;
    final Context c;
    Ui(Context c) { this.c = c; }

    static int color(int role) {
        float h = (hue + 360) % 360;
        switch (role) {
            case BG: return Color.BLACK;
            case CARD: return Color.HSVToColor(new float[]{h, .08f, .10f});
            case BOX: return Color.HSVToColor(new float[]{h, .45f, .24f});
            case PRIMARY: return Color.HSVToColor(new float[]{h, .70f, .60f});
            case ON: return Color.HSVToColor(new float[]{h, .05f, .95f});
            case MUTED: return Color.HSVToColor(new float[]{h, .08f, .65f});
            case SOFT: return Color.HSVToColor(new float[]{(h + 60) % 360, .40f, .22f});
            default: return Color.WHITE;
        }
    }

    // 9 detik per perpindahan warna
    static void tick() {
        long now = System.currentTimeMillis();
        float p = (now - t0) / 9000f;
        if (p >= 1) { from = to; to = from + (rnd.nextBoolean() ? 1 : -1) * (50 + rnd.nextInt(110)); t0 = now; p = 0; }
        hue = from + (to - from) * p * p * (3 - 2 * p);
    }

    static void paint(View v, Runnable r) { v.setTag(r); r.run(); }

    static void apply(View v) {
        if (v.getTag() instanceof Runnable) ((Runnable) v.getTag()).run();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) apply(((ViewGroup) v).getChildAt(i));
    }

    int dp(int v) { return (int) (v * c.getResources().getDisplayMetrics().density); }

    // latar membulat mengikuti warna tema
    void shape(View v, int role, int radius) {
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(radius));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        paint(v, () -> g.setColor(color(role)));
    }

    LinearLayout column() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    LinearLayout card(int role) { LinearLayout l = column(); shape(l, role, 28); l.setPadding(dp(20), dp(18), dp(20), dp(18)); return l; }

    TextView text(String s, int size, int role, boolean bold) {
        TextView t = new TextView(c); t.setText(s); t.setTextSize(size);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        paint(t, () -> t.setTextColor(color(role)));
        return t;
    }

    ImageView icon(int res, int role) {
        ImageView i = new ImageView(c); i.setImageResource(res);
        paint(i, () -> i.setColorFilter(color(role)));
        return i;
    }

    TextView pill(String s, int bg, int fg, View.OnClickListener l) {
        TextView t = text(s, 15, fg, true); t.setGravity(Gravity.CENTER); t.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(30));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        paint(t, () -> { g.setColor(color(bg)); t.setTextColor(color(fg)); });
        t.setOnClickListener(l);
        return t;
    }

    LinearLayout.LayoutParams margin(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); return p; }

    // lurus saat diam; bergelombang & bergradasi bergerak saat ada proses
    static class Wave extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); final Path path = new Path(); boolean run; float value;
        Wave(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), mid = getHeight() / 2f;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5 * d); p.setStrokeCap(Paint.Cap.ROUND);
            p.setShader(null);
            if (!run && (value == 0 || value >= 1)) { // tidak ada proses
                p.setColor(color(PRIMARY)); cv.drawLine(4 * d, mid, w - 4 * d, mid, p);
                return;
            }
            long now = System.currentTimeMillis();
            float end = run ? w * .65f : w * Math.max(.05f, value), shift = (now % 1200) / 1200f;
            p.setColor(0x55FFFFFF); cv.drawLine(end + 6 * d, mid, w - 4 * d, mid, p);
            path.reset(); path.moveTo(4 * d, mid + (float) Math.sin((4 / 26f - shift) * 2 * Math.PI) * 3.5f * d);
            for (float x = 4 * d + 3; x <= end; x += 3)
                path.lineTo(x, mid + (float) Math.sin((x / (26 * d) - shift) * 2 * Math.PI) * 3.5f * d);
            float len = 160 * d;
            LinearGradient g = new LinearGradient(0, 0, len, 0, new int[]{shade(0), shade(70), shade(140), shade(0)}, null, Shader.TileMode.REPEAT);
            Matrix m = new Matrix(); m.setTranslate((now % 1600) / 1600f * len, 0); g.setLocalMatrix(m);
            p.setColor(Color.WHITE); p.setShader(g); cv.drawPath(path, p);
            postInvalidateOnAnimation();
        }
        static int shade(int add) { return Color.HSVToColor(new float[]{(hue + add + 720) % 360, .75f, .95f}); }
        void running(boolean r, float v) { run = r; value = v; invalidate(); }
    }
}
