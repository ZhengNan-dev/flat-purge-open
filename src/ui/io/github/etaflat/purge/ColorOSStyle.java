package io.github.etaflat.purge;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * 极简现代设计 Token 与 Drawable 工具。
 */
public final class ColorOSStyle {

    public static final int BG_PRIMARY = 0xFFF4F6F9;
    public static final int BG_CARD = 0xFFFFFFFF;

    public static final int PRIMARY = 0xFF246BFD;
    public static final int PRIMARY_PRESSED = 0xFF1A4FCC;

    public static final int NEUTRAL_50 = 0xFFF8F9FA;
    public static final int NEUTRAL_100 = 0xFFEDEDEF;
    public static final int NEUTRAL_200 = 0xFFD5D8DE;
    public static final int NEUTRAL_600 = 0xFF6C7580;
    public static final int NEUTRAL_900 = 0xFF1C1E21;

    public static final int SUCCESS = 0xFF34C759;
    public static final int WARNING = 0xFFFFCC00;
    public static final int ERROR = 0xFFFF3B30;
    public static final int SUCCESS_BG = 0xFFD4EDDA;
    public static final int WARNING_BG = 0xFFFFF3CD;
    public static final int ERROR_BG = 0xFFF8D7DA;

    public static final int RADIUS_CARD = 22;
    public static final int RADIUS_ITEM = 18;
    public static final int RADIUS_SWITCH = 16;
    public static final int RADIUS_THUMB = 14;

    public static final int PADDING_PAGE = 16;
    public static final int PADDING_CARD = 16;
    public static final int MARGIN_CARD = 12;

    public static final float DIVIDER_HEIGHT = 0.5f;

    public static final int SWITCH_WIDTH = 52;
    public static final int SWITCH_HEIGHT = 32;
    public static final int SWITCH_PADDING = 2;
    public static final int THUMB_SIZE = 28;

    public static final float TEXT_TITLE = 20f;
    public static final float TEXT_SECTION = 16f;
    public static final float TEXT_BODY = 15f;
    public static final float TEXT_SECONDARY = 13f;
    public static final float TEXT_CAPTION = 11f;

    private final float density;

    public ColorOSStyle(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        this.density = dm.density;
    }

    public int dp(int dp) {
        return (int) (dp * density + 0.5f);
    }

    public void setTextSp(TextView tv, float sp) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }

    public GradientDrawable createRoundRect(int color, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(color);
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    public StateListDrawable createRippleButton(int normalColor, int pressedColor, int radiusDp) {
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_pressed}, createRoundRect(pressedColor, radiusDp));
        sld.addState(new int[]{}, createRoundRect(normalColor, radiusDp));
        return sld;
    }

    public GradientDrawable createCircle(int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        return gd;
    }

    public TextView createBadge(Context ctx, String text, int bgColor, int textColor) {
        TextView badge = new TextView(ctx);
        badge.setText(text);
        setTextSp(badge, TEXT_CAPTION);
        badge.setTextColor(textColor);
        badge.setBackground(createRoundRect(bgColor, 8));
        int padH = dp(8);
        int padV = dp(4);
        badge.setPadding(padH, padV, padH, padV);
        return badge;
    }

    public android.view.View createDivider(Context ctx) {
        android.view.View divider = new android.view.View(ctx);
        divider.setBackgroundColor(NEUTRAL_100);
        divider.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, (int) (DIVIDER_HEIGHT * density))
        ));
        return divider;
    }
}
