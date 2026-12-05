package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.SettingsActivity;

import java.util.ArrayList;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.ghost.AyuGhostController;

public class AyuSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_GHOST_MODE = 1;
    private static final int ID_SPY_SETTINGS = 2;
    private static final int ID_SHOW_GHOST_IN_MENU = 3;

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
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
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
        return getString(R.string.AyuPreferences);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel settings = AyuConfig.getSettings();
        final AyuGhostController ghost = AyuGhostController.getInstance(currentAccount);

        final String ghostState = getString(ghost.isGhostModeActive() ? R.string.AyuGhostStatusOn : R.string.AyuGhostStatusOff);
        final String ghostScope = getString(settings.getUseGlobalGhostMode() ? R.string.AyuGhostStatusGlobal : R.string.AyuGhostStatusPerAccount);
        final String ghostSubtitle = ghostState + " · " + ghostScope;

        final String spySubtitle;
        if (settings.getSaveDeletedMessages() && settings.getSaveMessagesHistory()) {
            spySubtitle = getString(R.string.AyuSpySummaryActive);
        } else if (settings.getSaveDeletedMessages()) {
            spySubtitle = getString(R.string.AyuSpySummaryDeletedOnly);
        } else if (settings.getSaveMessagesHistory()) {
            spySubtitle = getString(R.string.AyuSpySummaryEditsOnly);
        } else {
            spySubtitle = getString(R.string.AyuSpySummaryOff);
        }

        items.add(SettingsActivity.SettingCell.Factory.of(
            ID_GHOST_MODE,
            IconBackgroundColors.PURPLE.top,
            IconBackgroundColors.PURPLE.bottom,
            R.drawable.msg_stories_stealth,
            getString(R.string.AyuGhostMode),
            ghostSubtitle
        ));
        items.add(SettingsActivity.SettingCell.Factory.of(
            ID_SPY_SETTINGS,
            IconBackgroundColors.RED.top,
            IconBackgroundColors.RED.bottom,
            R.drawable.msg_delete_auto,
            getString(R.string.AyuSpySettings),
            spySubtitle
        ));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.AyuQuickUiSection)));
        items.add(UItem.asCheck(ID_SHOW_GHOST_IN_MENU, getString(R.string.AyuShowGhostToggleInMenu))
            .setChecked(settings.getShowGhostToggleInDrawer()));
        items.add(UItem.asShadow(getString(R.string.AyuSettingsFooter)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_GHOST_MODE:
                presentFragment(new AyuGhostSettingsActivity());
                break;
            case ID_SPY_SETTINGS:
                presentFragment(new AyuSpySettingsActivity());
                break;
            case ID_SHOW_GHOST_IN_MENU: {
                final boolean next = !AyuConfig.getSettings().getShowGhostToggleInDrawer();
                AyuConfig.setShowGhostToggleInDrawer(next);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuGhostModeChanged, currentAccount);
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
                break;
            }
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
