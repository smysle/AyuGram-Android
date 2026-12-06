package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import one.ayugram.AyuConfig;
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

    private static final int ID_FILTER_ITEM = 1000;
    private static final int ID_SHADOW_BAN_ITEM = 10000;

    @Override
    public boolean onFragmentCreate() {
        AyuFilterController.getInstance(currentAccount).ensureLoadedAsync();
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

        items.add(UItem.asHeader(getString(R.string.AyuRegexRulesHeader)));
        items.add(UItem.asButton(ID_ADD_FILTER, R.drawable.msg_add, getString(R.string.AyuAddRegexFilter)).accent());
        if (filters != null) {
            for (int i = 0; i < filters.size(); i++) {
                final AyuRegexFilter filter = filters.get(i);
                final UItem filterItem = UItem.asButtonCheck(
                        ID_FILTER_ITEM,
                        filter.getText(),
                        buildFilterSubtitle(filter)
                ).setChecked(filter.getEnabled());
                filterItem.object = filter.getId();
                items.add(filterItem);
            }
        }
        items.add(UItem.asShadow(getString(
                (filters == null || filters.isEmpty()) ? R.string.AyuRegexRulesEmpty : R.string.AyuRegexRulesHint
        )));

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
                    peerItem = UItem.asButton(ID_SHADOW_BAN_ITEM, peerName, idLabel);
                } else {
                    peerItem = UItem.asButton(ID_SHADOW_BAN_ITEM, idLabel, getString(R.string.AyuRemoveShadowBan));
                }
                peerItem.object = peerId;
                items.add(peerItem);
            }
        }
        final String shadowFooter = (shadowBanIds == null || shadowBanIds.isEmpty())
                ? getString(R.string.AyuShadowBanEmpty) + "\n" + getString(R.string.AyuShadowBanInfo)
                : getString(R.string.AyuShadowBanInfo);
        items.add(UItem.asShadow(shadowFooter));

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
                AyuFilterController.getInstance(currentAccount).notifySettingsChanged();
                return;
            case ID_FILTERS_IN_CHATS:
                AyuConfig.setFiltersEnabledInChats(!s.getFiltersEnabledInChats());
                AyuFilterController.getInstance(currentAccount).notifySettingsChanged();
                return;
            case ID_HIDE_FROM_BLOCKED:
                AyuConfig.setHideFromBlocked(!s.getHideFromBlocked());
                AyuFilterController.getInstance(currentAccount).notifySettingsChanged();
                return;
            case ID_HIDE_REPLIES_TO_BLOCKED:
                AyuConfig.setHideRepliesToBlocked(!s.getHideRepliesToBlocked());
                AyuFilterController.getInstance(currentAccount).notifySettingsChanged();
                return;
            case ID_ADD_FILTER:
                AyuFilterEditorDialog.showAddOrEditDialog(this, currentAccount, null, null, null, null);
                return;
            case ID_EXPORT_FILTERS_FILE:
                AyuBackupUiHelper.launchExportFiltersPicker(this);
                return;
            case ID_IMPORT_FILTERS_FILE:
                AyuBackupUiHelper.launchImportFiltersPicker(this);
                return;
            case ID_COPY_FILTERS_JSON:
                AyuBackupUiHelper.copyFiltersJsonToClipboard(this, currentAccount);
                return;
            case ID_PASTE_FILTERS_JSON:
                AyuBackupUiHelper.pasteAndImportFiltersJson(this, currentAccount, null);
                return;
            case ID_FILTER_ITEM:
                if (item.object instanceof String) {
                    final AyuRegexFilter filter = findFilterById((String) item.object);
                    if (filter == null) {
                        return;
                    }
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
                                null
                        );
                    }
                }
                return;
            case ID_SHADOW_BAN_ITEM:
                if (item.object instanceof Long) {
                    showRemoveShadowBanConfirmDialog((Long) item.object);
                }
                return;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_FILTER_ITEM && item.object instanceof String) {
            final AyuRegexFilter filter = findFilterById((String) item.object);
            if (filter != null) {
                quickToggleFilter(filter);
                return true;
            }
        }
        return false;
    }

    @Nullable
    private AyuRegexFilter findFilterById(@NonNull String filterId) {
        final List<AyuRegexFilter> filters = AyuFilterController.getInstance(currentAccount).getAllFilters();
        for (int i = 0, n = filters.size(); i < n; i++) {
            final AyuRegexFilter filter = filters.get(i);
            if (filterId.equals(filter.getId())) {
                return filter;
            }
        }
        return null;
    }

    private void quickToggleFilter(@NonNull AyuRegexFilter filter) {
        final boolean nextEnabled = !filter.getEnabled();
        final AyuRegexFilter updated = new AyuRegexFilter(
                filter.getId(),
                filter.getText(),
                nextEnabled,
                filter.getReversed(),
                filter.getCaseInsensitive(),
                filter.getDialogId()
        );
        final WeakReference<AyuFiltersSettingsActivity> ref = new WeakReference<>(this);
        AyuFilterController.getInstance(currentAccount).saveFilterAsync(updated, () -> {
            final AyuFiltersSettingsActivity act = ref.get();
            if (act != null && !act.isFinishing() && !act.isFinished && act.getFragmentView() != null) {
                BulletinFactory.of(act)
                        .createSimpleBulletin(
                                R.raw.info,
                                getString(nextEnabled ? R.string.AyuFilterEnabledToast : R.string.AyuFilterDisabledToast)
                        )
                        .show();
            }
        });
    }

    private String buildFilterSubtitle(@NonNull AyuRegexFilter filter) {
        final StringBuilder sb = new StringBuilder();
        if (filter.getDialogId() == null) {
            sb.append(getString(R.string.AyuFilterScopeGlobal));
        } else {
            final long dialogId = filter.getDialogId();
            final String peerName = resolvePeerName(dialogId);
            if (!TextUtils.isEmpty(peerName)) {
                sb.append(peerName);
            } else {
                sb.append(formatString(R.string.AyuFilterScopeChat, dialogId));
            }
        }
        if (filter.getCaseInsensitive()) {
            sb.append(" · ").append(getString(R.string.AyuFilterFlagCI));
        }
        if (filter.getReversed()) {
            sb.append(" · ").append(getString(R.string.AyuFilterFlagRev));
        }
        return sb.toString();
    }

    @Nullable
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
        if (context == null || isFinishing() || isFinished) {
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
            if (AyuConfig.getSettings().getShadowBanIdSet().contains(peerId)) {
                AyuFilterController.getInstance(currentAccount).toggleShadowBan(peerId);
            }
            if (!isFinishing() && !isFinished && getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSimpleBulletin(R.raw.info, getString(R.string.AyuShadowBanRemoved))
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
        AyuBackupUiHelper.handleFiltersActivityResult(this, currentAccount, requestCode, resultCode, data, null);
    }
}
