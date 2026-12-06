package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.lang.ref.WeakReference;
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

    private static final int MAX_MARK_LENGTH = 24;

    private AyuHistoryStats historyStats;
    private int statsGeneration;

    @Override
    public void onResume() {
        super.onResume();
        loadStats();
    }

    @Override
    public void onFragmentDestroy() {
        statsGeneration++;
        super.onFragmentDestroy();
    }

    private void loadStats() {
        final int generation = ++statsGeneration;
        final WeakReference<AyuSpySettingsActivity> ref = new WeakReference<>(this);
        AyuMessagesController.getInstance(currentAccount).getHistoryStats(stats -> {
            final AyuSpySettingsActivity act = ref.get();
            if (act == null || act.isFinishing() || act.isFinished || act.statsGeneration != generation) {
                return;
            }
            act.historyStats = stats;
            if (act.listView != null && act.listView.adapter != null) {
                act.listView.adapter.update(true);
            }
        });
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
        items.add(UItem.asSettingsCell(
                ID_STATS_DELETED,
                getString(R.string.AyuStatsDeletedMessages),
                historyStats != null ? String.valueOf(historyStats.deletedCount) : "…"
        ));
        items.add(UItem.asSettingsCell(
                ID_STATS_EDITED,
                getString(R.string.AyuStatsEditRevisions),
                historyStats != null ? String.valueOf(historyStats.editedCount) : "…"
        ));
        items.add(UItem.asSettingsCell(
                ID_STATS_DB_SIZE,
                getString(R.string.AyuStatsDatabaseSize),
                historyStats != null ? AndroidUtilities.formatFileSize(historyStats.dbSizeBytes) : "…"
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
        final AyuSettingsModel s = AyuConfig.getSettings();
        final String currentValue = isDeletedMark ? s.getDeletedMark() : s.getEditedMark();
        final String defaultValue = isDeletedMark
                ? AyuSettingsModel.DEFAULT.getDeletedMark()
                : AyuSettingsModel.DEFAULT.getEditedMark();

        AyuUiDialogs.showTextInputDialog(
                this,
                getString(isDeletedMark ? R.string.AyuDeletedMark : R.string.AyuEditedMark),
                getString(R.string.AyuMarkHint),
                currentValue,
                false,
                InputType.TYPE_CLASS_TEXT,
                new InputFilter[]{new InputFilter.LengthFilter(MAX_MARK_LENGTH)},
                getString(R.string.AyuMarkReset),
                () -> applyMarkValue(isDeletedMark, defaultValue),
                value -> applyMarkValue(isDeletedMark, value.trim())
        );
    }

    private void applyMarkValue(boolean isDeletedMark, String value) {
        if (isDeletedMark) {
            AyuConfig.setDeletedMark(value);
        } else {
            AyuConfig.setEditedMark(value);
        }
        notifyHistoryAppearanceChanged();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void notifyHistoryAppearanceChanged() {
        NotificationCenter.getInstance(currentAccount)
                .postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
    }

    private void showClearAllConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null || isFinishing() || isFinished) {
            return;
        }
        final WeakReference<AyuSpySettingsActivity> ref = new WeakReference<>(this);
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuClearAllHistoryConfirmTitle));
        builder.setMessage(getString(R.string.AyuClearAllHistoryConfirmBody));
        builder.setPositiveButton(getString(R.string.Clear), (dialog, which) ->
                AyuMessagesController.getInstance(currentAccount).clearAllHistory(() -> {
                    final AyuSpySettingsActivity act = ref.get();
                    if (act == null || act.isFinishing() || act.isFinished) {
                        return;
                    }
                    act.loadStats();
                    if (act.getFragmentView() != null) {
                        BulletinFactory.of(act)
                                .createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuHistoryCleared))
                                .show();
                    }
                })
        );
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        if (showDialog(dialog) != null) {
            dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
        }
    }
}
