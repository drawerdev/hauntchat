package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.ScaleAnimation;
import android.widget.ImageView;

import java.util.HashMap;
import java.util.Map;

/**
 * Vector-to-Bitmap monochrome icon generator using Canvas + Paint + Path.
 * Avoids API 9 DroidSans glyph garbling and supports tinting via mutate() + SRC_IN.
 * Caches un-tinted base Bitmaps by (IconType, sizePx) to avoid repeated allocations in ListView.
 */
public final class IconFactory {

    private static final Map<String, Bitmap> BASE_BITMAP_CACHE = new HashMap<String, Bitmap>();

    public enum IconType {
        MENU,
        CHEVRON_DOWN,
        PLUS,
        SEND,
        STOP,
        NEW_CHAT,
        SETTINGS,
        SEARCH,
        SPEAKER,
        MIC,
        COPY,
        IMAGE,
        FILE,
        CLOSE,
        REFRESH,
        CHECK
    }

    private IconFactory() {}

    public static BitmapDrawable create(Context context, IconType type, int sizeDp, int color) {
        int sizePx = Math.max(1, ThemeTokens.dp(context, sizeDp));
        Bitmap bitmap = getOrRenderBaseBitmap(type, sizePx);

        BitmapDrawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        drawable.mutate();
        drawable.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return drawable;
    }

    private static Bitmap getOrRenderBaseBitmap(IconType type, int sizePx) {
        String key = type.name() + "_" + sizePx;
        synchronized (BASE_BITMAP_CACHE) {
            Bitmap cached = BASE_BITMAP_CACHE.get(key);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
            Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            float s = sizePx / 24.0f;

            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setColor(Color.WHITE);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeWidth(Math.max(1.2f, 2.0f * s));

            Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setColor(Color.WHITE);
            fillPaint.setStyle(Paint.Style.FILL);

            drawIcon(canvas, type, s, strokePaint, fillPaint);
            BASE_BITMAP_CACHE.put(key, bitmap);
            return bitmap;
        }
    }

    public static ImageView createIconView(Context context, IconType type, int sizeDp, int color) {
        ImageView iv = new ImageView(context);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageDrawable(create(context, type, sizeDp, color));
        return iv;
    }

    public static void tintImageView(ImageView iv, Context context, IconType type, int sizeDp, int color) {
        if (iv != null) {
            iv.setImageDrawable(create(context, type, sizeDp, color));
        }
    }

