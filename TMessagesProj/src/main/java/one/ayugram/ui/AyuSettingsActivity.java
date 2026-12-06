package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.formatString;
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
import java.util.List;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuRegexFilter;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.filters.AyuFilterController;
import one.ayugram.ghost.AyuGhostController;
import one.ayugram.polish.AyuStreamerController;

public class AyuSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_GHOST_MODE = 1;
    private static final int ID_SPY_SETTINGS = 2;
    private static final int ID_FILTERS = 3;
    private static final int ID_TRANSLATOR = 4;
    private static final int ID_URL_HYGIENE = 5;
    private static final int ID_BACKUP = 6;
    private static final int ID_SHOW_GHOST_IN_MENU = 7;
    private static final int ID_APPEARANCE = 8;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuGhostModeChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuFiltersUpdated);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuTranslationSettingsChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuAppearanceSettingsChanged);
        AyuFilterController.getInstance(currentAccount).ensureLoadedAsync();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuGhostModeChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuFiltersUpdated);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuTranslationSettingsChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuAppearanceSettingsChanged);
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
        if (id == NotificationCenter.ayuGhostModeChanged
                || id == NotificationCenter.ayuFiltersUpdated
                || id == NotificationCenter.ayuTranslationSettingsChanged
                || id == NotificationCenter.ayuStreamerModeChanged
                || id == NotificationCenter.ayuAppearanceSettingsChanged) {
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
        if (parentLayout != null && parentLayout.isRightLayout()) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_close);
        }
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

        final String filtersSubtitle;
        if (settings.getFiltersEnabled()) {
            final List<AyuRegexFilter> allFilters = AyuFilterController.getInstance(currentAccount).getAllFilters();
            final int ruleCount = allFilters != null ? allFilters.size() : 0;
            filtersSubtitle = ruleCount == 1
                    ? getString(R.string.AyuFiltersSummaryOnOne)
                    : formatString(R.string.AyuFiltersSummaryOn, ruleCount);
        } else {
            filtersSubtitle = getString(R.string.AyuFiltersSummaryOff);
        }

        final String translatorSubtitle = AyuTranslatorSettingsActivity.formatProviderName(settings.getTranslationProvider());
        final String urlHygieneSubtitle = formatUrlHygieneSubtitle(settings);
        final String appearanceSubtitle = AyuStreamerController.isStreamerModeActive()
                ? getString(R.string.AyuAppearanceSummaryStreamerOn)
                : getString(R.string.AyuAppearanceSummary);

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
        items.add(SettingsActivity.SettingCell.Factory.of(
                ID_FILTERS,
                IconBackgroundColors.ORANGE.top,
                IconBackgroundColors.ORANGE.bottom,
                R.drawable.msg_block,
                getString(R.string.AyuFilterSettings),
                filtersSubtitle
        ));
        items.add(SettingsActivity.SettingCell.Factory.of(
                ID_TRANSLATOR,
                IconBackgroundColors.BLUE.top,
                IconBackgroundColors.BLUE.bottom,
                R.drawable.msg_translate,
                getString(R.string.AyuTranslatorSettings),
                translatorSubtitle
        ));
        items.add(SettingsActivity.SettingCell.Factory.of(
                ID_URL_HYGIENE,
                IconBackgroundColors.GREEN.top,
                IconBackgroundColors.GREEN.bottom,
                R.drawable.msg_link2,
                getString(R.string.AyuUrlHygiene),
                urlHygieneSubtitle
        ));
        items.add(SettingsActivity.SettingCell.Factory.of(
                ID_APPEARANCE,
                IconBackgroundColors.BLUE_DEEP.top,
                IconBackgroundColors.BLUE_DEEP.bottom,
                R.drawable.msg_theme,
                getString(R.string.AyuAppearanceSettings),
                appearanceSubtitle
        ));
        items.add(UItem.asShadow(null));

        items.add(SettingsActivity.SettingCell.Factory.of(
                ID_BACKUP,
                IconBackgroundColors.CYAN.top,
                IconBackgroundColors.CYAN.bottom,
                R.drawable.msg_saved,
                getString(R.string.AyuBackupSettings),
                getString(R.string.AyuBackupSummary)
        ));
        items.add(UItem.asShadow(null));

        items.add(UItem.asCheck(ID_SHOW_GHOST_IN_MENU, getString(R.string.AyuShowGhostToggleInMenu))
                .setChecked(settings.getShowGhostToggleInDrawer()));
        items.add(UItem.asShadow(getString(R.string.AyuSettingsFooter)));
    }

    private static String formatUrlHygieneSubtitle(AyuSettingsModel settings) {
        final ArrayList<String> parts = new ArrayList<>(3);
        if (settings.getStripUrlTrackingParams()) {
            parts.add(getString(R.string.AyuUrlHygieneSummaryStrip));
        }
        if (settings.getImproveLinkPreviews()) {
            parts.add(getString(R.string.AyuUrlHygieneSummaryPreviews));
        }
        if (settings.getDisableOpenLinkWarning()) {
            parts.add(getString(R.string.AyuUrlHygieneSummaryNoWarning));
        }
        if (parts.isEmpty()) {
            return getString(R.string.AyuUrlHygieneSummaryOff);
        }
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                sb.append(" · ");
            }
            sb.append(parts.get(i));
        }
        return sb.toString();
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
            case ID_FILTERS:
                presentFragment(new AyuFiltersSettingsActivity());
                break;
            case ID_TRANSLATOR:
                presentFragment(new AyuTranslatorSettingsActivity());
                break;
            case ID_URL_HYGIENE:
                presentFragment(new AyuUrlHygieneSettingsActivity());
                break;
            case ID_APPEARANCE:
                presentFragment(new AyuAppearanceSettingsActivity());
                break;
            case ID_BACKUP:
                presentFragment(new AyuBackupSettingsActivity());
                break;
            case ID_SHOW_GHOST_IN_MENU: {
                final boolean next = !AyuConfig.getSettings().getShowGhostToggleInDrawer();
                AyuConfig.setShowGhostToggleInDrawer(next);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuGhostModeChanged, currentAccount);
                break;
            }
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
