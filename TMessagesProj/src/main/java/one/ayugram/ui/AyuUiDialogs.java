package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

final class AyuUiDialogs {

    interface TextInputValidator {
        @Nullable
        String validateAndApply(@NonNull String value);
    }

    private AyuUiDialogs() {
    }

    @NonNull
    static EditTextBoldCursor createStyledEditText(
            @NonNull Context context,
            @Nullable Theme.ResourcesProvider resourcesProvider,
            @NonNull String hint,
            @Nullable String initialValue,
            boolean multiline,
            boolean monospace,
            int minLines,
            int maxLines,
            int inputType,
            @Nullable InputFilter[] filters
    ) {
        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        final int textSizeDp = monospace ? 14 : 16;
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSizeDp);
        if (monospace) {
            editText.setTypeface(Typeface.MONOSPACE);
        }
        ThemeBind.textColor(editText, Theme.key_dialogTextBlack, resourcesProvider);
        ThemeBind.editHintColor(editText, Theme.key_dialogTextHint, resourcesProvider);
        editText.setHintText(hint);
        ThemeBind.lineColors(
                editText,
                Theme.key_dialogInputField,
                Theme.key_dialogInputFieldActivated,
                Theme.key_text_RedBold,
                resourcesProvider
        );
        ThemeBind.cursorColor(editText, Theme.key_dialogTextBlack, resourcesProvider);
        editText.setCursorSize(dp(monospace ? 18 : 20));
        editText.setCursorWidth(1.5f);
        editText.setSingleLine(!multiline);
        if (multiline) {
            editText.setMinLines(minLines);
            editText.setMaxLines(maxLines);
            editText.setGravity(Gravity.START | Gravity.TOP);
        } else {
            editText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        editText.setInputType(inputType);
        if (filters != null && filters.length > 0) {
            editText.setFilters(filters);
        }
        editText.setText(initialValue != null ? initialValue : "");
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
        return editText;
    }

    private static boolean isActivityUnavailable(@Nullable Activity activity) {
        return activity == null || activity.isFinishing() || activity.isDestroyed();
    }

    static void showTextInputDialog(
            @NonNull BaseFragment fragment,
            @NonNull CharSequence title,
            @NonNull String hint,
            @Nullable String initialValue,
            boolean multiline,
            int inputType,
            @Nullable InputFilter[] filters,
            @Nullable CharSequence neutralLabel,
            @Nullable Runnable onNeutral,
            @NonNull Utilities.Callback<String> onSave
    ) {
        final Activity context = fragment.getParentActivity();
        if (isActivityUnavailable(context) || fragment.isFinished) {
            return;
        }
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();

        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = createStyledEditText(
                context,
                resourcesProvider,
                hint,
                initialValue,
                multiline,
                false,
                3,
                8,
                inputType,
                filters
        );
        container.addView(editText, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                multiline ? LayoutHelper.WRAP_CONTENT : 42
        ));

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title);
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String text = editText.getText() != null ? editText.getText().toString() : "";
            onSave.run(text);
        });
        if (!TextUtils.isEmpty(neutralLabel) && onNeutral != null) {
            builder.setNeutralButton(neutralLabel, (dialog, which) -> onNeutral.run());
        }
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.setOnPreDismissListener(d -> AndroidUtilities.hideKeyboard(editText));

        final AlertDialog alertDialog = builder.create();
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        fragment.showDialog(alertDialog, d -> AndroidUtilities.hideKeyboard(editText));
    }

    static void showValidatedTextInputDialog(
            @NonNull BaseFragment fragment,
            @NonNull CharSequence title,
            @NonNull String hint,
            @Nullable String initialValue,
            boolean multiline,
            boolean monospace,
            int minLines,
            int maxLines,
            int inputType,
            @Nullable InputFilter[] filters,
            @Nullable CharSequence neutralLabel,
            @Nullable Runnable onNeutral,
            @NonNull TextInputValidator validator
    ) {
        final Activity context = fragment.getParentActivity();
        if (isActivityUnavailable(context) || fragment.isFinished) {
            return;
        }
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();

        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = createStyledEditText(
                context,
                resourcesProvider,
                hint,
                initialValue,
                multiline,
                monospace,
                minLines,
                maxLines,
                inputType,
                filters
        );
        container.addView(editText, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                multiline ? LayoutHelper.WRAP_CONTENT : 42
        ));

        final TextView errorView = new TextView(context);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        ThemeBind.textColor(errorView, Theme.key_text_RedRegular, resourcesProvider);
        errorView.setVisibility(View.GONE);
        container.addView(errorView, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT,
                0,
                multiline ? 6 : 4,
                0,
                0
        ));

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (errorView.getVisibility() == View.VISIBLE) {
                    errorView.setVisibility(View.GONE);
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title);
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String text = editText.getText() != null ? editText.getText().toString() : "";
            final String error = validator.validateAndApply(text);
            if (!TextUtils.isEmpty(error)) {
                errorView.setText(error);
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            dialog.dismiss();
        });
        if (!TextUtils.isEmpty(neutralLabel) && onNeutral != null) {
            builder.setNeutralButton(neutralLabel, (dialog, which) -> {
                onNeutral.run();
                dialog.dismiss();
            });
        }
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> dialog.dismiss());
        builder.setOnPreDismissListener(d -> AndroidUtilities.hideKeyboard(editText));

        final AlertDialog alertDialog = builder.create();
        alertDialog.setDismissDialogByButtons(false);
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        fragment.showDialog(alertDialog, d -> AndroidUtilities.hideKeyboard(editText));
    }

    static void showSingleChoiceDialog(
            @NonNull BaseFragment fragment,
            @NonNull CharSequence title,
            @NonNull CharSequence[] options,
            int selectedIndex,
            @NonNull Utilities.Callback<Integer> onSelected
    ) {
        final Activity context = fragment.getParentActivity();
        if (isActivityUnavailable(context) || fragment.isFinished || options.length == 0) {
            return;
        }
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();

        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title);
        builder.setView(container);
        builder.setNegativeButton(getString(R.string.Cancel), null);

        for (int i = 0; i < options.length; i++) {
            final RadioColorCell cell = new RadioColorCell(context, resourcesProvider);
            cell.setPadding(dp(4), 0, dp(4), 0);
            cell.setTag(i);
            cell.setTextAndValue(options[i], i == selectedIndex);
            ThemeBind.selectorBackground(
                    cell,
                    Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_ALL),
                    null,
                    ThemeBind.of(Theme.key_listSelector),
                    resourcesProvider
            );
            cell.setOnClickListener(v -> {
                builder.getDismissRunnable().run();
                final int which = (Integer) v.getTag();
                if (which >= 0 && which < options.length) {
                    onSelected.run(which);
                }
            });
            container.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        fragment.showDialog(builder.create());
    }
}
