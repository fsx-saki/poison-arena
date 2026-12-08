package com.fsx.poisonarena;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

/** 极简 UI 构件：无第三方依赖，全部代码绘制背景. */
public final class Ui {
    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    public static TextView button(Context c, String s, int bg, int fg) {
        TextView t = text(c, s, 18, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 22), dp(c, 14), dp(c, 22), dp(c, 14));
        GradientDrawable g = round(bg, dp(c, 26));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), g, null));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    public static TextView ghostButton(Context c, String s, int fg) {
        TextView t = text(c, s, 16, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        GradientDrawable g = round(0x22FFFFFF, dp(c, 22));
        g.setStroke(dp(c, 1), 0x33FFFFFF);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    public static EditText input(Context c, String hint, String value) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(0xFFE6EDF3);
        e.setHintTextColor(0x669AA4B2);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        e.setSingleLine(true);
        e.setBackground(round(0xFF151C24, dp(c, 24)));
        e.setPadding(dp(c, 22), dp(c, 14), dp(c, 22), dp(c, 14));
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        return e;
    }

    public static View spacer(Context c, float v) {
        View v0 = new View(c);
        v0.setLayoutParams(new android.widget.LinearLayout.LayoutParams(1, dp(c, v)));
        return v0;
    }
}
