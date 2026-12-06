package one.ayugram.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import one.ayugram.core.AyuFilterApplyPlan;
import one.ayugram.core.AyuFilterBackupCodec;
import one.ayugram.core.AyuFilterExclusion;
import one.ayugram.core.AyuRegexFilter;

/**
 * Isolated SQLite database ({@code ayu_data.db}) storing Anti-Recall deleted messages
 * and message edit history revisions without touching Telegram's {@code cache4.db}.
 */
public final class AyuHistoryDatabase extends SQLiteOpenHelper {
    public static final String DATABASE_NAME = "ayu_data.db";
    public static final int DATABASE_VERSION = 2;

    public static final String TABLE_DELETED_MESSAGE = "DeletedMessage";
    public static final String TABLE_EDITED_MESSAGE = "EditedMessage";
    public static final String TABLE_DELETED_DIALOG = "DeletedDialog";
    public static final String TABLE_REGEX_FILTER = "RegexFilter";
    public static final String TABLE_REGEX_FILTER_EXCLUSION = "RegexFilterGlobalExclusion";

    private static final String MESSAGE_TABLE_COLUMNS =
            "fakeId INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "userId INTEGER NOT NULL, " +
            "dialogId INTEGER NOT NULL, " +
            "groupedId INTEGER NOT NULL DEFAULT 0, " +
            "peerId INTEGER NOT NULL DEFAULT 0, " +
            "fromId INTEGER NOT NULL DEFAULT 0, " +
            "topicId INTEGER NOT NULL DEFAULT 0, " +
            "messageId INTEGER NOT NULL, " +
            "date INTEGER NOT NULL DEFAULT 0, " +
            "flags INTEGER NOT NULL DEFAULT 0, " +
            "editDate INTEGER NOT NULL DEFAULT 0, " +
            "views INTEGER NOT NULL DEFAULT 0, " +
            "fwdFlags INTEGER NOT NULL DEFAULT 0, " +
            "fwdFromId INTEGER NOT NULL DEFAULT 0, " +
            "fwdName TEXT, " +
            "fwdDate INTEGER NOT NULL DEFAULT 0, " +
            "fwdPostAuthor TEXT, " +
            "replyFlags INTEGER NOT NULL DEFAULT 0, " +
            "replyMessageId INTEGER NOT NULL DEFAULT 0, " +
            "replyPeerId INTEGER NOT NULL DEFAULT 0, " +
            "replyTopId INTEGER NOT NULL DEFAULT 0, " +
            "replyForumTopic INTEGER NOT NULL DEFAULT 0, " +
            "replySerialized BLOB, " +
            "entityCreateDate INTEGER NOT NULL DEFAULT 0, " +
            "text TEXT, " +
            "textEntities BLOB, " +
            "mediaPath TEXT, " +
            "hqThumbPath TEXT, " +
            "documentType INTEGER NOT NULL DEFAULT 0, " +
            "documentSerialized BLOB, " +
            "thumbsSerialized BLOB, " +
            "documentAttributesSerialized BLOB, " +
            "mimeType TEXT, " +
            "messageSerialized BLOB";

    private static volatile AyuHistoryDatabase instance;

    private final Context appContext;

    private AyuHistoryDatabase(@NonNull Context context) {
        super(context.getApplicationContext(), DATABASE_NAME, null, DATABASE_VERSION);
        this.appContext = context.getApplicationContext();
    }

    public static synchronized void init(@NonNull Context context) {
        if (instance == null) {
            instance = new AyuHistoryDatabase(context.getApplicationContext());
        }
    }

