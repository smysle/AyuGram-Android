package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuBackupCodec;
import one.ayugram.core.AyuBackupImportResult;
import one.ayugram.core.AyuFilterImportResult;
import one.ayugram.filters.AyuFilterController;
import one.ayugram.ghost.AyuGhostController;
import one.ayugram.polish.AyuAppIconBridge;
import one.ayugram.translator.AyuTranslateBridge;

public class AyuBackupSettingsActivity extends UniversalFragment {

    public static final int REQUEST_EXPORT_SETTINGS = 9001;
    public static final int REQUEST_IMPORT_SETTINGS = 9002;
    public static final int REQUEST_EXPORT_FILTERS = 9003;
    public static final int REQUEST_IMPORT_FILTERS = 9004;

    static final String FILTERS_BACKUP_FILENAME = "ayu_filters_backup.json";

    private static final int ID_EXPORT_SETTINGS_FILE = 1;
    private static final int ID_IMPORT_SETTINGS_FILE = 2;
    private static final int ID_COPY_SETTINGS_JSON = 3;
    private static final int ID_PASTE_SETTINGS_JSON = 4;

    private static final int ID_EXPORT_FILTERS_FILE = 10;
    private static final int ID_IMPORT_FILTERS_FILE = 11;
    private static final int ID_COPY_FILTERS_JSON = 12;
    private static final int ID_PASTE_FILTERS_JSON = 13;

    private static final int ID_RESET_ALL = 20;

    static final class FileTooLargeException extends IOException {
        FileTooLargeException() {
            super("Backup file exceeds maximum size");
        }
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
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AyuBackupSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        // Section 1: Settings Backup v1
        items.add(UItem.asHeader(getString(R.string.AyuSettingsBackupHeader)));
        items.add(UItem.asButton(ID_EXPORT_SETTINGS_FILE, R.drawable.msg_share, getString(R.string.AyuExportSettingsFile)));
        items.add(UItem.asButton(ID_IMPORT_SETTINGS_FILE, R.drawable.msg_download, getString(R.string.AyuImportSettingsFile)));
        items.add(UItem.asButton(ID_COPY_SETTINGS_JSON, R.drawable.msg_copy, getString(R.string.AyuCopySettingsJson)));
        items.add(UItem.asButton(ID_PASTE_SETTINGS_JSON, R.drawable.msg_edit, getString(R.string.AyuPasteSettingsJson)));
        items.add(UItem.asShadow(null));

        // Section 2: Filter Backup v2
        items.add(UItem.asHeader(getString(R.string.AyuFilterBackupHeader)));
        items.add(UItem.asButton(ID_EXPORT_FILTERS_FILE, R.drawable.msg_share, getString(R.string.AyuExportFiltersFile)));
        items.add(UItem.asButton(ID_IMPORT_FILTERS_FILE, R.drawable.msg_download, getString(R.string.AyuImportFiltersFile)));
        items.add(UItem.asButton(ID_COPY_FILTERS_JSON, R.drawable.msg_copy, getString(R.string.AyuCopyFiltersJson)));
        items.add(UItem.asButton(ID_PASTE_FILTERS_JSON, R.drawable.msg_edit, getString(R.string.AyuPasteFiltersJson)));
        items.add(UItem.asShadow(null));

