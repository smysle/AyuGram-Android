package one.ayugram.filters;

import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DispatchQueue;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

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
 * Thread-safe per-account controller for AyuGram message filters, ShadowBan,
 * blocked-user hiding, and Filter Backup v2 import/export.
 *
 * <p>Read paths ({@link #isMessageFiltered}, {@link #getRevision}, {@link #isShadowBanned})
 * operate exclusively on immutable volatile snapshots so they are safe from both the UI thread
 * and {@code NotificationsController}'s background {@code notificationsQueue}.
 */
public final class AyuFilterController {
    private static final long BLOCKED_FETCH_COOLDOWN_MS = 15_000L;

    private static final AtomicReferenceArray<AyuFilterController> INSTANCES =
            new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);
    private static final DispatchQueue ayuFilterQueue = new DispatchQueue("ayuFilterQueue");
    private static final AtomicInteger REVISION = new AtomicInteger(1);
    private static final Object DB_LOCK = new Object();
    private static final AtomicBoolean dbLoadScheduled = new AtomicBoolean(false);

    private static volatile boolean dbLoaded = false;
    private static volatile List<AyuRegexFilter> cachedFilters = Collections.emptyList();
    private static volatile Set<AyuFilterExclusion> cachedExclusions = Collections.emptySet();
    private static volatile Map<Long, Set<String>> cachedExclusionsByDialog = Collections.emptyMap();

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
        AyuFilterController instance = INSTANCES.get(account);
        if (instance == null) {
            synchronized (AyuFilterController.class) {
                instance = INSTANCES.get(account);
                if (instance == null) {
                    instance = new AyuFilterController(account);
                    INSTANCES.set(account, instance);
                }
            }
        }
        return instance;
    }

    public static void warmUpAsync() {
        scheduleLoadFromDatabaseAsync(-1);
    }

    public int getRevision() {
        return REVISION.get();
    }

    public void ensureLoadedAsync() {
        if (!dbLoaded) {
            scheduleLoadFromDatabaseAsync(currentAccount);
        }
        syncBlockedPeersFromController();
    }

    private void ensureLoadedInternal() {
        if (!dbLoaded) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                ensureLoadedAsync();
                return;
            }
            synchronized (DB_LOCK) {
                if (!dbLoaded) {
                    loadFromDatabaseLocked();
                }
            }
        }
        syncBlockedPeersFromController();
    }

    public void notifySettingsChanged() {
        syncBlockedPeersFromController();
        REVISION.incrementAndGet();
        postFiltersUpdated();
    }

    public void reloadAsync(@Nullable Runnable onDone) {
        ayuFilterQueue.postRunnable(() -> {
            synchronized (DB_LOCK) {
                loadFromDatabaseLocked();
            }
            syncBlockedPeersFromController();
            REVISION.incrementAndGet();
            postFiltersUpdated();
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
    }

    private static void scheduleLoadFromDatabaseAsync(int notifyAccount) {
        if (dbLoaded || !dbLoadScheduled.compareAndSet(false, true)) {
            return;
        }
        ayuFilterQueue.postRunnable(() -> {
            boolean loadedNow = false;
            try {
                synchronized (DB_LOCK) {
                    if (!dbLoaded) {
                        loadFromDatabaseLocked();
                        loadedNow = dbLoaded;
                    }
                }
            } finally {
                dbLoadScheduled.set(false);
            }
            if (loadedNow) {
                REVISION.incrementAndGet();
                int targetAccount = notifyAccount >= 0 ? notifyAccount : UserConfig.selectedAccount;
                postFiltersUpdatedGlobal(targetAccount);
            }
        });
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
                } catch (Exception e) {
                    blockedObserverRegistered.set(false);
                    FileLog.e("AyuFilterController: addObserver(blockedUsersDidLoad) failed", e);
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
        } catch (Exception e) {
            FileLog.e("AyuFilterController: syncBlockedPeersOnUiThread failed", e);
        }
    }

    public boolean isShadowBanned(long peerId) {
        if (peerId == 0L) {
            return false;
        }
        return AyuConfig.getSettings().getShadowBanIdSet().contains(peerId);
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
        if (msg == null || msg.messageOwner == null) {
            return false;
        }
        return isMessageFiltered(msg.getDialogId(), msg, null, null);
    }

    public boolean isMessageFiltered(
            long dialogId,
            @Nullable MessageObject primary,
            @Nullable List<MessageObject> groupMessages,
            @Nullable Utilities.CallbackReturn<MessageObject, MessageObject> replyResolver
    ) {
        AyuSettingsModel settings = AyuConfig.getSettings();
        if (!settings.getFiltersEnabled()) {
            return false;
        }
        boolean hasGroup = groupMessages != null && !groupMessages.isEmpty();
        if (primary == null && !hasGroup) {
            return false;
        }

        long effectiveDialogId = dialogId;
        if (effectiveDialogId == 0L && primary != null) {
            effectiveDialogId = primary.getDialogId();
        }
        if (effectiveDialogId == 0L && hasGroup) {
            for (int i = 0, n = groupMessages.size(); i < n; i++) {
                MessageObject sibling = groupMessages.get(i);
                if (sibling != null) {
                    effectiveDialogId = sibling.getDialogId();
                    if (effectiveDialogId != 0L) {
                        break;
                    }
                }
            }
        }
        if (effectiveDialogId == 0L) {
            return false;
        }

        if (!dbLoaded) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                scheduleLoadFromDatabaseAsync(currentAccount);
            } else {
                synchronized (DB_LOCK) {
                    if (!dbLoaded) {
                        loadFromDatabaseLocked();
                    }
                }
            }
        }
        if (!blockedPeersSyncedOnce && (settings.getHideFromBlocked() || settings.getHideRepliesToBlocked())) {
            syncBlockedPeersFromController();
        }

        long selfUserId = UserConfig.getInstance(currentAccount).getClientUserId();
        if (selfUserId != 0L && effectiveDialogId == selfUserId) {
            return false;
        }

        boolean isBroadcast = isBroadcastDialog(effectiveDialogId);
        Set<Long> blockedPeers = blockedPeerIdsSnapshot;
        List<AyuRegexFilter> filters = cachedFilters;
        Set<String> excludedIdsForDialog = cachedExclusionsByDialog.get(effectiveDialogId);

        if (!hasGroup) {
            if (primary == null || primary.messageOwner == null || primary.isOut()) {
                return false;
            }
            MessageObject resolvedReply = replyResolver != null ? replyResolver.run(primary) : null;
            if (evaluatePeerOnly(settings, primary, effectiveDialogId, isBroadcast, selfUserId, blockedPeers, resolvedReply)) {
                return true;
            }
            if ((settings.getFiltersEnabledInChats() || isBroadcast) && !filters.isEmpty()) {
                String text = extractMessageText(primary);
                if (!text.isEmpty()) {
                    return AyuFilterEngine.matchesRegexFiltersWithDialogExclusions(
                            effectiveDialogId,
                            text,
                            filters,
                            excludedIdsForDialog
                    );
                }
            }
            return false;
        }

        boolean primaryInGroup = false;
        int primaryId = primary != null ? primary.getId() : 0;
        if (primary != null) {
            for (int i = 0, n = groupMessages.size(); i < n; i++) {
                MessageObject sibling = groupMessages.get(i);
                if (sibling == primary || (sibling != null && primaryId != 0 && sibling.getId() == primaryId)) {
                    primaryInGroup = true;
                    break;
                }
            }
        }

        // Pass 1: peer / shadowban / blocked / reply checks across every unique non-outgoing sibling.
        if (primary != null && !primaryInGroup && primary.messageOwner != null && !primary.isOut()) {
            MessageObject primaryReply = replyResolver != null ? replyResolver.run(primary) : null;
            if (evaluatePeerOnly(settings, primary, effectiveDialogId, isBroadcast, selfUserId, blockedPeers, primaryReply)) {
                return true;
            }
        }
        for (int i = 0, n = groupMessages.size(); i < n; i++) {
            MessageObject sibling = groupMessages.get(i);
            if (sibling == null || sibling.messageOwner == null || sibling.isOut()) {
                continue;
            }
            MessageObject siblingReply = replyResolver != null ? replyResolver.run(sibling) : null;
            if (evaluatePeerOnly(settings, sibling, effectiveDialogId, isBroadcast, selfUserId, blockedPeers, siblingReply)) {
                return true;
            }
        }

        // Pass 2: single-pass regex evaluation over combined album captions (fixes reversed filters & avoids 2x regex work).
        if ((settings.getFiltersEnabledInChats() || isBroadcast) && !filters.isEmpty()) {
            String singleText = null;
            StringBuilder combined = null;
            if (primary != null && !primaryInGroup && primary.messageOwner != null && !primary.isOut()) {
                String part = extractMessageText(primary);
                if (!part.trim().isEmpty()) {
                    singleText = part;
                }
            }
            for (int i = 0, n = groupMessages.size(); i < n; i++) {
                MessageObject sibling = groupMessages.get(i);
                if (sibling == null || sibling.messageOwner == null || sibling.isOut()) {
                    continue;
                }
                String part = extractMessageText(sibling);
                String trimmed = part.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (singleText == null && combined == null) {
                    singleText = part;
                } else {
                    if (combined == null) {
                        combined = new StringBuilder(singleText.length() + trimmed.length() + 1);
                        combined.append(singleText.trim());
                    }
                    combined.append('\n').append(trimmed);
                }
            }
            String finalText = combined != null ? combined.toString() : singleText;
            if (finalText != null && !finalText.isEmpty()) {
                return AyuFilterEngine.matchesRegexFiltersWithDialogExclusions(
                        effectiveDialogId,
                        finalText,
                        filters,
                        excludedIdsForDialog
                );
            }
        }

        return false;
    }

    @NonNull
    public List<AyuRegexFilter> getAllFilters() {
        ensureLoadedInternal();
        return cachedFilters;
    }

    public void saveFilterAsync(@NonNull AyuRegexFilter filter, @Nullable Runnable onDone) {
        ayuFilterQueue.postRunnable(() -> {
            saveFilterSync(filter);
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
    }

    private void saveFilterSync(@NonNull AyuRegexFilter filter) {
        synchronized (DB_LOCK) {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.upsertFilter(filter);
            }
            loadFromDatabaseLocked();
        }
        syncBlockedPeersFromController();
        REVISION.incrementAndGet();
        postFiltersUpdated();
    }

    public void deleteFilterAsync(@NonNull String filterId, @Nullable Runnable onDone) {
        ayuFilterQueue.postRunnable(() -> {
            deleteFilterSync(filterId);
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
    }

    private void deleteFilterSync(@NonNull String filterId) {
        synchronized (DB_LOCK) {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.deleteFilter(filterId);
            }
            loadFromDatabaseLocked();
        }
        syncBlockedPeersFromController();
        REVISION.incrementAndGet();
        postFiltersUpdated();
    }

    public void exportFiltersBackupJsonAsync(@NonNull Utilities.Callback<String> callback) {
        ayuFilterQueue.postRunnable(() -> {
            String json = exportFiltersBackupJsonSync();
            AndroidUtilities.runOnUIThread(() -> callback.run(json));
        });
    }

    @NonNull
    private String exportFiltersBackupJsonSync() {
        List<AyuRegexFilter> filters;
        List<AyuFilterExclusion> exclusions;
        if (!dbLoaded && Looper.myLooper() != Looper.getMainLooper()) {
            synchronized (DB_LOCK) {
                if (!dbLoaded) {
                    loadFromDatabaseLocked();
                }
                filters = cachedFilters;
                exclusions = new ArrayList<>(cachedExclusions);
            }
        } else {
            ensureLoadedInternal();
            filters = cachedFilters;
            exclusions = new ArrayList<>(cachedExclusions);
        }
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

    public void importFiltersBackupJsonAsync(
            @NonNull String json,
            @NonNull Utilities.Callback<AyuFilterImportResult> callback
    ) {
        ayuFilterQueue.postRunnable(() -> {
            AyuFilterImportResult result = importFiltersBackupJsonSync(json);
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    @NonNull
    private AyuFilterImportResult importFiltersBackupJsonSync(@NonNull String json) {
        AyuFilterImportResult result = AyuFilterBackupCodec.importJson(json);
        if (!result.getAccepted() || result.getBackup() == null) {
            return result;
        }
        synchronized (DB_LOCK) {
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
            loadFromDatabaseLocked();
        }
        syncBlockedPeersFromController();
        REVISION.incrementAndGet();
        postFiltersUpdated();
        return result;
    }

    private static void loadFromDatabaseLocked() {
        AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
        if (db != null) {
            List<AyuRegexFilter> filters = db.getAllFilters();
            Set<AyuFilterExclusion> exclusions = db.getAllExclusions();
            cachedFilters = Collections.unmodifiableList(filters);
            cachedExclusions = Collections.unmodifiableSet(exclusions);
            cachedExclusionsByDialog = buildExclusionsIndex(exclusions);
            dbLoaded = true;
        } else {
            cachedFilters = Collections.emptyList();
            cachedExclusions = Collections.emptySet();
            cachedExclusionsByDialog = Collections.emptyMap();
        }
    }

    @NonNull
    private static Map<Long, Set<String>> buildExclusionsIndex(@NonNull Set<AyuFilterExclusion> exclusions) {
        if (exclusions.isEmpty()) {
            return Collections.emptyMap();
        }
        HashMap<Long, HashSet<String>> mutable = new HashMap<>();
        for (AyuFilterExclusion ex : exclusions) {
            if (ex == null || ex.getFilterId() == null) {
                continue;
            }
            HashSet<String> ids = mutable.get(ex.getDialogId());
            if (ids == null) {
                ids = new HashSet<>();
                mutable.put(ex.getDialogId(), ids);
            }
            String rawId = ex.getFilterId();
            ids.add(rawId);
            String canonical = AyuFilterBackupCodec.canonicalizeUuid(rawId);
            if (canonical != null) {
                ids.add(canonical);
            }
        }
        HashMap<Long, Set<String>> frozen = new HashMap<>(mutable.size() * 2);
        for (Map.Entry<Long, HashSet<String>> entry : mutable.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableSet(entry.getValue()));
        }
        return Collections.unmodifiableMap(frozen);
    }

    private void postFiltersUpdated() {
        postFiltersUpdatedGlobal(currentAccount);
    }

    private static void postFiltersUpdatedGlobal(int account) {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(
                        NotificationCenter.ayuFiltersUpdated,
                        account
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

    private static boolean evaluatePeerOnly(
            @NonNull AyuSettingsModel settings,
            @NonNull MessageObject msg,
            long dialogId,
            boolean isBroadcast,
            long selfUserId,
            @NonNull Set<Long> blockedPeers,
            @Nullable MessageObject resolvedReply
    ) {
        TLRPC.Message owner = msg.messageOwner;
        if (owner == null) {
            return false;
        }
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

        AyuFilterEvaluationInput input = new AyuFilterEvaluationInput(
                dialogId,
                isBroadcast,
                false,
                senderId,
                forwardedFromId,
                viaBotId,
                repliedToSenderId,
                ""
        );
        return AyuFilterEngine.shouldFilterByPeer(settings, input, blockedPeers);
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
                    int len = entity.length;
                    if (start >= 0 && len > 0 && start <= rawLen && len <= rawLen - start) {
                        sb.append('\n').append(raw, start, start + len);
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
