package com.playerx.editor;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import java.util.function.IntFunction;

final class Ui {
    static final int PANEL_RADIUS = 19;
    static final int VIDEO_TEXT = 0xfff2f3ee;
    final Context context;
    int bg = 0xff101114, panel = 0xff1a1c20, raised = 0xff23262b, line = 0xff2b2e33;
    int text = 0xfff2f3ee, muted = 0xffa5a8a2, accent = 0xffc7f75a;
    final int ink = 0xff171d0c;

    Ui(Context context) { this.context = context; }

    void theme(String mode) {
        if (mode.equals("Light")) {
            bg = 0xfff4f5f0; panel = 0xffffffff; raised = 0xffe9ece1; line = 0xffdadfd2;
            text = 0xff20241e; muted = 0xff5c6258; accent = 0xffa8d743;
        } else {
            bg = 0xff101114; panel = 0xff1a1c20; raised = 0xff23262b; line = 0xff2b2e33;
            text = 0xfff2f3ee; muted = 0xffa5a8a2;
            accent = mode.equals("Blue") ? 0xff7ab8ff : 0xffc7f75a;
        }
    }

    int dp(float amount) { return Math.round(amount * context.getResources().getDisplayMetrics().density); }

    GradientDrawable surface(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    void background(View view, int color, float radius, boolean touch) {
        GradientDrawable shape = surface(color, radius);
        view.setBackground(touch ? new RippleDrawable(ColorStateList.valueOf(0x30a1a798), shape,
            surface(Color.WHITE, radius)) : shape);
    }

    void floatingSurface(View view, int fill, int edge, int radius) {
        GradientDrawable drawable = surface(fill, radius);
        drawable.setStroke(dp(1), edge);
        view.setBackground(drawable);
        view.setClipToOutline(true);
    }

    void enter(View view, int distance) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(0f);
        view.setTranslationY(dp(distance));
        view.animate().alpha(1f).translationY(0f).setDuration(160).start();
    }

    TextView label(String value, int size, int color, boolean bold) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setIncludeFontPadding(false);
        if (bold) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    TextView title(String value, int size) {
        TextView view = label(value, size, text, true);
        view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        view.setLetterSpacing(-.035f);
        return view;
    }

