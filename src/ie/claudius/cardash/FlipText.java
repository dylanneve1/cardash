package ie.claudius.cardash;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.TextPaint;
import android.view.animation.LinearInterpolator;

/**
 * The home-screen clock (#12). In the plain style it is a {@link FitText}.
 * In the flip style every digit sits on its own card with a hinge across
 * the middle, and when the time changes only the digits that changed
 * flip, split-flap style: the old top half folds down, then the new
 * bottom half lands. Calm motion skips the flip and just sets the time.
 *
 * Everything is drawn from the TextView's own layout, so the size,
 * centring and fit logic are the same in both styles. Needs tabular
 * digits ("tnum") so the cells don't move between old and new time.
 */
public class FlipText extends FitText {

    private boolean flip;
    private int cardColor, gapColor;
    private float radius;

    private String from;
    private boolean[] flipping;
    private float t;
    private ValueAnimator anim;

    private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect ink = new Rect();
    private final RectF cell = new RectF();
    private final Camera camera = new Camera();
    private final Matrix matrix = new Matrix();

    public FlipText(Context ctx) {
        super(ctx);
    }

    /**
     * Turns the card style on. {@code cardColor} fills each digit's card,
     * {@code gapColor} (the clock's own background) draws the hinge.
     */
    public void setFlipStyle(boolean on, int cardColor, int gapColor) {
        flip = on;
        this.cardColor = cardColor;
        this.gapColor = gapColor;
        invalidate();
    }

    /** Shows a new time, flipping the changed digits when the style and motion allow. */
    public void show(String now) {
        String was = String.valueOf(getText());
        if (now.equals(was)) return;
        if (anim != null) anim.end();
        boolean[] c = flip && !Motion.isCalm() && isShown() ? ClockFlip.changed(was, now) : null;
        setText(now);
        if (c == null) return;
        from = was;
        flipping = c;
        t = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(ClockFlip.DURATION_MS);
        anim.setInterpolator(new LinearInterpolator());   // ClockFlip.angle eases each half
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                t = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                from = null;
                flipping = null;
                anim = null;
                invalidate();
            }
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.end();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout l = getLayout();
        String now = String.valueOf(getText());
        if (!flip || l == null || now.isEmpty()) {
            super.onDraw(canvas);
            return;
        }
        TextPaint p = getPaint();
        p.setColor(getCurrentTextColor());
        String sample = sampleText();
        p.getTextBounds(sample, 0, sample.length(), ink);

        float dy = inkShift();
        float base = getBaseline() + dy;
        float x0 = getCompoundPaddingLeft() - getScrollX();
        float x = x0 + l.getLineLeft(0);
        float size = p.getTextSize();
        float pad = size * 0.08f, gap = size * 0.035f;
        float top = base + ink.top - pad, bottom = base + ink.bottom + pad;
        float mid = (top + bottom) / 2f;
        radius = size * 0.07f;
        card.setColor(cardColor);
        shade.setColor(0xFF000000);

        // Cards behind every digit, then the time, then the hinges.
        for (int i = 0; i < now.length(); i++) {
            if (!Character.isDigit(now.charAt(i))) continue;
            cellOf(l, x0, i, now.length(), gap, top, bottom);
            canvas.drawRoundRect(cell, radius, radius, card);
        }
        canvas.drawText(now, x, base, p);

        if (flipping != null && from != null && from.length() == now.length()) {
            for (int i = 0; i < now.length(); i++) {
                if (i >= flipping.length || !flipping[i]) continue;
                cellOf(l, x0, i, now.length(), gap, top, bottom);
                drawFlip(canvas, p, now, x, base, mid);
            }
        }

        card.setColor(gapColor);
        float hinge = Math.max(1f, size * 0.012f);
        for (int i = 0; i < now.length(); i++) {
            if (!Character.isDigit(now.charAt(i))) continue;
            cellOf(l, x0, i, now.length(), gap, top, bottom);
            canvas.drawRect(cell.left, mid - hinge / 2f, cell.right, mid + hinge / 2f, card);
        }
    }

    /** Card rectangle of character i, from the layout's own glyph positions. */
    private void cellOf(Layout l, float x0, int i, int n, float gap, float top, float bottom) {
        float left = x0 + l.getPrimaryHorizontal(i);
        float right = x0 + (i + 1 < n ? l.getPrimaryHorizontal(i + 1) : l.getLineRight(0));
        cell.set(left + gap, top, right - gap, bottom);
    }

    /** One digit mid-flip, in {@link #cell}. The plain time is already drawn under it. */
    private void drawFlip(Canvas canvas, TextPaint p, String now, float x, float base, float mid) {
        boolean topHalf = ClockFlip.topHalf(t);
        float angle = ClockFlip.angle(t);
        int shadeAlpha = (int) (255 * ClockFlip.shade(t));

        // Underneath: the new top half above the hinge, the old bottom half below it.
        half(canvas, p, now, x, base, cell.top, mid);
        half(canvas, p, from, x, base, mid, cell.bottom);

        // The moving flap: old top falling, then new bottom landing.
        canvas.save();
        camera.save();
        camera.rotateX(topHalf ? -angle : angle);
        camera.getMatrix(matrix);
        camera.restore();
        float cx = cell.centerX();
        matrix.preTranslate(-cx, -mid);
        matrix.postTranslate(cx, mid);
        canvas.concat(matrix);
        if (topHalf) half(canvas, p, from, x, base, cell.top, mid);
        else half(canvas, p, now, x, base, mid, cell.bottom);
        shadeHalf(canvas, topHalf ? cell.top : mid, topHalf ? mid : cell.bottom, shadeAlpha);
        canvas.restore();

        // The half the flap is about to cover darkens a little.
        if (topHalf) shadeHalf(canvas, mid, cell.bottom, shadeAlpha / 2);
    }

    private void shadeHalf(Canvas canvas, float y0, float y1, int alpha) {
        canvas.save();
        canvas.clipRect(cell.left, y0, cell.right, y1);
        shade.setAlpha(alpha);
        canvas.drawRoundRect(cell, radius, radius, shade);
        canvas.restore();
    }

    /** A card plus its text, clipped to the strip [y0, y1] of {@link #cell}. */
    private void half(Canvas canvas, TextPaint p, String text, float x, float base, float y0, float y1) {
        canvas.save();
        canvas.clipRect(cell.left, y0, cell.right, y1);
        card.setColor(cardColor);
        canvas.drawRoundRect(cell, radius, radius, card);
        canvas.drawText(text, x, base, p);
        canvas.restore();
    }
}
