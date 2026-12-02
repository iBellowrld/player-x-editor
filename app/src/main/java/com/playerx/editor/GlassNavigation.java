package com.playerx.editor;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import java.util.function.IntConsumer;

final class GlassNavigation extends LinearLayout {
    private static final String[] LABELS = {"Video", "Music", "Playlists", "Editor"};
    private static final String[] ICONS = {"video", "music", "playlist", "scissors"};
    private final Ui ui;
    private final View content;
    private final boolean light;
    private final int selected;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final RectF pill = new RectF();
    private final int[] contentLocation = new int[2];
    private final int[] barLocation = new int[2];
    private final BlurStrip blur;
    private Shader tint, solidTint, rim;
    private boolean backdropDirty = true;
    private float indicator;
    private ValueAnimator slide;

    GlassNavigation(Ui ui, View content, int selected, int previous, IntConsumer navigate) {
        super(ui.context);
        this.ui = ui;
        this.content = content;
        this.selected = selected;
        light = ColorUtils.calculateLuminance(ui.bg) > .5;
        indicator = previous >= 0 && ValueAnimator.areAnimatorsEnabled() ? previous : selected;
        blur = Build.VERSION.SDK_INT >= 31 ? new BlurStrip(ui.dp(18), ui.dp(10)) : null;
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        ui.pad(this, 5, 5);
        setWillNotDraw(false);
        setElevation(ui.dp(6));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius());
            }
        });
        setClipToOutline(true);
        for (int i = 0; i < LABELS.length; i++) {
            int index = i;
            View tab = tab(i);
            tab.setOnClickListener(view -> navigate.accept(index));
            addView(tab, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
    }

    private View tab(int index) {
        LinearLayout tab = new LinearLayout(getContext()) {
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(RadioButton.class.getName());
                info.setCheckable(true);
                info.setChecked(isSelected());
            }
        };
        tab.setOrientation(VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setMinimumHeight(ui.dp(51));
        ui.pad(tab, 1, 4);
        tab.setFocusable(true);
        tab.setSelected(index == selected);
        tab.setContentDescription(LABELS[index]);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(light ? 0x22171d0c : 0x2af2f3ee),
            null, ui.surface(0xffffffff, 24)));
        int color = index == selected ? (light ? 0xff385500 : ui.accent) : ui.text;
        View icon = ui.icon(ICONS[index], color);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(icon, ui.dp(22), ui.dp(22));
        ui.gap(tab, 3);
        TextView label = ui.centeredLabel(LABELS[index], 11, color, true);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(label, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        return tab;
    }

    void refreshBackdrop() {
        if (blur == null) return;
        backdropDirty = true;
        invalidate();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        bounds.set(0, 0, width, height);
        if (height == 0 || width == 0) return;
        tint = gradient(height, light ? 0xdefcfffa : 0xc524282d, light ? 0xe8edf1e8 : 0xdc171b20);
        solidTint = gradient(height, light ? 0xfffcfffa : 0xff272b30, light ? 0xffe9eee4 : 0xff191c20);
        rim = gradient(height, light ? 0xffffffff : 0x60ffffff, light ? 0xffbdc8b4 : 0x24ffffff);
        refreshBackdrop();
        invalidateOutline();
        if (indicator != selected && slide == null) {
            slide = ValueAnimator.ofFloat(indicator, selected);
            slide.setDuration(240);
            slide.setInterpolator(new PathInterpolator(.22f, .8f, .2f, 1f));
            slide.addUpdateListener(animation -> {
                indicator = (float) animation.getAnimatedValue();
                invalidate();
            });
            slide.start();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bounds.isEmpty()) return;
        boolean frosted = Build.VERSION.SDK_INT >= 31 && blur != null && canvas.isHardwareAccelerated() && content.isLaidOut();
        if (Build.VERSION.SDK_INT >= 31 && frosted) {
            if (backdropDirty) {
                content.getLocationInWindow(contentLocation);
                getLocationInWindow(barLocation);
                blur.record(content, ui.bg, contentLocation[0] - barLocation[0], contentLocation[1] - barLocation[1],
                    getWidth(), getHeight());
                backdropDirty = false;
            }
            blur.draw(canvas);
        }
        paint.setColor(0xffffffff);
        paint.setShader(frosted ? tint : solidTint);
        canvas.drawRoundRect(bounds, radius(), radius(), paint);
        paint.setShader(null);

        float cell = (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) LABELS.length;
        float index = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? LABELS.length - 1 - indicator : indicator;
        float left = getPaddingLeft() + cell * index;
        pill.set(left + ui.dp(2), getPaddingTop(), left + cell - ui.dp(2), getHeight() - getPaddingBottom());
        paint.setColor(ColorUtils.blendARGB(light ? 0xffe6eddc : 0xff2b3033, ui.accent, light ? .26f : .15f));
        canvas.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, paint);

        paint.setColor(0xffffffff);
        paint.setShader(rim);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ui.dp(2));
        canvas.drawRoundRect(bounds, radius(), radius(), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    @Override protected void onDetachedFromWindow() {
        if (slide != null) slide.cancel();
        slide = null;
        indicator = selected;
        backdropDirty = true;
        super.onDetachedFromWindow();
    }

    private float radius() { return Math.min(getHeight() / 2f, ui.dp(34)); }

    private Shader gradient(int height, int top, int bottom) {
        return new LinearGradient(0, 0, 0, height, top, bottom, Shader.TileMode.CLAMP);
    }

    @RequiresApi(31)
    private static final class BlurStrip {
        private final RenderNode node = new RenderNode("Home navigation backdrop");
        private final int padding;

        BlurStrip(int padding, int radius) {
            this.padding = padding;
            node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }

        void record(View content, int pageColor, int x, int y, int width, int height) {
            node.setPosition(0, 0, width + padding * 2, height + padding * 2);
            RecordingCanvas recording = node.beginRecording();
            try {
                recording.drawColor(pageColor);
                recording.translate(x + padding - content.getScrollX(), y + padding - content.getScrollY());
                content.draw(recording);
            } finally {
                node.endRecording();
            }
        }

        void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(-padding, -padding);
            canvas.drawRenderNode(node);
            canvas.restoreToCount(save);
        }
    }
}