    TextView centeredLabel(String value, int size, int color, boolean bold) {
        TextView view = label(value, size, color, bold);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    void single(TextView text) {
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    LinearLayout row() {
        LinearLayout view = new LinearLayout(context);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    void pad(View view, int horizontal, int vertical) {
        view.setPadding(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    void gap(LinearLayout box, int size) {
        boolean vertical = box.getOrientation() == LinearLayout.VERTICAL;
        box.addView(new View(context), vertical ? 1 : dp(size), vertical ? dp(size) : 1);
    }

    void rule(LinearLayout box) {
        View rule = new View(context);
        rule.setBackgroundColor(line);
        box.addView(rule, -1, dp(1));
    }

    void expand(LinearLayout row, View view) {
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    TextView action(String name, boolean primary, Runnable click) {
        MaterialButton view = new MaterialButton(context);
        view.setText(name);
        view.setTextColor(primary ? ink : text);
        view.setAllCaps(false);
        view.setBackgroundTintList(ColorStateList.valueOf(primary ? accent : raised));
        view.setInsetTop(0);
        view.setInsetBottom(0);
        view.setMinimumHeight(dp(48));
        view.setOnClickListener(v -> click.run());
        return view;
    }

    FrameLayout iconButton(String icon, String description, int color, Runnable click) {
        FrameLayout frame = new FrameLayout(context);
        Icon mark = icon(icon, color);
        frame.addView(mark, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        frame.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        background(frame, Color.TRANSPARENT, 12, true);
        frame.setContentDescription(description);
        frame.setOnClickListener(v -> click.run());
        return frame;
    }

    Icon icon(String name, int color) { return new Icon(context, name, color); }

    BitmapDrawable menuIcon(String name) {
        int size = dp(24);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Icon icon = icon(name, Color.WHITE);
        icon.layout(0, 0, size, size);
        icon.draw(new Canvas(bitmap));
        bitmap.setDensity(context.getResources().getDisplayMetrics().densityDpi);
        return new BitmapDrawable(context.getResources(), bitmap);
    }

    RecyclerView recycler() {
        RecyclerView list = new RecyclerView(context);
        list.setLayoutManager(new LinearLayoutManager(context));
        return list;
    }

    void bindRows(RecyclerView list, View header, int count, IntFunction<View> rowAt) {
        int headerCount = header == null ? 0 : 1;
        list.setAdapter(new RecyclerView.Adapter<RowHolder>() {
            @Override public int getItemCount() { return headerCount + count; }
            @Override public RowHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
                FrameLayout frame = new FrameLayout(context);
                frame.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new RowHolder(frame);
            }
            @Override public void onBindViewHolder(RowHolder holder, int position) {
                FrameLayout frame = (FrameLayout) holder.itemView;
                frame.removeAllViews();
                View content = position < headerCount ? header : rowAt.apply(position - headerCount);
                if (content.getParent() instanceof FrameLayout previous) previous.removeView(content);
                frame.addView(content, new FrameLayout.LayoutParams(-1, -2));
            }
            @Override public void onViewRecycled(RowHolder holder) {
                ((FrameLayout) holder.itemView).removeAllViews();
            }
        });
    }

    private static final class RowHolder extends RecyclerView.ViewHolder {
        RowHolder(FrameLayout frame) { super(frame); }
    }

    static final class Icon extends View {
        private String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context context, String name, int color) {
            super(context);
            this.name = name;
            paint.setColor(color);
            paint.setStrokeWidth(1.65f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }
        void setAppearance(String name, int color) {
            this.name = name;
            paint.setColor(color);
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float s = Math.min(getWidth(), getHeight()) / 24f;
            c.save();
            c.translate((getWidth()-24*s)/2, (getHeight()-24*s)/2);
            c.scale(s,s);
            paint.setStyle(Paint.Style.STROKE);
            switch (name) {
                case "play" -> fill(c, 8,4, 20,12, 8,20);
                case "pause" -> { rect(c, 7,5,9,19); rect(c,15,5,17,19); }
                case "next" -> { fill(c, 5,5, 16,12, 5,19); path(c,18,5,18,19); }
                case "previous" -> { fill(c, 19,5,8,12,19,19); path(c,6,5,6,19); }
                case "video" -> { rect(c, 3,5,21,19); path(c,3,9,21,9); path(c,8,5,11,9); path(c,15,5,18,9); }
                case "music" -> { path(c,9,17,9,5,20,3,20,15); c.drawOval(4,15,9,20,paint); c.drawOval(15,13,20,18,paint); path(c,9,8,20,6); }
                case "playlist" -> { path(c,3,6,20,6); path(c,3,11,16,11); path(c,3,16,11,16); fill(c,15,13,21,17,15,21); }
                case "scissors" -> { circle(c,6,6,3); circle(c,6,18,3); path(c,8,8,21,20); path(c,8,16,21,4); }
                case "search" -> { circle(c,10,10,6); path(c,15,15,21,21); }
                case "more" -> { paint.setStyle(Paint.Style.FILL); circle(c,12,5,1.5f); circle(c,12,12,1.5f); circle(c,12,19,1.5f); }
                case "add" -> { path(c,12,4,12,20); path(c,4,12,20,12); }
                case "back" -> { path(c,15,5,8,12,15,19); path(c,8,12,22,12); }
                case "arrow" -> path(c,9,5,16,12,9,19);
                case "close" -> { path(c,6,6,18,18); path(c,18,6,6,18); }
                case "folder" -> path(c,3,19,3,5,10,5,13,8,21,8,21,19,3,19);
                case "clock" -> { circle(c,12,12,8); path(c,12,7,12,12,16,14); }
                case "download" -> { path(c,12,3,12,15); path(c,7,10,12,15,17,10); path(c,4,16,4,21,20,21,20,16); }
                case "import" -> { path(c,12,17,12,5); path(c,7,10,12,5,17,10); path(c,4,14,4,21,20,21,20,14); }
                case "lock" -> { rect(c,5,10,19,21); c.drawArc(8,3,16,15,180,180,false,paint); path(c,12,15,12,17); }
                case "heart", "heartFilled" -> {
                    Path heart = new Path();
                    heart.moveTo(12, 20);
                    heart.cubicTo(2, 14, 1, 8, 6, 5);
                    heart.cubicTo(9, 3, 11, 5, 12, 7);
                    heart.cubicTo(14, 4, 17, 3, 20, 6);
                    heart.cubicTo(24, 11, 18, 16, 12, 20);
                    heart.close();
                    if (name.equals("heartFilled")) paint.setStyle(Paint.Style.FILL);
                    c.drawPath(heart, paint);
                }
                case "expand" -> path(c, 5, 9, 12, 16, 19, 9);
                case "collapse" -> path(c, 5, 15, 12, 8, 19, 15);
                case "sort" -> { path(c,3,6,15,6); path(c,3,11,12,11); path(c,3,16,9,16); path(c,18,7,18,19,15,16); path(c,18,19,21,16); }
                case "grid" -> { rect(c,4,4,10,10); rect(c,14,4,20,10); rect(c,4,14,10,20); rect(c,14,14,20,20); }
                case "list" -> { path(c,8,5,21,5); path(c,8,12,21,12); path(c,8,19,21,19); circle(c,3,5,.6f); circle(c,3,12,.6f); circle(c,3,19,.6f); }
                case "mix" -> { path(c,3,5,21,5); path(c,3,12,21,12); path(c,3,19,21,19); rect(c,7,3,10,7); rect(c,14,10,17,14); rect(c,8,17,11,21); }
                case "wave" -> { path(c,3,10,3,14); path(c,7,6,7,18); path(c,12,3,12,21); path(c,17,7,17,17); path(c,21,10,21,14); }
                case "merge" -> { path(c,5,4,5,8,12,15,12,21); path(c,19,4,19,8,12,15); }
                case "speed" -> { c.drawArc(3,4,21,22,180,180,false,paint); path(c,5,16,19,16); path(c,12,13,16,7); }
                case "volume" -> { path(c,3,9,7,9,12,5,12,19,7,15,3,15,3,9); c.drawArc(10,7,20,17,-55,110,false,paint); c.drawArc(9,3,24,21,-55,110,false,paint); }
                case "convert" -> { path(c,4,7,20,7,16,3); path(c,20,17,4,17,8,21); }
                case "order" -> { path(c,4,12,20,12,15,7); path(c,20,12,15,17); }
                case "repeat", "repeatOne" -> {
                    path(c,4,10,4,6,20,6,17,3); path(c,20,6,17,9);
                    path(c,20,14,20,18,4,18,7,15); path(c,4,18,7,21);
                    if (name.equals("repeatOne")) path(c,10,11,12,9,12,15);
                }
                case "shuffle" -> { path(c,3,6,7,6,17,18,21,18,18,15); path(c,21,18,18,21);
                    path(c,3,18,7,18,17,6,21,6,18,3); path(c,21,6,18,9); }
                case "compress" -> { path(c,4,4,10,10,10,5); path(c,10,10,5,10); path(c,20,20,14,14,14,19); path(c,14,14,19,14); }
                case "bell" -> { path(c,4,17,7,13,7,8,10,5,14,5,17,8,17,13,20,17,4,17); path(c,10,21,14,21); }
                case "screen" -> { rect(c,3,5,21,19); path(c,6,10,6,8,9,8); path(c,18,14,18,16,15,16); }
                case "camera" -> { path(c,3,6,8,6,9,4,15,4,16,6,21,6,21,20,3,20,3,6); circle(c,12,13,4); }
                case "subtitles" -> { rect(c,3,5,21,19); path(c,6,11,10,11); path(c,13,11,18,11); path(c,6,15,13,15); path(c,16,15,18,15); }
                case "check" -> path(c,5,12,10,17,20,7);
                default -> { circle(c,12,12,8); circle(c,12,12,2); }
            }
            c.restore();
        }
        private void rect(Canvas c,float l,float t,float r,float b) { c.drawRoundRect(l,t,r,b,1.5f,1.5f,paint); }
        private void circle(Canvas c,float x,float y,float r) { c.drawCircle(x,y,r,paint); }
        private void path(Canvas c,float... points) { draw(c,false,points); }
        private void fill(Canvas c,float... points) { draw(c,true,points); }
        private void draw(Canvas c,boolean fill,float... points) {
            Path path = new Path();
            path.moveTo(points[0],points[1]);
            for(int i=2;i<points.length;i+=2) path.lineTo(points[i],points[i+1]);
            if(fill) { path.close(); paint.setStyle(Paint.Style.FILL); }
            c.drawPath(path,paint);
            paint.setStyle(Paint.Style.STROKE);
        }
    }
}
