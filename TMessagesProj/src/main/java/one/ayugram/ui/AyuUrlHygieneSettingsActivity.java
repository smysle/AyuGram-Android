package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.List;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.core.AyuUrlHygiene;
import one.ayugram.core.LinkPreviewRule;
import one.ayugram.core.LinkPreviewRulesParseResult;

public class AyuUrlHygieneSettingsActivity extends UniversalFragment {

    private static final int ID_STRIP_TRACKING = 1;
    private static final int ID_IMPROVE_PREVIEWS = 2;
    private static final int ID_DISABLE_LINK_WARNING = 3;

    private static final int ID_EDIT_RULES_TEXT = 10;
    private static final int ID_RESET_DEFAULT_RULES = 11;

    private static final int ID_RULE_BASE = 1000;

    private static final Utilities.Callback<View> HIDE_DIVIDER_LINE = view -> {
        if (view instanceof NotificationsCheckCell) {
            ((NotificationsCheckCell) view).setDrawLine(false);
        }
    };

    @Override
    public void onResume() {
        super.onResume();
        refreshList();
    }

    private void refreshList() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AyuUrlHygiene);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        final List<LinkPreviewRule> rules = s.getLinkPreviewRules();

        // Section 1: Link Protection
        items.add(UItem.asHeader(getString(R.string.AyuLinkProtectionHeader)));
        items.add(UItem.asCheck(ID_STRIP_TRACKING, getString(R.string.AyuStripUrlTrackingParams))
                .setChecked(s.getStripUrlTrackingParams()));
        items.add(UItem.asCheck(ID_IMPROVE_PREVIEWS, getString(R.string.AyuImproveLinkPreviews))
                .setChecked(s.getImproveLinkPreviews()));
        items.add(UItem.asCheck(ID_DISABLE_LINK_WARNING, getString(R.string.AyuDisableOpenLinkWarning))
                .setChecked(s.getDisableOpenLinkWarning()));
        items.add(UItem.asShadow(getString(R.string.AyuLinkProtectionInfo)));

        // Section 2: Link Preview Rules
        items.add(UItem.asHeader(getString(R.string.AyuLinkPreviewRulesHeader)));
        if (rules != null) {
            for (int i = 0; i < rules.size(); i++) {
                final LinkPreviewRule rule = rules.get(i);
                final String title = rule.getMatch() + " → " + rule.getReplacement();
                final String subtitle = getString(rule.isRegex()
                        ? R.string.AyuLinkPreviewRuleRegex
                        : R.string.AyuLinkPreviewRuleHost);
                final UItem ruleItem = UItem.asButtonCheck(ID_RULE_BASE + i, title, subtitle)
                        .setChecked(rule.getEnabled())
                        .onBind(HIDE_DIVIDER_LINE);
                ruleItem.intValue = i;
                items.add(ruleItem);
            }
        }
        items.add(UItem.asButton(ID_EDIT_RULES_TEXT, R.drawable.msg_edit, getString(R.string.AyuEditRulesText)).accent());
        items.add(UItem.asButton(ID_RESET_DEFAULT_RULES, R.drawable.msg_reset, getString(R.string.AyuResetDefaultRules)).red());

        final String footer = (rules == null || rules.isEmpty())
                ? getString(R.string.AyuLinkPreviewRulesEmpty) + "\n" + getString(R.string.AyuLinkPreviewRulesInfo)
                : getString(R.string.AyuLinkPreviewRulesInfo);
        items.add(UItem.asShadow(footer));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        switch (item.id) {
            case ID_STRIP_TRACKING:
                AyuConfig.setStripUrlTrackingParams(!s.getStripUrlTrackingParams());
                refreshList();
                return;
            case ID_IMPROVE_PREVIEWS:
                AyuConfig.setImproveLinkPreviews(!s.getImproveLinkPreviews());
                refreshList();
                return;
            case ID_DISABLE_LINK_WARNING:
                AyuConfig.setDisableOpenLinkWarning(!s.getDisableOpenLinkWarning());
                refreshList();
                return;
            case ID_EDIT_RULES_TEXT:
                showEditRulesTextDialog();
                return;
            case ID_RESET_DEFAULT_RULES:
                showResetDefaultRulesConfirmDialog();
                return;
        }

        if (item.id >= ID_RULE_BASE) {
            final int index = item.intValue;
            final List<LinkPreviewRule> currentRules = s.getLinkPreviewRules();
            if (currentRules != null && index >= 0 && index < currentRules.size()) {
                final ArrayList<LinkPreviewRule> updated = new ArrayList<>(currentRules);
                final LinkPreviewRule r = updated.get(index);
                updated.set(index, new LinkPreviewRule(
                        r.getMatch(),
                        r.getReplacement(),
                        r.isRegex(),
                        !r.getEnabled()
                ));
                AyuConfig.setLinkPreviewRules(updated);
                refreshList();
            }
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showEditRulesTextDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final List<LinkPreviewRule> rules = AyuConfig.getSettings().getLinkPreviewRules();
        final String formatted = AyuUrlHygiene.formatLinkPreviewRules(rules != null ? rules : AyuUrlHygiene.DEFAULT_LINK_PREVIEW_RULES);

        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        editText.setTypeface(Typeface.MONOSPACE);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setHintColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        editText.setHintText(getString(R.string.AyuEditRulesTextHint));
        editText.setLineColors(
                Theme.getColor(Theme.key_dialogInputField, getResourceProvider()),
                Theme.getColor(Theme.key_dialogInputFieldActivated, getResourceProvider()),
                Theme.getColor(Theme.key_text_RedBold, getResourceProvider())
        );
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setCursorSize(dp(18));
        editText.setCursorWidth(1.5f);
        editText.setSingleLine(false);
        editText.setMinLines(5);
        editText.setMaxLines(12);
        editText.setGravity(Gravity.START | Gravity.TOP);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setText(formatted);
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
        container.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final TextView errorView = new TextView(context);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        errorView.setTextColor(Theme.getColor(Theme.key_text_RedRegular, getResourceProvider()));
        errorView.setVisibility(View.GONE);
        container.addView(errorView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));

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

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuEditRulesTextTitle));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String text = editText.getText() != null ? editText.getText().toString() : "";
            final LinkPreviewRulesParseResult parsed = AyuUrlHygiene.parseLinkPreviewRules(text);
            if (!parsed.getValid()) {
                errorView.setText(formatString(R.string.AyuRulesParseErrorLine, parsed.getErrorLine()));
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            AyuConfig.setLinkPreviewRules(parsed.getRules());
            dialog.dismiss();
            refreshList();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(getString(R.string.AyuRulesSaved))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> dialog.dismiss());

        final AlertDialog alertDialog = builder.create();
        alertDialog.setDismissDialogByButtons(false);
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(alertDialog);
    }

    private void showResetDefaultRulesConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuResetDefaultRulesConfirmTitle));
        builder.setMessage(getString(R.string.AyuResetDefaultRulesConfirmBody));
        builder.setPositiveButton(getString(R.string.Reset), (dialog, which) -> {
            AyuConfig.setLinkPreviewRules(AyuUrlHygiene.DEFAULT_LINK_PREVIEW_RULES);
            refreshList();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(getString(R.string.AyuRulesResetDone))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
    }
}