    private static void drawIcon(Canvas canvas, IconType type, float s, Paint stroke, Paint fill) {
        switch (type) {
            case MENU:
                canvas.drawLine(4f * s, 6.5f * s, 20f * s, 6.5f * s, stroke);
                canvas.drawLine(4f * s, 12f * s, 20f * s, 12f * s, stroke);
                canvas.drawLine(4f * s, 17.5f * s, 20f * s, 17.5f * s, stroke);
                break;

            case CHEVRON_DOWN: {
                Path p = new Path();
                p.moveTo(6f * s, 9f * s);
                p.lineTo(12f * s, 15f * s);
                p.lineTo(18f * s, 9f * s);
                canvas.drawPath(p, stroke);
                break;
            }

            case PLUS:
                canvas.drawLine(5f * s, 12f * s, 19f * s, 12f * s, stroke);
                canvas.drawLine(12f * s, 5f * s, 12f * s, 19f * s, stroke);
                break;

            case SEND: {
                canvas.drawLine(12f * s, 19f * s, 12f * s, 5.5f * s, stroke);
                Path p = new Path();
                p.moveTo(6.5f * s, 11f * s);
                p.lineTo(12f * s, 5f * s);
                p.lineTo(17.5f * s, 11f * s);
                canvas.drawPath(p, stroke);
                break;
            }

            case STOP: {
                RectF r = new RectF(6.5f * s, 6.5f * s, 17.5f * s, 17.5f * s);
                canvas.drawRoundRect(r, 2.5f * s, 2.5f * s, fill);
                break;
            }

            case NEW_CHAT: {
                // A sheet of paper, open at the top right, with a pen over that corner.
                Path paper = new Path();
                paper.moveTo(12f * s, 4f * s);
                paper.lineTo(6f * s, 4f * s);
                paper.quadTo(4f * s, 4f * s, 4f * s, 6f * s);
                paper.lineTo(4f * s, 18f * s);
                paper.quadTo(4f * s, 20f * s, 6f * s, 20f * s);
                paper.lineTo(18f * s, 20f * s);
                paper.quadTo(20f * s, 20f * s, 20f * s, 18f * s);
                paper.lineTo(20f * s, 12f * s);
                canvas.drawPath(paper, stroke);

                Path pen = new Path();
                pen.arcTo(new RectF(17.8f * s, 2f * s, 22f * s, 6.2f * s), 225f, 180f);
                pen.lineTo(12.5f * s, 14.5f * s);
                pen.lineTo(8.5f * s, 15.5f * s);
                pen.lineTo(9.5f * s, 11.5f * s);
                pen.close();
                canvas.drawPath(pen, stroke);
                break;
            }

            case SETTINGS: {
                canvas.drawCircle(12f * s, 12f * s, 3.2f * s, stroke);
                canvas.drawCircle(12f * s, 12f * s, 6.5f * s, stroke);
                for (int i = 0; i < 8; i++) {
                    double angle = i * (Math.PI / 4.0);
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    canvas.drawLine(
                            (12f + 6.8f * cos) * s,
                            (12f + 6.8f * sin) * s,
                            (12f + 9.2f * cos) * s,
                            (12f + 9.2f * sin) * s,
                            stroke);
                }
                break;
            }

            case SEARCH:
                canvas.drawCircle(10.5f * s, 10.5f * s, 5.8f * s, stroke);
                canvas.drawLine(14.8f * s, 14.8f * s, 19.5f * s, 19.5f * s, stroke);
                break;

            case SPEAKER: {
                Path cone = new Path();
                cone.moveTo(4f * s, 9.5f * s);
                cone.lineTo(8f * s, 9.5f * s);
                cone.lineTo(13f * s, 5.5f * s);
                cone.lineTo(13f * s, 18.5f * s);
                cone.lineTo(8f * s, 14.5f * s);
                cone.lineTo(4f * s, 14.5f * s);
                cone.close();
                canvas.drawPath(cone, stroke);

                RectF arc1 = new RectF(13f * s, 8.5f * s, 17f * s, 15.5f * s);
                canvas.drawArc(arc1, -55f, 110f, false, stroke);

                RectF arc2 = new RectF(13f * s, 5.5f * s, 20.5f * s, 18.5f * s);
                canvas.drawArc(arc2, -55f, 110f, false, stroke);
                break;
            }

            case MIC: {
                RectF capsule = new RectF(9.5f * s, 3.5f * s, 14.5f * s, 13.5f * s);
                canvas.drawRoundRect(capsule, 2.5f * s, 2.5f * s, stroke);

                RectF cup = new RectF(7f * s, 7f * s, 17f * s, 16.5f * s);
                canvas.drawArc(cup, 0f, 180f, false, stroke);

                canvas.drawLine(12f * s, 16.5f * s, 12f * s, 20.5f * s, stroke);
                canvas.drawLine(9f * s, 20.5f * s, 15f * s, 20.5f * s, stroke);
                break;
            }

            case COPY: {
                RectF front = new RectF(9f * s, 9f * s, 19f * s, 19f * s);
                canvas.drawRoundRect(front, 1.8f * s, 1.8f * s, stroke);

                Path back = new Path();
                back.moveTo(15f * s, 9f * s);
                back.lineTo(15f * s, 6f * s);
                back.lineTo(6f * s, 6f * s);
                back.lineTo(6f * s, 15f * s);
                back.lineTo(9f * s, 15f * s);
                canvas.drawPath(back, stroke);
                break;
            }

            case IMAGE: {
                RectF frame = new RectF(4f * s, 4.5f * s, 20f * s, 19.5f * s);
                canvas.drawRoundRect(frame, 2f * s, 2f * s, stroke);
                canvas.drawCircle(9f * s, 9.5f * s, 1.3f * s, fill);

                Path mountain = new Path();
                mountain.moveTo(5.5f * s, 17.5f * s);
                mountain.lineTo(10f * s, 12.5f * s);
                mountain.lineTo(13.5f * s, 16f * s);
                mountain.lineTo(16f * s, 13.5f * s);
                mountain.lineTo(18.5f * s, 17.5f * s);
                canvas.drawPath(mountain, stroke);
                break;
            }

            case FILE: {
                Path doc = new Path();
                doc.moveTo(6f * s, 3.5f * s);
                doc.lineTo(14f * s, 3.5f * s);
                doc.lineTo(18f * s, 7.5f * s);
                doc.lineTo(18f * s, 20.5f * s);
                doc.lineTo(6f * s, 20.5f * s);
                doc.close();
                canvas.drawPath(doc, stroke);

                Path fold = new Path();
                fold.moveTo(14f * s, 3.5f * s);
                fold.lineTo(14f * s, 7.5f * s);
                fold.lineTo(18f * s, 7.5f * s);
                canvas.drawPath(fold, stroke);

                canvas.drawLine(9f * s, 12.5f * s, 15f * s, 12.5f * s, stroke);
                canvas.drawLine(9f * s, 16f * s, 13.5f * s, 16f * s, stroke);
                break;
            }

            case CLOSE:
                canvas.drawLine(6f * s, 6f * s, 18f * s, 18f * s, stroke);
                canvas.drawLine(18f * s, 6f * s, 6f * s, 18f * s, stroke);
                break;

            case REFRESH: {
                RectF arc = new RectF(5.2f * s, 5.2f * s, 18.8f * s, 18.8f * s);
                canvas.drawArc(arc, 45f, 270f, false, stroke);

                Path arrow = new Path();
                arrow.moveTo(13.2f * s, 7.2f * s);
                arrow.lineTo(16.8f * s, 7.2f * s);
                arrow.lineTo(16.8f * s, 3.6f * s);
                canvas.drawPath(arrow, stroke);
                break;
            }

            case CHECK: {
                Path p = new Path();
                p.moveTo(5.5f * s, 12.5f * s);
                p.lineTo(10f * s, 17f * s);
                p.lineTo(18.5f * s, 7.5f * s);
                canvas.drawPath(p, stroke);
                break;
            }
        }
    }

