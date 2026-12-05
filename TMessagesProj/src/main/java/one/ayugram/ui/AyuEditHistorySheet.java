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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import one.ayugram.data.AyuMessageRecord;
import one.ayugram.data.AyuMessagesController;

public class AyuEditHistorySheet extends BottomSheet {

    private final int currentAccount;
    private final List<AyuMessageRecord> revisions = new ArrayList<>();

    private final TextView subtitleView;
    private final RecyclerListView listView;
    private final RadialProgressView progressView;
    private final TextView emptyView;
    private final RevisionsAdapter adapter;

    public AyuEditHistorySheet(
        Context context,
        int currentAccount,
        long dialogId,
        int messageId,
        @Nullable Theme.ResourcesProvider resourcesProvider
    ) {
        super(context, false, resourcesProvider);
        this.currentAccount = currentAccount;

        setCanDismissWithSwipe(false);
        fixNavigationBar(getThemedColor(Theme.key_dialogBackground));

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(12));

        final TextView titleView = new TextView(context);
        titleView.setText(getString(R.string.AyuEditHistory));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        titleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        header.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        subtitleView = new TextView(context);
        subtitleView.setText(getString(R.string.AyuLoading));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setTextColor(getThemedColor(Theme.key_dialogTextGray3));
        subtitleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        header.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        root.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final View divider = new View(context);
        divider.setBackgroundColor(getThemedColor(Theme.key_divider));
        root.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));

        final FrameLayout contentContainer = new FrameLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                final int maxHeight = (int) (AndroidUtilities.displaySize.y * 0.62f);
                final int cappedHeight = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, cappedHeight);
            }
        };
        contentContainer.setMinimumHeight(dp(160));

        listView = new RecyclerListView(context, resourcesProvider);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(12));
        listView.setVerticalScrollBarEnabled(true);
        listView.setVisibility(View.GONE);
        adapter = new RevisionsAdapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= revisions.size()) {
                return;
            }
            final AyuMessageRecord record = revisions.get(position);
            if (!TextUtils.isEmpty(record.text)) {
                AndroidUtilities.addToClipboard(record.text);
                BulletinFactory.of(container, resourcesProvider)
                    .createCopyBulletin(getString(R.string.AyuTextCopied))
                    .show();
            }
        });
        contentContainer.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        nestedScrollChild = listView;

        progressView = new RadialProgressView(context, resourcesProvider);
        progressView.setSize(dp(32));
        contentContainer.addView(progressView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 0, 36, 0, 36));

        emptyView = new TextView(context);
        emptyView.setText(getString(R.string.AyuEditHistoryEmpty));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setTextColor(getThemedColor(Theme.key_dialogTextGray3));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(24), dp(36), dp(24), dp(36));
        emptyView.setVisibility(View.GONE);
        contentContainer.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        root.addView(contentContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        setCustomView(root);

        AyuMessagesController.getInstance(currentAccount).getEditHistory(dialogId, messageId, list -> AndroidUtilities.runOnUIThread(() -> {
            progressView.setVisibility(View.GONE);
            revisions.clear();
            if (list != null) {
                revisions.addAll(list);
                // Ensure chronological oldest -> newest display.
                Collections.sort(revisions, (a, b) -> {
                    final int tA = a.entityCreateDate != 0 ? a.entityCreateDate : a.editDate;
                    final int tB = b.entityCreateDate != 0 ? b.entityCreateDate : b.editDate;
                    int cmp = Integer.compare(tA, tB);
                    if (cmp != 0) {
                        return cmp;
                    }
                    return Long.compare(a.fakeId, b.fakeId);
                });
            }
            if (revisions.isEmpty()) {
                subtitleView.setVisibility(View.GONE);
                listView.setVisibility(View.GONE);
                emptyView.setVisibility(View.VISIBLE);
            } else {
                subtitleView.setVisibility(View.VISIBLE);
                subtitleView.setText(revisions.size() == 1
                    ? getString(R.string.AyuEditHistoryCountOne)
                    : formatString(R.string.AyuEditHistoryCount, revisions.size()));
                emptyView.setVisibility(View.GONE);
                listView.setVisibility(View.VISIBLE);
                adapter.notifyDataSetChanged();
            }
        }));
    }

    private CharSequence formatRecordText(AyuMessageRecord record) {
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
            + " · "
            + LocaleController.getInstance().getFormatterDay().format(ms);
    }

    private class RevisionsAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        RevisionsAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int pos = holder.getAdapterPosition();
            return pos >= 0 && pos < revisions.size() && !TextUtils.isEmpty(revisions.get(pos).text);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new RevisionCell(context));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final RevisionCell cell = (RevisionCell) holder.itemView;
            final AyuMessageRecord record = revisions.get(position);
            final int ts = record.editDate > 0 ? record.editDate : (record.entityCreateDate > 0 ? record.entityCreateDate : record.date);
            final String meta = formatString(R.string.AyuEditHistoryRevision, position + 1)
                + (ts > 0 ? " · " + formatTimestamp(ts) : "");
            final CharSequence body = formatRecordText(record);
            final boolean isMediaOnly = TextUtils.isEmpty(record.text);
            cell.bind(meta, body, isMediaOnly, position < revisions.size() - 1);
        }

        @Override
        public int getItemCount() {
            return revisions.size();
        }
    }

    private class RevisionCell extends LinearLayout {
        private final TextView metaView;
        private final TextView bodyView;
        private final View dividerView;

        RevisionCell(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setPadding(dp(20), dp(12), dp(20), 0);

            metaView = new TextView(context);
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            metaView.setTextColor(getThemedColor(Theme.key_dialogTextGray3));
            metaView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(metaView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            bodyView = new TextView(context);
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            bodyView.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
            bodyView.setLinkTextColor(getThemedColor(Theme.key_dialogTextLink));
            bodyView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(bodyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 12));

            dividerView = new View(context);
            dividerView.setBackgroundColor(getThemedColor(Theme.key_divider));
            addView(dividerView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));
        }

        void bind(String meta, CharSequence body, boolean isPlaceholder, boolean showDivider) {
            metaView.setText(meta);
            bodyView.setText(body);
            bodyView.setTextColor(getThemedColor(isPlaceholder ? Theme.key_dialogTextGray3 : Theme.key_dialogTextBlack));
            dividerView.setVisibility(showDivider ? View.VISIBLE : View.INVISIBLE);
        }
    }
}
