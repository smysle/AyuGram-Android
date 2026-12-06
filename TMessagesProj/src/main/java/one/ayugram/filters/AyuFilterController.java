package one.ayugram.filters;

import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuFilterApplyPlan;
import one.ayugram.core.AyuFilterBackup;
import one.ayugram.core.AyuFilterBackupCodec;
import one.ayugram.core.AyuFilterEngine;
import one.ayugram.core.AyuFilterEvaluationInput;
import one.ayugram.core.AyuFilterExclusion;
import one.ayugram.core.AyuFilterImportResult;
import one.ayugram.core.AyuRegexFilter;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.data.AyuHistoryDatabase;

/**
 * Thread-safe per-account controller for AyuGram M2 message filters, ShadowBan,
 * blocked-user hiding, and Filter Backup v2 import/export.
 *
 * <p>Read paths ({@link #isMessageFiltered}, {@link #getRevision}, {@link #isShadowBanned})
 * operate exclusively on immutable volatile snapshots so they are safe from both the UI thread
 * and {@code NotificationsController}'s background {@code notificationsQueue}.
 */
public final class AyuFilterController {
    private static final long BLOCKED_FETCH_COOLDOWN_MS = 15_000L;

    private static final AyuFilterController[] INSTANCES = new AyuFilterController[UserConfig.MAX_ACCOUNT_COUNT];
    private static final AtomicInteger REVISION = new AtomicInteger(1);
    private static final Object DB_LOCK = new Object();

    private static volatile boolean dbLoaded = false;
    private static volatile List<AyuRegexFilter> cachedFilters = Collections.emptyList();
    private static volatile Set<AyuFilterExclusion> cachedExclusions = Collections.emptySet();

    private final int currentAccount;
    private final AtomicBoolean blockedObserverRegistered = new AtomicBoolean(false);
    private volatile boolean blockedPeersSyncedOnce = false;
    private volatile Set<Long> blockedPeerIdsSnapshot = Collections.emptySet();
    private long lastBlockedFetchRequestMs = 0L;

    private final NotificationCenter.NotificationCenterDelegate blockedUsersObserver = (id, account, args) -> {
        if (id == NotificationCenter.blockedUsersDidLoad) {
            syncBlockedPeersOnUiThread(true);
        }
    };

    private AyuFilterController(int currentAccount) {
        this.currentAccount = currentAccount;
        ensureBlockedObserverRegistered();
    }

