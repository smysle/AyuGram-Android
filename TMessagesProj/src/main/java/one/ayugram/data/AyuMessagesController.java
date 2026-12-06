package one.ayugram.data;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuHistoryPolicy;
import one.ayugram.core.AyuSettingsModel;

/**
 * Per-account coordinator for Anti-Recall (deleted message preservation) and message edit history.
 * Maintains lock-free O(1) in-memory caches for UI rendering and persists asynchronously
 * to the isolated {@link AyuHistoryDatabase} ({@code ayu_data.db}) on {@code ayuHistoryQueue}.
 */
public final class AyuMessagesController {
    private static final int MAX_CACHED_DIALOGS = 128;

    private static final AtomicReferenceArray<AyuMessagesController> INSTANCES =
            new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);
    private static final DispatchQueue ayuHistoryQueue = new DispatchQueue("ayuHistoryQueue");

    private final int currentAccount;
    private final Object cacheStateLock = new Object();
    private volatile long cachedUserId = 0L;
    private final ConcurrentHashMap<Long, Set<Integer>> deletedCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Set<Integer>> editedCache = new ConcurrentHashMap<>();
    private final Set<Long> preloadedDialogs = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<Long, Boolean> dialogLru = new LinkedHashMap<>(MAX_CACHED_DIALOGS + 16, 0.75f, true);

    private AyuMessagesController(int currentAccount) {
        this.currentAccount = currentAccount;
    }

    @NonNull
    public static AyuMessagesController getInstance(int currentAccount) {
        int account = (currentAccount >= 0 && currentAccount < UserConfig.MAX_ACCOUNT_COUNT)
                ? currentAccount
                : UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            account = 0;
        }
        AyuMessagesController localInstance = INSTANCES.get(account);
        if (localInstance == null) {
            synchronized (AyuMessagesController.class) {
                localInstance = INSTANCES.get(account);
                if (localInstance == null) {
                    localInstance = new AyuMessagesController(account);
                    INSTANCES.set(account, localInstance);
                }
            }
        }
        return localInstance;
    }

    private void ensureCacheForUser(long userId) {
        if (cachedUserId == userId) {
            return;
        }
        synchronized (cacheStateLock) {
            if (cachedUserId != userId) {
                if (cachedUserId != 0L) {
                    deletedCache.clear();
                    editedCache.clear();
                    preloadedDialogs.clear();
                    dialogLru.clear();
                }
                cachedUserId = userId;
            }
        }
    }

    private void touchDialogLru(long dialogId) {
        if (dialogId == 0L) {
            return;
        }
        synchronized (cacheStateLock) {
            dialogLru.put(dialogId, Boolean.TRUE);
            while (dialogLru.size() > MAX_CACHED_DIALOGS) {
                Iterator<Long> it = dialogLru.keySet().iterator();
                if (!it.hasNext()) {
                    break;
                }
                Long evicted = it.next();
                it.remove();
                if (evicted != null) {
                    deletedCache.remove(evicted);
                    editedCache.remove(evicted);
                    preloadedDialogs.remove(evicted);
                }
            }
        }
    }

    private void putCachedId(@NonNull ConcurrentHashMap<Long, Set<Integer>> cache, long dialogId, int messageId) {
        touchDialogLru(dialogId);
        cache.computeIfAbsent(dialogId, k -> ConcurrentHashMap.newKeySet()).add(messageId);
    }

    public boolean isMessageDeleted(long dialogId, int messageId) {
        ensureCacheForUser(getClientUserId());
        Set<Integer> ids = deletedCache.get(dialogId);
        return ids != null && ids.contains(messageId);
    }

    public boolean isMessageDeleted(@Nullable MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return false;
        }
        return isMessageDeleted(messageObject.getDialogId(), messageObject.getRealId());
    }

    public boolean hasEditHistory(long dialogId, int messageId) {
        ensureCacheForUser(getClientUserId());
        Set<Integer> ids = editedCache.get(dialogId);
        return ids != null && ids.contains(messageId);
    }

    public boolean hasEditHistory(@Nullable MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return false;
        }
        return hasEditHistory(messageObject.getDialogId(), messageObject.getRealId());
    }

    public boolean shouldPreserveDeletedMessage(long dialogId, @Nullable TLRPC.Message message) {
        if (message == null || message instanceof TLRPC.TL_messageEmpty) {
            return false;
        }
        long effectiveDialogId = dialogId != 0L ? dialogId : MessageObject.getDialogId(message);

        return AyuHistoryPolicy.shouldSaveDeletedMessage(
                AyuConfig.getSettings(),
                isBotDialog(effectiveDialogId),
                MessageObject.isEphemeral(message),
                hasTtl(message),
                message.from_scheduled,
                forbidsSaving(effectiveDialogId, message)
        );
    }

    public void onMessagesDeletedRemote(long dialogId, @NonNull List<TLRPC.Message> preservedMessages) {
        if (preservedMessages.isEmpty()) {
            return;
        }
        long userId = getClientUserId();
        ensureCacheForUser(userId);
        int nowSeconds = getCurrentTimeSeconds();
        ArrayList<AyuMessageRecord> records = new ArrayList<>(preservedMessages.size());
        LinkedHashSet<Long> touchedDialogs = new LinkedHashSet<>();

        for (int i = 0, size = preservedMessages.size(); i < size; i++) {
            TLRPC.Message msg = preservedMessages.get(i);
            if (msg == null) {
                continue;
            }
            long effectiveDialogId = dialogId != 0L ? dialogId : MessageObject.getDialogId(msg);
            int msgId = getEffectiveMessageId(msg);
            putCachedId(deletedCache, effectiveDialogId, msgId);
            touchedDialogs.add(effectiveDialogId);
            records.add(buildRecord(userId, effectiveDialogId, msg, nowSeconds, false));
        }

        if (records.isEmpty()) {
            return;
        }

        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.insertDeletedMessages(records);
            }
            if (userId != 0L && userId == cachedUserId) {
                for (int i = 0, size = records.size(); i < size; i++) {
                    AyuMessageRecord record = records.get(i);
                    putCachedId(deletedCache, record.dialogId, record.messageId);
                }
            }
        });

        for (Long updatedDialogId : touchedDialogs) {
            postHistoryUpdatedOnUi(updatedDialogId);
        }
    }

    public void onMessagesDeletedLocal(long dialogId, @NonNull List<Integer> messageIds) {
        if (messageIds.isEmpty()) {
            return;
        }
        long userId = getClientUserId();
        ensureCacheForUser(userId);
        ArrayList<Integer> idsCopy = new ArrayList<>(messageIds);
        boolean cacheChanged = removeIdsFromCache(dialogId, idsCopy);

        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.deleteMessagesForLocalRemoval(userId, dialogId, idsCopy);
            }
            if (userId == cachedUserId) {
                removeIdsFromCache(dialogId, idsCopy);
            }
        });

        if (cacheChanged) {
            postHistoryUpdatedOnUi(dialogId);
        }
    }

    private boolean removeIdsFromCache(long dialogId, @NonNull List<Integer> messageIds) {
        boolean cacheChanged = false;
        Set<Integer> deletedSet = deletedCache.get(dialogId);
        if (deletedSet != null) {
            for (int i = 0, size = messageIds.size(); i < size; i++) {
                if (deletedSet.remove(messageIds.get(i))) {
                    cacheChanged = true;
                }
            }
        }
        Set<Integer> editedSet = editedCache.get(dialogId);
        if (editedSet != null) {
            for (int i = 0, size = messageIds.size(); i < size; i++) {
                if (editedSet.remove(messageIds.get(i))) {
                    cacheChanged = true;
                }
            }
        }
        return cacheChanged;
    }

    public void onMessageEdited(
            long dialogId,
            @NonNull TLRPC.Message oldMessage,
            @NonNull TLRPC.Message newMessage
    ) {
        if (newMessage.edit_date <= 0) {
            return;
        }
        long userId = getClientUserId();
        ensureCacheForUser(userId);
        long effectiveDialogId = dialogId != 0L ? dialogId : MessageObject.getDialogId(oldMessage);
        if (effectiveDialogId == 0L) {
            effectiveDialogId = MessageObject.getDialogId(newMessage);
        }

        if (!isEligibleEditedMessage(effectiveDialogId, userId, oldMessage, newMessage, false)) {
            return;
        }

        int msgId = getEffectiveMessageId(oldMessage);
        putCachedId(editedCache, effectiveDialogId, msgId);

        int nowSeconds = getCurrentTimeSeconds();
        AyuMessageRecord record = buildRecord(userId, effectiveDialogId, oldMessage, nowSeconds, true);

        final long finalDialogId = effectiveDialogId;
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.insertEditedMessage(record);
            }
            if (userId != 0L && userId == cachedUserId) {
                putCachedId(editedCache, finalDialogId, msgId);
            }
        });

        postHistoryUpdatedOnUi(effectiveDialogId);
    }

    public boolean shouldKeepOldMediaOnEdit(
            @NonNull TLRPC.Message oldMessage,
            @NonNull TLRPC.Message newMessage
    ) {
        if (newMessage.edit_date <= 0 || !hasSubstantialMedia(oldMessage)) {
            return false;
        }
        long userId = getClientUserId();
        long effectiveDialogId = MessageObject.getDialogId(oldMessage);
        if (effectiveDialogId == 0L) {
            effectiveDialogId = MessageObject.getDialogId(newMessage);
        }
        return isEligibleEditedMessage(effectiveDialogId, userId, oldMessage, newMessage, true);
    }

    private boolean isEligibleEditedMessage(
            long effectiveDialogId,
            long userId,
            @NonNull TLRPC.Message oldMessage,
            @NonNull TLRPC.Message newMessage,
            boolean requireMediaChanged
    ) {
        AyuSettingsModel settings = AyuConfig.getSettings();
        if (!settings.getSaveMessagesHistory()) {
            return false;
        }
        boolean isOutgoingSelf = isOutgoingSelfMessage(oldMessage, userId);
        boolean isEditHide = newMessage.edit_hide;
        boolean isEphemeral = MessageObject.isEphemeral(oldMessage) || MessageObject.isEphemeral(newMessage);
        boolean messageHasTtl = hasTtl(oldMessage) || hasTtl(newMessage);
        boolean messageForbidsSaving = forbidsSaving(effectiveDialogId, oldMessage)
                || forbidsSaving(effectiveDialogId, newMessage);
        boolean isBot = isBotDialog(effectiveDialogId);

        if (isOutgoingSelf || isEditHide || isEphemeral || messageHasTtl || messageForbidsSaving) {
            return false;
        }
        if (isBot && !settings.getSaveForBots()) {
            return false;
        }
        boolean sameMedia = isSameMedia(oldMessage, newMessage);
        if (requireMediaChanged && sameMedia) {
            return false;
        }
        boolean sameEntities = areEntitiesEqual(oldMessage.entities, newMessage.entities);
        if (isWebPagePreviewOnlyRefresh(oldMessage, newMessage, sameEntities)) {
            return false;
        }
        if (requireMediaChanged) {
            return true;
        }
        return AyuHistoryPolicy.shouldSaveEditedMessage(
                settings,
                isOutgoingSelf,
                isEditHide,
                isEphemeral,
                oldMessage.message,
                newMessage.message,
                sameEntities,
                sameMedia,
                isBot,
                messageHasTtl,
                messageForbidsSaving
        );
    }

    public void preloadDialogCache(long dialogId) {
        if (dialogId == 0L) {
            return;
        }
        long userIdSnapshot = getClientUserId();
        ensureCacheForUser(userIdSnapshot);
        boolean shouldLoad;
        synchronized (cacheStateLock) {
            touchDialogLru(dialogId);
            shouldLoad = preloadedDialogs.add(dialogId);
        }
        if (!shouldLoad) {
            return;
        }
        ayuHistoryQueue.postRunnable(() -> {
            long userId = getClientUserId();
            if (userId == 0L) {
                preloadedDialogs.remove(dialogId);
                return;
            }
            ensureCacheForUser(userId);
            if (!preloadedDialogs.contains(dialogId)) {
                return;
            }
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db == null) {
                preloadedDialogs.remove(dialogId);
                return;
            }
            Set<Integer> deletedIds = db.getDeletedMessageIds(userId, dialogId);
            Set<Integer> editedIds = db.getEditedMessageIds(userId, dialogId);
            if (userId != cachedUserId || !preloadedDialogs.contains(dialogId)) {
                return;
            }
            boolean hasAny = false;
            if (!deletedIds.isEmpty()) {
                touchDialogLru(dialogId);
                deletedCache
                        .computeIfAbsent(dialogId, k -> ConcurrentHashMap.newKeySet())
                        .addAll(deletedIds);
                hasAny = true;
            }
            if (!editedIds.isEmpty()) {
                touchDialogLru(dialogId);
                editedCache
                        .computeIfAbsent(dialogId, k -> ConcurrentHashMap.newKeySet())
                        .addAll(editedIds);
                hasAny = true;
            }
            if (hasAny) {
                postHistoryUpdatedOnUi(dialogId);
            }
        });
    }

    public void getEditHistory(
            long dialogId,
            int messageId,
            @NonNull Utilities.Callback<List<AyuMessageRecord>> callback
    ) {
        long userId = getClientUserId();
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            List<AyuMessageRecord> result = db != null
                    ? db.getEditedMessages(userId, dialogId, messageId)
                    : Collections.emptyList();
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    public void getDeletedMessages(
            long dialogId,
            long topicId,
            @Nullable String searchQuery,
            int limit,
            int offset,
            @NonNull Utilities.Callback<List<AyuMessageRecord>> callback
    ) {
        long userId = getClientUserId();
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            List<AyuMessageRecord> result = db != null
                    ? db.getDeletedMessages(userId, dialogId, topicId, searchQuery, limit, offset)
                    : Collections.emptyList();
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    public void getHistoryStats(@NonNull Utilities.Callback<AyuHistoryStats> callback) {
        long userId = getClientUserId();
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            AyuHistoryStats stats = db != null ? db.getStats(userId) : AyuHistoryStats.EMPTY;
            AndroidUtilities.runOnUIThread(() -> callback.run(stats));
        });
    }

    public void clearDeletedMessages(long dialogId, long topicId, @Nullable Runnable onDone) {
        long userId = getClientUserId();
        ensureCacheForUser(userId);
        if (topicId == 0L) {
            deletedCache.remove(dialogId);
            preloadedDialogs.remove(dialogId);
        }
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.clearDeletedMessages(userId, dialogId, topicId);
            }
            if (topicId == 0L) {
                deletedCache.remove(dialogId);
                preloadedDialogs.remove(dialogId);
            } else if (userId == cachedUserId) {
                if (db != null && preloadedDialogs.contains(dialogId)) {
                    Set<Integer> remaining = db.getDeletedMessageIds(userId, dialogId);
                    if (remaining.isEmpty()) {
                        deletedCache.remove(dialogId);
                    } else {
                        Set<Integer> fresh = ConcurrentHashMap.newKeySet();
                        fresh.addAll(remaining);
                        touchDialogLru(dialogId);
                        deletedCache.put(dialogId, fresh);
                    }
                } else {
                    deletedCache.remove(dialogId);
                    preloadedDialogs.remove(dialogId);
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter.getInstance(currentAccount)
                        .postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, dialogId);
                if (onDone != null) {
                    onDone.run();
                }
            });
        });
    }

    public void clearAllHistory(@Nullable Runnable onDone) {
        clearCachesLocked();
        long userId = getClientUserId();
        ayuHistoryQueue.postRunnable(() -> {
            AyuHistoryDatabase db = AyuHistoryDatabase.getInstance();
            if (db != null) {
                db.clearAllHistory(userId);
            }
            clearCachesLocked();
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter.getInstance(currentAccount)
                        .postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
                if (onDone != null) {
                    onDone.run();
                }
            });
        });
    }

    private void clearCachesLocked() {
        synchronized (cacheStateLock) {
            deletedCache.clear();
            editedCache.clear();
            preloadedDialogs.clear();
            dialogLru.clear();
        }
    }

    private void postHistoryUpdatedOnUi(long dialogId) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(currentAccount)
                .postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, dialogId));
    }

    private long getClientUserId() {
        return UserConfig.getInstance(currentAccount).getClientUserId();
    }

    private int getCurrentTimeSeconds() {
        try {
            int serverTime = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            if (serverTime > 0) {
                return serverTime;
            }
        } catch (Exception ignored) {
        }
        return (int) (System.currentTimeMillis() / 1000L);
    }

    private static int getEffectiveMessageId(@NonNull TLRPC.Message message) {
        return message.realId != 0 ? message.realId : message.id;
    }

    private static boolean isOutgoingSelfMessage(@NonNull TLRPC.Message message, long selfUserId) {
        if (message.post) {
            return false;
        }
        if (message.out) {
            return true;
        }
        return selfUserId != 0L
                && message.from_id != null
                && message.from_id.user_id != 0L
                && message.from_id.user_id == selfUserId;
    }

    private long resolveTopicId(@NonNull TLRPC.Message message, long dialogId) {
        try {
            int forumFlags = 0;
            if (DialogObject.isChatDialog(dialogId)) {
                TLRPC.Chat chat = MessagesController.getInstance(currentAccount).getChat(-dialogId);
                if (chat != null) {
                    if (chat.forum) {
                        forumFlags |= MessagesStorage.FORUM_TYPE_CHAT;
                    }
                    if (chat.monoforum) {
                        forumFlags |= MessagesStorage.FORUM_TYPE_DIRECT;
                    }
                }
            }
            return MessageObject.getTopicId(currentAccount, message, forumFlags);
        } catch (Exception e) {
            FileLog.e("AyuMessagesController: resolveTopicId failed", e);
            return 0L;
        }
    }

    @NonNull
    private AyuMessageRecord buildRecord(
            long userId,
            long dialogId,
            @NonNull TLRPC.Message msg,
            int nowSeconds,
            boolean isEdit
    ) {
        AyuMessageRecord record = new AyuMessageRecord();
        record.userId = userId;
        record.dialogId = dialogId;
        record.groupedId = msg.grouped_id;
        record.peerId = msg.peer_id != null ? DialogObject.getPeerDialogId(msg.peer_id) : dialogId;
        record.fromId = msg.from_id != null
                ? DialogObject.getPeerDialogId(msg.from_id)
                : (msg.out ? userId : dialogId);
        record.topicId = resolveTopicId(msg, dialogId);
        record.messageId = getEffectiveMessageId(msg);
        record.date = msg.date;
        record.flags = msg.flags;
        record.editDate = isEdit ? (msg.edit_date != 0 ? msg.edit_date : (msg.date != 0 ? msg.date : nowSeconds)) : msg.edit_date;
        record.views = msg.views;

        if (msg.fwd_from != null) {
            record.fwdFlags = msg.fwd_from.flags;
            record.fwdFromId = msg.fwd_from.from_id != null
                    ? DialogObject.getPeerDialogId(msg.fwd_from.from_id)
                    : 0L;
            record.fwdName = msg.fwd_from.from_name;
            record.fwdDate = msg.fwd_from.date;
            record.fwdPostAuthor = msg.fwd_from.post_author;
        }

        if (msg.reply_to != null) {
            record.replyFlags = msg.reply_to.flags;
            record.replyMessageId = msg.reply_to.reply_to_msg_id;
            record.replyPeerId = msg.reply_to.reply_to_peer_id != null
                    ? DialogObject.getPeerDialogId(msg.reply_to.reply_to_peer_id)
                    : 0L;
            record.replyTopId = msg.reply_to.reply_to_top_id;
            record.replyForumTopic = msg.reply_to.forum_topic;
            record.replySerialized = AyuMessageRecord.serializeObject(msg.reply_to);
        }

        record.entityCreateDate = nowSeconds;
        record.text = msg.message != null ? msg.message : "";
        record.textEntities = AyuMessageRecord.serializeEntities(msg.entities);
        record.mediaPath = msg.attachPath != null ? msg.attachPath : "";

        TLRPC.Document doc = MessageObject.getDocument(msg);
        TLRPC.Photo photo = MessageObject.getPhoto(msg);
        if (doc != null) {
            record.documentType = 1;
            record.mimeType = doc.mime_type;
            record.documentSerialized = AyuMessageRecord.serializeObject(doc);
        } else if (photo != null) {
            record.documentType = 2;
            record.mimeType = "image/jpeg";
            record.documentSerialized = AyuMessageRecord.serializeObject(photo);
        } else if (hasSubstantialMedia(msg)) {
            record.documentType = 3;
        }

        record.messageSerialized = AyuMessageRecord.serializeMessage(msg);
        return record;
    }

    private static boolean hasSubstantialMedia(@Nullable TLRPC.Message message) {
        return message != null
                && message.media != null
                && !(message.media instanceof TLRPC.TL_messageMediaEmpty);
    }

    private boolean isBotDialog(long dialogId) {
        if (!DialogObject.isUserDialog(dialogId)) {
            return false;
        }
        TLRPC.User user = MessagesController.getInstance(currentAccount).getUser(dialogId);
        return user != null && user.bot;
    }

    private static boolean hasTtl(@NonNull TLRPC.Message message) {
        return message.ttl > 0
                || message.ttl_period > 0
                || (message.media != null && message.media.ttl_seconds > 0);
    }

    private boolean forbidsSaving(long dialogId, @NonNull TLRPC.Message message) {
        if (message.noforwards) {
            return true;
        }
        MessagesController mc = MessagesController.getInstance(currentAccount);
        if (DialogObject.isChatDialog(dialogId)) {
            TLRPC.Chat chat = mc.getChat(-dialogId);
            return chat != null && chat.noforwards;
        }
        if (DialogObject.isUserDialog(dialogId)) {
            return mc.isUserNoForwards(dialogId);
        }
        return false;
    }

    private static boolean isWebPagePreviewOnlyRefresh(
            @NonNull TLRPC.Message oldMessage,
            @NonNull TLRPC.Message newMessage,
            boolean sameEntities
    ) {
        return oldMessage.edit_date == newMessage.edit_date
                && TextUtils.equals(oldMessage.message, newMessage.message)
                && sameEntities
                && oldMessage.media instanceof TLRPC.TL_messageMediaWebPage
                && newMessage.media instanceof TLRPC.TL_messageMediaWebPage;
    }

    private static boolean areEntitiesEqual(
            @Nullable ArrayList<TLRPC.MessageEntity> first,
            @Nullable ArrayList<TLRPC.MessageEntity> second
    ) {
        int size1 = first == null ? 0 : first.size();
        int size2 = second == null ? 0 : second.size();
        if (size1 == 0 && size2 == 0) {
            return true;
        }
        if (size1 != size2) {
            return false;
        }
        byte[] bytes1 = AyuMessageRecord.serializeEntities(first);
        byte[] bytes2 = AyuMessageRecord.serializeEntities(second);
        return Arrays.equals(bytes1, bytes2);
    }

    private static boolean isSameMedia(
            @NonNull TLRPC.Message oldMessage,
            @NonNull TLRPC.Message newMessage
    ) {
        boolean oldHas = hasSubstantialMedia(oldMessage);
        boolean newHas = hasSubstantialMedia(newMessage);
        if (!oldHas && !newHas) {
            return true;
        }
        if (oldHas != newHas) {
            return false;
        }

        if (oldMessage.media instanceof TLRPC.TL_messageMediaPhoto
                && newMessage.media instanceof TLRPC.TL_messageMediaPhoto
                && oldMessage.media.photo != null
                && newMessage.media.photo != null) {
            return oldMessage.media.photo.id == newMessage.media.photo.id;
        }
        if (oldMessage.media instanceof TLRPC.TL_messageMediaDocument
                && newMessage.media instanceof TLRPC.TL_messageMediaDocument
                && oldMessage.media.document != null
                && newMessage.media.document != null) {
            return oldMessage.media.document.id == newMessage.media.document.id;
        }
        if (oldMessage.media instanceof TLRPC.TL_messageMediaWebPage
                && newMessage.media instanceof TLRPC.TL_messageMediaWebPage) {
            TLRPC.WebPage wp1 = oldMessage.media.webpage;
            TLRPC.WebPage wp2 = newMessage.media.webpage;
            if (wp1 == null && wp2 == null) {
                return true;
            }
            if (wp1 == null || wp2 == null) {
                return false;
            }
            return wp1.id == wp2.id && TextUtils.equals(wp1.url, wp2.url);
        }

        TLRPC.Photo oldPhoto = MessageObject.getPhoto(oldMessage);
        TLRPC.Photo newPhoto = MessageObject.getPhoto(newMessage);
        if (oldPhoto != null && newPhoto != null) {
            return oldPhoto.id == newPhoto.id;
        }
        TLRPC.Document oldDoc = MessageObject.getDocument(oldMessage);
        TLRPC.Document newDoc = MessageObject.getDocument(newMessage);
        if (oldDoc != null && newDoc != null) {
            return oldDoc.id == newDoc.id;
        }

        if (oldMessage.media.getClass() != newMessage.media.getClass()) {
            return false;
        }
        byte[] b1 = AyuMessageRecord.serializeObject(oldMessage.media);
        byte[] b2 = AyuMessageRecord.serializeObject(newMessage.media);
        return Arrays.equals(b1, b2);
    }
}