    /**
     * API 1+ lightweight tap bounce micro-feedback.
     */
    public static void playTapBounce(View view) {
        if (view == null) {
            return;
        }
        ScaleAnimation bounce = new ScaleAnimation(
                0.90f, 1.0f, 0.90f, 1.0f,
                Animation.RELATIVE_TO_SELF, 0.5f,
                Animation.RELATIVE_TO_SELF, 0.5f);
        bounce.setDuration(110L);
        bounce.setInterpolator(new DecelerateInterpolator());
        view.startAnimation(bounce);
    }

    /**
     * Renders a transparent-background C1-style monoline cyber ghost holding a speech bubble.
     */
    public static BitmapDrawable createGhostEmblem(Context context, int sizeDp, boolean isDark) {
        int sizePx = Math.max(16, ThemeTokens.dp(context, sizeDp));
        String key = "GHOST_EMBLEM_" + sizePx + "_" + (isDark ? 1 : 0);
        Bitmap cached;
        synchronized (BASE_BITMAP_CACHE) {
            cached = BASE_BITMAP_CACHE.get(key);
            if (cached == null || cached.isRecycled()) {
                cached = renderGhostEmblemBitmap(sizePx, isDark);
                BASE_BITMAP_CACHE.put(key, cached);
            }
        }
        return new BitmapDrawable(context.getResources(), cached);
    }