        // Section 3: Reset & Security Footer
        items.add(UItem.asHeader(getString(R.string.AyuBackupDangerHeader)));
        items.add(UItem.asButton(ID_RESET_ALL, R.drawable.msg_reset, getString(R.string.AyuResetAllSettings)).red());
        items.add(UItem.asShadow(getString(R.string.AyuBackupSecurityFooter)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_EXPORT_SETTINGS_FILE:
                launchDocumentPicker(createExportDocumentIntent(AyuBackupCodec.DEFAULT_FILENAME), REQUEST_EXPORT_SETTINGS, true);
                break;
            case ID_IMPORT_SETTINGS_FILE:
                launchDocumentPicker(createImportDocumentIntent(), REQUEST_IMPORT_SETTINGS, false);
                break;
            case ID_COPY_SETTINGS_JSON:
                copySettingsJsonToClipboard();
                break;
            case ID_PASTE_SETTINGS_JSON:
                pasteAndImportSettingsJson();
                break;
            case ID_EXPORT_FILTERS_FILE:
                launchDocumentPicker(createExportDocumentIntent(FILTERS_BACKUP_FILENAME), REQUEST_EXPORT_FILTERS, true);
                break;
            case ID_IMPORT_FILTERS_FILE:
                launchDocumentPicker(createImportDocumentIntent(), REQUEST_IMPORT_FILTERS, false);
                break;
            case ID_COPY_FILTERS_JSON:
                copyFiltersJsonToClipboard();
                break;
            case ID_PASTE_FILTERS_JSON:
                pasteAndImportFiltersJson();
                break;
            case ID_RESET_ALL:
                showResetConfirmDialog();
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void launchDocumentPicker(@NonNull Intent intent, int requestCode, boolean isExport) {
        try {
            startActivityForResult(intent, requestCode);
        } catch (Throwable t) {
            FileLog.e(t);
            showErrorBulletin(formatString(
                    isExport ? R.string.AyuBackupExportFailed : R.string.AyuBackupImportFailed,
                    safeErrorMessage(t)
            ));
        }
    }

    private void copySettingsJsonToClipboard() {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final String json = AyuConfig.exportBackupPrettyJson();
                AndroidUtilities.runOnUIThread(() -> {
                    AndroidUtilities.addToClipboard(json);
                    if (getFragmentView() != null) {
                        BulletinFactory.of(this)
                                .createCopyBulletin(getString(R.string.AyuBackupCopied))
                                .show();
                    }
                });
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void pasteAndImportSettingsJson() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String clipboardText = readClipboardText(context);
        if (TextUtils.isEmpty(clipboardText)) {
            showErrorBulletin(getString(R.string.AyuClipboardEmpty));
            return;
        }
        importSettingsJsonAsync(clipboardText);
    }

    private void copyFiltersJsonToClipboard() {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final String json = AyuFilterController.getInstance(currentAccount).exportFiltersBackupJson();
                AndroidUtilities.runOnUIThread(() -> {
                    AndroidUtilities.addToClipboard(json);
                    if (getFragmentView() != null) {
                        BulletinFactory.of(this)
                                .createCopyBulletin(getString(R.string.AyuFiltersCopied))
                                .show();
                    }
                });
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void pasteAndImportFiltersJson() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String clipboardText = readClipboardText(context);
        if (TextUtils.isEmpty(clipboardText)) {
            showErrorBulletin(getString(R.string.AyuClipboardEmpty));
            return;
        }
        importFiltersJsonAsync(clipboardText);
    }

    private void showResetConfirmDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuResetAllSettingsConfirmTitle));
        builder.setMessage(getString(R.string.AyuResetAllSettingsConfirmBody));
        builder.setPositiveButton(getString(R.string.Reset), (dialog, which) -> {
            // AyuConfig.resetToDefaults() preserves AyuSecrets untouched.
            AyuConfig.resetToDefaults();
            applyPostSettingsMutationSideEffects();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(getString(R.string.AyuSettingsResetDone))
                        .show();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.makeRed(AlertDialog.BUTTON_POSITIVE);
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Context activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();

        switch (requestCode) {
            case REQUEST_EXPORT_SETTINGS:
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        final String json = AyuConfig.exportBackupPrettyJson();
                        writeUriUtf8(appContext, uri, json);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (getFragmentView() != null) {
                                BulletinFactory.of(this)
                                        .createSuccessBulletin(getString(R.string.AyuBackupFileExported))
                                        .show();
                            }
                        });
                    } catch (Throwable t) {
                        FileLog.e(t);
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
                    }
                });
                break;

            case REQUEST_IMPORT_SETTINGS:
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        final String json = readUriBoundedUtf8(appContext, uri);
                        final AyuBackupImportResult result = AyuConfig.importBackupJson(json);
                        AndroidUtilities.runOnUIThread(() -> handleSettingsImportResult(result));
                    } catch (FileTooLargeException e) {
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                    } catch (Throwable t) {
                        FileLog.e(t);
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(formatString(R.string.AyuBackupImportFailed, safeErrorMessage(t))));
                    }
                });
                break;

            case REQUEST_EXPORT_FILTERS:
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        final String json = AyuFilterController.getInstance(currentAccount).exportFiltersBackupJson();
                        writeUriUtf8(appContext, uri, json);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (getFragmentView() != null) {
                                BulletinFactory.of(this)
                                        .createSuccessBulletin(getString(R.string.AyuFiltersExported))
                                        .show();
                            }
                        });
                    } catch (Throwable t) {
                        FileLog.e(t);
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(formatString(R.string.AyuBackupExportFailed, safeErrorMessage(t))));
                    }
                });
                break;

            case REQUEST_IMPORT_FILTERS:
                Utilities.globalQueue.postRunnable(() -> {
                    try {
                        final String json = readUriBoundedUtf8(appContext, uri);
                        final AyuFilterImportResult result = AyuFilterController.getInstance(currentAccount).importFiltersBackupJson(json);
                        AndroidUtilities.runOnUIThread(() -> handleFilterImportResult(result));
                    } catch (FileTooLargeException e) {
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                    } catch (Throwable t) {
                        FileLog.e(t);
                        AndroidUtilities.runOnUIThread(() ->
                                showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(t))));
                    }
                });
                break;
        }
    }

    private void importSettingsJsonAsync(@NonNull String json) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                if (json.getBytes(StandardCharsets.UTF_8).length > AyuBackupCodec.MAX_IMPORT_BYTES) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                    return;
                }
                final AyuBackupImportResult result = AyuConfig.importBackupJson(json);
                AndroidUtilities.runOnUIThread(() -> handleSettingsImportResult(result));
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuBackupImportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void importFiltersJsonAsync(@NonNull String json) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                if (json.getBytes(StandardCharsets.UTF_8).length > AyuBackupCodec.MAX_IMPORT_BYTES) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(getString(R.string.AyuBackupFileTooLarge)));
                    return;
                }
                final AyuFilterImportResult result = AyuFilterController.getInstance(currentAccount).importFiltersBackupJson(json);
                AndroidUtilities.runOnUIThread(() -> handleFilterImportResult(result));
            } catch (Throwable t) {
                FileLog.e(t);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(t))));
            }
        });
    }

    private void handleSettingsImportResult(@Nullable AyuBackupImportResult result) {
        if (result != null && result.getValid()) {
            applyPostSettingsMutationSideEffects();
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(getString(R.string.AyuBackupImported))
                        .show();
            }
        } else {
            final String err = result != null && !TextUtils.isEmpty(result.getError())
                    ? result.getError()
                    : "Invalid format";
            showErrorBulletin(formatString(R.string.AyuBackupImportFailed, err));
        }
    }

    private void handleFilterImportResult(@Nullable AyuFilterImportResult result) {
        if (result != null && result.getAccepted()) {
            final int count = result.getBackup() != null ? result.getBackup().getFilters().size() : 0;
            if (getFragmentView() != null) {
                BulletinFactory.of(this)
                        .createSuccessBulletin(formatString(R.string.AyuFiltersImported, count))
                        .show();
            }
        } else {
            final String err = result != null && !TextUtils.isEmpty(result.getError())
                    ? result.getError()
                    : "Invalid format";
            showErrorBulletin(formatString(R.string.AyuFiltersImportFailed, err));
        }
    }

    private void applyPostSettingsMutationSideEffects() {
        // AyuSecrets is intentionally untouched by settings import and reset.
        AyuGhostController.getInstance(currentAccount).reconcileOfflineSchedule();
        AyuFilterController.getInstance(currentAccount).reload();
        AyuTranslateBridge.clearCache();
        AyuAppIconBridge.reconcileLauncherIconOnStartup();
        NotificationsController.getInstance(currentAccount).updateBadge();
        NotificationsController.getInstance(currentAccount).showNotifications();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (a != currentAccount && UserConfig.getInstance(a).isClientActivated()) {
                NotificationsController.getInstance(a).updateBadge();
                NotificationsController.getInstance(a).showNotifications();
            }
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuGhostModeChanged, currentAccount);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuTranslationSettingsChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuStreamerModeChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuAppearanceSettingsChanged);
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.ayuMessageHistoryUpdated, 0L);
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void showErrorBulletin(@NonNull String message) {
        if (getFragmentView() != null) {
            BulletinFactory.of(this).createErrorBulletin(message).show();
        }
    }

    @NonNull
    static Intent createExportDocumentIntent(@NonNull String suggestedFilename) {
        final Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, suggestedFilename);
        return intent;
    }

    @NonNull
    static Intent createImportDocumentIntent() {
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"});
        return intent;
    }

    static void writeUriUtf8(@NonNull Context appContext, @NonNull Uri uri, @NonNull String content) throws IOException {
        OutputStream os;
        try {
            os = appContext.getContentResolver().openOutputStream(uri, "wt");
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            os = appContext.getContentResolver().openOutputStream(uri, "w");
        }
        if (os == null) {
            os = appContext.getContentResolver().openOutputStream(uri, "w");
        }
        if (os == null) {
            throw new IOException("Unable to open output stream");
        }
        try (OutputStream out = os) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    @NonNull
    static String readUriBoundedUtf8(@NonNull Context appContext, @NonNull Uri uri) throws IOException {
        try (InputStream is = appContext.getContentResolver().openInputStream(uri)) {
            if (is == null) {
                throw new IOException("Unable to open input stream");
            }
            final int maxBytes = AyuBackupCodec.MAX_IMPORT_BYTES;
            final int hardCap = maxBytes + 1;
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = is.read(buffer, 0, Math.min(buffer.length, hardCap - total))) != -1) {
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > maxBytes) {
                    throw new FileTooLargeException();
                }
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @Nullable
    static String readClipboardText(@NonNull Context context) {
        try {
            final ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null || !clipboard.hasPrimaryClip()) {
                return null;
            }
            final ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                return null;
            }
            final CharSequence text = clip.getItemAt(0).coerceToText(context);
            return text != null ? text.toString() : null;
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    private static String safeErrorMessage(@Nullable Throwable t) {
        final String msg = t != null ? t.getMessage() : null;
        return !TextUtils.isEmpty(msg) ? msg : "Unknown error";
    }
}
