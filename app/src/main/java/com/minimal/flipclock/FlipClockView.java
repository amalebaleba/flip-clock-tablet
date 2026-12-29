package com.minimal.flipclock;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.icu.util.ChineseCalendar;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.Calendar;

public class FlipClockView extends View {

    // 配色：参考截图中的纯黑底 + 深灰机械卡片 + 暖白数字 + 柔灰底部日期
    private static final int COLOR_BG = Color.BLACK;
    private static final int COLOR_CARD_TOP_START = 0xFF1A1A1A;
    private static final int COLOR_CARD_TOP_END = 0xFF121212;
    private static final int COLOR_CARD_BOTTOM_START = 0xFF101010;
    private static final int COLOR_CARD_BOTTOM_END = 0xFF0B0B0B;
    private static final int COLOR_CARD_BORDER = 0xFF252525;
    private static final int COLOR_DIGIT = 0xFFEFECE4;
    private static final int COLOR_COLON = 0xFFE8E4DC;
    private static final int COLOR_BOTTOM_TEXT = 0xFF737373;

    private static final String[] WEEK_DAYS = {
            "", "周日", "周一", "周二", "周三", "周四", "周五", "周六"
    };
    private static final String[] LUNAR_MONTHS = {
            "正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"
    };
    private static final String[] CN_DIGITS = {
            "", "一", "二", "三", "四", "五", "六", "七", "八", "九"
    };

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint splitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint digitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint colonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottomTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Camera camera = new Camera();
    private final Matrix matrix = new Matrix();
    private final Rect refBounds = new Rect();
    private final RectF cardRect = new RectF();
    private final RectF colonDotRect = new RectF();

    private Shader topGradient;
    private Shader bottomGradient;

    private final int[] currentDigits = new int[4];
    private final int[] oldDigits = new int[4];
    private final boolean[] flipping = new boolean[4];
    private boolean initialized = false;

    private float animProgress = 1f;
    private ValueAnimator flipAnimator;

    private String bottomDateText = "";

    // 尺寸参数（根据 1280x800 及相近横屏自适应）
    private float cardW;
    private float cardH;
    private float cornerRadius;
    private float splitGap;
    private float innerGap;
    private float colonAreaW;
    private float startX;
    private float startY;
    private float digitBaselineOffset;
    private float bottomTextY;

    public FlipClockView(Context context) {
        super(context);
        initPaints();
        updateTime(false);
    }

    private void initPaints() {
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(COLOR_CARD_BORDER);

        splitPaint.setStyle(Paint.Style.FILL);
        splitPaint.setColor(COLOR_BG);

        shadowPaint.setStyle(Paint.Style.FILL);

        digitPaint.setColor(COLOR_DIGIT);
        digitPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        digitPaint.setTextAlign(Paint.Align.CENTER);

        colonPaint.setColor(COLOR_COLON);
        colonPaint.setStyle(Paint.Style.FILL);

        bottomTextPaint.setColor(COLOR_BOTTOM_TEXT);
        bottomTextPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        bottomTextPaint.setTextAlign(Paint.Align.CENTER);
        bottomTextPaint.setLetterSpacing(0.08f);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        // 为底部日期保留空间，剩余空间居中排布 4 张卡片 + 冒号
        float bottomReserve = h * 0.14f;
        float usableW = w * 0.92f;
        float usableH = (h - bottomReserve) * 0.80f;

        // 卡片宽高比约 1 : 1.30；总宽 = 4*cardW + 2*0.10*cardW + 0.34*cardW = 4.54*cardW
        float cardAspect = 1.30f;
        float maxWFromWidth = usableW / 4.54f;
        float maxWFromHeight = usableH / cardAspect;
        cardW = Math.min(maxWFromWidth, maxWFromHeight);
        cardH = cardW * cardAspect;

        cornerRadius = cardW * 0.105f;
        splitGap = Math.max(3f, cardH * 0.016f);
        innerGap = cardW * 0.10f;
        colonAreaW = cardW * 0.34f;

        float totalW = cardW * 4f + innerGap * 2f + colonAreaW;
        startX = (w - totalW) * 0.5f;
        startY = ((h - bottomReserve) - cardH) * 0.52f;

        cardRect.set(0f, 0f, cardW, cardH);
        borderPaint.setStrokeWidth(Math.max(1f, cardW * 0.006f));

        // 上下半片渐变
        topGradient = new LinearGradient(
                0f, 0f, 0f, cardH * 0.5f,
                COLOR_CARD_TOP_START, COLOR_CARD_TOP_END,
                Shader.TileMode.CLAMP
        );
        bottomGradient = new LinearGradient(
                0f, cardH * 0.5f, 0f, cardH,
                COLOR_CARD_BOTTOM_START, COLOR_CARD_BOTTOM_END,
                Shader.TileMode.CLAMP
        );

        // 数字字号与光学居中（以 "0" 的上下边界为基准，避免 1/3/5 基线跳动）
        digitPaint.setTextSize(cardH * 0.72f);
        digitPaint.getTextBounds("0", 0, 1, refBounds);
        digitBaselineOffset = cardH * 0.5f - (refBounds.top + refBounds.bottom) * 0.5f;

        // 底部文字位置与字号
        bottomTextPaint.setTextSize(Math.max(18f, h * 0.032f));
        bottomTextY = h - Math.max(32f, h * 0.055f);
    }

