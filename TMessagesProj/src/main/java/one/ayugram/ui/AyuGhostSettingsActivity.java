package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuGhostAccountSettings;
import one.ayugram.core.SendWithoutSoundOption;
import one.ayugram.ghost.AyuGhostController;

public class AyuGhostSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_MASTER_GHOST = 1;
    private static final int ID_USE_GLOBAL = 2;

    private static final int ID_FLAG_READ_MESSAGES = 10;
    private static final int ID_FLAG_READ_STORIES = 11;
    private static final int ID_FLAG_ONLINE_PACKETS = 12;
    private static final int ID_FLAG_UPLOAD_PROGRESS = 13;
    private static final int ID_FLAG_OFFLINE_AFTER_ONLINE = 14;

    private static final int ID_MARK_READ_AFTER_ACTION = 20;
    private static final int ID_USE_SCHEDULED = 21;
    private static final int ID_SEND_WITHOUT_SOUND = 22;
    private static final int ID_SUGGEST_BEFORE_STORY = 23;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuGhostModeChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuGhostModeChanged);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuGhostModeChanged) {
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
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
        return getString(R.string.AyuGhostMode);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuGhostController ghost = AyuGhostController.getInstance(currentAccount);
        final AyuGhostAccountSettings s = ghost.getAccountSettings();
        final boolean useGlobal = AyuConfig.getSettings().getUseGlobalGhostMode();

        items.add(UItem.asRippleCheck(ID_MASTER_GHOST, getString(R.string.AyuGhostMode))
                .setChecked(ghost.isUiMasterSwitchChecked()));
        items.add(UItem.asShadow(null));

        items.add(UItem.asCheck(ID_USE_GLOBAL, getString(R.string.AyuUseGlobalGhostMode))
                .setChecked(useGlobal));
        items.add(UItem.asShadow(getString(R.string.AyuUseGlobalGhostModeInfo)));

        items.add(UItem.asHeader(getString(R.string.AyuGhostFlagsHeader)));
        items.add(UItem.asSwitchNoIcon(ID_FLAG_READ_MESSAGES, getString(R.string.AyuSendReadMessages))
                .setChecked(s.getSendReadMessages())
                .setLocked(s.getSendReadMessagesLocked()));
        items.add(UItem.asSwitchNoIcon(ID_FLAG_READ_STORIES, getString(R.string.AyuSendReadStories))
                .setChecked(s.getSendReadStories())
                .setLocked(s.getSendReadStoriesLocked()));
        items.add(UItem.asSwitchNoIcon(ID_FLAG_ONLINE_PACKETS, getString(R.string.AyuSendOnlinePackets))
                .setChecked(s.getSendOnlinePackets())
                .setLocked(s.getSendOnlinePacketsLocked()));
        items.add(UItem.asSwitchNoIcon(ID_FLAG_UPLOAD_PROGRESS, getString(R.string.AyuSendUploadProgress))
                .setChecked(s.getSendUploadProgress())
                .setLocked(s.getSendUploadProgressLocked()));
        items.add(UItem.asSwitchNoIcon(ID_FLAG_OFFLINE_AFTER_ONLINE, getString(R.string.AyuSendOfflineAfterOnline))
                .setChecked(s.getSendOfflinePacketAfterOnline())
                .setLocked(s.getSendOfflinePacketAfterOnlineLocked()));
        items.add(UItem.asShadow(getString(R.string.AyuGhostFlagsLockHint)));

        items.add(UItem.asHeader(getString(R.string.AyuGhostBehaviorHeader)));
        items.add(UItem.asCheck(ID_MARK_READ_AFTER_ACTION, getString(R.string.AyuMarkReadAfterAction))
                .setChecked(s.getMarkReadAfterAction()));
        items.add(UItem.asCheck(ID_USE_SCHEDULED, getString(R.string.AyuUseScheduledMessages))
                .setChecked(s.getUseScheduledMessages()));
        items.add(UItem.asButton(ID_SEND_WITHOUT_SOUND, getString(R.string.AyuSendWithoutSound), formatSendWithoutSound(s.getSendWithoutSound())));
        items.add(UItem.asCheck(ID_SUGGEST_BEFORE_STORY, getString(R.string.AyuSuggestGhostBeforeStory))
                .setChecked(s.getSuggestGhostModeBeforeViewingStory()));
        items.add(UItem.asShadow(getString(R.string.AyuGhostBehaviorInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuGhostController ghost = AyuGhostController.getInstance(currentAccount);
        final AyuGhostAccountSettings s = ghost.getAccountSettings();

        switch (item.id) {
            case ID_MASTER_GHOST: {
                final boolean prevChecked = ghost.isUiMasterSwitchChecked();
                ghost.toggleGhostMode();
                final boolean nextChecked = ghost.isUiMasterSwitchChecked();
                if (view instanceof TextCheckCell && nextChecked != prevChecked) {
                    final TextCheckCell checkCell = (TextCheckCell) view;
                    checkCell.setChecked(nextChecked);
                    checkCell.setBackgroundColorAnimated(
                            nextChecked,
                            Theme.getColor(
                                    nextChecked ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked,
                                    getResourceProvider()
                            )
                    );
                }
                break;
            }
            case ID_USE_GLOBAL:
                AyuConfig.setUseGlobalGhostMode(!AyuConfig.getSettings().getUseGlobalGhostMode());
                ghost.reconcileOfflineSchedule();
                break;
            case ID_FLAG_READ_MESSAGES:
                ghost.updateAccountSettings(s.withSendReadMessages(!s.getSendReadMessages()));
                break;
            case ID_FLAG_READ_STORIES:
                ghost.updateAccountSettings(s.withSendReadStories(!s.getSendReadStories()));
                break;
            case ID_FLAG_ONLINE_PACKETS:
                ghost.updateAccountSettings(s.withSendOnlinePackets(!s.getSendOnlinePackets()));
                break;
            case ID_FLAG_UPLOAD_PROGRESS:
                ghost.updateAccountSettings(s.withSendUploadProgress(!s.getSendUploadProgress()));
                break;
            case ID_FLAG_OFFLINE_AFTER_ONLINE:
                ghost.updateAccountSettings(s.withSendOfflinePacketAfterOnline(!s.getSendOfflinePacketAfterOnline()));
                break;
            case ID_MARK_READ_AFTER_ACTION:
                ghost.updateAccountSettings(s.withMarkReadAfterAction(!s.getMarkReadAfterAction()));
                break;
            case ID_USE_SCHEDULED:
                ghost.updateAccountSettings(s.withUseScheduledMessages(!s.getUseScheduledMessages()));
                break;
            case ID_SEND_WITHOUT_SOUND:
                showSendWithoutSoundDialog(s.getSendWithoutSound());
                break;
            case ID_SUGGEST_BEFORE_STORY:
                ghost.updateAccountSettings(s.withSuggestGhostModeBeforeViewingStory(!s.getSuggestGhostModeBeforeViewingStory()));
                break;
            default:
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final AyuGhostController ghost = AyuGhostController.getInstance(currentAccount);
        final AyuGhostAccountSettings s = ghost.getAccountSettings();
        final boolean newLocked;

        switch (item.id) {
            case ID_FLAG_READ_MESSAGES:
                newLocked = !s.getSendReadMessagesLocked();
                ghost.updateAccountSettings(s.withSendReadMessagesLocked(newLocked));
                break;
            case ID_FLAG_READ_STORIES:
                newLocked = !s.getSendReadStoriesLocked();
                ghost.updateAccountSettings(s.withSendReadStoriesLocked(newLocked));
                break;
            case ID_FLAG_ONLINE_PACKETS:
                newLocked = !s.getSendOnlinePacketsLocked();
                ghost.updateAccountSettings(s.withSendOnlinePacketsLocked(newLocked));
                break;
            case ID_FLAG_UPLOAD_PROGRESS:
                newLocked = !s.getSendUploadProgressLocked();
                ghost.updateAccountSettings(s.withSendUploadProgressLocked(newLocked));
                break;
            case ID_FLAG_OFFLINE_AFTER_ONLINE:
                newLocked = !s.getSendOfflinePacketAfterOnlineLocked();
                ghost.updateAccountSettings(s.withSendOfflinePacketAfterOnlineLocked(newLocked));
                break;
            default:
                return false;
        }

        if (!isFinishing() && !isFinished && getFragmentView() != null) {
            BulletinFactory.of(this)
                    .createSimpleBulletin(
                            newLocked ? R.raw.passcode_lock : R.raw.unlock_icon,
                            getString(newLocked ? R.string.AyuGhostFlagLockedToast : R.string.AyuGhostFlagUnlockedToast)
                    )
                    .show();
        }
        return true;
    }

    private void showSendWithoutSoundDialog(int currentValue) {
        final CharSequence[] options = new CharSequence[]{
                getString(R.string.AyuSendWithoutSoundNever),
                getString(R.string.AyuSendWithoutSoundInGhost),
                getString(R.string.AyuSendWithoutSoundAlways)
        };
        final int selectedIndex;
        if (currentValue == SendWithoutSoundOption.IN_GHOST_MODE.getWireValue()) {
            selectedIndex = 1;
        } else if (currentValue == SendWithoutSoundOption.ALWAYS.getWireValue()) {
            selectedIndex = 2;
        } else {
            selectedIndex = 0;
        }

        AyuUiDialogs.showSingleChoiceDialog(
                this,
                getString(R.string.AyuSendWithoutSound),
                options,
                selectedIndex,
                which -> {
                    final int wireValue;
                    if (which == 1) {
                        wireValue = SendWithoutSoundOption.IN_GHOST_MODE.getWireValue();
                    } else if (which == 2) {
                        wireValue = SendWithoutSoundOption.ALWAYS.getWireValue();
                    } else {
                        wireValue = SendWithoutSoundOption.NEVER.getWireValue();
                    }
                    final AyuGhostController ghost = AyuGhostController.getInstance(currentAccount);
                    ghost.updateAccountSettings(ghost.getAccountSettings().withSendWithoutSound(wireValue));
                }
        );
    }

    private String formatSendWithoutSound(int value) {
        if (value == SendWithoutSoundOption.IN_GHOST_MODE.getWireValue()) {
            return getString(R.string.AyuSendWithoutSoundInGhost);
        } else if (value == SendWithoutSoundOption.ALWAYS.getWireValue()) {
            return getString(R.string.AyuSendWithoutSoundAlways);
        }
        return getString(R.string.AyuSendWithoutSoundNever);
    }
}
