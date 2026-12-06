package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuBackupCodec;
import one.ayugram.core.AyuFilterImportResult;
import one.ayugram.core.AyuRegexFilter;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.filters.AyuFilterController;

public class AyuFiltersSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_ENABLE_FILTERS = 1;
    private static final int ID_FILTERS_IN_CHATS = 2;
    private static final int ID_HIDE_FROM_BLOCKED = 3;
    private static final int ID_HIDE_REPLIES_TO_BLOCKED = 4;

    private static final int ID_ADD_FILTER = 10;

    private static final int ID_EXPORT_FILTERS_FILE = 20;
    private static final int ID_IMPORT_FILTERS_FILE = 21;
    private static final int ID_COPY_FILTERS_JSON = 22;
    private static final int ID_PASTE_FILTERS_JSON = 23;

    private static final int ID_FILTER_BASE = 1000;
    private static final int ID_SHADOW_BAN_BASE = 10000;

    @Override
    public boolean onFragmentCreate() {
        AyuFilterController.getInstance(currentAccount).ensureLoaded();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuFiltersUpdated);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuFiltersUpdated);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshList();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuFiltersUpdated) {
            refreshList();
        }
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
        return getString(R.string.AyuFilterSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        final List<AyuRegexFilter> filters = AyuFilterController.getInstance(currentAccount).getAllFilters();
        final List<Long> shadowBanIds = s.getShadowBanIds();

        // Section 1: General
        items.add(UItem.asHeader(getString(R.string.AyuFiltersGeneralHeader)));
        items.add(UItem.asCheck(ID_ENABLE_FILTERS, getString(R.string.AyuEnableFilters))
                .setChecked(s.getFiltersEnabled()));
        items.add(UItem.asCheck(ID_FILTERS_IN_CHATS, getString(R.string.AyuFiltersEnabledInChats))
                .setChecked(s.getFiltersEnabledInChats()));
        items.add(UItem.asCheck(ID_HIDE_FROM_BLOCKED, getString(R.string.AyuHideFromBlocked))
                .setChecked(s.getHideFromBlocked()));
        items.add(UItem.asCheck(ID_HIDE_REPLIES_TO_BLOCKED, getString(R.string.AyuHideRepliesToBlocked))
                .setChecked(s.getHideRepliesToBlocked()));
        items.add(UItem.asShadow(getString(R.string.AyuFiltersGeneralInfo)));

        // Section 2: Regex Rules
        items.add(UItem.asHeader(getString(R.string.AyuRegexRulesHeader)));
        items.add(UItem.asButton(ID_ADD_FILTER, R.drawable.msg_add, getString(R.string.AyuAddRegexFilter)).accent());
        if (filters != null) {
            for (int i = 0; i < filters.size(); i++) {
                final AyuRegexFilter filter = filters.get(i);
                final UItem filterItem = UItem.asButtonCheck(
                        ID_FILTER_BASE + i,
                        filter.getText(),
                        buildFilterSubtitle(filter)
                ).setChecked(filter.getEnabled());
                filterItem.object = filter;
                items.add(filterItem);
            }
        }
        items.add(UItem.asShadow(getString(
                (filters == null || filters.isEmpty()) ? R.string.AyuRegexRulesEmpty : R.string.AyuRegexRulesHint
        )));

        // Section 3: Shadow Ban
        final String shadowHeader = (shadowBanIds == null || shadowBanIds.isEmpty())
                ? getString(R.string.AyuShadowBanHeader)
                : formatString(R.string.AyuShadowBanHeaderCount, shadowBanIds.size());
        items.add(UItem.asHeader(shadowHeader));
        if (shadowBanIds != null) {
            for (int i = 0; i < shadowBanIds.size(); i++) {
                final long peerId = shadowBanIds.get(i);
                final String peerName = resolvePeerName(peerId);
                final String idLabel = formatString(R.string.AyuShadowBanPeerId, peerId);
                final UItem peerItem;
                if (!TextUtils.isEmpty(peerName)) {
                    peerItem = UItem.asButton(ID_SHADOW_BAN_BASE + i, peerName, idLabel);
                } else {
                    peerItem = UItem.asButton(ID_SHADOW_BAN_BASE + i, idLabel, getString(R.string.AyuRemoveShadowBan));
                }
                peerItem.object = peerId;
                items.add(peerItem);
            }
        }
        final String shadowFooter = (shadowBanIds == null || shadowBanIds.isEmpty())
                ? getString(R.string.AyuShadowBanEmpty) + "\n" + getString(R.string.AyuShadowBanInfo)
                : getString(R.string.AyuShadowBanInfo);
        items.add(UItem.asShadow(shadowFooter));

        // Section 4: Filter Backup v2
        items.add(UItem.asHeader(getString(R.string.AyuFilterBackupHeader)));
        items.add(UItem.asButton(ID_EXPORT_FILTERS_FILE, R.drawable.msg_share, getString(R.string.AyuExportFiltersFile)));
        items.add(UItem.asButton(ID_IMPORT_FILTERS_FILE, R.drawable.msg_download, getString(R.string.AyuImportFiltersFile)));
        items.add(UItem.asButton(ID_COPY_FILTERS_JSON, R.drawable.msg_copy, getString(R.string.AyuCopyFiltersJson)));
        items.add(UItem.asButton(ID_PASTE_FILTERS_JSON, R.drawable.msg_edit, getString(R.string.AyuPasteFiltersJson)));
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        switch (item.id) {
            case ID_ENABLE_FILTERS:
                AyuConfig.setFiltersEnabled(!s.getFiltersEnabled());
                AyuFilterController.getInstance(currentAccount).reload();
                refreshList();
                return;
            case ID_FILTERS_IN_CHATS:
                AyuConfig.setFiltersEnabledInChats(!s.getFiltersEnabledInChats());
                AyuFilterController.getInstance(currentAccount).reload();
                refreshList();
                return;
            case ID_HIDE_FROM_BLOCKED:
                AyuConfig.setHideFromBlocked(!s.getHideFromBlocked());
                AyuFilterController.getInstance(currentAccount).reload();
                refreshList();
                return;
            case ID_HIDE_REPLIES_TO_BLOCKED:
                AyuConfig.setHideRepliesToBlocked(!s.getHideRepliesToBlocked());
                AyuFilterController.getInstance(currentAccount).reload();
                refreshList();
                return;
            case ID_ADD_FILTER:
                AyuFilterEditorDialog.showAddOrEditDialog(this, currentAccount, null, null, null, this::refreshList);
                return;
            case ID_EXPORT_FILTERS_FILE:
                launchExportFiltersPicker();
                return;
            case ID_IMPORT_FILTERS_FILE:
                launchImportFiltersPicker();
                return;
            case ID_COPY_FILTERS_JSON:
                copyFiltersJsonToClipboard();
                return;
            case ID_PASTE_FILTERS_JSON:
                pasteAndImportFiltersJson();
                return;
        }

        if (item.object instanceof AyuRegexFilter) {
            final AyuRegexFilter filter = (AyuRegexFilter) item.object;
            final boolean tappedSwitch = LocaleController.isRTL
                    ? x <= dp(76)
                    : x >= view.getMeasuredWidth() - dp(76);
            if (tappedSwitch) {
                quickToggleFilter(filter);
            } else {
                AyuFilterEditorDialog.showAddOrEditDialog(
                        this,
                        currentAccount,
                        filter,
                        filter.getDialogId(),
                        null,
                        this::refreshList
                );
            }
        } else if (item.object instanceof Long) {
            final long peerId = (Long) item.object;
            showRemoveShadowBanConfirmDialog(peerId);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.object instanceof AyuRegexFilter) {
            quickToggleFilter((AyuRegexFilter) item.object);
            return true;
        }
        return false;
    }

    private void quickToggleFilter(AyuRegexFilter filter) {
        final boolean nextEnabled = !filter.getEnabled();
        final AyuRegexFilter updated = new AyuRegexFilter(
                filter.getId(),
                filter.getText(),
                nextEnabled,
                filter.getReversed(),
                filter.getCaseInsensitive(),
                filter.getDialogId()
        );
        AyuFilterController.getInstance(currentAccount).saveFilter(updated);
        refreshList();
        if (getFragmentView() != null) {
            BulletinFactory.of(this)
                    .createSimpleBulletin(
                            R.raw.info,
                            getString(nextEnabled ? R.string.AyuFilterEnabledToast : R.string.AyuFilterDisabledToast)
                    )
                    .show();
        }
    }

    private String buildFilterSubtitle(AyuRegexFilter filter) {
        final StringBuilder sb = new StringBuilder();
        if (filter.getDialogId() == null) {
            sb.append(getString(R.string.AyuFilterScopeGlobal));
        } else {
            sb.append(formatString(R.string.AyuFilterScopeChat, filter.getDialogId()));
        }
        if (filter.getCaseInsensitive()) {
            sb.append(" · ").append(getString(R.string.AyuFilterFlagCI));
        }
        if (filter.getReversed()) {
            sb.append(" · ").append(getString(R.string.AyuFilterFlagRev));
        }
        if (!filter.getEnabled()) {
            sb.append(" · ").append(getString(R.string.AyuFilterFlagDisabled));
        }
        return sb.toString();
    }

    private String resolvePeerName(long peerId) {
        final MessagesController mc = MessagesController.getInstance(currentAccount);
        if (peerId > 0) {
            final TLRPC.User user = mc.getUser(peerId);
            if (user != null) {
                final String name = UserObject.getUserName(user);
                if (!TextUtils.isEmpty(name)) {
                    return name;
                }
            }
        } else if (peerId < 0) {
            final TLRPC.Chat chat = mc.getChat(-peerId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title;
            }
        }
        return null;
    }

    private void showRemoveShadowBanConfirmDialog(long peerId) {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String resolved = resolvePeerName(peerId);
        final String label = !TextUtils.isEmpty(resolved)
                ? resolved
                : formatString(R.string.AyuShadowBanPeerId, peerId);

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuShadowBanRemoveConfirmTitle));
        builder.setMessage(formatString(R.string.AyuShadowBanRemoveConfirmBody, label));
        builder.setPositiveButton(getString(R.string.AyuRemoveShadowBan), (dialog, which) -> {
            if (AyuConfig.getSettings().getShadowBanIds().contains(peerId)) {
                AyuFilterController.getInstance(currentAccount).toggleShadowBan(peerId);
            }
            refreshList();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSimpleBulletin(R.raw.info, getString(R.string.AyuShadowBanRemoved))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
    }

    private void launchExportFiltersPicker() {
        try {
            startActivityForResult(
                    AyuBackupSettingsActivity.createExportDocumentIntent(AyuBackupSettingsActivity.FILTERS_BACKUP_FILENAME),
                    AyuBackupSettingsActivity.REQUEST_EXPORT_FILTERS
            );
        } catch (Throwable t) {
            FileLog.e(t);
            showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t)));
        }
    }

    private void launchImportFiltersPicker() {
        try {
            startActivityForResult(
                    AyuBackupSettingsActivity.createImportDocumentIntent(),
                    AyuBackupSettingsActivity.REQUEST_IMPORT_FILTERS
            );
        } catch (Throwable t) {
            FileLog.e(t);
            showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(t)));
        }
    }

    private void copyFiltersJsonToClipboard() {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final String json = AyuFilterController.getInstance(currentAccount).exportFiltersBackupJson();
                AndroidUtilities.runOnUIThread(() -> {
                    AndroidUtilities.addToClipboard(json);
                    if (getFragmentView() != null) {
                        BulletinFactory.of(this)
                                .createCopyBulletin(getString(R.string.AyuFiltersCopied))
                                .show();
                    }
                });
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void pasteAndImportFiltersJson() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String clipboardText = AyuBackupSettingsActivity.readClipboardText(context);
        if (TextUtils.isEmpty(clipboardText)) {
            showErrorBulletin(getString(R.string.AyuClipboardEmpty));
            return;
        }
        importFiltersJsonAsync(clipboardText);
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Context activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();

        if (requestCode == AyuBackupSettingsActivity.REQUEST_EXPORT_FILTERS) {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    final String json = AyuFilterController.getInstance(currentAccount).exportFiltersBackupJson();
                    AyuBackupSettingsActivity.writeUriUtf8(appContext, uri, json);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (getFragmentView() != null) {
                            BulletinFactory.of(this)
                                    .createSuccessBulletin(getString(R.string.AyuFiltersExported))
                                    .show();
                        }
                    });
                } catch (Throwable t) {
                    FileLog.e(t);
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
                }
            });
        } else if (requestCode == AyuBackupSettingsActivity.REQUEST_IMPORT_FILTERS) {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    final String json = AyuBackupSettingsActivity.readUriBoundedUtf8(appContext, uri);
                    final AyuFilterImportResult result = AyuFilterController.getInstance(currentAccount).importFiltersBackupJson(json);
                    AndroidUtilities.runOnUIThread(() -> handleFilterImportResult(result));
                } catch (AyuBackupSettingsActivity.FileTooLargeException e) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                } catch (Throwable t) {
                    FileLog.e(t);
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(t))));
                }
            });
        }
    }

    private void importFiltersJsonAsync(String json) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                if (json.getBytes(StandardCharsets.UTF_8).length > AyuBackupCodec.MAX_IMPORT_BYTES) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                    return;
                }
                final AyuFilterImportResult result = AyuFilterController.getInstance(currentAccount).importFiltersBackupJson(json);
                AndroidUtilities.runOnUIThread(() -> handleFilterImportResult(result));
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void handleFilterImportResult(AyuFilterImportResult result) {
        if (result != null && result.getAccepted()) {
            final int count = result.getBackup() != null ? result.getBackup().getFilters().size() : 0;
            refreshList();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(formatString(R.string.AyuFiltersImported, count))
                        .show();
            }
        } else {
            final String err = result != null && !TextUtils.isEmpty(result.getError())
                    ? result.getError()
                    : "Invalid format";
            showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, err));
        }
    }

    private void showErrorBulletin(String message) {
        if (getFragmentView() != null) {
            BulletinFactory.of(this).createErrorBulletin(message).show();
        }
    }

    private static String safeErrorMessage(Throwable t) {
        final String msg = t != null ? t.getMessage() : null;
        return !TextUtils.isEmpty(msg) ? msg : "Unknown error";
    }
}