    @Nullable
    public static AyuHistoryDatabase getInstance() {
        AyuHistoryDatabase db = instance;
        if (db == null) {
            Context ctx = ApplicationLoader.applicationContext;
            if (ctx != null) {
                init(ctx);
                db = instance;
            }
        }
        return db;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try {
            db.enableWriteAheadLogging();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: enableWriteAheadLogging failed", t);
        }
        execPragma(db, "PRAGMA busy_timeout=5000");
        execPragma(db, "PRAGMA synchronous=NORMAL");
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_DELETED_MESSAGE + " (" + MESSAGE_TABLE_COLUMNS + ")");
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_EDITED_MESSAGE + " (" + MESSAGE_TABLE_COLUMNS + ")");
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_DELETED_DIALOG + " (" +
                "fakeId INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "userId INTEGER NOT NULL, " +
                "dialogId INTEGER NOT NULL, " +
                "peerId INTEGER NOT NULL DEFAULT 0, " +
                "topMessage INTEGER NOT NULL DEFAULT 0, " +
                "lastMessageDate INTEGER NOT NULL DEFAULT 0, " +
                "flags INTEGER NOT NULL DEFAULT 0, " +
                "entityCreateDate INTEGER NOT NULL DEFAULT 0)"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_deleted_message_userId_dialogId_topicId_messageId " +
                "ON " + TABLE_DELETED_MESSAGE + " (userId, dialogId, topicId, messageId)"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_deleted_message_userId_dialogId_messageId " +
                "ON " + TABLE_DELETED_MESSAGE + " (userId, dialogId, messageId)"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_edited_message_userId_dialogId_messageId " +
                "ON " + TABLE_EDITED_MESSAGE + " (userId, dialogId, messageId)"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_deleted_dialog_userId_dialogId " +
                "ON " + TABLE_DELETED_DIALOG + " (userId, dialogId)"
        );

        createFilterTables(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createFilterTables(db);
        }
    }

    private static void createFilterTables(@NonNull SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_REGEX_FILTER + " (" +
                "id TEXT PRIMARY KEY, " +
                "text TEXT NOT NULL, " +
                "enabled INTEGER NOT NULL DEFAULT 1, " +
                "reversed INTEGER NOT NULL DEFAULT 0, " +
                "caseInsensitive INTEGER NOT NULL DEFAULT 0, " +
                "dialogId INTEGER)"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_regex_filter_dialogId " +
                "ON " + TABLE_REGEX_FILTER + " (dialogId)"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_REGEX_FILTER_EXCLUSION + " (" +
                "dialogId INTEGER NOT NULL, " +
                "filterId TEXT NOT NULL, " +
                "PRIMARY KEY (dialogId, filterId))"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_regex_exclusion_filterId " +
                "ON " + TABLE_REGEX_FILTER_EXCLUSION + " (filterId)"
        );
    }

    public long insertDeletedMessage(@NonNull AyuMessageRecord record) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            long existingId = findExistingDeletedFakeId(db, record.userId, record.dialogId, record.messageId);
            if (existingId > 0L) {
                return existingId;
            }
            return db.insert(TABLE_DELETED_MESSAGE, null, toContentValues(record));
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: insertDeletedMessage failed", t);
            return -1L;
        }
    }

    public void insertDeletedMessages(@NonNull List<AyuMessageRecord> records) {
        if (records.isEmpty()) {
            return;
        }
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            for (int i = 0, size = records.size(); i < size; i++) {
                AyuMessageRecord record = records.get(i);
                if (record == null) {
                    continue;
                }
                if (findExistingDeletedFakeId(db, record.userId, record.dialogId, record.messageId) <= 0L) {
                    db.insert(TABLE_DELETED_MESSAGE, null, toContentValues(record));
                }
            }
            db.setTransactionSuccessful();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: insertDeletedMessages failed", t);
        } finally {
            if (db != null) {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public long insertEditedMessage(@NonNull AyuMessageRecord record) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            return db.insert(TABLE_EDITED_MESSAGE, null, toContentValues(record));
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: insertEditedMessage failed", t);
            return -1L;
        }
    }

    public int deleteDeletedMessage(long userId, long dialogId, int messageId) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            return db.delete(
                    TABLE_DELETED_MESSAGE,
                    "userId = ? AND dialogId = ? AND messageId = ?",
                    new String[]{String.valueOf(userId), String.valueOf(dialogId), String.valueOf(messageId)}
            );
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: deleteDeletedMessage failed", t);
            return 0;
        }
    }

    public void deleteMessagesForLocalRemoval(long userId, long dialogId, @NonNull List<Integer> messageIds) {
        if (messageIds.isEmpty()) {
            return;
        }
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            String userArg = String.valueOf(userId);
            String dialogArg = String.valueOf(dialogId);
            for (int i = 0, size = messageIds.size(); i < size; i++) {
                Integer msgId = messageIds.get(i);
                if (msgId == null) {
                    continue;
                }
                String[] args = new String[]{userArg, dialogArg, String.valueOf(msgId)};
                db.delete(TABLE_DELETED_MESSAGE, "userId = ? AND dialogId = ? AND messageId = ?", args);
                db.delete(TABLE_EDITED_MESSAGE, "userId = ? AND dialogId = ? AND messageId = ?", args);
            }
            db.setTransactionSuccessful();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: deleteMessagesForLocalRemoval failed", t);
        } finally {
            if (db != null) {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @NonNull
    public Set<Integer> getDeletedMessageIds(long userId, long dialogId) {
        return queryDistinctMessageIds(TABLE_DELETED_MESSAGE, userId, dialogId);
    }

    @NonNull
    public Set<Integer> getEditedMessageIds(long userId, long dialogId) {
        return queryDistinctMessageIds(TABLE_EDITED_MESSAGE, userId, dialogId);
    }

    @NonNull
    public List<AyuMessageRecord> getEditedMessages(long userId, long dialogId, int messageId) {
        ArrayList<AyuMessageRecord> result = new ArrayList<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            String sql = "SELECT * FROM " + TABLE_EDITED_MESSAGE +
                    " WHERE userId = ? AND dialogId = ? AND messageId = ?" +
                    " ORDER BY fakeId ASC";
            String[] args = new String[]{
                    String.valueOf(userId),
                    String.valueOf(dialogId),
                    String.valueOf(messageId)
            };
            try (Cursor cursor = db.rawQuery(sql, args)) {
                while (cursor.moveToNext()) {
                    result.add(fromCursor(cursor));
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: getEditedMessages failed", t);
        }
        return result;
    }

    @NonNull
    public List<AyuMessageRecord> getDeletedMessages(
            long userId,
            long dialogId,
            long topicId,
            @Nullable String searchQuery,
            int limit,
            int offset
    ) {
        ArrayList<AyuMessageRecord> result = new ArrayList<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            StringBuilder sql = new StringBuilder(256);
            ArrayList<String> args = new ArrayList<>(6);

            sql.append("SELECT * FROM ").append(TABLE_DELETED_MESSAGE)
                    .append(" WHERE userId = ? AND dialogId = ?");
            args.add(String.valueOf(userId));
            args.add(String.valueOf(dialogId));

            if (topicId != 0L) {
                sql.append(" AND topicId = ?");
                args.add(String.valueOf(topicId));
            }

            if (searchQuery != null) {
                String trimmed = searchQuery.trim();
                if (!trimmed.isEmpty()) {
                    sql.append(" AND text LIKE ? ESCAPE '\\'");
                    args.add("%" + escapeLike(trimmed) + "%");
                }
            }

            int safeLimit = limit > 0 ? limit : 100;
            int safeOffset = Math.max(0, offset);
            sql.append(" ORDER BY fakeId DESC LIMIT ? OFFSET ?");
            args.add(String.valueOf(safeLimit));
            args.add(String.valueOf(safeOffset));

            try (Cursor cursor = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                while (cursor.moveToNext()) {
                    result.add(fromCursor(cursor));
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: getDeletedMessages failed", t);
        }
        return result;
    }

    @NonNull
    public AyuHistoryStats getStats(long userId) {
        try {
            SQLiteDatabase db = getReadableDatabase();
            String[] userArgs = new String[]{String.valueOf(userId)};
            int deletedCount = querySingleInt(
                    db,
                    "SELECT COUNT(*) FROM " + TABLE_DELETED_MESSAGE + " WHERE userId = ?",
                    userArgs
            );
            int editedCount = querySingleInt(
                    db,
                    "SELECT COUNT(*) FROM " + TABLE_EDITED_MESSAGE + " WHERE userId = ?",
                    userArgs
            );
            long sizeBytes = computeDatabaseSizeBytes();
            return new AyuHistoryStats(deletedCount, editedCount, sizeBytes);
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: getStats failed", t);
            return AyuHistoryStats.EMPTY;
        }
    }

    public int clearDeletedMessages(long userId, long dialogId) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            return db.delete(
                    TABLE_DELETED_MESSAGE,
                    "userId = ? AND dialogId = ?",
                    new String[]{String.valueOf(userId), String.valueOf(dialogId)}
            );
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: clearDeletedMessages failed", t);
            return 0;
        }
    }

    public void clearAllHistory(long userId) {
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            String[] args = new String[]{String.valueOf(userId)};
            db.delete(TABLE_DELETED_MESSAGE, "userId = ?", args);
            db.delete(TABLE_EDITED_MESSAGE, "userId = ?", args);
            db.delete(TABLE_DELETED_DIALOG, "userId = ?", args);
            db.setTransactionSuccessful();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: clearAllHistory failed", t);
        } finally {
            if (db != null) {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // M2 Regex Filter & Global Exclusion CRUD (v2 tables)
    // -------------------------------------------------------------------------

    @NonNull
    public List<AyuRegexFilter> getAllFilters() {
        ArrayList<AyuRegexFilter> result = new ArrayList<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            String sql = "SELECT id, text, enabled, reversed, caseInsensitive, dialogId FROM " + TABLE_REGEX_FILTER;
            try (Cursor cursor = db.rawQuery(sql, null)) {
                while (cursor.moveToNext()) {
                    String id = cursor.getString(0);
                    String text = cursor.getString(1);
                    boolean enabled = cursor.getInt(2) != 0;
                    boolean reversed = cursor.getInt(3) != 0;
                    boolean caseInsensitive = cursor.getInt(4) != 0;
                    Long dialogId = cursor.isNull(5) ? null : cursor.getLong(5);
                    if (id != null && text != null) {
                        result.add(new AyuRegexFilter(id, text, enabled, reversed, caseInsensitive, dialogId));
                    }
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: getAllFilters failed", t);
        }
        return result;
    }

    @NonNull
    public Set<AyuFilterExclusion> getAllExclusions() {
        LinkedHashSet<AyuFilterExclusion> result = new LinkedHashSet<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            String sql = "SELECT dialogId, filterId FROM " + TABLE_REGEX_FILTER_EXCLUSION;
            try (Cursor cursor = db.rawQuery(sql, null)) {
                while (cursor.moveToNext()) {
                    long dialogId = cursor.getLong(0);
                    String filterId = cursor.getString(1);
                    if (filterId != null) {
                        result.add(new AyuFilterExclusion(dialogId, filterId));
                    }
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: getAllExclusions failed", t);
        }
        return result;
    }

    public void upsertFilter(@NonNull AyuRegexFilter filter) {
        String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filter.getId());
        if (canonicalId == null) {
            FileLog.e("AyuHistoryDatabase: upsertFilter skipped invalid UUID " + filter.getId());
            return;
        }
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.insertWithOnConflict(
                    TABLE_REGEX_FILTER,
                    null,
                    toFilterContentValues(filter, canonicalId),
                    SQLiteDatabase.CONFLICT_REPLACE
            );
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: upsertFilter failed", t);
        }
    }

    public void deleteFilter(@NonNull String filterId) {
        String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filterId);
        String targetId = canonicalId != null ? canonicalId : filterId;
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            String[] args = new String[]{targetId};
            db.delete(TABLE_REGEX_FILTER_EXCLUSION, "filterId = ?", args);
            db.delete(TABLE_REGEX_FILTER, "id = ?", args);
            db.setTransactionSuccessful();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: deleteFilter failed", t);
        } finally {
            if (db != null) {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public void addExclusion(long dialogId, @NonNull String filterId) {
        String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filterId);
        if (canonicalId == null) {
            return;
        }
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues(2);
            cv.put("dialogId", dialogId);
            cv.put("filterId", canonicalId);
            db.insertWithOnConflict(TABLE_REGEX_FILTER_EXCLUSION, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: addExclusion failed", t);
        }
    }

    public void removeExclusion(long dialogId, @NonNull String filterId) {
        String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filterId);
        String targetId = canonicalId != null ? canonicalId : filterId;
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(
                    TABLE_REGEX_FILTER_EXCLUSION,
                    "dialogId = ? AND filterId = ?",
                    new String[]{String.valueOf(dialogId), targetId}
            );
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: removeExclusion failed", t);
        }
    }

    public void applyFilterBackupPlan(@NonNull AyuFilterApplyPlan plan) {
        if (plan.isEmpty()) {
            return;
        }
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransactionNonExclusive();

            // Exact Desktop apply order: newFilters -> removedFilterIds -> updatedFilters -> newExclusions -> removedExclusions
            for (AyuRegexFilter filter : plan.getNewFilters()) {
                String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filter.getId());
                if (canonicalId != null) {
                    db.insertWithOnConflict(
                            TABLE_REGEX_FILTER,
                            null,
                            toFilterContentValues(filter, canonicalId),
                            SQLiteDatabase.CONFLICT_REPLACE
                    );
                }
            }

            for (String removeId : plan.getRemovedFilterIds()) {
                String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(removeId);
                String targetId = canonicalId != null ? canonicalId : removeId;
                String[] args = new String[]{targetId};
                db.delete(TABLE_REGEX_FILTER_EXCLUSION, "filterId = ?", args);
                db.delete(TABLE_REGEX_FILTER, "id = ?", args);
            }

            for (AyuRegexFilter filter : plan.getUpdatedFilters()) {
                String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filter.getId());
                if (canonicalId != null) {
                    db.insertWithOnConflict(
                            TABLE_REGEX_FILTER,
                            null,
                            toFilterContentValues(filter, canonicalId),
                            SQLiteDatabase.CONFLICT_REPLACE
                    );
                }
            }

            for (AyuFilterExclusion ex : plan.getNewExclusions()) {
                String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(ex.getFilterId());
                if (canonicalId != null) {
                    ContentValues cv = new ContentValues(2);
                    cv.put("dialogId", ex.getDialogId());
                    cv.put("filterId", canonicalId);
                    db.insertWithOnConflict(TABLE_REGEX_FILTER_EXCLUSION, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                }
            }

            for (AyuFilterExclusion ex : plan.getRemovedExclusions()) {
                String canonicalId = AyuFilterBackupCodec.canonicalizeUuid(ex.getFilterId());
                String targetId = canonicalId != null ? canonicalId : ex.getFilterId();
                db.delete(
                        TABLE_REGEX_FILTER_EXCLUSION,
                        "dialogId = ? AND filterId = ?",
                        new String[]{String.valueOf(ex.getDialogId()), targetId}
                );
            }

            db.setTransactionSuccessful();
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: applyFilterBackupPlan failed", t);
        } finally {
            if (db != null) {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @NonNull
    private static ContentValues toFilterContentValues(@NonNull AyuRegexFilter filter, @NonNull String canonicalId) {
        ContentValues cv = new ContentValues(6);
        cv.put("id", canonicalId);
        cv.put("text", filter.getText());
        cv.put("enabled", filter.getEnabled() ? 1 : 0);
        cv.put("reversed", filter.getReversed() ? 1 : 0);
        cv.put("caseInsensitive", filter.getCaseInsensitive() ? 1 : 0);
        if (filter.getDialogId() == null) {
            cv.putNull("dialogId");
        } else {
            cv.put("dialogId", filter.getDialogId());
        }
        return cv;
    }

    private long computeDatabaseSizeBytes() {
        long total = 0L;
        File dbFile = appContext.getDatabasePath(DATABASE_NAME);
        if (dbFile != null) {
            if (dbFile.exists()) {
                total += dbFile.length();
            }
            File walFile = new File(dbFile.getPath() + "-wal");
            if (walFile.exists()) {
                total += walFile.length();
            }
            File shmFile = new File(dbFile.getPath() + "-shm");
            if (shmFile.exists()) {
                total += shmFile.length();
            }
        }
        return total;
    }

    @NonNull
    private Set<Integer> queryDistinctMessageIds(@NonNull String table, long userId, long dialogId) {
        HashSet<Integer> ids = new HashSet<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            String sql = "SELECT DISTINCT messageId FROM " + table + " WHERE userId = ? AND dialogId = ?";
            String[] args = new String[]{String.valueOf(userId), String.valueOf(dialogId)};
            try (Cursor cursor = db.rawQuery(sql, args)) {
                while (cursor.moveToNext()) {
                    ids.add(cursor.getInt(0));
                }
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: queryDistinctMessageIds failed for " + table, t);
        }
        return ids;
    }

    private static long findExistingDeletedFakeId(
            @NonNull SQLiteDatabase db,
            long userId,
            long dialogId,
            int messageId
    ) {
        String sql = "SELECT fakeId FROM " + TABLE_DELETED_MESSAGE +
                " WHERE userId = ? AND dialogId = ? AND messageId = ? LIMIT 1";
        String[] args = new String[]{
                String.valueOf(userId),
                String.valueOf(dialogId),
                String.valueOf(messageId)
        };
        try (Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        }
        return -1L;
    }

    private static int querySingleInt(@NonNull SQLiteDatabase db, @NonNull String sql, @NonNull String[] args) {
        try (Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        }
        return 0;
    }

    private static void execPragma(@NonNull SQLiteDatabase db, @NonNull String pragmaSql) {
        try (Cursor cursor = db.rawQuery(pragmaSql, null)) {
            if (cursor != null) {
                cursor.moveToFirst();
            }
        } catch (Throwable t) {
            FileLog.e("AyuHistoryDatabase: pragma failed: " + pragmaSql, t);
        }
    }

    @NonNull
    private static String escapeLike(@NonNull String query) {
        StringBuilder sb = new StringBuilder(query.length() + 8);
        for (int i = 0, len = query.length(); i < len; i++) {
            char c = query.charAt(i);
            if (c == '\\' || c == '%' || c == '_') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    @NonNull
    private static ContentValues toContentValues(@NonNull AyuMessageRecord r) {
        ContentValues cv = new ContentValues(34);
        cv.put("userId", r.userId);
        cv.put("dialogId", r.dialogId);
        cv.put("groupedId", r.groupedId);
        cv.put("peerId", r.peerId);
        cv.put("fromId", r.fromId);
        cv.put("topicId", r.topicId);
        cv.put("messageId", r.messageId);
        cv.put("date", r.date);
        cv.put("flags", r.flags);
        cv.put("editDate", r.editDate);
        cv.put("views", r.views);
        cv.put("fwdFlags", r.fwdFlags);
        cv.put("fwdFromId", r.fwdFromId);
        cv.put("fwdName", r.fwdName);
        cv.put("fwdDate", r.fwdDate);
        cv.put("fwdPostAuthor", r.fwdPostAuthor);
        cv.put("replyFlags", r.replyFlags);
        cv.put("replyMessageId", r.replyMessageId);
        cv.put("replyPeerId", r.replyPeerId);
        cv.put("replyTopId", r.replyTopId);
        cv.put("replyForumTopic", r.replyForumTopic ? 1 : 0);
        cv.put("replySerialized", r.replySerialized);
        cv.put("entityCreateDate", r.entityCreateDate);
        cv.put("text", r.text);
        cv.put("textEntities", r.textEntities);
        cv.put("mediaPath", r.mediaPath);
        cv.put("hqThumbPath", r.hqThumbPath);
        cv.put("documentType", r.documentType);
        cv.put("documentSerialized", r.documentSerialized);
        cv.put("thumbsSerialized", r.thumbsSerialized);
        cv.put("documentAttributesSerialized", r.documentAttributesSerialized);
        cv.put("mimeType", r.mimeType);
        cv.put("messageSerialized", r.messageSerialized);
        return cv;
    }

    @NonNull
    private static AyuMessageRecord fromCursor(@NonNull Cursor c) {
        AyuMessageRecord r = new AyuMessageRecord();
        r.fakeId = c.getLong(c.getColumnIndexOrThrow("fakeId"));
        r.userId = c.getLong(c.getColumnIndexOrThrow("userId"));
        r.dialogId = c.getLong(c.getColumnIndexOrThrow("dialogId"));
        r.groupedId = c.getLong(c.getColumnIndexOrThrow("groupedId"));
        r.peerId = c.getLong(c.getColumnIndexOrThrow("peerId"));
        r.fromId = c.getLong(c.getColumnIndexOrThrow("fromId"));
        r.topicId = c.getLong(c.getColumnIndexOrThrow("topicId"));
        r.messageId = c.getInt(c.getColumnIndexOrThrow("messageId"));
        r.date = c.getInt(c.getColumnIndexOrThrow("date"));
        r.flags = c.getInt(c.getColumnIndexOrThrow("flags"));
        r.editDate = c.getInt(c.getColumnIndexOrThrow("editDate"));
        r.views = c.getInt(c.getColumnIndexOrThrow("views"));
        r.fwdFlags = c.getInt(c.getColumnIndexOrThrow("fwdFlags"));
        r.fwdFromId = c.getLong(c.getColumnIndexOrThrow("fwdFromId"));
        r.fwdName = c.getString(c.getColumnIndexOrThrow("fwdName"));
        r.fwdDate = c.getInt(c.getColumnIndexOrThrow("fwdDate"));
        r.fwdPostAuthor = c.getString(c.getColumnIndexOrThrow("fwdPostAuthor"));
        r.replyFlags = c.getInt(c.getColumnIndexOrThrow("replyFlags"));
        r.replyMessageId = c.getInt(c.getColumnIndexOrThrow("replyMessageId"));
        r.replyPeerId = c.getLong(c.getColumnIndexOrThrow("replyPeerId"));
        r.replyTopId = c.getInt(c.getColumnIndexOrThrow("replyTopId"));
        r.replyForumTopic = c.getInt(c.getColumnIndexOrThrow("replyForumTopic")) != 0;
        r.replySerialized = c.getBlob(c.getColumnIndexOrThrow("replySerialized"));
        r.entityCreateDate = c.getInt(c.getColumnIndexOrThrow("entityCreateDate"));
        r.text = c.getString(c.getColumnIndexOrThrow("text"));
        r.textEntities = c.getBlob(c.getColumnIndexOrThrow("textEntities"));
        r.mediaPath = c.getString(c.getColumnIndexOrThrow("mediaPath"));
        r.hqThumbPath = c.getString(c.getColumnIndexOrThrow("hqThumbPath"));
        r.documentType = c.getInt(c.getColumnIndexOrThrow("documentType"));
        r.documentSerialized = c.getBlob(c.getColumnIndexOrThrow("documentSerialized"));
        r.thumbsSerialized = c.getBlob(c.getColumnIndexOrThrow("thumbsSerialized"));
        r.documentAttributesSerialized = c.getBlob(c.getColumnIndexOrThrow("documentAttributesSerialized"));
        r.mimeType = c.getString(c.getColumnIndexOrThrow("mimeType"));
        r.messageSerialized = c.getBlob(c.getColumnIndexOrThrow("messageSerialized"));
        return r;
    }
}
