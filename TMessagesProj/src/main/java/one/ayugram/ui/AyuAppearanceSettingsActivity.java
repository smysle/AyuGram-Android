package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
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
import java.util.List;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuPolishPolicy;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.polish.AyuAppIconBridge;
import one.ayugram.polish.AyuStreamerController;

public class AyuAppearanceSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_STREAMER_MODE = 1;
    private static final int ID_SHOW_STREAMER_IN_MENU = 2;

    private static final int ID_APP_ICON = 10;

    private static final int ID_DISABLE_ADS = 20;
    private static final int ID_DISABLE_STORIES = 21;
    private static final int ID_SHOW_PEER_ID = 22;
    private static final int ID_SHOW_MESSAGE_SECONDS = 23;
    private static final int ID_SHOW_FORWARDED_ORIGINAL_DATE = 24;
    private static final int ID_DISABLE_GREETING_STICKER = 25;
    private static final int ID_FILTER_ZALGO = 26;

    private static final int ID_HIDE_NOTIFICATION_COUNTERS = 30;
    private static final int ID_HIDE_NOTIFICATION_BADGE = 31;
    private static final int ID_BLOCK_DANGEROUS_AUTO_DOWNLOAD = 32;

    public AyuAppearanceSettingsActivity() {
        super();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuAppearanceSettingsChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuAppearanceSettingsChanged);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshList();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuStreamerModeChanged
                || id == NotificationCenter.ayuAppearanceSettingsChanged) {
            refreshList();
        }
    }

    private void refreshList() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void notifyAppearanceSettingsChanged(boolean refreshMessageHistory) {
        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuAppearanceSettingsChanged);
            if (refreshMessageHistory) {
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
            }
            refreshList();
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
        return getString(R.string.AyuAppearanceSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel s = AyuConfig.getSettings();

        // Section 1: Streamer Mode
        items.add(UItem.asHeader(getString(R.string.AyuStreamerModeHeader)));
        items.add(UItem.asCheck(ID_STREAMER_MODE, getString(R.string.AyuStreamerMode))
                .setChecked(AyuStreamerController.isStreamerModeActive()));
        items.add(UItem.asCheck(ID_SHOW_STREAMER_IN_MENU, getString(R.string.AyuShowStreamerToggleInMenu))
                .setChecked(s.getShowStreamerToggleInDrawer()));
        items.add(UItem.asShadow(getString(R.string.AyuStreamerModeInfo)));

        // Section 2: App Icon
        items.add(UItem.asHeader(getString(R.string.AyuAppIconHeader)));
        items.add(UItem.asButton(
                ID_APP_ICON,
                getString(R.string.AyuAppIcon),
                formatAppIconLabel(AyuAppIconBridge.getCurrentAppIconKey())
        ));
        items.add(UItem.asShadow(getString(R.string.AyuAppIconInfo)));

        // Section 3: Chat & Feed
        items.add(UItem.asHeader(getString(R.string.AyuChatAndFeedHeader)));
        items.add(UItem.asCheck(ID_DISABLE_ADS, getString(R.string.AyuDisableAds))
                .setChecked(s.getDisableAds()));
        items.add(UItem.asCheck(ID_DISABLE_STORIES, getString(R.string.AyuDisableStories))
                .setChecked(s.getDisableStories()));
        items.add(UItem.asButton(
                ID_SHOW_PEER_ID,
                getString(R.string.AyuPeerIdDisplay),
                formatPeerIdMode(s.getShowPeerId())
        ));
        items.add(UItem.asCheck(ID_SHOW_MESSAGE_SECONDS, getString(R.string.AyuShowMessageSeconds))
                .setChecked(s.getShowMessageSeconds()));
        items.add(UItem.asCheck(ID_SHOW_FORWARDED_ORIGINAL_DATE, getString(R.string.AyuShowForwardedOriginalDate))
                .setChecked(s.getShowForwardedOriginalDate()));
        items.add(UItem.asCheck(ID_DISABLE_GREETING_STICKER, getString(R.string.AyuDisableGreetingSticker))
                .setChecked(s.getDisableGreetingSticker()));
        items.add(UItem.asCheck(ID_FILTER_ZALGO, getString(R.string.AyuFilterZalgo))
                .setChecked(s.getFilterZalgo()));
        items.add(UItem.asShadow(getString(R.string.AyuChatAndFeedInfo)));

        // Section 4: Notifications & Downloads
        items.add(UItem.asHeader(getString(R.string.AyuNotificationsAndDownloadsHeader)));
        items.add(UItem.asCheck(ID_HIDE_NOTIFICATION_COUNTERS, getString(R.string.AyuHideNotificationCounters))
                .setChecked(s.getHideNotificationCounters()));
        items.add(UItem.asCheck(ID_HIDE_NOTIFICATION_BADGE, getString(R.string.AyuHideNotificationBadge))
                .setChecked(s.getHideNotificationBadge()));
        items.add(UItem.asCheck(ID_BLOCK_DANGEROUS_AUTO_DOWNLOAD, getString(R.string.AyuBlockDangerousAutoDownload))
                .setChecked(s.getBlockDangerousAutoDownload()));
        items.add(UItem.asShadow(getString(R.string.AyuNotificationsAndDownloadsInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        switch (item.id) {
            case ID_STREAMER_MODE:
                AyuStreamerController.setStreamerMode(!AyuStreamerController.isStreamerModeActive());
                refreshList();
                break;
            case ID_SHOW_STREAMER_IN_MENU:
                AyuConfig.setShowStreamerToggleInDrawer(!s.getShowStreamerToggleInDrawer());
                AndroidUtilities.runOnUIThread(() -> {
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuStreamerModeChanged);
                    refreshList();
                });
                break;
            case ID_APP_ICON:
                showAppIconSelectorDialog();
                break;
            case ID_DISABLE_ADS:
                AyuConfig.setDisableAds(!s.getDisableAds());
                notifyAppearanceSettingsChanged(false);
                break;
            case ID_DISABLE_STORIES:
                AyuConfig.setDisableStories(!s.getDisableStories());
                notifyAppearanceSettingsChanged(false);
                break;
            case ID_SHOW_PEER_ID:
                showPeerIdSelectorDialog();
                break;
            case ID_SHOW_MESSAGE_SECONDS:
                AyuConfig.setShowMessageSeconds(!s.getShowMessageSeconds());
                notifyAppearanceSettingsChanged(true);
                break;
            case ID_SHOW_FORWARDED_ORIGINAL_DATE:
                AyuConfig.setShowForwardedOriginalDate(!s.getShowForwardedOriginalDate());
                notifyAppearanceSettingsChanged(true);
                break;
            case ID_DISABLE_GREETING_STICKER:
                AyuConfig.setDisableGreetingSticker(!s.getDisableGreetingSticker());
                notifyAppearanceSettingsChanged(false);
                break;
            case ID_FILTER_ZALGO:
                AyuConfig.setFilterZalgo(!s.getFilterZalgo());
                notifyAppearanceSettingsChanged(true);
                break;
            case ID_HIDE_NOTIFICATION_COUNTERS:
                AyuConfig.setHideNotificationCounters(!s.getHideNotificationCounters());
                notifyAppearanceSettingsChanged(false);
                break;
            case ID_HIDE_NOTIFICATION_BADGE:
                AyuConfig.setHideNotificationBadge(!s.getHideNotificationBadge());
                refreshBadgesAndNotifications();
                notifyAppearanceSettingsChanged(false);
                break;
            case ID_BLOCK_DANGEROUS_AUTO_DOWNLOAD:
                AyuConfig.setBlockDangerousAutoDownload(!s.getBlockDangerousAutoDownload());
                notifyAppearanceSettingsChanged(false);
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void refreshBadgesAndNotifications() {
        boolean refreshedCurrent = false;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                final NotificationsController controller = NotificationsController.getInstance(a);
                controller.updateBadge();
                controller.showNotifications();
                if (a == currentAccount) {
                    refreshedCurrent = true;
                }
            }
        }
        if (!refreshedCurrent) {
            final NotificationsController controller = NotificationsController.getInstance(currentAccount);
            controller.updateBadge();
            controller.showNotifications();
        }
    }

    private void showAppIconSelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final List<String> iconKeys = AyuPolishPolicy.ANDROID_APP_ICON_KEYS;
        final CharSequence[] labels = new CharSequence[iconKeys.size()];
        for (int i = 0; i < iconKeys.size(); i++) {
            labels[i] = formatAppIconLabel(iconKeys.get(i));
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuAppIcon));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < iconKeys.size()) {
                AyuAppIconBridge.applyAppIcon(iconKeys.get(which), true);
                refreshList();
                if (getFragmentView() != null) {
                    BulletinFactory.of(this)
                            .createSuccessBulletin(getString(R.string.AyuAppIconChanged))
                            .show();
                }
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showPeerIdSelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final int[] modes = new int[]{
                AyuPolishPolicy.PEER_ID_HIDDEN,
                AyuPolishPolicy.PEER_ID_TELEGRAM_API,
                AyuPolishPolicy.PEER_ID_BOT_API
        };
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuPeerIdHidden),
                getString(R.string.AyuPeerIdTelegramApi),
                getString(R.string.AyuPeerIdBotApi)
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuPeerIdDisplay));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < modes.length) {
                AyuConfig.setShowPeerId(modes[which]);
                notifyAppearanceSettingsChanged(false);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    @NonNull
    public static String formatAppIconLabel(@Nullable String key) {
        if ("vintage".equals(key)) {
            return getString(R.string.AyuAppIconVintage);
        } else if ("aqua".equals(key)) {
            return getString(R.string.AyuAppIconAqua);
        } else if ("premium".equals(key)) {
            return getString(R.string.AyuAppIconPremium);
        } else if ("turbo".equals(key)) {
            return getString(R.string.AyuAppIconTurbo);
        } else if ("nox".equals(key)) {
            return getString(R.string.AyuAppIconNox);
        }
        return getString(R.string.AyuAppIconDefault);
    }

    @NonNull
    public static String formatPeerIdMode(int mode) {
        if (mode == AyuPolishPolicy.PEER_ID_TELEGRAM_API) {
            return getString(R.string.AyuPeerIdTelegramApi);
        } else if (mode == AyuPolishPolicy.PEER_ID_BOT_API) {
            return getString(R.string.AyuPeerIdBotApi);
        }
        return getString(R.string.AyuPeerIdHidden);
    }
}
