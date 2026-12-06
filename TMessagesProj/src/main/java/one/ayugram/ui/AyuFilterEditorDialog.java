package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Locale;
import java.util.UUID;

import one.ayugram.core.AyuFilterEngine;
import one.ayugram.core.AyuRegexFilter;
import one.ayugram.filters.AyuFilterController;

public final class AyuFilterEditorDialog {

    private AyuFilterEditorDialog() {
    }

    public static void showAddOrEditDialog(
            @NonNull BaseFragment fragment,
            int currentAccount,
            @Nullable AyuRegexFilter existing,
            @Nullable Long defaultDialogId,
            @Nullable String prefillPattern,
            @Nullable Runnable onSaved
    ) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final boolean isEdit = existing != null;
        final Long scopeDialogId = isEdit
                ? (existing.getDialogId() != null ? existing.getDialogId() : defaultDialogId)
                : defaultDialogId;

        final String initialPattern = isEdit
                ? (existing.getText() != null ? existing.getText() : "")
                : (prefillPattern != null ? prefillPattern : "");
        final boolean initialEnabled = !isEdit || existing.getEnabled();
        final boolean initialCaseInsensitive = !isEdit || existing.getCaseInsensitive();
        final boolean initialReversed = isEdit && existing.getReversed();
        final boolean initialOnlyThisChat = isEdit ? (existing.getDialogId() != null) : (scopeDialogId != null);

        final ScrollView scrollView = new ScrollView(context);
        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(4), 0, dp(4));
        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setHintColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        editText.setHintText(getString(R.string.AyuFilterPatternHint));
        editText.setLineColors(
                Theme.getColor(Theme.key_dialogInputField, resourcesProvider),
                Theme.getColor(Theme.key_dialogInputFieldActivated, resourcesProvider),
                Theme.getColor(Theme.key_text_RedBold, resourcesProvider)
        );
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setCursorSize(dp(20));
        editText.setCursorWidth(1.5f);
        editText.setSingleLine(false);
        editText.setMaxLines(4);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        editText.setText(initialPattern);
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
        content.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 2));

        final TextView errorView = new TextView(context);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        errorView.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
        errorView.setVisibility(View.GONE);
        content.addView(errorView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 2, 24, 4));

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

        final CheckBoxCell enabledCell = createToggleCell(context, resourcesProvider, getString(R.string.AyuFilterEnabled), initialEnabled);
        content.addView(enabledCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        final CheckBoxCell caseInsensitiveCell = createToggleCell(context, resourcesProvider, getString(R.string.AyuFilterCaseInsensitive), initialCaseInsensitive);
        content.addView(caseInsensitiveCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        final CheckBoxCell reversedCell = createToggleCell(context, resourcesProvider, getString(R.string.AyuFilterReversed), initialReversed);
        content.addView(reversedCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        final CheckBoxCell onlyThisChatCell;
        if (scopeDialogId != null) {
            onlyThisChatCell = createToggleCell(context, resourcesProvider, getString(R.string.AyuFilterOnlyThisChat), initialOnlyThisChat);
            content.addView(onlyThisChatCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        } else {
            onlyThisChatCell = null;
        }

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(getString(isEdit ? R.string.AyuFilterEditTitle : R.string.AyuFilterAddTitle));
        builder.setView(scrollView);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String pattern = editText.getText() != null ? editText.getText().toString() : "";
            if (pattern.isEmpty()) {
                errorView.setText(getString(R.string.AyuFilterEmptyPattern));
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            if (!AyuFilterEngine.isValidRegex(pattern)) {
                errorView.setText(getString(R.string.AyuFilterInvalidRegex));
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            final String id = isEdit
                    ? existing.getId()
                    : UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
            final Long targetDialogId = (onlyThisChatCell != null && onlyThisChatCell.isChecked())
                    ? scopeDialogId
                    : null;
            final AyuRegexFilter updated = new AyuRegexFilter(
                    id,
                    pattern,
                    enabledCell.isChecked(),
                    reversedCell.isChecked(),
                    caseInsensitiveCell.isChecked(),
                    targetDialogId
            );
            AyuFilterController.getInstance(currentAccount).saveFilter(updated);
            dialog.dismiss();
            if (onSaved != null) {
                onSaved.run();
            }
            if (fragment.getFragmentView() != null) {
                BulletinFactory.of(fragment)
                        .createSuccessBulletin(getString(R.string.AyuFilterSaved))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> dialog.dismiss());
        if (isEdit) {
            builder.setNeutralButton(getString(R.string.Delete), (dialog, which) -> {
                dialog.dismiss();
                showDeleteConfirmDialog(fragment, currentAccount, existing, onSaved);
            });
        }

        final AlertDialog alertDialog = builder.create();
        alertDialog.setDismissDialogByButtons(false);
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        fragment.showDialog(alertDialog);
        if (isEdit) {
            alertDialog.makeRed(AlertDialog.BUTTON_NEUTRAL);
        }
    }

    private static CheckBoxCell createToggleCell(
            @NonNull Context context,
            @Nullable Theme.ResourcesProvider resourcesProvider,
            @NonNull String title,
            boolean checked
    ) {
        final CheckBoxCell cell = new CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, 21, resourcesProvider);
        cell.setBackground(Theme.getSelectorDrawable(false, resourcesProvider));
        cell.setText(title, "", checked, false);
        cell.setOnClickListener(v -> cell.setChecked(!cell.isChecked(), true));
        return cell;
    }

    private static void showDeleteConfirmDialog(
            @NonNull BaseFragment fragment,
            int currentAccount,
            @NonNull AyuRegexFilter filter,
            @Nullable Runnable onSaved
    ) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(getString(R.string.AyuFilterDeleteConfirmTitle));
        builder.setMessage(getString(R.string.AyuFilterDeleteConfirmBody));
        builder.setPositiveButton(getString(R.string.Delete), (dialog, which) -> {
            AyuFilterController.getInstance(currentAccount).deleteFilter(filter.getId());
            if (onSaved != null) {
                onSaved.run();
            }
            if (fragment.getFragmentView() != null) {
                BulletinFactory.of(fragment)
                        .createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuFilterDeleted))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
    }
}
