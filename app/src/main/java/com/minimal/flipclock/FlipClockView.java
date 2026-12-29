package com.minimal.flipclock;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.icu.util.ChineseCalendar;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import java.util.Calendar;
import java.util.Locale;

public class FlipClockView extends View {

    // 配色：严格匹配参考图（纯黑底 + 哑光深炭灰卡片 + 柔和银灰文字）
    private static final int COLOR_BG = Color.BLACK;
    private static final int COLOR_CARD = 0xFF1E1E1E;
    private static final int COLOR_TEXT = 0xFFBCBCBC;

    private static final String[] WEEK_DAYS_FULL = {
            "", "周末", "周一", "周二", "周三", "周四", "周五", "周六"
    };
    private static final String[] LUNAR_MONTHS = {
            "正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"
    };
    private static final String[] CN_DIGITS = {
            "", "一", "二", "三", "四", "五", "六", "七", "八", "九"
    };

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint splitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint digitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Camera camera = new Camera();
    private final Matrix matrix = new Matrix();
    private final Rect refBounds = new Rect();
    private final RectF cardRect = new RectF();

    // 0 = 两位小时卡片，1 = 两位分钟卡片
    private final String[] currentValues = new String[]{"00", "00"};
    private final String[] oldValues = new String[]{"00", "00"};
    private final String[] currentHeaders = new String[]{"", ""};
    private final String[] oldHeaders = new String[]{"", ""};
    private final boolean[] flipping = new boolean[]{false, false};
    private boolean initialized = false;

    private float animProgress = 1f;
    private ValueAnimator flipAnimator;

    // 尺寸与排版参数
    private float cardSize;
    private float cardGap;
    private float cornerRadius;
    private float splitGap;
    private float startX;
    private float startY;
    private float digitBaselineOffset;
    private float headerBaselineOffset;

    public FlipClockView(Context context) {
        super(context);
        initPaints();
        updateTime(false);
    }

    private void initPaints() {
        cardPaint.setStyle(Paint.Style.FILL);
        cardPaint.setColor(COLOR_CARD);

        splitPaint.setStyle(Paint.Style.FILL);
        splitPaint.setColor(COLOR_BG);

        shadowPaint.setStyle(Paint.Style.FILL);

        digitPaint.setColor(COLOR_TEXT);
        digitPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        digitPaint.setTextAlign(Paint.Align.CENTER);
        digitPaint.setFontFeatureSettings("tnum");
        digitPaint.setLetterSpacing(-0.02f);

        headerPaint.setColor(COLOR_TEXT);
        headerPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        headerPaint.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        // 1280x800 下：cardSize = 540，cardGap = 84，左右各留 58，上下各留 130
        float usableW = w * 0.91f;
        float usableH = h * 0.675f;
        float gapRatio = 84f / 540f;

        cardSize = Math.min(usableW / (2f + gapRatio), usableH);
        cardGap = cardSize * gapRatio;
        cornerRadius = cardSize * 0.127f;
        splitGap = Math.max(4f, cardSize * 0.011f);

        float totalW = cardSize * 2f + cardGap;
        startX = (w - totalW) * 0.5f;
        startY = (h - cardSize) * 0.5f;

        cardRect.set(0f, 0f, cardSize, cardSize);

        // 精确校准两位大号数字：高度占卡片 ~61%，最宽两位 ("88") 不超过卡片宽度 83%
        digitPaint.setTextScaleX(1.0f);
        digitPaint.setTextSize(cardSize * 0.85f);
        digitPaint.getTextBounds("00", 0, 2, refBounds);
        if (refBounds.height() > 0) {
            float targetH = cardSize * 0.61f;
            digitPaint.setTextSize(digitPaint.getTextSize() * (targetH / refBounds.height()));
        }
        float maxDigitW = digitPaint.measureText("88");
        float maxAllowedW = cardSize * 0.83f;
        if (maxDigitW > maxAllowedW) {
            digitPaint.setTextScaleX(maxAllowedW / maxDigitW);
        }

        digitPaint.getTextBounds("00", 0, 2, refBounds);
        digitBaselineOffset = cardSize * 0.515f - (refBounds.top + refBounds.bottom) * 0.5f;

        // 顶部日期/农历文字：以非降部字符确定统一基线，保证左右卡片小字严格水平对齐
        headerPaint.setTextSize(Math.max(16f, cardSize * 0.062f));
        headerPaint.getTextBounds("12/29", 0, 5, refBounds);
        headerBaselineOffset = cardSize * 0.092f - (refBounds.top + refBounds.bottom) * 0.5f;
    }

    public void updateTime(boolean animate) {
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);

        String[] nextValues = new String[]{
                String.format(Locale.US, "%02d", hour),
                String.format(Locale.US, "%02d", minute)
        };
        String[] nextHeaders = new String[]{
                formatDateWeekday(cal),
                formatLunar(cal)
        };

        if (!initialized) {
            for (int i = 0; i < 2; i++) {
                currentValues[i] = nextValues[i];
                oldValues[i] = nextValues[i];
                currentHeaders[i] = nextHeaders[i];
                oldHeaders[i] = nextHeaders[i];
                flipping[i] = false;
            }
            animProgress = 1f;
            initialized = true;
            invalidate();
            return;
        }

        boolean anyChanged = false;
        for (int i = 0; i < 2; i++) {
            if (!nextValues[i].equals(currentValues[i]) || !nextHeaders[i].equals(currentHeaders[i])) {
                anyChanged = true;
                break;
            }
        }

