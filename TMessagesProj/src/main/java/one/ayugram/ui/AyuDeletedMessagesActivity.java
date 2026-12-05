package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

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
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EmptyTextProgressView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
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
    private final List<AyuMessageRecord> records = new ArrayList<>();

    private RecyclerListView listView;
    private EmptyTextProgressView emptyView;
    private DeletedAdapter adapter;

    private @Nullable String searchQuery;
    private boolean loading;
    private boolean endReached;
    private int loadGeneration;

    private final Runnable pendingSearchRunnable = () -> loadMessages(true);

    public AyuDeletedMessagesActivity(long dialogId, long topicId) {
        super();
        this.dialogId = dialogId;
        this.topicId = topicId;
    }

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.ayuMessageHistoryUpdated);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        AndroidUtilities.cancelRunOnUIThread(pendingSearchRunnable);
        getNotificationCenter().removeObserver(this, NotificationCenter.ayuMessageHistoryUpdated);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuMessageHistoryUpdated) {
            if (args.length == 0 || (args[0] instanceof Long && ((Long) args[0] == dialogId || (Long) args[0] == 0L))) {
                loadMessages(true);
            }
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonDrawable(new BackDrawable(false));
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.AyuDeletedMessages));
        final String dialogTitle = resolveDialogTitle();
        if (!TextUtils.isEmpty(dialogTitle)) {
            actionBar.setSubtitle(dialogTitle);
        }

        final ActionBarMenu menu = actionBar.createMenu();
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
        otherItem.addSubItem(MENU_CLEAR, R.drawable.msg_delete, getString(R.string.AyuClearDeletedMessages));

        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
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
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, getResourceProvider()));

        emptyView = new EmptyTextProgressView(context, null, getResourceProvider());
        emptyView.setText(getString(R.string.AyuDeletedMessagesEmpty));
        emptyView.showProgress();
        frameLayout.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView = new RecyclerListView(context, getResourceProvider());
        final LinearLayoutManager layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        listView.setLayoutManager(layoutManager);
        listView.setEmptyView(emptyView);
        listView.setVerticalScrollBarEnabled(true);
        adapter = new DeletedAdapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= records.size()) {
                return;
            }
            final AyuMessageRecord record = records.get(position);
            if (!TextUtils.isEmpty(record.text)) {
                AndroidUtilities.addToClipboard(record.text);
                BulletinFactory.of(this)
                    .createCopyBulletin(getString(R.string.AyuTextCopied))
                    .show();
            }
        });
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (loading || endReached) {
                    return;
                }
                final int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (lastVisible >= records.size() - 10) {
                    loadMessages(false);
                }
            }
        });
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        fragmentView = frameLayout;
        loadMessages(true);
        return fragmentView;
    }

    private void loadMessages(boolean reset) {
        if (reset) {
            loadGeneration++;
            endReached = false;
            loading = true;
            if (emptyView != null && records.isEmpty()) {
                emptyView.showProgress();
            }
        } else {
            if (loading || endReached) {
                return;
            }
            loading = true;
        }
        final int generation = loadGeneration;
        final int offset = reset ? 0 : records.size();
        final String querySnapshot = searchQuery;

        AyuMessagesController.getInstance(currentAccount).getDeletedMessages(
            dialogId,
            topicId,
            querySnapshot,
            PAGE_SIZE,
            offset,
            result -> AndroidUtilities.runOnUIThread(() -> {
                if (generation != loadGeneration) {
                    return;
                }
                loading = false;
                if (reset) {
                    records.clear();
                }
                if (result != null && !result.isEmpty()) {
                    records.addAll(result);
                    if (result.size() < PAGE_SIZE) {
                        endReached = true;
                    }
                } else {
                    endReached = true;
                }
                if (emptyView != null) {
                    emptyView.setText(getString(TextUtils.isEmpty(querySnapshot)
                        ? R.string.AyuDeletedMessagesEmpty
                        : R.string.AyuDeletedMessagesNoResults));
                    emptyView.showTextView();
                }
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
            })
        );
    }

    private void showClearConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuClearDeletedMessagesConfirmTitle));
        builder.setMessage(getString(R.string.AyuClearDeletedMessagesConfirmBody));
        builder.setPositiveButton(getString(R.string.Clear), (dialog, which) -> {
            AyuMessagesController.getInstance(currentAccount).clearDeletedMessages(dialogId, () -> AndroidUtilities.runOnUIThread(() -> {
                loadMessages(true);
                BulletinFactory.of(this)
                    .createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuDeletedMessagesCleared))
                    .show();
            }));
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog alertDialog = builder.create();
        alertDialog.makeRed(AlertDialog.BUTTON_POSITIVE);
        showDialog(alertDialog);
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

    private String resolveSenderName(AyuMessageRecord record) {
        final long senderId = record.fromId != 0 ? record.fromId : record.peerId;
        if (senderId == 0) {
            final String dialogTitle = resolveDialogTitle();
            return !TextUtils.isEmpty(dialogTitle) ? dialogTitle : "ID: 0";
        }
        final MessagesController mc = getMessagesController();
        if (DialogObject.isEncryptedDialog(senderId)) {
            final TLRPC.EncryptedChat ec = mc.getEncryptedChat(DialogObject.getEncryptedChatId(senderId));
            if (ec != null) {
                final TLRPC.User user = mc.getUser(ec.user_id);
                if (user != null) {
                    return UserObject.getUserName(user);
                }
            }
            final String dialogTitle = resolveDialogTitle();
            return !TextUtils.isEmpty(dialogTitle) ? dialogTitle : "ID: " + senderId;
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
        return "ID: " + senderId;
    }

    private CharSequence formatRecordBody(AyuMessageRecord record) {
        if (!TextUtils.isEmpty(record.text)) {
            final SpannableStringBuilder sb = new SpannableStringBuilder(record.text);
            final ArrayList<TLRPC.MessageEntity> entities = record.deserializeEntities();
            if (entities != null && !entities.isEmpty()) {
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

    private class DeletedAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        DeletedAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int pos = holder.getAdapterPosition();
            return pos >= 0 && pos < records.size() && !TextUtils.isEmpty(records.get(pos).text);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new DeletedMessageCell(context));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final DeletedMessageCell cell = (DeletedMessageCell) holder.itemView;
            final AyuMessageRecord record = records.get(position);
            final String sender = resolveSenderName(record);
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
            cell.bind(sender, timeMeta, formatRecordBody(record), TextUtils.isEmpty(record.text), position < records.size() - 1);
        }

        @Override
        public int getItemCount() {
            return records.size();
        }
    }

    private class DeletedMessageCell extends LinearLayout {
        private final TextView senderView;
        private final TextView bodyView;
        private final TextView timeView;
        private final View dividerView;

        DeletedMessageCell(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setPadding(dp(18), dp(12), dp(18), 0);

            senderView = new TextView(context);
            senderView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            senderView.setTypeface(AndroidUtilities.bold());
            senderView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, getResourceProvider()));
            senderView.setSingleLine(true);
            senderView.setEllipsize(TextUtils.TruncateAt.END);
            senderView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(senderView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            bodyView = new TextView(context);
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            bodyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, getResourceProvider()));
            bodyView.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, getResourceProvider()));
            bodyView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(bodyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 4));

            timeView = new TextView(context);
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            timeView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText3, getResourceProvider()));
            timeView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(timeView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 11));

            dividerView = new View(context);
            dividerView.setBackgroundColor(Theme.getColor(Theme.key_divider, getResourceProvider()));
            addView(dividerView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));
        }

        void bind(String sender, String timeMeta, CharSequence body, boolean isPlaceholder, boolean showDivider) {
            senderView.setText(sender);
            bodyView.setText(body);
            bodyView.setTextColor(Theme.getColor(
                isPlaceholder ? Theme.key_windowBackgroundWhiteGrayText3 : Theme.key_windowBackgroundWhiteBlackText,
                getResourceProvider()
            ));
            timeView.setText(timeMeta);
            timeView.setVisibility(TextUtils.isEmpty(timeMeta) ? View.GONE : View.VISIBLE);
            dividerView.setVisibility(showDivider ? View.VISIBLE : View.INVISIBLE);
        }
    }
}