    public void updateTime(boolean animate) {
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);

        int[] nextDigits = new int[]{
                hour / 10,
                hour % 10,
                minute / 10,
                minute % 10
        };

        bottomDateText = formatBottomDate(cal);

        if (!initialized) {
            for (int i = 0; i < 4; i++) {
                currentDigits[i] = nextDigits[i];
                oldDigits[i] = nextDigits[i];
                flipping[i] = false;
            }
            animProgress = 1f;
            initialized = true;
            invalidate();
            return;
        }

        boolean anyChanged = false;
        for (int i = 0; i < 4; i++) {
            if (nextDigits[i] != currentDigits[i]) {
                anyChanged = true;
                break;
            }
        }

        if (!anyChanged) {
            invalidate();
            return;
        }

        if (flipAnimator != null && flipAnimator.isRunning()) {
            flipAnimator.cancel();
        }

        for (int i = 0; i < 4; i++) {
            if (nextDigits[i] != currentDigits[i]) {
                oldDigits[i] = currentDigits[i];
                currentDigits[i] = nextDigits[i];
                flipping[i] = animate;
            } else {
                oldDigits[i] = currentDigits[i];
                flipping[i] = false;
            }
        }

        if (!animate) {
            animProgress = 1f;
            invalidate();
            return;
        }