    @NonNull
    public static AyuFilterController getInstance(int currentAccount) {
        int account = (currentAccount >= 0 && currentAccount < UserConfig.MAX_ACCOUNT_COUNT)
                ? currentAccount
                : UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            account = 0;
        }
        AyuFilterController instance = INSTANCES[account];
        if (instance == null) {
            synchronized (AyuFilterController.class) {
                instance = INSTANCES[account];
                if (instance == null) {
                    instance = new AyuFilterController(account);
                    INSTANCES[account] = instance;
                }
            }
        }
        return instance;
    }

    public int getRevision() {
        return REVISION.get();
    }

    public void ensureLoaded() {
        if (!dbLoaded) {
            synchronized (DB_LOCK) {
                if (!dbLoaded) {
                    loadFromDatabaseLocked();
                }
            }
        }
        syncBlockedPeersFromController();
    }

    public void reload() {
        synchronized (DB_LOCK) {
            loadFromDatabaseLocked();
        }
        syncBlockedPeersFromController();
        REVISION.incrementAndGet();
        postFiltersUpdated();
    }

    public void syncBlockedPeersFromController() {
        ensureBlockedObserverRegistered();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            syncBlockedPeersOnUiThread(false);
        } else {
            AndroidUtilities.runOnUIThread(() -> syncBlockedPeersOnUiThread(false));
        }
    }

    private void ensureBlockedObserverRegistered() {
        if (blockedObserverRegistered.compareAndSet(false, true)) {
            Runnable registerTask = () -> {
                try {
                    NotificationCenter.getInstance(currentAccount)
                            .addObserver(blockedUsersObserver, NotificationCenter.blockedUsersDidLoad);
                } catch (Throwable t) {
                    blockedObserverRegistered.set(false);
                    FileLog.e("AyuFilterController: addObserver(blockedUsersDidLoad) failed", t);
                }
            };
            if (Looper.myLooper() == Looper.getMainLooper()) {
                registerTask.run();
            } else {
                AndroidUtilities.runOnUIThread(registerTask);
            }
        }
    }

    private void syncBlockedPeersOnUiThread(boolean fromBlockedUsersDidLoad) {
        try {
            MessagesController mc = MessagesController.getInstance(currentAccount);
            if (mc == null) {
                return;
            }
            LongSparseIntArray peers = mc.blockePeers;
            Set<Long> next;
            if (peers == null || peers.size() == 0) {
                next = Collections.emptySet();
            } else {
                int size = peers.size();
                HashSet<Long> copy = new HashSet<>(size * 2);
                for (int i = 0; i < size; i++) {
                    copy.add(peers.keyAt(i));
                }
                next = Collections.unmodifiableSet(copy);
            }
            blockedPeersSyncedOnce = true;
            boolean changed = !next.equals(blockedPeerIdsSnapshot);
            if (changed) {
                blockedPeerIdsSnapshot = next;
            }
            if (fromBlockedUsersDidLoad) {
                REVISION.incrementAndGet();
                postFiltersUpdated();
            } else if (changed) {
                REVISION.incrementAndGet();
            }

            AyuSettingsModel settings = AyuConfig.getSettings();
            if (settings.getFiltersEnabled()
                    && (settings.getHideFromBlocked() || settings.getHideRepliesToBlocked())
                    && !mc.blockedEndReached
                    && UserConfig.getInstance(currentAccount).isClientActivated()) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastBlockedFetchRequestMs >= BLOCKED_FETCH_COOLDOWN_MS) {
                    lastBlockedFetchRequestMs = now;
                    mc.getBlockedPeers(false);
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuFilterController: syncBlockedPeersOnUiThread failed", t);
        }
    }

    public boolean isShadowBanned(long peerId) {
        if (peerId == 0L) {
            return false;
        }
        return AyuConfig.getSettings().getShadowBanIds().contains(peerId);
    }

    public boolean toggleShadowBan(long peerId) {
        if (peerId == 0L) {
            return false;
        }
        boolean nowBanned;
        synchronized (AyuConfig.class) {
            List<Long> current = AyuConfig.getSettings().getShadowBanIds();
            ArrayList<Long> updated = new ArrayList<>(current.size() + 1);
            boolean removed = false;
            for (int i = 0, n = current.size(); i < n; i++) {
                Long id = current.get(i);
                if (id == null) {
                    continue;
                }
                if (id == peerId) {
                    removed = true;
                } else {
                    updated.add(id);
                }
            }
            if (removed) {
                nowBanned = false;
            } else {
                updated.add(peerId);
                nowBanned = true;
            }
            AyuConfig.setShadowBanIds(updated);
        }
        REVISION.incrementAndGet();
        postFiltersUpdated();
        return nowBanned;
    }

    public boolean isMessageFiltered(@Nullable MessageObject msg) {
        return isMessageFiltered(msg, null, (Utilities.CallbackReturn<MessageObject, MessageObject>) null);
    }

    public boolean isMessageFiltered(
            @Nullable MessageObject msg,
            @Nullable MessageObject.GroupedMessages group,
            @Nullable MessageObject resolvedReply
    ) {
        if (resolvedReply == null) {
            return isMessageFiltered(msg, group, (Utilities.CallbackReturn<MessageObject, MessageObject>) null);
        }
        return isMessageFiltered(msg, group, sibling ->
                (sibling == msg || (msg != null && sibling != null && sibling.getId() == msg.getId()))
                        ? resolvedReply
                        : null
        );
    }

    public boolean isMessageFiltered(
            @Nullable MessageObject msg,
            @Nullable MessageObject.GroupedMessages group,
            @Nullable Utilities.CallbackReturn<MessageObject, MessageObject> replyResolver
    ) {
        AyuSettingsModel settings = AyuConfig.getSettings();
        if (!settings.getFiltersEnabled() || msg == null || msg.messageOwner == null) {
            return false;
        }
        if (!dbLoaded) {
            synchronized (DB_LOCK) {
                if (!dbLoaded) {
                    loadFromDatabaseLocked();
                }
            }
        }
        if (!blockedPeersSyncedOnce && (settings.getHideFromBlocked() || settings.getHideRepliesToBlocked())) {
            syncBlockedPeersFromController();
        }

        long dialogId = msg.getDialogId();
        long selfUserId = UserConfig.getInstance(currentAccount).getClientUserId();
        if (msg.isOut() || (selfUserId != 0L && dialogId == selfUserId)) {
            return false;
        }

        boolean isBroadcast = isBroadcastDialog(dialogId);
        Set<Long> blockedPeers = blockedPeerIdsSnapshot;
        List<AyuRegexFilter> filters = cachedFilters;
        Set<AyuFilterExclusion> exclusions = cachedExclusions;

        if (group != null && group.messages != null && !group.messages.isEmpty()) {
            ArrayList<MessageObject> siblings = group.messages;
            for (int i = 0, n = siblings.size(); i < n; i++) {
                MessageObject sibling = siblings.get(i);
                if (sibling == null || sibling.messageOwner == null) {
                    continue;
                }
                MessageObject siblingReply = replyResolver != null ? replyResolver.run(sibling) : null;
                if (evaluateSingleItem(settings, sibling, isBroadcast, selfUserId, blockedPeers, filters, exclusions, siblingReply)) {
                    return true;
                }
            }

            if (settings.getFiltersEnabledInChats() || isBroadcast) {
                StringBuilder combined = new StringBuilder();
                for (int i = 0, n = siblings.size(); i < n; i++) {
                    MessageObject sibling = siblings.get(i);
                    if (sibling == null || sibling.messageOwner == null) {
                        continue;
                    }
                    String part = extractMessageText(sibling).trim();
                    if (!part.isEmpty()) {
                        if (combined.length() > 0) {
                            combined.append('\n');
                        }
                        combined.append(part);
                    }
                }
                if (combined.length() > 0
                        && AyuFilterEngine.matchesRegexFilters(dialogId, combined.toString(), filters, exclusions)) {
                    return true;
                }
            }
            return false;
        }

        MessageObject resolvedReply = replyResolver != null ? replyResolver.run(msg) : null;
        return evaluateSingleItem(settings, msg, isBroadcast, selfUserId, blockedPeers, filters, exclusions, resolvedReply);
    }

    @NonNull
    public List<AyuRegexFilter> getAllFilters() {
        ensureLoaded();
        return cachedFilters;
    }

    @NonNull
    public List<AyuRegexFilter> getFiltersForDialog(@Nullable Long dialogId) {
        ensureLoaded();
        List<AyuRegexFilter> all = cachedFilters;
        ArrayList<AyuRegexFilter> filtered = new ArrayList<>();
        for (int i = 0, n = all.size(); i < n; i++) {
            AyuRegexFilter f = all.get(i);
            if (dialogId == null) {
                if (f.getDialogId() == null) {
                    filtered.add(f);
                }
            } else if (dialogId.equals(f.getDialogId())) {
                filtered.add(f);
            }
        }
        return Collections.unmodifiableList(filtered);
    }

    @NonNull
    public Set<AyuFilterExclusion> getAllExclusions() {
        ensureLoaded();
        return cachedExclusions;
    }

    public void saveFilter(@NonNull AyuRegexFilter filter) {
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            db.upsertFilter(filter);
        }
        reload();
    }

    public void deleteFilter(@NonNull String filterId) {
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            db.deleteFilter(filterId);
        }
        reload();
    }

    public void toggleExclusion(long dialogId, @NonNull String filterId) {
        String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filterId);
        if (canonicalId == null) {
            return;
        }
        ensureLoaded();
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            AyuFilterExclusion target = new AyuFilterExclusion(dialogId, canonicalId);
            if (cachedExclusions.contains(target)) {
                db.removeExclusion(dialogId, canonicalId);
            } else {
                db.addExclusion(dialogId, canonicalId);
            }
        }
        reload();
    }

    @NonNull
    public String exportFiltersBackupJson() {
        List<AyuRegexFilter> filters = getAllFilters();
        List<AyuFilterExclusion> exclusions = new ArrayList<>(getAllExclusions());
        Map<Long, String> peers = new LinkedHashMap<>();

        HashSet<Long> dialogIds = new HashSet<>();
        for (int i = 0, n = filters.size(); i < n; i++) {
            Long did = filters.get(i).getDialogId();
            if (did != null && did != 0L) {
                dialogIds.add(did);
            }
        }
        for (int i = 0, n = exclusions.size(); i < n; i++) {
            long did = exclusions.get(i).getDialogId();
            if (did != 0L) {
                dialogIds.add(did);
            }
        }

        MessagesController mc = MessagesController.getInstance(currentAccount);
        if (mc != null) {
            for (Long did : dialogIds) {
                String username = null;
                if (did > 0L) {
                    TLRPC.User user = mc.getUser(did);
                    if (user != null) {
                        username = UserObject.getPublicUsername(user);
                    }
                } else if (did < 0L) {
                    TLRPC.Chat chat = mc.getChat(-did);
                    if (chat != null) {
                        username = ChatObject.getPublicUsername(chat);
                    }
                }
                if (!TextUtils.isEmpty(username)) {
                    peers.put(did, username);
                }
            }
        }

        AyuFilterBackup backup = new AyuFilterBackup(
                AyuFilterBackupCodec.BACKUP_VERSION,
                filters,
                exclusions,
                null,
                null,
                peers
        );
        return AyuFilterBackupCodec.exportJson(backup);
    }

    @NonNull
    public AyuFilterImportResult importFiltersBackupJson(@NonNull String json) {
        AyuFilterImportResult result = AyuFilterBackupCodec.importJson(json);
        if (!result.getAccepted() || result.getBackup() == null) {
            return result;
        }
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            List<AyuRegexFilter> existingFilters = db.getAllFilters();
            List<AyuFilterExclusion> existingExclusions = new ArrayList<>(db.getAllExclusions());
            AyuFilterApplyPlan plan = AyuFilterEngine.planBackupMerge(
                    existingFilters,
                    existingExclusions,
                    result.getBackup()
            );
            if (!plan.isEmpty()) {
                db.applyFilterBackupPlan(plan);
            }
        }
        reload();
        return result;
    }

    private void loadFromDatabaseLocked() {
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            cachedFilters = Collections.unmodifiableList(db.getAllFilters());
            cachedExclusions = Collections.unmodifiableSet(db.getAllExclusions());
            dbLoaded = true;
        } else {
            cachedFilters = Collections.emptyList();
            cachedExclusions = Collections.emptySet();
        }
    }

    private void postFiltersUpdated() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(
                        NotificationCenter.ayuFiltersUpdated,
                        currentAccount
                )
        );
    }

    private boolean isBroadcastDialog(long dialogId) {
        if (dialogId >= 0L) {
            return false;
        }
        MessagesController mc = MessagesController.getInstance(currentAccount);
        if (mc == null) {
            return false;
        }
        TLRPC.Chat chat = mc.getChat(-dialogId);
        return chat != null && ChatObject.isChannelAndNotMegaGroup(chat);
    }

    private static boolean evaluateSingleItem(
            @NonNull AyuSettingsModel settings,
            @NonNull MessageObject msg,
            boolean isBroadcast,
            long selfUserId,
            @NonNull Set<Long> blockedPeers,
            @NonNull List<AyuRegexFilter> filters,
            @NonNull Set<AyuFilterExclusion> exclusions,
            @Nullable MessageObject resolvedReply
    ) {
        TLRPC.Message owner = msg.messageOwner;
        if (owner == null) {
            return false;
        }
        long dialogId = msg.getDialogId();
        boolean isOutgoing = msg.isOut() || (selfUserId != 0L && dialogId == selfUserId);
        if (isOutgoing) {
            return false;
        }

        long senderId = extractSenderId(owner);
        long forwardedFromId = 0L;
        if (owner.fwd_from != null && owner.fwd_from.from_id != null) {
            forwardedFromId = MessageObject.getPeerId(owner.fwd_from.from_id);
        }
        long viaBotId = owner.via_bot_id;
        long repliedToSenderId = extractRepliedToSenderId(msg, resolvedReply);
        String text = (settings.getFiltersEnabledInChats() || isBroadcast)
                ? extractMessageText(msg)
                : "";

        AyuFilterEvaluationInput input = new AyuFilterEvaluationInput(
                dialogId,
                isBroadcast,
                false,
                senderId,
                forwardedFromId,
                viaBotId,
                repliedToSenderId,
                text
        );
        return AyuFilterEngine.shouldFilterMessage(settings, input, blockedPeers, filters, exclusions);
    }

    private static long extractSenderId(@NonNull TLRPC.Message owner) {
        long senderId = MessageObject.getFromChatId(owner);
        if (senderId == 0L && owner.peer_id != null) {
            senderId = MessageObject.getPeerId(owner.peer_id);
        }
        return senderId;
    }

    private static long extractRepliedToSenderId(
            @NonNull MessageObject msg,
            @Nullable MessageObject resolvedReply
    ) {
        TLRPC.Message owner = msg.messageOwner;
        if (owner == null || owner.reply_to == null) {
            return 0L;
        }
        TLRPC.MessageReplyHeader replyTo = owner.reply_to;
        // Desktop parity: skip forum topic root headers (implicit replies to topic starter).
        boolean isForumTopicRoot = replyTo.forum_topic
                && replyTo.reply_to_peer_id == null
                && replyTo.reply_from == null
                && !replyTo.quote
                && (replyTo.reply_to_top_id == 0 || replyTo.reply_to_msg_id == replyTo.reply_to_top_id);
        if (isForumTopicRoot) {
            return 0L;
        }

        if (resolvedReply != null && resolvedReply.messageOwner != null) {
            return extractSenderId(resolvedReply.messageOwner);
        }
        if (msg.replyMessageObject != null && msg.replyMessageObject.messageOwner != null) {
            return extractSenderId(msg.replyMessageObject.messageOwner);
        }
        if (replyTo.reply_from != null && replyTo.reply_from.from_id != null) {
            return MessageObject.getPeerId(replyTo.reply_from.from_id);
        }
        return 0L;
    }

    @NonNull
    private static String extractMessageText(@NonNull MessageObject msg) {
        TLRPC.Message owner = msg.messageOwner;
        if (owner == null) {
            return "";
        }
        String raw = owner.message != null ? owner.message : "";
        StringBuilder sb = new StringBuilder(raw.length() + 32);
        sb.append(raw);

        if (owner.entities != null && !owner.entities.isEmpty()) {
            int rawLen = raw.length();
            for (int i = 0, n = owner.entities.size(); i < n; i++) {
                TLRPC.MessageEntity entity = owner.entities.get(i);
                if (entity instanceof TLRPC.TL_messageEntityUrl) {
                    int start = entity.offset;
                    int end = start + entity.length;
                    if (start >= 0 && entity.length > 0 && end <= rawLen) {
                        sb.append('\n').append(raw, start, end);
                    }
                } else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                    if (!TextUtils.isEmpty(entity.url)) {
                        sb.append('\n').append(entity.url);
                    }
                }
            }
        }

        if (owner.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            TLRPC.TL_replyInlineMarkup inline = (TLRPC.TL_replyInlineMarkup) owner.reply_markup;
            if (inline.rows != null) {
                for (int r = 0, rn = inline.rows.size(); r < rn; r++) {
                    TL_keyboard.KeyboardInlineButtonRow row = inline.rows.get(r);
                    if (row == null || row.buttons == null) continue;
                    for (int b = 0, bn = row.buttons.size(); b < bn; b++) {
                        TL_keyboard.KeyboardInlineButton btn = row.buttons.get(b);
                        if (btn == null) continue;
                        String btnUrl = null;
                        if (btn.type instanceof TL_keyboard.TL_inlineButtonTypeUrl) {
                            btnUrl = ((TL_keyboard.TL_inlineButtonTypeUrl) btn.type).url;
                        } else if (btn.type instanceof TL_keyboard.TL_inlineButtonTypeUrlAuth) {
                            btnUrl = ((TL_keyboard.TL_inlineButtonTypeUrlAuth) btn.type).url;
                        } else if (btn.type instanceof TL_keyboard.TL_inlineButtonTypeWebView) {
                            btnUrl = ((TL_keyboard.TL_inlineButtonTypeWebView) btn.type).url;
                        }
                        if (!TextUtils.isEmpty(btn.text) || !TextUtils.isEmpty(btnUrl)) {
                            sb.append('\n');
                            if (!TextUtils.isEmpty(btn.text)) {
                                sb.append(btn.text);
                            }
                            if (!TextUtils.isEmpty(btnUrl)) {
                                if (!TextUtils.isEmpty(btn.text)) {
                                    sb.append(' ');
                                }
                                sb.append(btnUrl);
                            }
                        }
                    }
                }
            }
        } else if (owner.reply_markup instanceof TLRPC.TL_replyKeyboardMarkup) {
            TLRPC.TL_replyKeyboardMarkup kb = (TLRPC.TL_replyKeyboardMarkup) owner.reply_markup;
            if (kb.rows != null) {
                for (int r = 0, rn = kb.rows.size(); r < rn; r++) {
                    TL_keyboard.KeyboardButtonRow row = kb.rows.get(r);
                    if (row == null || row.buttons == null) continue;
                    for (int b = 0, bn = row.buttons.size(); b < bn; b++) {
                        TL_keyboard.KeyboardButton btn = row.buttons.get(b);
                        if (btn != null && !TextUtils.isEmpty(btn.text)) {
                            sb.append('\n').append(btn.text);
                        }
                    }
                }
            }
        }

        return sb.toString();
    }
}
