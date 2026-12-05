package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.data.AyuHistoryStats;
import one.ayugram.data.AyuMessagesController;

public class AyuSpySettingsActivity extends UniversalFragment {

    private static final int ID_SAVE_DELETED = 1;
    private static final int ID_SAVE_EDITS = 2;
    private static final int ID_SAVE_FOR_BOTS = 3;
    private static final int ID_SEMI_TRANSPARENT = 4;

    private static final int ID_DELETED_MARK = 10;
    private static final int ID_EDITED_MARK = 11;

    private static final int ID_STATS_DELETED = 20;
    private static final int ID_STATS_EDITED = 21;
    private static final int ID_STATS_DB_SIZE = 22;
    private static final int ID_CLEAR_ALL = 23;

    private static final String DEFAULT_DELETED_MARK = "\uD83E\uDDF9";
    private static final String DEFAULT_EDITED_MARK = "edited";

    private AyuHistoryStats historyStats;

    @Override
    public boolean onFragmentCreate() {
        loadStats();
        return super.onFragmentCreate();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadStats();
    }

    private void loadStats() {
        AyuMessagesController.getInstance(currentAccount).getHistoryStats(stats -> AndroidUtilities.runOnUIThread(() -> {
            historyStats = stats;
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
        }));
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
        return getString(R.string.AyuSpySettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel s = AyuConfig.getSettings();

        items.add(UItem.asHeader(getString(R.string.AyuSpyHistoryHeader)));
        items.add(UItem.asCheck(ID_SAVE_DELETED, getString(R.string.AyuSaveDeletedMessages))
            .setChecked(s.getSaveDeletedMessages()));
        items.add(UItem.asCheck(ID_SAVE_EDITS, getString(R.string.AyuSaveEditHistory))
            .setChecked(s.getSaveMessagesHistory()));
        items.add(UItem.asCheck(ID_SAVE_FOR_BOTS, getString(R.string.AyuSaveForBots))
            .setChecked(s.getSaveForBots()));
        items.add(UItem.asCheck(ID_SEMI_TRANSPARENT, getString(R.string.AyuSemiTransparentDeleted))
            .setChecked(s.getSemiTransparentDeletedMessages()));
        items.add(UItem.asShadow(getString(R.string.AyuSpyHistoryInfo)));

        items.add(UItem.asHeader(getString(R.string.AyuSpyAppearanceHeader)));
        items.add(UItem.asButton(ID_DELETED_MARK, getString(R.string.AyuDeletedMark), formatMarkValue(s.getDeletedMark())));
        items.add(UItem.asButton(ID_EDITED_MARK, getString(R.string.AyuEditedMark), formatMarkValue(s.getEditedMark())));
        items.add(UItem.asShadow(getString(R.string.AyuSpyAppearanceInfo)));

        items.add(UItem.asHeader(getString(R.string.AyuLocalStorageHeader)));
        items.add(UItem.asButton(
            ID_STATS_DELETED,
            getString(R.string.AyuStatsDeletedMessages),
            historyStats != null ? String.valueOf(historyStats.deletedCount) : "..."
        ));
        items.add(UItem.asButton(
            ID_STATS_EDITED,
            getString(R.string.AyuStatsEditRevisions),
            historyStats != null ? String.valueOf(historyStats.editedCount) : "..."
        ));
        items.add(UItem.asButton(
            ID_STATS_DB_SIZE,
            getString(R.string.AyuStatsDatabaseSize),
            historyStats != null ? AndroidUtilities.formatFileSize(historyStats.dbSizeBytes) : "..."
        ));
        items.add(UItem.asButton(ID_CLEAR_ALL, getString(R.string.AyuClearAllHistory)).red());
        items.add(UItem.asShadow(getString(R.string.AyuLocalStorageInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        switch (item.id) {
            case ID_SAVE_DELETED:
                AyuConfig.setSaveDeletedMessages(!s.getSaveDeletedMessages());
                break;
            case ID_SAVE_EDITS:
                AyuConfig.setSaveMessagesHistory(!s.getSaveMessagesHistory());
                break;
            case ID_SAVE_FOR_BOTS:
                AyuConfig.setSaveForBots(!s.getSaveForBots());
                break;
            case ID_SEMI_TRANSPARENT:
                AyuConfig.setSemiTransparentDeletedMessages(!s.getSemiTransparentDeletedMessages());
                notifyHistoryAppearanceChanged();
                break;
            case ID_DELETED_MARK:
                showMarkEditorDialog(true);
                return;
            case ID_EDITED_MARK:
                showMarkEditorDialog(false);
                return;
            case ID_CLEAR_ALL:
                showClearAllConfirmDialog();
                return;
            default:
                return;
        }
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private String formatMarkValue(String mark) {
        if (mark == null || mark.trim().isEmpty()) {
            return getString(R.string.AyuMarkNone);
        }
        return mark.trim();
    }

    private void showMarkEditorDialog(boolean isDeletedMark) {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final AyuSettingsModel s = AyuConfig.getSettings();
        final String currentValue = isDeletedMark ? s.getDeletedMark() : s.getEditedMark();
        final String defaultValue = isDeletedMark ? DEFAULT_DELETED_MARK : DEFAULT_EDITED_MARK;

        final FrameLayout container = new FrameLayout(context);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setHintColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        editText.setHintText(getString(R.string.AyuMarkHint));
        editText.setLineColors(
            Theme.getColor(Theme.key_dialogInputField, getResourceProvider()),
            Theme.getColor(Theme.key_dialogInputFieldActivated, getResourceProvider()),
            Theme.getColor(Theme.key_text_RedBold, getResourceProvider())
        );
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setCursorSize(dp(20));
        editText.setCursorWidth(1.5f);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT);
        editText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        editText.setText(currentValue != null ? currentValue : "");
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 42));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(isDeletedMark ? R.string.AyuDeletedMark : R.string.AyuEditedMark));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String newValue = editText.getText() != null ? editText.getText().toString().trim() : "";
            if (isDeletedMark) {
                AyuConfig.setDeletedMark(newValue);
            } else {
                AyuConfig.setEditedMark(newValue);
            }
            notifyHistoryAppearanceChanged();
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
        });
        builder.setNeutralButton(getString(R.string.AyuMarkReset), (dialog, which) -> {
            if (isDeletedMark) {
                AyuConfig.setDeletedMark(defaultValue);
            } else {
                AyuConfig.setEditedMark(defaultValue);
            }
            notifyHistoryAppearanceChanged();
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog alertDialog = builder.create();
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(alertDialog);
    }

    private void notifyHistoryAppearanceChanged() {
        NotificationCenter.getInstance(currentAccount)
            .postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
    }

    private void showClearAllConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuClearAllHistoryConfirmTitle));
        builder.setMessage(getString(R.string.AyuClearAllHistoryConfirmBody));
        builder.setPositiveButton(getString(R.string.Clear), (dialog, which) -> {
            AyuMessagesController.getInstance(currentAccount).clearAllHistory(() -> AndroidUtilities.runOnUIThread(() -> {
                loadStats();
                BulletinFactory.of(this)
                    .createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuHistoryCleared))
                    .show();
            }));
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
        showDialog(dialog);
    }
}
