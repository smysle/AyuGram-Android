package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Dialog;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EmptyTextProgressView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import one.ayugram.data.AyuMessageRecord;
import one.ayugram.data.AyuMessagesController;

public class AyuDeletedMessagesActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_OTHER = 2;
    private static final int MENU_CLEAR = 3;
    private static final int PAGE_SIZE = 100;

    private final long dialogId;
    private final long topicId;
    private final List<DeletedItem> items = new ArrayList<>();

    private RecyclerListView listView;
    private EmptyTextProgressView emptyView;
    private DeletedAdapter adapter;

    private @Nullable String cachedDialogTitle;
    private @Nullable String searchQuery;
    private boolean loading;
    private boolean endReached;
    private boolean destroyed;
    private int loadGeneration;

    private final Runnable pendingSearchRunnable = () -> {
        if (isActive()) {
            loadMessages(true);
        }
    };

    public AyuDeletedMessagesActivity(long dialogId, long topicId) {
        super();
        this.dialogId = dialogId;
        this.topicId = topicId;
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
    public void onInsets(int left, int top, int right, int bottom) {
        if (emptyView != null) {
            emptyView.setPadding(left, top + ActionBar.getCurrentActionBarHeight(), right, bottom);
        }
    }

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.ayuMessageHistoryUpdated);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        loadGeneration++;
        loading = false;
        AndroidUtilities.cancelRunOnUIThread(pendingSearchRunnable);
        getNotificationCenter().removeObserver(this, NotificationCenter.ayuMessageHistoryUpdated);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuMessageHistoryUpdated && isActive()) {
            if (args.length == 0 || (args[0] instanceof Long && ((Long) args[0] == dialogId || (Long) args[0] == 0L))) {
                loadMessages(true);
            }
        }
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        if (parentLayout != null && parentLayout.isRightLayout()) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_close);
        }
        simpleActionBar.setTitle(getString(R.string.AyuDeletedMessages));
        cachedDialogTitle = resolveDialogTitle();
        if (!TextUtils.isEmpty(cachedDialogTitle)) {
            simpleActionBar.setSubtitle(cachedDialogTitle);
        }

        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        final ActionBarMenuItem searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search)
                .setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                    @Override
                    public void onSearchExpand() {
                    }

                    @Override
                    public void onSearchCollapse() {
                        searchQuery = null;
                        AndroidUtilities.cancelRunOnUIThread(pendingSearchRunnable);
                        loadMessages(true);
                    }

                    @Override
                    public void onTextChanged(EditText editText) {
                        final String text = editText.getText() != null ? editText.getText().toString().trim() : "";
                        searchQuery = text.isEmpty() ? null : text;
                        AndroidUtilities.cancelRunOnUIThread(pendingSearchRunnable);
                        AndroidUtilities.runOnUIThread(pendingSearchRunnable, 200);
                    }
                });
        searchItem.setSearchFieldHint(getString(R.string.Search));
        searchItem.setContentDescription(getString(R.string.Search));

        final ActionBarMenuItem otherItem = menu.addItem(MENU_OTHER, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(MENU_CLEAR, R.drawable.msg_delete, getString(R.string.AyuClearDeletedMessages));

        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CLEAR) {
                    showClearConfirmDialog();
                }
            }
        });

        final FrameLayout frameLayout = new FrameLayout(context);

        emptyView = new EmptyTextProgressView(context, null, getResourceProvider());
        emptyView.setText(getString(R.string.AyuDeletedMessagesEmpty));
        emptyView.setShowAtCenter(true);
        emptyView.showProgress();

        listView = new RecyclerListView(context, getResourceProvider());
        final LinearLayoutManager layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        listView.setLayoutManager(layoutManager);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setEmptyView(emptyView);
        listView.setVerticalScrollBarEnabled(false);
        adapter = new DeletedAdapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) {
                return;
            }
            final DeletedItem item = items.get(position);
            if (!TextUtils.isEmpty(item.rawText)) {
                if (AndroidUtilities.addToClipboard(item.rawText)) {
                    BulletinFactory.of(this)
                            .createCopyBulletin(getString(R.string.AyuTextCopied))
                            .show();
                } else {
                    BulletinFactory.of(this)
                            .createErrorBulletin(getString(R.string.UnknownError))
                            .show();
                }
            }
        });
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && getParentActivity() != null) {
                    AndroidUtilities.hideKeyboard(getParentActivity().getCurrentFocus());
                }
            }

            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (loading || endReached) {
                    return;
                }
                final int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (lastVisible >= items.size() - 10) {
                    loadMessages(false);
                }
            }
        });

        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        frameLayout.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        fragmentView = frameLayout;
        loadMessages(true);
        return fragmentView;
    }

    private boolean isActive() {
        return !destroyed && !isFinishing() && !isFinished;
    }

    private void loadMessages(boolean reset) {
        if (!isActive()) {
            return;
        }
        if (reset) {
            loadGeneration++;
            endReached = false;
            loading = true;
            if (emptyView != null && items.isEmpty()) {
                emptyView.showProgress();
            }
        } else {
            if (loading || endReached) {
                return;
            }
            loading = true;
        }
        final int generation = loadGeneration;
        final int offset = reset ? 0 : items.size();
        final String querySnapshot = searchQuery;
        final int account = currentAccount;
        final String dialogTitleFallback = cachedDialogTitle;

        AyuMessagesController.getInstance(account).getDeletedMessages(
                dialogId,
                topicId,
                querySnapshot,
                PAGE_SIZE,
                offset,
                result -> {
                    if (!isActive() || generation != loadGeneration) {
                        return;
                    }
                    if (result == null || result.isEmpty()) {
                        loading = false;
                        endReached = true;
                        if (reset) {
                            items.clear();
                            if (adapter != null) {
                                adapter.notifyDataSetChanged();
                            }
                        }
                        updateEmptyView(querySnapshot);
                        return;
                    }
                    final List<AyuMessageRecord> page = result;
                    Utilities.globalQueue.postRunnable(() -> {
                        final ArrayList<DeletedItem> prepared = buildDisplayItems(account, page, dialogTitleFallback);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (!isActive() || generation != loadGeneration) {
                                return;
                            }
                            loading = false;
                            if (page.size() < PAGE_SIZE) {
                                endReached = true;
                            }
                            if (reset) {
                                items.clear();
                                items.addAll(prepared);
                                if (adapter != null) {
                                    adapter.notifyDataSetChanged();
                                }
                            } else {
                                final int prevSize = items.size();
                                items.addAll(prepared);
                                if (adapter != null) {
                                    if (prevSize > 0) {
                                        adapter.notifyItemChanged(prevSize - 1);
                                    }
                                    adapter.notifyItemRangeInserted(prevSize, prepared.size());
                                }
                            }
                            updateEmptyView(querySnapshot);
                        });
                    });
                }
        );
    }

    private void updateEmptyView(@Nullable String querySnapshot) {
        if (emptyView == null) {
            return;
        }
        emptyView.setText(getString(TextUtils.isEmpty(querySnapshot)
                ? R.string.AyuDeletedMessagesEmpty
                : R.string.AyuDeletedMessagesNoResults));
        emptyView.showTextView();
    }

    private void showClearConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null || !isActive()) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuClearDeletedMessagesConfirmTitle));
        builder.setMessage(getString(R.string.AyuClearDeletedMessagesConfirmBody));
        builder.setPositiveButton(getString(R.string.Clear), (dialog, which) -> {
            loadGeneration++;
            AyuMessagesController.getInstance(currentAccount).clearDeletedMessages(dialogId, topicId, () -> {
                if (!isActive() || getFragmentView() == null || getParentActivity() == null) {
                    return;
                }
                BulletinFactory.of(this)
                        .createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuDeletedMessagesCleared))
                        .show();
            });
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog alertDialog = builder.create();
        final Dialog shown = showDialog(alertDialog);
        if (shown != null) {
            alertDialog.makeRed(AlertDialog.BUTTON_POSITIVE);
        }
    }

    @Nullable
    private String resolveDialogTitle() {
        final MessagesController mc = getMessagesController();
        if (DialogObject.isUserDialog(dialogId)) {
            final TLRPC.User user = mc.getUser(dialogId);
            return user != null ? UserObject.getUserName(user) : null;
        } else if (DialogObject.isChatDialog(dialogId)) {
            final TLRPC.Chat chat = mc.getChat(-dialogId);
            return chat != null ? chat.title : null;
        } else if (DialogObject.isEncryptedDialog(dialogId)) {
            final TLRPC.EncryptedChat ec = mc.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            if (ec != null) {
                final TLRPC.User user = mc.getUser(ec.user_id);
                return user != null ? UserObject.getUserName(user) : null;
            }
        }
        return null;
    }

    private static ArrayList<DeletedItem> buildDisplayItems(
            int account,
            @NonNull List<AyuMessageRecord> records,
            @Nullable String dialogTitleFallback
    ) {
        final ArrayList<DeletedItem> prepared = new ArrayList<>(records.size());
        final MessagesController mc = MessagesController.getInstance(account);
        for (int i = 0, size = records.size(); i < size; i++) {
            final AyuMessageRecord record = records.get(i);
            final String sender = resolveSenderName(mc, record, dialogTitleFallback);
            final String sentStr = formatTimestamp(record.date);
            final String deletedStr = record.entityCreateDate > 0
                    ? formatString(R.string.AyuDeletedAt, formatTimestamp(record.entityCreateDate))
                    : "";
            final String timeMeta;
            if (!sentStr.isEmpty() && !deletedStr.isEmpty()) {
                timeMeta = sentStr + " · " + deletedStr;
            } else if (!sentStr.isEmpty()) {
                timeMeta = sentStr;
            } else {
                timeMeta = deletedStr;
            }
            final String rawText = !TextUtils.isEmpty(record.text) ? record.text : null;
            final CharSequence body = formatRecordBody(record);
            prepared.add(new DeletedItem(sender, timeMeta, body, rawText, rawText == null));
        }
        return prepared;
    }

    private static String resolveSenderName(
            @Nullable MessagesController mc,
            @NonNull AyuMessageRecord record,
            @Nullable String dialogTitleFallback
    ) {
        final long senderId = record.fromId != 0 ? record.fromId : record.peerId;
        if (senderId == 0) {
            return !TextUtils.isEmpty(dialogTitleFallback) ? dialogTitleFallback : "ID: 0";
        }
        if (mc != null) {
            if (DialogObject.isEncryptedDialog(senderId)) {
                final TLRPC.EncryptedChat ec = mc.getEncryptedChat(DialogObject.getEncryptedChatId(senderId));
                if (ec != null) {
                    final TLRPC.User user = mc.getUser(ec.user_id);
                    if (user != null) {
                        return UserObject.getUserName(user);
                    }
                }
                return !TextUtils.isEmpty(dialogTitleFallback) ? dialogTitleFallback : "ID: " + senderId;
            }
            if (senderId > 0) {
                final TLRPC.User user = mc.getUser(senderId);
                if (user != null) {
                    return UserObject.getUserName(user);
                }
                final TLRPC.Chat chat = mc.getChat(senderId);
                if (chat != null && !TextUtils.isEmpty(chat.title)) {
                    return chat.title;
                }
            } else {
                final TLRPC.Chat chat = mc.getChat(-senderId);
                if (chat != null && !TextUtils.isEmpty(chat.title)) {
                    return chat.title;
                }
            }
        }
        return "ID: " + senderId;
    }

    private static CharSequence formatRecordBody(@NonNull AyuMessageRecord record) {
        if (!TextUtils.isEmpty(record.text)) {
            final SpannableStringBuilder sb = new SpannableStringBuilder(record.text);
            final ArrayList<TLRPC.MessageEntity> entities = record.deserializeEntities();
            if (!entities.isEmpty()) {
                MessageObject.addEntitiesToText(sb, entities, false, false, false, false);
            }
            return sb;
        }
        if (!TextUtils.isEmpty(record.mimeType)) {
            return formatString(R.string.AyuMediaMessageWithType, record.mimeType);
        }
        return getString(R.string.AyuMediaMessagePlaceholder);
    }

    private static String formatTimestamp(int unixSeconds) {
        if (unixSeconds <= 0) {
            return "";
        }
        final long ms = (long) unixSeconds * 1000L;
        return LocaleController.getInstance().getFormatterYear().format(ms)
                + " "
                + LocaleController.getInstance().getFormatterDay().format(ms);
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            if (emptyView != null) {
                emptyView.setProgressBarColor(Theme.getColor(Theme.key_progressCircle, getResourceProvider()));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        final ArrayList<ThemeDescription> themeDescriptions = new ArrayList<>();
        themeDescriptions.add(new ThemeDescription(emptyView, ThemeDescription.FLAG_TEXTCOLOR, null, null, null, null, Theme.key_emptyListPlaceholder));
        themeDescriptions.add(new ThemeDescription(emptyView, ThemeDescription.FLAG_PROGRESSBAR, null, null, null, null, Theme.key_progressCircle));
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_SELECTOR, null, null, null, null, Theme.key_settings_listSelector));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{DeletedMessageCell.class}, new String[]{"senderView"}, null, null, null, Theme.key_windowBackgroundWhiteBlueHeader));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{DeletedMessageCell.class}, new String[]{"timeView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText3));
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_BACKGROUND, new Class[]{DeletedMessageCell.class}, new String[]{"dividerView"}, null, null, null, Theme.key_divider));
        return themeDescriptions;
    }

    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_windowBackgroundGray);
        keys.add(Theme.key_windowBackgroundWhite);
        keys.add(Theme.key_windowBackgroundWhiteBlueHeader);
        keys.add(Theme.key_windowBackgroundWhiteBlackText);
        keys.add(Theme.key_windowBackgroundWhiteLinkText);
        keys.add(Theme.key_windowBackgroundWhiteGrayText3);
        keys.add(Theme.key_divider);
        keys.add(Theme.key_settings_listSelector);
        keys.add(Theme.key_emptyListPlaceholder);
        keys.add(Theme.key_progressCircle);
        keys.add(Theme.key_actionBarDefault);
        keys.add(Theme.key_actionBarDefaultTitle);
        keys.add(Theme.key_actionBarDefaultIcon);
        keys.add(Theme.key_actionBarDefaultSelector);
    }

    private static final class DeletedItem {
        final String sender;
        final String timeMeta;
        final CharSequence body;
        final @Nullable String rawText;
        final boolean isPlaceholder;

        DeletedItem(String sender, String timeMeta, CharSequence body, @Nullable String rawText, boolean isPlaceholder) {
            this.sender = sender;
            this.timeMeta = timeMeta;
            this.body = body;
            this.rawText = rawText;
            this.isPlaceholder = isPlaceholder;
        }
    }

    private class DeletedAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        DeletedAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int pos = holder.getAdapterPosition();
            return pos >= 0 && pos < items.size() && !TextUtils.isEmpty(items.get(pos).rawText);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new DeletedMessageCell(context));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final DeletedMessageCell cell = (DeletedMessageCell) holder.itemView;
            final DeletedItem item = items.get(position);
            cell.bind(item.sender, item.timeMeta, item.body, item.isPlaceholder, position < items.size() - 1);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private class DeletedMessageCell extends LinearLayout {
        private final TextView senderView;
        private final TextView bodyView;
        private final TextView timeView;
        private final View dividerView;
        private boolean boundPlaceholder;

        DeletedMessageCell(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setPadding(0, dp(12), 0, 0);

            senderView = new TextView(context);
            senderView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            senderView.setTypeface(AndroidUtilities.bold());
            ThemeBind.textColor(senderView, Theme.key_windowBackgroundWhiteBlueHeader, getResourceProvider());
            senderView.setSingleLine(true);
            senderView.setEllipsize(TextUtils.TruncateAt.END);
            senderView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(senderView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18, 0, 18, 0));

            bodyView = new TextView(context);
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            ThemeBind.textColor(bodyView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
            ThemeBind.linkTextColor(bodyView, Theme.key_windowBackgroundWhiteLinkText, getResourceProvider());
            bodyView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(bodyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18, 4, 18, 4));

            timeView = new TextView(context);
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            ThemeBind.textColor(timeView, Theme.key_windowBackgroundWhiteGrayText3, getResourceProvider());
            timeView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(timeView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18, 0, 18, 11));

            dividerView = new View(context);
            ThemeBind.backgroundColor(dividerView, Theme.key_divider, getResourceProvider());
            final LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (LocaleController.isRTL) {
                dividerLp.rightMargin = dp(18);
            } else {
                dividerLp.leftMargin = dp(18);
            }
            addView(dividerView, dividerLp);
        }

        void bind(String sender, String timeMeta, CharSequence body, boolean isPlaceholder, boolean showDivider) {
            senderView.setText(sender);
            bodyView.setText(body);
            if (boundPlaceholder != isPlaceholder) {
                boundPlaceholder = isPlaceholder;
                ThemeBind.textColor(
                        bodyView,
                        isPlaceholder ? Theme.key_windowBackgroundWhiteGrayText3 : Theme.key_windowBackgroundWhiteBlackText,
                        getResourceProvider()
                );
            }
            timeView.setText(timeMeta);
            timeView.setVisibility(TextUtils.isEmpty(timeMeta) ? View.GONE : View.VISIBLE);
            dividerView.setVisibility(showDivider ? View.VISIBLE : View.INVISIBLE);
        }
    }
}
