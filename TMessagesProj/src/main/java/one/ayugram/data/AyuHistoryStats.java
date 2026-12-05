package one.ayugram.data;

/**
 * Snapshot statistics for the isolated AyuGram message history database ({@code ayu_data.db}).
 */
public final class AyuHistoryStats {
    public static final AyuHistoryStats EMPTY = new AyuHistoryStats(0, 0, 0L);

    public final int deletedCount;
    public final int editedCount;
    public final long dbSizeBytes;

    public AyuHistoryStats(int deletedCount, int editedCount, long dbSizeBytes) {
        this.deletedCount = deletedCount;
        this.editedCount = editedCount;
        this.dbSizeBytes = dbSizeBytes;
    }
}
