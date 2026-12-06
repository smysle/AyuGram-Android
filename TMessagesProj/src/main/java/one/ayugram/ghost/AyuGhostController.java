package one.ayugram.ghost;

import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.RequestDelegateTimestamp;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.AlertDialog;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuGhostAccountSettings;
import one.ayugram.core.AyuGhostPolicy;
import one.ayugram.core.GhostDecision;
import one.ayugram.core.GhostRequestKind;

/**
 * Per-account Ghost Mode controller implementing network interception, offline packet
 * debouncing, read-bypass propagation across {@link Utilities#stageQueue}, scheduled sends,
 * sound inversion, and pre-story Ghost Mode suggestions.
 */
public final class AyuGhostController {
    private static final String GHOST_ERROR_TEXT = "AYU_GHOST";
    private static final int GHOST_ERROR_CODE = -1;

    private static final AtomicReferenceArray<AyuGhostController> INSTANCES =
            new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);

    private static final class CachedAccountKey {
        final long userId;
        final String key;

        CachedAccountKey(long userId, @NonNull String key) {
            this.userId = userId;
            this.key = key;
        }
    }

    private final int currentAccount;
    private volatile CachedAccountKey cachedAccountKey = new CachedAccountKey(0L, "0");

    // Re-entrant read bypass depth on caller thread, paired with a FIFO stageQueue barrier so
    // async read tasks posted by MessagesController.markDialogAsRead inherit the bypass safely.
    private final ThreadLocal<Integer> readBypassDepth = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return 0;
        }
    };
    private int stageQueueBypassDepth = 0;

    // Synchronized identity-based set for requests marked bypassed across thread hops.
    private final Set<TLObject> bypassedRequests = Collections.newSetFromMap(new IdentityHashMap<>());

    // Offline packet debounce/retry state — accessed exclusively on Utilities.stageQueue.
    private boolean offlinePending = false;
    private int offlineInFlightReqId = 0;
    private int offlineRetryCount = 0;
    private long offlineFloodWaitUntilMs = 0L;
    private final Runnable offlineTimerRunnable = this::sendOfflinePacketNow;

    // Story Ghost Mode suggestion state (UI thread).
    private volatile boolean disableGhostOnStoryClose = false;
    private volatile AyuGhostAccountSettings previousGhostSettingsBeforeStory;
    private volatile String previousGhostScopeKey;
    private WeakReference<AlertDialog> activeStoryPromptDialog;

    private AyuGhostController(int currentAccount) {
        this.currentAccount = currentAccount;
    }

    @NonNull
    public static AyuGhostController getInstance(int currentAccount) {
        int account = (currentAccount >= 0 && currentAccount < UserConfig.MAX_ACCOUNT_COUNT)
                ? currentAccount
                : UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            account = 0;
        }
        AyuGhostController instance = INSTANCES.get(account);
        if (instance == null) {
            synchronized (AyuGhostController.class) {
                instance = INSTANCES.get(account);
                if (instance == null) {
                    instance = new AyuGhostController(account);
                    INSTANCES.set(account, instance);
                }
            }
        }
        return instance;
    }

    @NonNull
    private String getCachedAccountKey() {
        long uid = UserConfig.getInstance(currentAccount).getClientUserId();
        CachedAccountKey cached = cachedAccountKey;
        if (cached.userId == uid) {
            return cached.key;
        }
        String key = String.valueOf(uid);
        cachedAccountKey = new CachedAccountKey(uid, key);
        return key;
    }

    @NonNull
    public AyuGhostAccountSettings getAccountSettings() {
        return AyuConfig.getGhostAccountSettings(getCachedAccountKey());
    }

    public boolean isGhostModeActive() {
        return getAccountSettings().isGhostModeActive();
    }

    public boolean isUiMasterSwitchChecked() {
        return getAccountSettings().isUiMasterSwitchChecked();
    }

    public boolean shouldSendReadMessages() {
        return getAccountSettings().getSendReadMessages();
    }

    public boolean shouldSendReadStories() {
        return getAccountSettings().getSendReadStories();
    }

    public boolean shouldSendUploadProgress() {
        return getAccountSettings().getSendUploadProgress();
    }

    public boolean shouldSendOfflineAfterOnline() {
        return getAccountSettings().getSendOfflinePacketAfterOnline();
    }

    public boolean shouldMarkReadAfterAction() {
        return getAccountSettings().getMarkReadAfterAction();
    }

    public boolean isUseScheduledMessages() {
        return getAccountSettings().isUseScheduledMessages();
    }

    public void setGhostModeEnabled(boolean enabled) {
        AyuGhostAccountSettings prev = getAccountSettings();
        AyuGhostAccountSettings updated = prev.withGhostModeEnabled(enabled);
        AyuConfig.updateGhostAccountSettings(getCachedAccountKey(), updated);
        if (enabled && updated.getSendOfflinePacketAfterOnline()) {
            scheduleOfflinePacket();
        } else if (!updated.getSendOfflinePacketAfterOnline()) {
            cancelOfflinePacket();
        }
        notifyGhostModeChanged();
    }

    public void toggleGhostMode() {
        setGhostModeEnabled(!isUiMasterSwitchChecked());
    }

    public void updateAccountSettings(@NonNull AyuGhostAccountSettings settings) {
        AyuGhostAccountSettings prev = getAccountSettings();
        AyuConfig.updateGhostAccountSettings(getCachedAccountKey(), settings);
        boolean prevOffline = prev.getSendOfflinePacketAfterOnline();
        boolean nextOffline = settings.getSendOfflinePacketAfterOnline();
        if (prevOffline != nextOffline) {
            if (nextOffline) {
                scheduleOfflinePacket();
            } else {
                cancelOfflinePacket();
            }
        }
        notifyGhostModeChanged();
    }

    public void reconcileOfflineSchedule() {
        if (!shouldSendOfflineAfterOnline()) {
            cancelOfflinePacket();
        } else if (isGhostModeActive()) {
            scheduleOfflinePacket();
        }
        notifyGhostModeChanged();
    }

    private void notifyGhostModeChanged() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(
                        NotificationCenter.ayuGhostModeChanged,
                        currentAccount
                )
        );
    }

    public void runWithReadBypass(@NonNull Runnable action) {
        Integer prev = readBypassDepth.get();
        int depth = prev != null ? prev : 0;
        readBypassDepth.set(depth + 1);
        Utilities.stageQueue.postRunnable(() -> stageQueueBypassDepth++);
        try {
            action.run();
        } finally {
            if (depth <= 0) {
                readBypassDepth.remove();
            } else {
                readBypassDepth.set(depth);
            }
            Utilities.stageQueue.postRunnable(() -> {
                if (stageQueueBypassDepth > 0) {
                    stageQueueBypassDepth--;
                }
            });
        }
    }

    public boolean isReadBypassed() {
        Integer depth = readBypassDepth.get();
        if (depth != null && depth > 0) {
            return true;
        }
        return Thread.currentThread() == Utilities.stageQueue && stageQueueBypassDepth > 0;
    }

    private static boolean isReadBypassKind(@NonNull GhostRequestKind kind) {
        return kind == GhostRequestKind.READ_HISTORY
                || kind == GhostRequestKind.READ_MESSAGE_CONTENTS;
    }

    public void markRequestBypassed(@NonNull TLObject request) {
        if (!isReadBypassKind(classifyRequest(request))) {
            return;
        }
        synchronized (bypassedRequests) {
            bypassedRequests.add(request);
        }
    }

    public boolean consumeBypassedRequest(@NonNull TLObject request) {
        synchronized (bypassedRequests) {
            return bypassedRequests.remove(request);
        }
    }

    public boolean interceptOutgoingRequest(
            @NonNull TLObject request,
            @Nullable RequestDelegate onComplete,
            @Nullable RequestDelegateTimestamp onCompleteTimestamp
    ) {
        final boolean bypassed = consumeBypassedRequest(request);
        final GhostRequestKind kind = classifyRequest(request);
        final boolean effectiveBypass = isReadBypassKind(kind) && (bypassed || isReadBypassed());
        final AyuGhostAccountSettings settings = getAccountSettings();
        final GhostDecision decision = AyuGhostPolicy.evaluateRequest(settings, kind, effectiveBypass, false);

        switch (decision) {
            case BLOCK_WITH_ERROR:
                dispatchSyntheticCallback(onComplete, onCompleteTimestamp, null, createGhostError());
                return true;
            case BLOCK_WITH_BOOL_TRUE:
                dispatchSyntheticCallback(onComplete, onCompleteTimestamp, new TLRPC.TL_boolTrue(), null);
                return true;
            case FORCE_OFFLINE:
                if (request instanceof TL_account.updateStatus) {
                    ((TL_account.updateStatus) request).offline = true;
                }
                return false;
            case DISABLE_VIEW_INCREMENT:
                if (request instanceof TLRPC.TL_messages_getMessagesViews) {
                    ((TLRPC.TL_messages_getMessagesViews) request).increment = false;
                }
                return false;
            case ALLOW:
            default:
                if (settings.getSendOfflinePacketAfterOnline() && isOnlineTriggeringRequest(request, kind, effectiveBypass)) {
                    scheduleOfflinePacket();
                }
                return false;
        }
    }

    @NonNull
    private GhostRequestKind classifyRequest(@NonNull TLObject request) {
        if (request instanceof TLRPC.TL_messages_readHistory
                || request instanceof TLRPC.TL_channels_readHistory
                || request instanceof TLRPC.TL_messages_readEncryptedHistory
                || request instanceof TLRPC.TL_messages_readDiscussion
                || request instanceof TLRPC.TL_messages_readSavedHistory
                || request instanceof TLRPC.TL_messages_readMentions
                || request instanceof TLRPC.TL_messages_readReactions
                || request instanceof TLRPC.TL_messages_readPollVotes) {
            return GhostRequestKind.READ_HISTORY;
        }
        if (request instanceof TLRPC.TL_messages_readMessageContents
                || request instanceof TLRPC.TL_channels_readMessageContents) {
            return GhostRequestKind.READ_MESSAGE_CONTENTS;
        }
        if (request instanceof TL_stories.TL_stories_readStories) {
            TL_stories.TL_stories_readStories req = (TL_stories.TL_stories_readStories) request;
            return isSelfInputPeer(req.peer) ? GhostRequestKind.OTHER : GhostRequestKind.READ_STORIES;
        }
        if (request instanceof TL_stories.TL_stories_incrementStoryViews) {
            TL_stories.TL_stories_incrementStoryViews req = (TL_stories.TL_stories_incrementStoryViews) request;
            return isSelfInputPeer(req.peer) ? GhostRequestKind.OTHER : GhostRequestKind.READ_STORIES;
        }
        if (request instanceof TLRPC.TL_messages_setTyping
                || request instanceof TLRPC.TL_messages_setEncryptedTyping) {
            return GhostRequestKind.SET_TYPING;
        }
        if (request instanceof TL_account.updateStatus) {
            TL_account.updateStatus req = (TL_account.updateStatus) request;
            return req.offline ? GhostRequestKind.UPDATE_STATUS_OFFLINE : GhostRequestKind.UPDATE_STATUS_ONLINE;
        }
        if (request instanceof TLRPC.TL_messages_getMessagesViews) {
            TLRPC.TL_messages_getMessagesViews req = (TLRPC.TL_messages_getMessagesViews) request;
            return req.increment ? GhostRequestKind.GET_MESSAGES_VIEWS : GhostRequestKind.OTHER;
        }
        return GhostRequestKind.OTHER;
    }

    private boolean isSelfInputPeer(@Nullable TLRPC.InputPeer peer) {
        if (peer == null) {
            return false;
        }
        if (peer instanceof TLRPC.TL_inputPeerSelf) {
            return true;
        }
        if (peer instanceof TLRPC.TL_inputPeerUser) {
            long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
            return selfId != 0 && peer.user_id == selfId;
        }
        return false;
    }

    private boolean isOnlineTriggeringRequest(@NonNull TLObject request, @NonNull GhostRequestKind kind, boolean isBypassed) {
        if (kind == GhostRequestKind.UPDATE_STATUS_OFFLINE) {
            return false;
        }
        if (kind == GhostRequestKind.UPDATE_STATUS_ONLINE) {
            return true;
        }
        if (kind == GhostRequestKind.READ_HISTORY) {
            return isBypassed || shouldSendReadMessages();
        }
        if (request instanceof TLRPC.TL_messages_sendMessage) {
            return ((TLRPC.TL_messages_sendMessage) request).schedule_date == 0;
        }
        if (request instanceof TLRPC.TL_messages_sendMedia) {
            return ((TLRPC.TL_messages_sendMedia) request).schedule_date == 0;
        }
        if (request instanceof TLRPC.TL_messages_sendMultiMedia) {
            return ((TLRPC.TL_messages_sendMultiMedia) request).schedule_date == 0;
        }
        if (request instanceof TLRPC.TL_messages_forwardMessages) {
            return ((TLRPC.TL_messages_forwardMessages) request).schedule_date == 0;
        }
        if (request instanceof TLRPC.TL_messages_sendInlineBotResult) {
            return ((TLRPC.TL_messages_sendInlineBotResult) request).schedule_date == 0;
        }
        if (request instanceof TLRPC.TL_messages_editMessage) {
            return ((TLRPC.TL_messages_editMessage) request).schedule_date == 0;
        }
        return request instanceof TLRPC.TL_messages_sendReaction
                || request instanceof TLRPC.TL_messages_sendPaidReaction
                || request instanceof TLRPC.TL_messages_sendVote
                || request instanceof TLRPC.TL_messages_startBot
                || request instanceof TLRPC.TL_messages_sendEncrypted
                || request instanceof TLRPC.TL_messages_sendEncryptedFile
                || request instanceof TLRPC.TL_messages_sendEncryptedMultiMedia
                || request instanceof TLRPC.TL_messages_sendEncryptedService;
    }

    @NonNull
    private static TLRPC.TL_error createGhostError() {
        TLRPC.TL_error error = new TLRPC.TL_error();
        error.code = GHOST_ERROR_CODE;
        error.text = GHOST_ERROR_TEXT;
        return error;
    }

    private static void dispatchSyntheticCallback(
            @Nullable RequestDelegate onComplete,
            @Nullable RequestDelegateTimestamp onCompleteTimestamp,
            @Nullable TLObject response,
            @Nullable TLRPC.TL_error error
    ) {
        if (onComplete == null && onCompleteTimestamp == null) {
            return;
        }
        Utilities.stageQueue.postRunnable(() -> {
            try {
                if (onComplete != null) {
                    onComplete.run(response, error);
                } else if (onCompleteTimestamp != null) {
                    onCompleteTimestamp.run(response, error, 0L);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    public void scheduleOfflinePacket() {
        if (!shouldSendOfflineAfterOnline()) {
            return;
        }
        Utilities.stageQueue.postRunnable(() -> {
            if (!shouldSendOfflineAfterOnline()) {
                cancelOfflinePacketOnStageQueue();
                return;
            }
            if (!UserConfig.getInstance(currentAccount).isClientActivated()) {
                return;
            }
            offlinePending = true;
            offlineRetryCount = 0;
            long now = SystemClock.elapsedRealtime();
            long delay = Math.max(AyuGhostPolicy.OFFLINE_DEBOUNCE_MS, Math.max(0L, offlineFloodWaitUntilMs - now));
            Utilities.stageQueue.cancelRunnable(offlineTimerRunnable);
            Utilities.stageQueue.postRunnable(offlineTimerRunnable, delay);
        });
    }

    private void cancelOfflinePacket() {
        Utilities.stageQueue.postRunnable(this::cancelOfflinePacketOnStageQueue);
    }

    private void cancelOfflinePacketOnStageQueue() {
        offlinePending = false;
        offlineRetryCount = 0;
        Utilities.stageQueue.cancelRunnable(offlineTimerRunnable);
        if (offlineInFlightReqId != 0) {
            ConnectionsManager.getInstance(currentAccount).cancelRequest(offlineInFlightReqId, true);
            offlineInFlightReqId = 0;
        }
    }

    private void sendOfflinePacketNow() {
        if (!offlinePending || !shouldSendOfflineAfterOnline() || !UserConfig.getInstance(currentAccount).isClientActivated()) {
            offlinePending = false;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now < offlineFloodWaitUntilMs) {
            Utilities.stageQueue.cancelRunnable(offlineTimerRunnable);
            Utilities.stageQueue.postRunnable(offlineTimerRunnable, offlineFloodWaitUntilMs - now);
            return;
        }
        if (offlineInFlightReqId != 0) {
            return;
        }

        final TL_account.updateStatus req = new TL_account.updateStatus();
        req.offline = true;
        offlinePending = false;
        final int[] reqId = new int[1];
        reqId[0] = ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
            if (offlineInFlightReqId != reqId[0]) {
                return;
            }
            offlineInFlightReqId = 0;
            if (error == null) {
                offlineRetryCount = 0;
                if (offlinePending && shouldSendOfflineAfterOnline()) {
                    long delayMs = Math.max(
                            AyuGhostPolicy.OFFLINE_DEBOUNCE_MS,
                            Math.max(0L, offlineFloodWaitUntilMs - SystemClock.elapsedRealtime())
                    );
                    Utilities.stageQueue.cancelRunnable(offlineTimerRunnable);
                    Utilities.stageQueue.postRunnable(offlineTimerRunnable, delayMs);
                }
                return;
            }
            if (!shouldSendOfflineAfterOnline()) {
                return;
            }
            long nowMs = SystemClock.elapsedRealtime();
            if (error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                int waitSeconds = Utilities.parseInt(error.text);
                if (waitSeconds > 0) {
                    long floodUntil = nowMs + (waitSeconds + 1L) * 1000L;
                    if (floodUntil > offlineFloodWaitUntilMs) {
                        offlineFloodWaitUntilMs = floodUntil;
                    }
                }
            }
            if (isRetryableOfflineError(error) && offlineRetryCount < AyuGhostPolicy.OFFLINE_MAX_RETRIES) {
                offlineRetryCount++;
                long backoff = Math.min(
                        AyuGhostPolicy.OFFLINE_RETRY_BASE_MS << Math.min(offlineRetryCount, 5),
                        AyuGhostPolicy.OFFLINE_RETRY_MAX_MS
                );
                long delayMs = Math.max(backoff, Math.max(0L, offlineFloodWaitUntilMs - nowMs));
                offlinePending = true;
                Utilities.stageQueue.cancelRunnable(offlineTimerRunnable);
                Utilities.stageQueue.postRunnable(offlineTimerRunnable, delayMs);
            }
        });
        offlineInFlightReqId = reqId[0];
    }

    private static boolean isRetryableOfflineError(@NonNull TLRPC.TL_error error) {
        if (GHOST_ERROR_TEXT.equals(error.text)) {
            return false;
        }
        if (error.code == 0 || error.code == -1 || error.code == 420 || error.code >= 500) {
            return true;
        }
        return error.text != null && (
                error.text.startsWith("FLOOD_WAIT_")
                        || error.text.contains("TIMEOUT")
                        || error.text.contains("FAILED")
        );
    }

    public void markReadAfterAction(long dialogId, long topicId, int maxMessageId) {
        if (dialogId == 0 || shouldSendReadMessages() || !shouldMarkReadAfterAction()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (shouldSendReadMessages() || !shouldMarkReadAfterAction()) {
                return;
            }
            final MessagesController messagesController = MessagesController.getInstance(currentAccount);
            final TLRPC.Dialog dialog = messagesController.dialogs_dict.get(dialogId);

            if (DialogObject.isEncryptedDialog(dialogId)) {
                int maxDate = (dialog != null && dialog.last_message_date > 0)
                        ? dialog.last_message_date
                        : ConnectionsManager.getInstance(currentAccount).getCurrentTime();
                int maxNeg = maxMessageId < 0
                        ? maxMessageId
                        : (dialog != null && dialog.top_message < 0 ? dialog.top_message : Integer.MIN_VALUE);
                if (maxDate > 0) {
                    runWithReadBypass(() ->
                            messagesController.markDialogAsRead(dialogId, 0, maxNeg, maxDate, false, 0, 0, true, 0)
                    );
                }
            } else {
                long effectiveTopicId = normalizeTopicId(messagesController, dialogId, topicId);
                int resolvedMaxId = maxMessageId;
                if (resolvedMaxId <= 0 && effectiveTopicId != 0 && !messagesController.isMonoForum(dialogId)) {
                    TLRPC.TL_forumTopic topic = messagesController.getTopicsController().findTopic(-dialogId, effectiveTopicId);
                    if (topic != null && topic.top_message > 0) {
                        resolvedMaxId = topic.top_message;
                    }
                }
                if (resolvedMaxId <= 0 && dialog != null && dialog.top_message > 0) {
                    resolvedMaxId = dialog.top_message;
                }
                if (resolvedMaxId > 0) {
                    final int finalMaxId = resolvedMaxId;
                    final long finalTopicId = effectiveTopicId;
                    runWithReadBypass(() ->
                            messagesController.markDialogAsRead(dialogId, finalMaxId, finalMaxId, 0, false, finalTopicId, 0, true, 0)
                    );
                } else {
                    sendDirectBypassedReadHistory(messagesController, dialogId, effectiveTopicId, dialog);
                }
            }

            if (shouldSendOfflineAfterOnline()) {
                scheduleOfflinePacket();
            }
        });
    }

    private long normalizeTopicId(@NonNull MessagesController messagesController, long dialogId, long topicId) {
        if (topicId == 0) {
            return 0;
        }
        long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        if (dialogId == selfId) {
            return 0;
        }
        if (messagesController.isMonoForum(dialogId)) {
            return topicId;
        }
        if (topicId < 0) {
            return 0;
        }
        if (messagesController.isForum(dialogId) || dialogId < 0) {
            return topicId;
        }
        TLRPC.User user = messagesController.getUser(dialogId);
        if (user != null && UserObject.isBotForum(user)) {
            return topicId;
        }
        return 0;
    }

    private void sendDirectBypassedReadHistory(
            @NonNull MessagesController messagesController,
            long dialogId,
            long topicId,
            @Nullable TLRPC.Dialog dialog
    ) {
        final TLRPC.InputPeer inputPeer = messagesController.getInputPeer(dialogId);
        if (inputPeer == null || inputPeer instanceof TLRPC.TL_inputPeerEmpty) {
            return;
        }
        final boolean isMonoForum = topicId != 0 && messagesController.isMonoForum(dialogId);
        final TLObject req;
        if (isMonoForum) {
            TLRPC.TL_messages_readSavedHistory r = new TLRPC.TL_messages_readSavedHistory();
            r.parent_peer = inputPeer;
            r.peer = messagesController.getInputPeer(topicId);
            r.max_id = 0;
            req = r;
        } else if (topicId != 0) {
            TLRPC.TL_messages_readDiscussion r = new TLRPC.TL_messages_readDiscussion();
            r.peer = inputPeer;
            r.msg_id = (int) topicId;
            r.read_max_id = Integer.MAX_VALUE;
            req = r;
        } else if (inputPeer instanceof TLRPC.TL_inputPeerChannel) {
            TLRPC.TL_channels_readHistory r = new TLRPC.TL_channels_readHistory();
            r.channel = messagesController.getInputChannel(-dialogId);
            r.max_id = 0;
            req = r;
        } else {
            TLRPC.TL_messages_readHistory r = new TLRPC.TL_messages_readHistory();
            r.peer = inputPeer;
            r.max_id = 0;
            req = r;
        }
        markRequestBypassed(req);
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
            if (error == null && response instanceof TLRPC.TL_messages_affectedMessages) {
                TLRPC.TL_messages_affectedMessages res = (TLRPC.TL_messages_affectedMessages) response;
                messagesController.processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
            }
        });
        if (dialog != null && (dialog.unread_count > 0 || dialog.unread_mark)) {
            dialog.unread_count = 0;
            if (dialog.unread_mark) {
                dialog.unread_mark = false;
                MessagesStorage.getInstance(currentAccount).setDialogUnread(dialog.id, false);
            }
            NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.updateInterfaces,
                    MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE
            );
            NotificationsController.getInstance(currentAccount).processReadMessages(null, dialogId, 0, Integer.MAX_VALUE, false);
        }
    }

    public boolean adjustSendNotify(boolean requestedNotify) {
        return AyuGhostPolicy.computeEffectiveNotify(getAccountSettings(), requestedNotify);
    }

    public int adjustScheduleDate(long peerDialogId, int requestedScheduleDate, boolean isVoiceOrRound, boolean isRetryOrQuickReply) {
        if (requestedScheduleDate != 0 || isRetryOrQuickReply || !isUseScheduledMessages()) {
            return requestedScheduleDate;
        }
        if (DialogObject.isEncryptedDialog(peerDialogId)) {
            return requestedScheduleDate;
        }
        boolean proxyEnabled = SharedConfig.isProxyEnabled();
        int baseDelay = isVoiceOrRound
                ? AyuGhostPolicy.VOICE_SCHEDULE_DELAY_SECONDS
                : AyuGhostPolicy.DEFAULT_SCHEDULE_DELAY_SECONDS;
        int nowSeconds = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
        return AyuGhostPolicy.computeScheduleDate(nowSeconds, baseDelay, proxyEnabled);
    }

    public boolean maybeSuggestGhostBeforeStory(
            @NonNull Context context,
            long storyPeerId,
            @NonNull Utilities.Callback<Boolean> openStoryAction,
            @Nullable Runnable onCancelled
    ) {
        final boolean isOwnStory = storyPeerId == UserConfig.getInstance(currentAccount).getClientUserId();
        if (!AyuGhostPolicy.shouldSuggestGhostBeforeStory(getAccountSettings(), isOwnStory)) {
            return false;
        }
        AlertDialog existing = activeStoryPromptDialog != null ? activeStoryPromptDialog.get() : null;
        if (existing != null && existing.isShowing()) {
            return true;
        }
        try {
            final boolean[] actionChosen = new boolean[] { false };
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(LocaleController.getString(R.string.AyuStoryGhostPromptTitle));
            builder.setMessage(LocaleController.getString(R.string.AyuStoryGhostPromptBody));
            builder.setPositiveButton(LocaleController.getString(R.string.AyuStoryGhostPromptEnable), (dialog, which) -> {
                actionChosen[0] = true;
                previousGhostSettingsBeforeStory = getAccountSettings();
                previousGhostScopeKey = AyuConfig.getGhostConfig().resolvedAccountKey(getCachedAccountKey());
                setGhostModeEnabled(true);
                disableGhostOnStoryClose = true;
                openStoryAction.run(Boolean.TRUE);
            });
            builder.setNegativeButton(LocaleController.getString(R.string.AyuStoryGhostPromptContinue), (dialog, which) -> {
                actionChosen[0] = true;
                disableGhostOnStoryClose = false;
                previousGhostSettingsBeforeStory = null;
                previousGhostScopeKey = null;
                openStoryAction.run(Boolean.FALSE);
            });
            builder.setOnDismissListener(d -> {
                if (activeStoryPromptDialog != null && activeStoryPromptDialog.get() == d) {
                    activeStoryPromptDialog = null;
                }
                if (!actionChosen[0] && onCancelled != null) {
                    onCancelled.run();
                }
            });
            AlertDialog alertDialog = builder.create();
            activeStoryPromptDialog = new WeakReference<>(alertDialog);
            alertDialog.show();
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    public void onStoryViewerClosed() {
        if (!disableGhostOnStoryClose) {
            return;
        }
        disableGhostOnStoryClose = false;
        AyuGhostAccountSettings prevSettings = previousGhostSettingsBeforeStory;
        String prevScope = previousGhostScopeKey;
        previousGhostSettingsBeforeStory = null;
        previousGhostScopeKey = null;
        String currentScope = AyuConfig.getGhostConfig().resolvedAccountKey(getCachedAccountKey());
        if (prevSettings != null && currentScope.equals(prevScope)) {
            updateAccountSettings(prevSettings);
        } else {
            setGhostModeEnabled(false);
        }
    }
}
