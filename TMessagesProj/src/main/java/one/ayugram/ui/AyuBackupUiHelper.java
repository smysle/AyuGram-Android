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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;

import one.ayugram.AyuConfig;
import one.ayugram.core.AyuBackupCodec;
import one.ayugram.core.AyuBackupImportResult;
import one.ayugram.core.AyuFilterImportResult;
import one.ayugram.filters.AyuFilterController;

final class AyuBackupUiHelper {

    static final int REQUEST_EXPORT_SETTINGS = 9001;
    static final int REQUEST_IMPORT_SETTINGS = 9002;
    static final int REQUEST_EXPORT_FILTERS = 9003;
    static final int REQUEST_IMPORT_FILTERS = 9004;

    static final String FILTERS_BACKUP_FILENAME = "ayu_filters_backup.json";

    private static final String[] IMPORT_MIME_TYPES = new String[]{
            "application/json",
            "text/plain",
            "application/octet-stream"
    };

    static final class FileTooLargeException extends IOException {
        FileTooLargeException() {
            super("Backup file exceeds maximum size");
        }
    }

    private AyuBackupUiHelper() {
    }

    static void launchExportSettingsPicker(@NonNull BaseFragment fragment) {
        launchDocumentPicker(
                fragment,
                createExportDocumentIntent(AyuBackupCodec.DEFAULT_FILENAME),
                REQUEST_EXPORT_SETTINGS,
                R.string.AyuBackupExportFailed
        );
    }

    static void launchImportSettingsPicker(@NonNull BaseFragment fragment) {
        launchDocumentPicker(
                fragment,
                createImportDocumentIntent(),
                REQUEST_IMPORT_SETTINGS,
                R.string.AyuBackupImportFailed
        );
    }

    static void launchExportFiltersPicker(@NonNull BaseFragment fragment) {
        launchDocumentPicker(
                fragment,
                createExportDocumentIntent(FILTERS_BACKUP_FILENAME),
                REQUEST_EXPORT_FILTERS,
                R.string.AyuBackupExportFailed
        );
    }

    static void launchImportFiltersPicker(@NonNull BaseFragment fragment) {
        launchDocumentPicker(
                fragment,
                createImportDocumentIntent(),
                REQUEST_IMPORT_FILTERS,
                R.string.AyuFiltersImportFailed
        );
    }