        if (!anyChanged) {
            return;
        }

        if (flipAnimator != null && flipAnimator.isRunning()) {
            flipAnimator.cancel();
        }

        for (int i = 0; i < 2; i++) {
            boolean changed = !nextValues[i].equals(currentValues[i])
                    || !nextHeaders[i].equals(currentHeaders[i]);
            oldValues[i] = currentValues[i];
            oldHeaders[i] = currentHeaders[i];
            currentValues[i] = nextValues[i];
            currentHeaders[i] = nextHeaders[i];
            flipping[i] = animate && changed;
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
        for (int i = 0; i < 2; i++) {
            oldValues[i] = currentValues[i];
            oldHeaders[i] = currentHeaders[i];
            flipping[i] = false;
        }
        animProgress = 1f;
        invalidate();
    }

    private String formatDateWeekday(Calendar cal) {
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        String weekStr = (dow >= 1 && dow < WEEK_DAYS_FULL.length) ? WEEK_DAYS_FULL[dow] : "";
        return month + "/" + day + " " + weekStr;
    }

    private String formatLunar(Calendar cal) {
        ChineseCalendar cc = new ChineseCalendar();
        cc.setTimeInMillis(cal.getTimeInMillis());
        int lMonth = cc.get(ChineseCalendar.MONTH);
        int isLeap = cc.get(ChineseCalendar.IS_LEAP_MONTH);
        int lDay = cc.get(ChineseCalendar.DAY_OF_MONTH);

        String lunarMonthStr = (isLeap == 1 ? "闰" : "")
                + (lMonth >= 0 && lMonth < LUNAR_MONTHS.length ? LUNAR_MONTHS[lMonth] : "");
        return lunarMonthStr + formatLunarDay(lDay);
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

        if (cardSize <= 0) return;

        drawCardAt(canvas, startX, startY, 0);
        drawCardAt(canvas, startX + cardSize + cardGap, startY, 1);
    }

    private void drawCardAt(Canvas canvas, float left, float top, int index) {
        canvas.save();
        canvas.translate(left, top);

        float halfH = cardSize * 0.5f;
        float splitTop = halfH - splitGap * 0.5f;
        float splitBottom = halfH + splitGap * 0.5f;

        String newVal = currentValues[index];
        String oldVal = oldValues[index];
        String newHeader = currentHeaders[index];
        String oldHeader = oldHeaders[index];
        boolean isFlipping = flipping[index] && animProgress < 1f;

        if (!isFlipping) {
            drawHalfFace(canvas, newVal, newHeader, true, splitTop, splitBottom, 0);
            drawHalfFace(canvas, newVal, newHeader, false, splitTop, splitBottom, 0);
        } else {
            // 静态底层：上新下旧
            drawHalfFace(canvas, newVal, newHeader, true, splitTop, splitBottom, 0);
            drawHalfFace(canvas, oldVal, oldHeader, false, splitTop, splitBottom, 0);

            // 动态翻页半片
            if (animProgress < 0.5f) {
                float phase = animProgress * 2f;
                float angle = -90f * phase;
                int shadeAlpha = (int) (140f * phase);
                drawRotatingHalf(canvas, oldVal, oldHeader, true, splitTop, splitBottom, angle, shadeAlpha);
            } else {
                float phase = (animProgress - 0.5f) * 2f;
                float angle = 90f * (1f - phase);
                int shadeAlpha = (int) (130f * (1f - phase));
                drawRotatingHalf(canvas, newVal, newHeader, false, splitTop, splitBottom, angle, shadeAlpha);
            }
        }

        // 中缝纯黑分割线
        canvas.drawRect(0f, splitTop, cardSize, splitBottom, splitPaint);
        canvas.restore();
    }

    private void drawHalfFace(Canvas canvas, String value, String header, boolean isTop,
                              float splitTop, float splitBottom, int shadeAlpha) {
        canvas.save();
        if (isTop) {
            canvas.clipRect(0f, 0f, cardSize, splitTop);
        } else {
            canvas.clipRect(0f, splitBottom, cardSize, cardSize);
        }

        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, cardPaint);

        if (isTop && header != null && !header.isEmpty()) {
            canvas.drawText(header, cardSize * 0.5f, headerBaselineOffset, headerPaint);
        }

        canvas.drawText(value, cardSize * 0.5f, digitBaselineOffset, digitPaint);

        if (shadeAlpha > 0) {
            shadowPaint.setColor(Color.argb(shadeAlpha, 0, 0, 0));
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, shadowPaint);
        }
        canvas.restore();
    }

    private void drawRotatingHalf(Canvas canvas, String value, String header, boolean isTop,
                                  float splitTop, float splitBottom,
                                  float angleDeg, int shadeAlpha) {
        canvas.save();

        camera.save();
        float zDist = -14f * getResources().getDisplayMetrics().density;
        camera.setLocation(0f, 0f, zDist);
        camera.rotateX(angleDeg);
        camera.getMatrix(matrix);
        camera.restore();

        float center = cardSize * 0.5f;
        matrix.preTranslate(-center, -center);
        matrix.postTranslate(center, center);
        canvas.concat(matrix);

        drawHalfFace(canvas, value, header, isTop, splitTop, splitBottom, shadeAlpha);
        canvas.restore();
    }
}
