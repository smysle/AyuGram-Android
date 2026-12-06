package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/**
 * Compact Telegram-styled pill cell rendered in place of an AyuGram-filtered
 * message or grouped album.
 */
public class AyuFilteredMessageCell extends View implements Theme.Colorable {

    private static final int CELL_HEIGHT_DP = 36;
    private static final int PILL_HEIGHT_DP = 26;
    private static final int PILL_HORIZONTAL_PADDING_DP = 14;
    private static final int OUTER_HORIZONTAL_MARGIN_DP = 16;

    @Nullable
    private final Theme.ResourcesProvider resourcesProvider;
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics textFontMetrics = new Paint.FontMetrics();
    private final Paint pressedOverlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();

    @Nullable
    private MessageObject currentMessageObject;
    @Nullable
    private Runnable onRevealListener;
    private String label = "";
    private CharSequence ellipsizedLabel = "";
    private float textWidth;

    private float mViewTop;
    private int mParentH;
    private boolean pressed;

    public AyuFilteredMessageCell(@NonNull Context context, @Nullable Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setClickable(true);
        setFocusable(true);
        textPaint.setTextSize(dp(12.5f));
        textPaint.setTypeface(AndroidUtilities.bold());
        updateColors();
    }

    public void setMessageObject(@Nullable MessageObject messageObject, int groupCount) {
        final String newLabel = groupCount > 1
                ? LocaleController.formatString(R.string.AyuFilteredAlbumPill, groupCount)
                : LocaleController.getString(R.string.AyuFilteredMessagePill);
        final boolean labelChanged = !TextUtils.equals(label, newLabel);
        final boolean wasPressed = pressed;
        pressed = false;
        currentMessageObject = messageObject;
        label = newLabel;

        final int measuredWidth = getMeasuredWidth();
        final int expectedHeight = dp(CELL_HEIGHT_DP);
        if (labelChanged) {
            setContentDescription(label);
        }
        if (labelChanged || pillRect.isEmpty()) {
            updateLayoutMetrics(measuredWidth);
        }
        if (measuredWidth == 0 || getMeasuredHeight() != expectedHeight) {
            requestLayout();
        }
        if (labelChanged || wasPressed) {
            invalidate();
        }
    }

    @Nullable
    public MessageObject getMessageObject() {
        return currentMessageObject;
    }

    public void setOnRevealListener(@Nullable Runnable listener) {
        this.onRevealListener = listener;
    }

    public void triggerReveal() {
        performClick();
    }

    @Override
    public boolean performClick() {
        final boolean handled = super.performClick();
        if (onRevealListener != null) {
            if (!handled) {
                playSoundEffect(SoundEffectConstants.CLICK);
                sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
            }
            onRevealListener.run();
            return true;
        }
        return handled;
    }

    public void setVisiblePart(float viewTop, int parentH) {
        mViewTop = viewTop;
        mParentH = parentH;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int height = dp(CELL_HEIGHT_DP);
        updateLayoutMetrics(width);
        setMeasuredDimension(width, height);
    }

    private void updateLayoutMetrics(int viewWidth) {
        final int height = dp(CELL_HEIGHT_DP);
        final int pillHeight = dp(PILL_HEIGHT_DP);
        final int horizontalPadding = dp(PILL_HORIZONTAL_PADDING_DP);
        final int maxPillWidth = Math.max(dp(64), viewWidth - dp(OUTER_HORIZONTAL_MARGIN_DP * 2));
        final float maxTextWidth = Math.max(0f, maxPillWidth - horizontalPadding * 2f);

        final String safeLabel = label != null ? label : "";
        if (viewWidth > 0) {
            ellipsizedLabel = TextUtils.ellipsize(safeLabel, textPaint, maxTextWidth, TextUtils.TruncateAt.END);
        } else {
            ellipsizedLabel = safeLabel;
        }
        textWidth = textPaint.measureText(ellipsizedLabel, 0, ellipsizedLabel.length());

        final float pillWidth = Math.min(maxPillWidth, textWidth + horizontalPadding * 2f);
        final float left = (viewWidth - pillWidth) / 2f;
        final float top = (height - pillHeight) / 2f;
        pillRect.set(left, top, left + pillWidth, top + pillHeight);
    }

    public void drawBackground(@NonNull Canvas canvas) {
        if (pillRect.isEmpty()) {
            return;
        }
        if (resourcesProvider != null) {
            resourcesProvider.applyServiceShaderMatrix(getMeasuredWidth(), mParentH, 0, mViewTop);
        } else {
            Theme.applyServiceShaderMatrix(getMeasuredWidth(), mParentH, 0, mViewTop);
        }

        final float radius = pillRect.height() / 2f;
        final Paint backgroundPaint = getThemedPaint(Theme.key_paint_chatActionBackground);
        if (backgroundPaint != null) {
            canvas.drawRoundRect(pillRect, radius, radius, backgroundPaint);
        }
        if (hasGradientService()) {
            canvas.drawRoundRect(pillRect, radius, radius, Theme.chat_actionBackgroundGradientDarkenPaint);
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (pillRect.isEmpty()) {
            return;
        }
        if (pressed) {
            final float radius = pillRect.height() / 2f;
            canvas.drawRoundRect(pillRect, radius, radius, pressedOverlayPaint);
        }
        textPaint.getFontMetrics(textFontMetrics);
        final float textX = pillRect.centerX() - textWidth / 2f;
        final float textY = pillRect.centerY() - (textFontMetrics.ascent + textFontMetrics.descent) / 2f;
        canvas.drawText(ellipsizedLabel, 0, ellipsizedLabel.length(), textX, textY, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) {
            return false;
        }
        final float x = event.getX();
        final float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (pillRect.contains(x, y)) {
                    pressed = true;
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (pressed && !pillRect.contains(x, y)) {
                    pressed = false;
                    invalidate();
                }
                return pressed;
            case MotionEvent.ACTION_UP:
                if (pressed) {
                    pressed = false;
                    invalidate();
                    if (pillRect.contains(x, y)) {
                        performClick();
                    }
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                if (pressed) {
                    pressed = false;
                    invalidate();
                }
                return false;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        if (!pressed && this.pressed) {
            this.pressed = false;
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pressed) {
            pressed = false;
            invalidate();
        }
    }

    @Override
    public void updateColors() {
        final int textColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
        textPaint.setColor(textColor);
        textPaint.setAlpha(230);
        final int selectedColor = Theme.getColor(Theme.key_chat_serviceBackgroundSelected, resourcesProvider);
        pressedOverlayPaint.setColor(selectedColor);
        pressedOverlayPaint.setAlpha(64);
        invalidate();
    }

    public boolean hasGradientService() {
        return resourcesProvider != null ? resourcesProvider.hasGradientService() : Theme.hasGradientService();
    }

    @Nullable
    public Paint getThemedPaint(String paintKey) {
        final Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }
}