    static void copySettingsJsonToClipboard(@NonNull BaseFragment fragment) {
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final String json = AyuConfig.exportBackupPrettyJson();
                AndroidUtilities.runOnUIThread(() -> {
                    final BaseFragment f = ref.get();
                    if (!isFragmentAlive(f)) {
                        return;
                    }
                    if (AndroidUtilities.addToClipboard(json)) {
                        BulletinFactory.of(f)
                                .createCopyBulletin(getString(R.string.AyuBackupCopied))
                                .show();
                    } else {
                        showErrorBulletin(f, formatString(R.string.AyuBackupExportFailed, getString(R.string.UnknownError)));
                    }
                });
            } catch (Exception e) {
                FileLog.e(e);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(ref.get(), formatString(R.string.AyuBackupExportFailed, safeErrorMessage(e))));
            }
        });
    }

    static void pasteAndImportSettingsJson(@NonNull BaseFragment fragment, @Nullable Runnable onImported) {
        final Context context = fragment.getParentActivity();
        if (context == null || fragment.isFinished) {
            return;
        }
        final String clipboardText = readClipboardText(context);
        if (TextUtils.isEmpty(clipboardText)) {
            showErrorBulletin(fragment, getString(R.string.AyuClipboardEmpty));
            return;
        }
        importSettingsJsonAsync(fragment, clipboardText, onImported);
    }

    static void copyFiltersJsonToClipboard(@NonNull BaseFragment fragment, int currentAccount) {
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);
        AyuFilterController.getInstance(currentAccount).exportFiltersBackupJsonAsync(json -> {
            final BaseFragment f = ref.get();
            if (!isFragmentAlive(f)) {
                return;
            }
            if (json != null && AndroidUtilities.addToClipboard(json)) {
                BulletinFactory.of(f)
                        .createCopyBulletin(getString(R.string.AyuFiltersCopied))
                        .show();
            } else {
                showErrorBulletin(f, formatString(R.string.AyuBackupExportFailed, getString(R.string.UnknownError)));
            }
        });
    }

    static void pasteAndImportFiltersJson(
            @NonNull BaseFragment fragment,
            int currentAccount,
            @Nullable Runnable onImported
    ) {
        final Context context = fragment.getParentActivity();
        if (context == null || fragment.isFinished) {
            return;
        }
        final String clipboardText = readClipboardText(context);
        if (TextUtils.isEmpty(clipboardText)) {
            showErrorBulletin(fragment, getString(R.string.AyuClipboardEmpty));
            return;
        }
        importFiltersJsonAsync(fragment, currentAccount, clipboardText, onImported);
    }

    static boolean handleSettingsActivityResult(
            @NonNull BaseFragment fragment,
            int requestCode,
            int resultCode,
            @Nullable Intent data,
            @Nullable Runnable onImported
    ) {
        if (requestCode != REQUEST_EXPORT_SETTINGS && requestCode != REQUEST_IMPORT_SETTINGS) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        final Context activity = fragment.getParentActivity();
        if (activity == null) {
            return true;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);

        if (requestCode == REQUEST_EXPORT_SETTINGS) {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    final String json = AyuConfig.exportBackupPrettyJson();
                    writeUriUtf8(appContext, uri, json);
                    AndroidUtilities.runOnUIThread(() -> {
                        final BaseFragment f = ref.get();
                        if (isFragmentAlive(f)) {
                            BulletinFactory.of(f)
                                    .createSuccessBulletin(getString(R.string.AyuBackupFileExported))
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), formatString(R.string.AyuBackupExportFailed, safeErrorMessage(e))));
                }
            });
        } else {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    final String json = readUriBoundedUtf8(appContext, uri);
                    final AyuBackupImportResult result = AyuConfig.importBackupJson(json);
                    AndroidUtilities.runOnUIThread(() -> handleSettingsImportResult(ref.get(), result, onImported));
                } catch (FileTooLargeException e) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), getString(R.string.AyuBackupFileTooLarge)));
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), formatString(R.string.AyuBackupImportFailed, safeErrorMessage(e))));
                }
            });
        }
        return true;
    }

    static boolean handleFiltersActivityResult(
            @NonNull BaseFragment fragment,
            int currentAccount,
            int requestCode,
            int resultCode,
            @Nullable Intent data,
            @Nullable Runnable onImported
    ) {
        if (requestCode != REQUEST_EXPORT_FILTERS && requestCode != REQUEST_IMPORT_FILTERS) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        final Context activity = fragment.getParentActivity();
        if (activity == null) {
            return true;
        }
        final Context appContext = activity.getApplicationContext();
        final Uri uri = data.getData();
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);

        if (requestCode == REQUEST_EXPORT_FILTERS) {
            AyuFilterController.getInstance(currentAccount).exportFiltersBackupJsonAsync(json ->
                    Utilities.globalQueue.postRunnable(() -> {
                        try {
                            writeUriUtf8(appContext, uri, json);
                            AndroidUtilities.runOnUIThread(() -> {
                                final BaseFragment f = ref.get();
                                if (isFragmentAlive(f)) {
                                    BulletinFactory.of(f)
                                            .createSuccessBulletin(getString(R.string.AyuFiltersExported))
                                            .show();
                                }
                            });
                        } catch (Exception e) {
                            FileLog.e(e);
                            AndroidUtilities.runOnUIThread(() ->
                                    showErrorBulletin(ref.get(), formatString(R.string.AyuBackupExportFailed, safeErrorMessage(e))));
                        }
                    })
            );
        } else {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    final String json = readUriBoundedUtf8(appContext, uri);
                    AyuFilterController.getInstance(currentAccount).importFiltersBackupJsonAsync(
                            json,
                            result -> handleFilterImportResult(ref.get(), result, onImported)
                    );
                } catch (FileTooLargeException e) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), getString(R.string.AyuBackupFileTooLarge)));
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), formatString(R.string.AyuFiltersImportFailed, safeErrorMessage(e))));
                }
            });
        }
        return true;
    }

    private static void launchDocumentPicker(
            @NonNull BaseFragment fragment,
            @NonNull Intent intent,
            int requestCode,
            int errorFormatResId
    ) {
        try {
            fragment.startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            FileLog.e(e);
            showErrorBulletin(fragment, formatString(errorFormatResId, safeErrorMessage(e)));
        }
    }

    private static void importSettingsJsonAsync(
            @NonNull BaseFragment fragment,
            @NonNull String json,
            @Nullable Runnable onImported
    ) {
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                if (AyuBackupCodec.exceedsUtf8ByteLimit(json, AyuBackupCodec.MAX_IMPORT_BYTES)) {
                    AndroidUtilities.runOnUIThread(() ->
                            showErrorBulletin(ref.get(), getString(R.string.AyuBackupFileTooLarge)));
                    return;
                }
                final AyuBackupImportResult result = AyuConfig.importBackupJson(json);
                AndroidUtilities.runOnUIThread(() -> handleSettingsImportResult(ref.get(), result, onImported));
            } catch (Exception e) {
                FileLog.e(e);
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(ref.get(), formatString(R.string.AyuBackupImportFailed, safeErrorMessage(e))));
            }
        });
    }

    private static void importFiltersJsonAsync(
            @NonNull BaseFragment fragment,
            int currentAccount,
            @NonNull String json,
            @Nullable Runnable onImported
    ) {
        final WeakReference<BaseFragment> ref = new WeakReference<>(fragment);
        Utilities.globalQueue.postRunnable(() -> {
            if (AyuBackupCodec.exceedsUtf8ByteLimit(json, AyuBackupCodec.MAX_IMPORT_BYTES)) {
                AndroidUtilities.runOnUIThread(() ->
                        showErrorBulletin(ref.get(), getString(R.string.AyuBackupFileTooLarge)));
                return;
            }
            AyuFilterController.getInstance(currentAccount).importFiltersBackupJsonAsync(
                    json,
                    result -> handleFilterImportResult(ref.get(), result, onImported)
            );
        });
    }

    private static void handleSettingsImportResult(
            @Nullable BaseFragment fragment,
            @Nullable AyuBackupImportResult result,
            @Nullable Runnable onImported
    ) {
        if (result != null && result.getValid()) {
            if (onImported != null) {
                onImported.run();
            }
            if (isFragmentAlive(fragment)) {
                BulletinFactory.of(fragment)
                        .createSuccessBulletin(getString(R.string.AyuBackupImported))
                        .show();
            }
        } else {
            final String err = result != null && !TextUtils.isEmpty(result.getError())
                    ? result.getError()
                    : getString(R.string.AyuBackupInvalidFormat);
            showErrorBulletin(fragment, formatString(R.string.AyuBackupImportFailed, err));
        }
    }

    private static void handleFilterImportResult(
            @Nullable BaseFragment fragment,
            @Nullable AyuFilterImportResult result,
            @Nullable Runnable onImported
    ) {
        if (result != null && result.getAccepted()) {
            if (onImported != null) {
                onImported.run();
            }
            if (isFragmentAlive(fragment)) {
                final int count = result.getBackup() != null ? result.getBackup().getFilters().size() : 0;
                BulletinFactory.of(fragment)
                        .createSuccessBulletin(formatString(R.string.AyuFiltersImported, count))
                        .show();
            }
        } else {
            final String err = result != null && !TextUtils.isEmpty(result.getError())
                    ? result.getError()
                    : getString(R.string.AyuBackupInvalidFormat);
            showErrorBulletin(fragment, formatString(R.string.AyuFiltersImportFailed, err));
        }
    }

    static boolean isFragmentAlive(@Nullable BaseFragment fragment) {
        if (fragment == null || fragment.isFinished || fragment.getFragmentView() == null) {
            return false;
        }
        final Activity activity = fragment.getParentActivity();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    static void showErrorBulletin(@Nullable BaseFragment fragment, @NonNull String message) {
        if (isFragmentAlive(fragment)) {
            BulletinFactory.of(fragment).createErrorBulletin(message).show();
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
        intent.putExtra(Intent.EXTRA_MIME_TYPES, IMPORT_MIME_TYPES);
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
            throw new IOException(getString(R.string.AyuBackupOpenOutputFailed));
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
                throw new IOException(getString(R.string.AyuBackupOpenInputFailed));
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
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    @NonNull
    static String safeErrorMessage(@Nullable Exception e) {
        final String msg = e != null ? e.getMessage() : null;
        return !TextUtils.isEmpty(msg) ? msg : getString(R.string.UnknownError);
    }
}