    private static Bitmap renderGhostEmblemBitmap(int sizePx, boolean isDark) {
        Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        float s = sizePx / 24.0f;

        Paint neonStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        neonStroke.setStyle(Paint.Style.STROKE);
        neonStroke.setStrokeCap(Paint.Cap.ROUND);
        neonStroke.setStrokeJoin(Paint.Join.ROUND);
        neonStroke.setStrokeWidth(Math.max(1.5f, 1.35f * s));
        neonStroke.setShader(new LinearGradient(
                4f * s, 4f * s, 20f * s, 20f * s,
                isDark ? 0xFF38BDF8 : 0xFF0284C7,
                isDark ? 0xFF34D399 : 0xFF059669,
                Shader.TileMode.CLAMP));

        // Ghost outer silhouette (head dome + sides + 3-wave bottom)
        Path ghost = new Path();
        RectF dome = new RectF(5.6f * s, 2.6f * s, 18.4f * s, 15.0f * s);
        ghost.arcTo(dome, 180f, 180f);
        ghost.lineTo(18.4f * s, 13.4f * s);
        ghost.quadTo(18.6f * s, 16.0f * s, 19.6f * s, 17.6f * s);
        ghost.cubicTo(19.6f * s, 19.8f * s, 17.0f * s, 20.2f * s, 15.3f * s, 18.8f * s);
        ghost.quadTo(12.0f * s, 21.1f * s, 8.7f * s, 18.8f * s);
        ghost.cubicTo(7.0f * s, 20.2f * s, 4.4f * s, 19.8f * s, 4.4f * s, 17.6f * s);
        ghost.quadTo(5.4f * s, 16.0f * s, 5.6f * s, 13.4f * s);
        ghost.close();
        canvas.drawPath(ghost, neonStroke);

        // Glowing cyan-mint pill eyes
        Paint eyeGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        eyeGlow.setStyle(Paint.Style.FILL);
        eyeGlow.setColor(isDark ? 0x4434D399 : 0x33059669);
        canvas.drawRoundRect(new RectF(8.3f * s, 7.2f * s, 10.9f * s, 11.1f * s), 1.3f * s, 1.3f * s, eyeGlow);
        canvas.drawRoundRect(new RectF(13.1f * s, 7.2f * s, 15.7f * s, 11.1f * s), 1.3f * s, 1.3f * s, eyeGlow);

        Paint eyeCore = new Paint(Paint.ANTI_ALIAS_FLAG);
        eyeCore.setStyle(Paint.Style.FILL);
        eyeCore.setColor(isDark ? 0xFF34D399 : 0xFF059669);
        canvas.drawRoundRect(new RectF(8.8f * s, 7.7f * s, 10.4f * s, 10.6f * s), 0.8f * s, 0.8f * s, eyeCore);
        canvas.drawRoundRect(new RectF(13.6f * s, 7.7f * s, 15.2f * s, 10.6f * s), 0.8f * s, 0.8f * s, eyeCore);

        // Speech bubble held in front
        Path bubble = new Path();
        RectF bubbleOval = new RectF(8.2f * s, 11.5f * s, 15.8f * s, 17.3f * s);
        bubble.addOval(bubbleOval, Path.Direction.CW);
        Path tail = new Path();
        tail.moveTo(13.8f * s, 16.6f * s);
        tail.lineTo(15.8f * s, 17.5f * s);
        tail.lineTo(15.1f * s, 15.4f * s);
        tail.close();
        bubble.addPath(tail);

        Paint bubbleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        bubbleFill.setStyle(Paint.Style.FILL);
        bubbleFill.setColor(isDark ? 0xFFF4F4F5 : 0xFFFFFFFF);
        canvas.drawPath(bubble, bubbleFill);

        if (!isDark) {
            Paint bubbleOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
            bubbleOutline.setStyle(Paint.Style.STROKE);
            bubbleOutline.setStrokeWidth(Math.max(1f, 0.6f * s));
            bubbleOutline.setColor(0xFFCBD5E1);
            canvas.drawOval(bubbleOval, bubbleOutline);
        }

        Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(0xFF18181B);
        float dotR = 0.52f * s;
        canvas.drawCircle(10.2f * s, 14.4f * s, dotR, dotPaint);
        canvas.drawCircle(12.0f * s, 14.4f * s, dotR, dotPaint);
        canvas.drawCircle(13.8f * s, 14.4f * s, dotR, dotPaint);

        // Ghost arms hugging the speech bubble
        Path leftArm = new Path();
        leftArm.moveTo(5.6f * s, 12.1f * s);
        leftArm.quadTo(6.8f * s, 14.7f * s, 9.0f * s, 14.2f * s);
        canvas.drawPath(leftArm, neonStroke);

        Path rightArm = new Path();
        rightArm.moveTo(18.4f * s, 12.1f * s);
        rightArm.quadTo(17.2f * s, 14.7f * s, 15.0f * s, 14.2f * s);
        canvas.drawPath(rightArm, neonStroke);

        return bitmap;
    }
}
