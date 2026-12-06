package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.view.View;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import one.ayugram.AyuConfig;
import one.ayugram.filters.AyuFilterController;
import one.ayugram.ghost.AyuGhostController;
import one.ayugram.polish.AyuAppIconBridge;
import one.ayugram.translator.AyuTranslateBridge;

public class AyuBackupSettingsActivity extends UniversalFragment {

    public static final int REQUEST_EXPORT_SETTINGS = AyuBackupUiHelper.REQUEST_EXPORT_SETTINGS;
    public static final int REQUEST_IMPORT_SETTINGS = AyuBackupUiHelper.REQUEST_IMPORT_SETTINGS;
    public static final int REQUEST_EXPORT_FILTERS = AyuBackupUiHelper.REQUEST_EXPORT_FILTERS;
    public static final int REQUEST_IMPORT_FILTERS = AyuBackupUiHelper.REQUEST_IMPORT_FILTERS;

    private static final int ID_EXPORT_SETTINGS_FILE = 1;
    private static final int ID_IMPORT_SETTINGS_FILE = 2;
    private static final int ID_COPY_SETTINGS_JSON = 3;
    private static final int ID_PASTE_SETTINGS_JSON = 4;

    private static final int ID_EXPORT_FILTERS_FILE = 10;
    private static final int ID_IMPORT_FILTERS_FILE = 11;
    private static final int ID_COPY_FILTERS_JSON = 12;
    private static final int ID_PASTE_FILTERS_JSON = 13;

    private static final int ID_RESET_ALL = 20;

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
        return getString(R.string.AyuBackupSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.AyuSettingsBackupHeader)));
        items.add(UItem.asButton(ID_EXPORT_SETTINGS_FILE, R.drawable.msg_share, getString(R.string.AyuExportSettingsFile)));
        items.add(UItem.asButton(ID_IMPORT_SETTINGS_FILE, R.drawable.msg_download, getString(R.string.AyuImportSettingsFile)));
        items.add(UItem.asButton(ID_COPY_SETTINGS_JSON, R.drawable.msg_copy, getString(R.string.AyuCopySettingsJson)));
        items.add(UItem.asButton(ID_PASTE_SETTINGS_JSON, R.drawable.msg_edit, getString(R.string.AyuPasteSettingsJson)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.AyuFilterBackupHeader)));
        items.add(UItem.asButton(ID_EXPORT_FILTERS_FILE, R.drawable.msg_share, getString(R.string.AyuExportFiltersFile)));
        items.add(UItem.asButton(ID_IMPORT_FILTERS_FILE, R.drawable.msg_download, getString(R.string.AyuImportFiltersFile)));
        items.add(UItem.asButton(ID_COPY_FILTERS_JSON, R.drawable.msg_copy, getString(R.string.AyuCopyFiltersJson)));
        items.add(UItem.asButton(ID_PASTE_FILTERS_JSON, R.drawable.msg_edit, getString(R.string.AyuPasteFiltersJson)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.AyuBackupDangerHeader)));
        items.add(UItem.asButton(ID_RESET_ALL, R.drawable.msg_reset, getString(R.string.AyuResetAllSettings)).red());
        items.add(UItem.asShadow(getString(R.string.AyuBackupSecurityFooter)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int account = currentAccount;
        switch (item.id) {
            case ID_EXPORT_SETTINGS_FILE:
                AyuBackupUiHelper.launchExportSettingsPicker(this);
                break;
            case ID_IMPORT_SETTINGS_FILE:
                AyuBackupUiHelper.launchImportSettingsPicker(this);
                break;
            case ID_COPY_SETTINGS_JSON:
                AyuBackupUiHelper.copySettingsJsonToClipboard(this);
                break;
            case ID_PASTE_SETTINGS_JSON:
                AyuBackupUiHelper.pasteAndImportSettingsJson(this, () -> applyPostSettingsMutationSideEffects(account));
                break;
            case ID_EXPORT_FILTERS_FILE:
                AyuBackupUiHelper.launchExportFiltersPicker(this);
                break;
            case ID_IMPORT_FILTERS_FILE:
                AyuBackupUiHelper.launchImportFiltersPicker(this);
                break;
            case ID_COPY_FILTERS_JSON:
                AyuBackupUiHelper.copyFiltersJsonToClipboard(this, account);
                break;
            case ID_PASTE_FILTERS_JSON:
                AyuBackupUiHelper.pasteAndImportFiltersJson(this, account, null);
                break;
            case ID_RESET_ALL:
                showResetConfirmDialog();
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showResetConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null || isFinishing() || isFinished) {
            return;
        }
        final int account = currentAccount;
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuResetAllSettingsConfirmTitle));
        builder.setMessage(getString(R.string.AyuResetAllSettingsConfirmBody));
        builder.setPositiveButton(getString(R.string.Reset), (dialog, which) -> {
            // AyuConfig.resetToDefaults() preserves AyuSecrets untouched.
            AyuConfig.resetToDefaults();
            applyPostSettingsMutationSideEffects(account);
            if (!isFinishing() && !isFinished && getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(getString(R.string.AyuSettingsResetDone))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        if (showDialog(dialog) != null) {
            dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        final int account = currentAccount;
        if (AyuBackupUiHelper.handleSettingsActivityResult(
                this,
                requestCode,
                resultCode,
                data,
                () -> applyPostSettingsMutationSideEffects(account)
        )) {
            return;
        }
        AyuBackupUiHelper.handleFiltersActivityResult(this, account, requestCode, resultCode, data, null);
    }

    private static void applyPostSettingsMutationSideEffects(int currentAccount) {
        // AyuSecrets is intentionally untouched by settings import and reset.
        boolean currentReconciled = false;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                AyuGhostController.getInstance(a).reconcileOfflineSchedule();
                final NotificationsController notifications = NotificationsController.getInstance(a);
                notifications.updateBadge();
                notifications.showNotifications();
                if (a == currentAccount) {
                    currentReconciled = true;
                }
            }
        }
        if (!currentReconciled) {
            AyuGhostController.getInstance(currentAccount).reconcileOfflineSchedule();
            final NotificationsController notifications = NotificationsController.getInstance(currentAccount);
            notifications.updateBadge();
            notifications.showNotifications();
        }
        AyuFilterController.getInstance(currentAccount).reloadAsync(null);
        AyuTranslateBridge.clearCache();
        AyuAppIconBridge.reconcileLauncherIconOnStartup();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuTranslationSettingsChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuAppearanceSettingsChanged);
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
    }
}
