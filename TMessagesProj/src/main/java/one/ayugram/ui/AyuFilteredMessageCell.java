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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/**
 * Compact native Telegram-styled pill cell rendered in place of an AyuGram-filtered
 * message or grouped album (Strategy B adapter presentation filtering).
 */
public class AyuFilteredMessageCell extends View implements Theme.Colorable {

    private static final int CELL_HEIGHT_DP = 36;
    private static final int PILL_HEIGHT_DP = 26;
    private static final int PILL_HORIZONTAL_PADDING_DP = 14;
    private static final int OUTER_HORIZONTAL_MARGIN_DP = 16;

    @Nullable
    private final Theme.ResourcesProvider resourcesProvider;
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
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
        textPaint.setTextSize(dp(12.5f));
        textPaint.setTypeface(AndroidUtilities.bold());
        updateColors();
    }

    public void setMessageObject(@Nullable MessageObject messageObject, int groupCount) {
        currentMessageObject = messageObject;
        if (groupCount > 1) {
            label = LocaleController.formatString(R.string.AyuFilteredAlbumPill, groupCount);
        } else {
            label = LocaleController.getString(R.string.AyuFilteredMessagePill);
        }
        setContentDescription(label);
        updateLayoutMetrics(getMeasuredWidth());
        requestLayout();
        invalidate();
    }

    @Nullable
    public MessageObject getMessageObject() {
        return currentMessageObject;
    }

    public void setOnRevealListener(@Nullable Runnable listener) {
        this.onRevealListener = listener;
    }

    public void triggerReveal() {
        if (onRevealListener != null) {
            onRevealListener.run();
        } else {
            performClick();
        }
    }

    public void setVisiblePart(float viewTop, int parentH) {
        mViewTop = viewTop;
        mParentH = parentH;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = dp(CELL_HEIGHT_DP);
        updateLayoutMetrics(width);
        setMeasuredDimension(width, height);
    }

    private void updateLayoutMetrics(int viewWidth) {
        int height = dp(CELL_HEIGHT_DP);
        int pillHeight = dp(PILL_HEIGHT_DP);
        int horizontalPadding = dp(PILL_HORIZONTAL_PADDING_DP);
        int maxPillWidth = Math.max(dp(64), viewWidth - dp(OUTER_HORIZONTAL_MARGIN_DP * 2));
        float maxTextWidth = Math.max(0f, maxPillWidth - horizontalPadding * 2f);

        String safeLabel = label != null ? label : "";
        if (viewWidth > 0) {
            ellipsizedLabel = TextUtils.ellipsize(safeLabel, textPaint, maxTextWidth, TextUtils.TruncateAt.END);
        } else {
            ellipsizedLabel = safeLabel;
        }
        textWidth = textPaint.measureText(ellipsizedLabel, 0, ellipsizedLabel.length());

        float pillWidth = Math.min(maxPillWidth, textWidth + horizontalPadding * 2f);
        float left = (viewWidth - pillWidth) / 2f;
        float top = (height - pillHeight) / 2f;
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

        float radius = pillRect.height() / 2f;
        Paint backgroundPaint = getThemedPaint(Theme.key_paint_chatActionBackground);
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
            float radius = pillRect.height() / 2f;
            canvas.drawRoundRect(pillRect, radius, radius, pressedOverlayPaint);
        }
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textX = pillRect.centerX() - textWidth / 2f;
        float textY = pillRect.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(ellipsizedLabel, 0, ellipsizedLabel.length(), textX, textY, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) {
            return false;
        }
        float x = event.getX();
        float y = event.getY();
        switch (event.getAction()) {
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
                        playSoundEffect(SoundEffectConstants.CLICK);
                        triggerReveal();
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
    public void updateColors() {
        int textColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
        textPaint.setColor(textColor);
        textPaint.setAlpha(230);
        int selectedColor = Theme.getColor(Theme.key_chat_serviceBackgroundSelected, resourcesProvider);
        pressedOverlayPaint.setColor(selectedColor);
        pressedOverlayPaint.setAlpha(64);
        invalidate();
    }

    public boolean hasGradientService() {
        return resourcesProvider != null ? resourcesProvider.hasGradientService() : Theme.hasGradientService();
    }

    @Nullable
    public Paint getThemedPaint(String paintKey) {
        Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }
}
