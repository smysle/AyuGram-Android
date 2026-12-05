package one.ayugram.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;

import java.util.ArrayList;

/**
 * Record stored in {@code DeletedMessage} and {@code EditedMessage} tables of {@code ayu_data.db}.
 * Mirrors AyuGram Desktop's 33-column core schema plus an Android-specific {@code messageSerialized} blob.
 */
public class AyuMessageRecord {
    public long fakeId;
    public long userId;
    public long dialogId;
    public long groupedId;
    public long peerId;
    public long fromId;
    public long topicId;

    public int messageId;
    public int date;
    public int flags;
    public int editDate;
    public int views;
    public int entityCreateDate;
    public int documentType;

    public int fwdFlags;
    public long fwdFromId;
    public String fwdName;
    public int fwdDate;
    public String fwdPostAuthor;

    public int replyFlags;
    public int replyMessageId;
    public long replyPeerId;
    public int replyTopId;
    public boolean replyForumTopic;
    public byte[] replySerialized;

    public String text;
    public String mediaPath;
    public String hqThumbPath;
    public String mimeType;

    public byte[] textEntities;
    public byte[] documentSerialized;
    public byte[] thumbsSerialized;
    public byte[] documentAttributesSerialized;
    public byte[] messageSerialized;

    @NonNull
    public ArrayList<TLRPC.MessageEntity> deserializeEntities() {
        if (textEntities == null || textEntities.length == 0) {
            return new ArrayList<>();
        }
        SerializedData sd = null;
        try {
            sd = new SerializedData(textEntities);
            ArrayList<TLRPC.MessageEntity> result = Vector.deserialize(
                    sd,
                    TLRPC.MessageEntity::TLdeserialize,
                    false
            );
            return result != null ? result : new ArrayList<>();
        } catch (Throwable t) {
            FileLog.e("AyuMessageRecord: failed to deserialize entities", t);
            return new ArrayList<>();
        } finally {
            if (sd != null) {
                sd.cleanup();
            }
        }
    }

    @Nullable
    public TLRPC.Message deserializeMessage(long selfUserId) {
        if (messageSerialized == null || messageSerialized.length == 0) {
            return null;
        }
        SerializedData sd = null;
        try {
            sd = new SerializedData(messageSerialized);
            int constructor = sd.readInt32(false);
            TLRPC.Message msg = TLRPC.Message.TLdeserialize(sd, constructor, false);
            if (msg != null) {
                msg.readAttachPath(sd, selfUserId);
            }
            return msg;
        } catch (Throwable t) {
            FileLog.e("AyuMessageRecord: failed to deserialize message", t);
            return null;
        } finally {
            if (sd != null) {
                sd.cleanup();
            }
        }
    }

    @Nullable
    public static byte[] serializeEntities(@Nullable ArrayList<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) {
            return null;
        }
        SerializedData sd = null;
        try {
            sd = new SerializedData();
            Vector.serialize(sd, entities);
            return sd.toByteArray();
        } catch (Throwable t) {
            FileLog.e("AyuMessageRecord: failed to serialize entities", t);
            return null;
        } finally {
            if (sd != null) {
                sd.cleanup();
            }
        }
    }

    @Nullable
    public static byte[] serializeMessage(@Nullable TLRPC.Message message) {
        if (message == null || message.peer_id == null) {
            return null;
        }
        if (message instanceof TLRPC.TL_messageService && message.action == null) {
            return null;
        }
        SerializedData sd = null;
        try {
            MessageObject.normalizeFlags(message);
            if (message.fwd_from == null) {
                message.flags &= ~TLObject.FLAG_2;
            }
            if (message.entities == null) {
                message.flags &= ~TLObject.FLAG_7;
            }
            if (message.post_author == null) {
                message.flags &= ~TLObject.FLAG_16;
            }
            if (message.restriction_reason == null) {
                message.flags &= ~TLObject.FLAG_22;
            }
            if (message.saved_peer_id == null) {
                message.flags &= ~TLObject.FLAG_28;
            }
            if (message.factcheck == null) {
                message.flags2 &= ~TLObject.FLAG_3;
            }
            if (message.summary_from_language == null) {
                message.flags2 &= ~TLObject.FLAG_11;
            }
            if (message.message == null) {
                message.message = "";
            }
            sd = new SerializedData();
            message.serializeToStream(sd);
            return sd.toByteArray();
        } catch (Throwable t) {
            FileLog.e("AyuMessageRecord: failed to serialize message", t);
            return null;
        } finally {
            if (sd != null) {
                sd.cleanup();
            }
        }
    }

    @Nullable
    public static byte[] serializeObject(@Nullable TLObject object) {
        if (object == null) {
            return null;
        }
        SerializedData sd = null;
        try {
            sd = new SerializedData();
            object.serializeToStream(sd);
            return sd.toByteArray();
        } catch (Throwable t) {
            FileLog.e("AyuMessageRecord: failed to serialize TLObject", t);
            return null;
        } finally {
            if (sd != null) {
                sd.cleanup();
            }
        }
    }
}