        animProgress = 0f;
        flipAnimator = ValueAnimator.ofFloat(0f, 1f);
        flipAnimator.setDuration(520L);
        flipAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        flipAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                animProgress = (float) animation.getAnimatedValue();
                invalidate();
            }
        });
        flipAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finishFlip();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                finishFlip();
            }
        });
        flipAnimator.start();
    }

    private void finishFlip() {
        for (int i = 0; i < 4; i++) {
            oldDigits[i] = currentDigits[i];
            flipping[i] = false;
        }
        animProgress = 1f;
        invalidate();
    }

    private String formatBottomDate(Calendar cal) {
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        String weekStr = (dow >= 1 && dow <= 7) ? WEEK_DAYS[dow] : "";

        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);

        ChineseCalendar cc = new ChineseCalendar();
        cc.setTimeInMillis(cal.getTimeInMillis());
        int lMonth = cc.get(ChineseCalendar.MONTH);
        int isLeap = cc.get(ChineseCalendar.IS_LEAP_MONTH);
        int lDay = cc.get(ChineseCalendar.DAY_OF_MONTH);

        String lunarMonthStr = (isLeap == 1 ? "闰" : "")
                + (lMonth >= 0 && lMonth < LUNAR_MONTHS.length ? LUNAR_MONTHS[lMonth] : "");
        String lunarDayStr = formatLunarDay(lDay);

        return weekStr + "  " + month + "月" + day + "日 | " + lunarMonthStr + lunarDayStr;
    }

    private String formatLunarDay(int day) {
        if (day == 10) return "初十";
        if (day == 20) return "二十";
        if (day == 30) return "三十";
        if (day < 10) return "初" + CN_DIGITS[Math.max(1, day)];
        if (day < 20) return "十" + CN_DIGITS[day - 10];
        return "廿" + CN_DIGITS[Math.min(9, day - 20)];
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(COLOR_BG);

        if (cardW <= 0 || cardH <= 0) return;

        float x0 = startX;
        float x1 = x0 + cardW + innerGap;
        float colonCenterX = x1 + cardW + colonAreaW * 0.5f;
        float x2 = x1 + cardW + colonAreaW;
        float x3 = x2 + cardW + innerGap;

        drawCardAt(canvas, x0, startY, 0);
        drawCardAt(canvas, x1, startY, 1);
        drawColon(canvas, colonCenterX, startY + cardH * 0.5f);
        drawCardAt(canvas, x2, startY, 2);
        drawCardAt(canvas, x3, startY, 3);

        // 底部日期与农历
        canvas.drawText(bottomDateText, getWidth() * 0.5f, bottomTextY, bottomTextPaint);
    }

    private void drawColon(Canvas canvas, float cx, float cy) {
        float dotW = Math.max(8f, cardW * 0.088f);
        float dotH = dotW * 1.18f;
        float offsetY = cardH * 0.145f;
        float r = dotW * 0.45f;

        colonDotRect.set(cx - dotW * 0.5f, cy - offsetY - dotH * 0.5f,
                cx + dotW * 0.5f, cy - offsetY + dotH * 0.5f);
        canvas.drawRoundRect(colonDotRect, r, r, colonPaint);

        colonDotRect.set(cx - dotW * 0.5f, cy + offsetY - dotH * 0.5f,
                cx + dotW * 0.5f, cy + offsetY + dotH * 0.5f);
        canvas.drawRoundRect(colonDotRect, r, r, colonPaint);
    }

    private void drawCardAt(Canvas canvas, float left, float top, int index) {
        canvas.save();
        canvas.translate(left, top);

        float halfH = cardH * 0.5f;
        float splitTop = halfH - splitGap * 0.5f;
        float splitBottom = halfH + splitGap * 0.5f;

        int newDigit = currentDigits[index];
        int oldDigit = oldDigits[index];
        boolean isFlipping = flipping[index] && animProgress < 1f;

        if (!isFlipping) {
            // 静态绘制完整卡片
            drawHalfFace(canvas, newDigit, true, splitTop, splitBottom, 0);
            drawHalfFace(canvas, newDigit, false, splitTop, splitBottom, 0);
        } else {
            // 底层静态：上半部为新数字，下半部为旧数字
            drawHalfFace(canvas, newDigit, true, splitTop, splitBottom, 0);
            drawHalfFace(canvas, oldDigit, false, splitTop, splitBottom, 0);

            // 动态翻页片
            if (animProgress < 0.5f) {
                // 前半程：旧数字上半片从 0° 向前下方翻到 -90°
                float phase = animProgress * 2f;
                float angle = -90f * phase;
                int shadeAlpha = (int) (135f * phase);
                drawRotatingHalf(canvas, oldDigit, true, splitTop, splitBottom, angle, shadeAlpha);
            } else {
                // 后半程：新数字下半片从 +90° 向下落平到 0°
                float phase = (animProgress - 0.5f) * 2f;
                float angle = 90f * (1f - phase);
                int shadeAlpha = (int) (125f * (1f - phase));
                drawRotatingHalf(canvas, newDigit, false, splitTop, splitBottom, angle, shadeAlpha);
            }
        }

        // 中缝纯黑分割线
        canvas.drawRect(0f, splitTop, cardW, splitBottom, splitPaint);
        canvas.restore();
    }

    private void drawHalfFace(Canvas canvas, int digit, boolean isTop,
                              float splitTop, float splitBottom, int shadeAlpha) {
        canvas.save();
        if (isTop) {
            canvas.clipRect(0f, 0f, cardW, splitTop);
            cardPaint.setShader(topGradient);
        } else {
            canvas.clipRect(0f, splitBottom, cardW, cardH);
            cardPaint.setShader(bottomGradient);
        }

        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, cardPaint);
        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, borderPaint);
        canvas.drawText(String.valueOf(digit), cardW * 0.5f, digitBaselineOffset, digitPaint);

        if (shadeAlpha > 0) {
            shadowPaint.setColor(Color.argb(shadeAlpha, 0, 0, 0));
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, shadowPaint);
        }
        canvas.restore();
    }

    private void drawRotatingHalf(Canvas canvas, int digit, boolean isTop,
                                  float splitTop, float splitBottom,
                                  float angleDeg, int shadeAlpha) {
        canvas.save();

        camera.save();
        // 拉远镜头距离，避免 1280x800 大卡片产生夸张透视畸变
        float zDist = -12f * getResources().getDisplayMetrics().density;
        camera.setLocation(0f, 0f, zDist);
        camera.rotateX(angleDeg);
        camera.getMatrix(matrix);
        camera.restore();

        float cx = cardW * 0.5f;
        float cy = cardH * 0.5f;
        matrix.preTranslate(-cx, -cy);
        matrix.postTranslate(cx, cy);
        canvas.concat(matrix);

        drawHalfFace(canvas, digit, isTop, splitTop, splitBottom, shadeAlpha);
        canvas.restore();
    }
}