package one.ayugram.translator;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import one.ayugram.AyuConfig;
import one.ayugram.AyuSecrets;
import one.ayugram.core.AyuDecodedHtmlResult;
import one.ayugram.core.AyuModelsResult;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.core.AyuTextSpan;
import one.ayugram.core.AyuTranslationRequest;
import one.ayugram.core.AyuTranslationResult;
import one.ayugram.core.AyuTranslatorClient;
import one.ayugram.core.AyuTranslatorProtocol;
import one.ayugram.core.AyuTranslatorSecrets;
import one.ayugram.core.AyuUrlHygiene;

/**
 * Android-side bridge to {@link AyuTranslatorClient} and {@link AyuUrlHygiene}.
 * Executes network translation calls off the UI thread on bounded pools and
 * delivers results on the Android main thread via {@link AndroidUtilities#runOnUIThread(Runnable)}.
 */
public final class AyuTranslateBridge {
    private static final int TRANSLATE_POOL_THREADS = 4;
    private static final int TRANSLATE_QUEUE_CAPACITY = 128;
    private static final int INTERACTIVE_POOL_THREADS = 2;
    private static final int INTERACTIVE_QUEUE_CAPACITY = 16;
    private static final long POOL_KEEP_ALIVE_SECONDS = 30L;
    private static final String QUEUE_BUSY_ERROR = "Translation queue is busy";

    private static final AyuTranslatorClient CLIENT = new AyuTranslatorClient();
    private static final AyuTranslatorSecrets EMPTY_SECRETS = new AyuTranslatorSecrets();

    private static final RejectedExecutionHandler REJECT_HANDLER = (runnable, executor) -> {
        if (runnable instanceof RejectableTask) {
            ((RejectableTask) runnable).notifyRejected();
        }
    };

    private static final ExecutorService TRANSLATE_EXECUTOR = createBoundedExecutor(
            "AyuTranslator-",
            TRANSLATE_POOL_THREADS,
            TRANSLATE_QUEUE_CAPACITY
    );

    private static final ExecutorService INTERACTIVE_EXECUTOR = createBoundedExecutor(
            "AyuTranslatorInteractive-",
            INTERACTIVE_POOL_THREADS,
            INTERACTIVE_QUEUE_CAPACITY
    );

    private static final class RejectableTask implements Runnable {
        private final Runnable task;
        private final Runnable onRejected;

        RejectableTask(@NonNull Runnable task, @NonNull Runnable onRejected) {
            this.task = task;
            this.onRejected = onRejected;
        }

        @Override
        public void run() {
            task.run();
        }

        void notifyRejected() {
            onRejected.run();
        }
    }

    @NonNull
    private static ExecutorService createBoundedExecutor(
            @NonNull String threadPrefix,
            int poolSize,
            int queueCapacity
    ) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                poolSize,
                poolSize,
                POOL_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                new ThreadFactory() {
                    private final AtomicInteger threadNum = new AtomicInteger(1);

                    @Override
                    public Thread newThread(@NonNull Runnable r) {
                        Thread t = new Thread(r, threadPrefix + threadNum.getAndIncrement());
                        t.setDaemon(true);
                        return t;
                    }
                },
                REJECT_HANDLER
        );
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private AyuTranslateBridge() {
    }

    public static boolean isCustomProviderActive() {
        return AyuTranslatorProtocol.isCustomProvider(AyuConfig.getSettings().getTranslationProvider());
    }

    public static boolean isKeepOriginalEnabled() {
        return AyuConfig.getSettings().getKeepOriginalAfterTranslation();
    }

    public static void clearCache() {
        CLIENT.clearCache();
    }

    public static void translateText(
            @NonNull CharSequence text,
            @Nullable ArrayList<TLRPC.MessageEntity> entities,
            @Nullable String fromLang,
            @NonNull String toLang,
            @Nullable List<String> contextMessages,
            @NonNull Utilities.Callback3<TLRPC.TL_textWithEntities, String, Boolean> callback
    ) {
        final AyuSettingsModel settings = AyuConfig.getSettings();
        final String rawText = text.toString();
        final String normalizedFrom = TextUtils.isEmpty(fromLang) ? "auto" : fromLang;
        final List<TLRPC.MessageEntity> entitiesSnapshot = (entities != null && !entities.isEmpty())
                ? new ArrayList<>(entities)
                : Collections.emptyList();
        final List<String> contextSnapshot = (contextMessages != null && !contextMessages.isEmpty())
                ? new ArrayList<>(contextMessages)
                : Collections.emptyList();

        TRANSLATE_EXECUTOR.execute(new RejectableTask(() -> {
            AyuTranslatorSecrets secrets = EMPTY_SECRETS;
            try {
                String provider = settings.getTranslationProvider().trim().toLowerCase(Locale.ROOT);
                secrets = snapshotSecrets(provider);
                boolean supportsHtml = "google".equals(provider)
                        || "llm".equals(provider)
                        || ("deepl".equals(provider) && !"deeplx".equalsIgnoreCase(settings.getDeepLMode()));

                List<AyuTextSpan> sourceSpans = supportsHtml && !entitiesSnapshot.isEmpty()
                        ? extractSupportedSpans(rawText, entitiesSnapshot)
                        : Collections.emptyList();
                boolean useHtmlMode = supportsHtml && !sourceSpans.isEmpty();

                String payloadText = useHtmlMode
                        ? AyuTranslatorProtocol.encodeHtmlWithSpans(rawText, sourceSpans, "google".equals(provider))
                        : rawText;

                AyuTranslationRequest request = new AyuTranslationRequest(
                        payloadText,
                        normalizedFrom,
                        toLang,
                        contextSnapshot,
                        useHtmlMode
                );
                AyuTranslationResult result = CLIENT.translate(settings, secrets, request);
                if (result.getOk() && result.getTranslatedText() != null) {
                    TLRPC.TL_textWithEntities tlResult = buildTranslatedTlText(
                            result.getTranslatedText(),
                            useHtmlMode,
                            sourceSpans,
                            entitiesSnapshot
                    );
                    AndroidUtilities.runOnUIThread(() -> callback.run(tlResult, null, Boolean.FALSE));
                } else {
                    String err = !TextUtils.isEmpty(result.getErrorMessage())
                            ? result.getErrorMessage()
                            : "Translation failed";
                    boolean fatal = !result.getOk() && !result.getRetryable();
                    AndroidUtilities.runOnUIThread(() -> callback.run(null, err, fatal));
                }
            } catch (Exception e) {
                String err = AyuTranslatorProtocol.sanitizeError(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                        secrets
                );
                FileLog.e("AyuTranslateBridge: translateText failed: " + err);
                AndroidUtilities.runOnUIThread(() -> callback.run(null, err, Boolean.FALSE));
            }
        }, () -> AndroidUtilities.runOnUIThread(() -> callback.run(null, QUEUE_BUSY_ERROR, Boolean.FALSE))));
    }

    public static void fetchLlmModels(@NonNull Utilities.Callback2<List<String>, String> callback) {
        final AyuSettingsModel settings = AyuConfig.getSettings();
        INTERACTIVE_EXECUTOR.execute(new RejectableTask(() -> {
            AyuTranslatorSecrets secrets = EMPTY_SECRETS;
            try {
                secrets = snapshotSecrets("llm");
                AyuModelsResult result = CLIENT.fetchModels(settings, secrets);
                if (result.getOk()) {
                    List<String> models = result.getModels();
                    AndroidUtilities.runOnUIThread(() -> callback.run(models, null));
                } else {
                    String err = !TextUtils.isEmpty(result.getErrorMessage())
                            ? result.getErrorMessage()
                            : "Failed to fetch models";
                    AndroidUtilities.runOnUIThread(() -> callback.run(null, err));
                }
            } catch (Exception e) {
                String err = AyuTranslatorProtocol.sanitizeError(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                        secrets
                );
                FileLog.e("AyuTranslateBridge: fetchLlmModels failed: " + err);
                AndroidUtilities.runOnUIThread(() -> callback.run(null, err));
            }
        }, () -> AndroidUtilities.runOnUIThread(() -> callback.run(null, QUEUE_BUSY_ERROR))));
    }

    public static void testConnection(@NonNull Utilities.Callback2<String, String> callback) {
        final AyuSettingsModel settings = AyuConfig.getSettings();
        INTERACTIVE_EXECUTOR.execute(new RejectableTask(() -> {
            AyuTranslatorSecrets secrets = EMPTY_SECRETS;
            try {
                String provider = settings.getTranslationProvider().trim().toLowerCase(Locale.ROOT);
                secrets = snapshotSecrets(provider);
                AyuTranslationResult result = CLIENT.testConnection(settings, secrets);
                if (result.getOk() && result.getTranslatedText() != null) {
                    String translated = result.getTranslatedText();
                    AndroidUtilities.runOnUIThread(() -> callback.run(translated, null));
                } else {
                    String err = !TextUtils.isEmpty(result.getErrorMessage())
                            ? result.getErrorMessage()
                            : "Connection test failed";
                    AndroidUtilities.runOnUIThread(() -> callback.run(null, err));
                }
            } catch (Exception e) {
                String err = AyuTranslatorProtocol.sanitizeError(
                        e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                        secrets
                );
                FileLog.e("AyuTranslateBridge: testConnection failed: " + err);
                AndroidUtilities.runOnUIThread(() -> callback.run(null, err));
            }
        }, () -> AndroidUtilities.runOnUIThread(() -> callback.run(null, QUEUE_BUSY_ERROR))));
    }

    @NonNull
    public static TLRPC.TL_textWithEntities buildCombinedOriginalAndTranslation(
            @NonNull String originalText,
            @Nullable ArrayList<TLRPC.MessageEntity> originalEntities,
            @NonNull TLRPC.TL_textWithEntities translated
    ) {
        String translatedText = translated.text != null ? translated.text : "";
        String sep = AyuTranslatorProtocol.KEEP_ORIGINAL_SEPARATOR;
        String combinedText = originalText + sep + translatedText;
        int origLen = originalText.length();
        int shift = origLen + sep.length();
        int totalLen = combinedText.length();

        TLRPC.TL_textWithEntities combined = new TLRPC.TL_textWithEntities();
        combined.text = combinedText;
        combined.entities = new ArrayList<>();

        if (originalEntities != null && !originalEntities.isEmpty()) {
            for (int i = 0, n = originalEntities.size(); i < n; i++) {
                TLRPC.MessageEntity entity = originalEntities.get(i);
                if (entity == null || entity.offset < 0 || entity.length <= 0
                        || entity.offset > origLen || entity.length > origLen - entity.offset) {
                    continue;
                }
                TLRPC.MessageEntity copy = cloneEntity(entity, 0);
                if (copy != null) {
                    combined.entities.add(copy);
                }
            }
        }

        if (translated.entities != null && !translated.entities.isEmpty()) {
            int maxTranslatedLen = totalLen - shift;
            for (int i = 0, n = translated.entities.size(); i < n; i++) {
                TLRPC.MessageEntity entity = translated.entities.get(i);
                if (entity == null || entity.offset < 0 || entity.length <= 0
                        || entity.offset > maxTranslatedLen || entity.length > maxTranslatedLen - entity.offset) {
                    continue;
                }
                TLRPC.MessageEntity copy = cloneEntity(entity, shift);
                if (copy != null) {
                    combined.entities.add(copy);
                }
            }
        }

        return combined;
    }

    @NonNull
    public static String rewriteUrlForPreviewIfEnabled(@NonNull String url) {
        AyuSettingsModel settings = AyuConfig.getSettings();
        if (settings.getImproveLinkPreviews()) {
            return AyuUrlHygiene.rewriteLinkPreviewUrl(url, settings.getLinkPreviewRules());
        }
        return url;
    }

    @NonNull
    public static String stripTrackingIfEnabled(@NonNull String url) {
        if (AyuConfig.getSettings().getStripUrlTrackingParams()) {
            return AyuUrlHygiene.stripTrackingParams(url);
        }
        return url;
    }

    @NonNull
    private static AyuTranslatorSecrets snapshotSecrets(@NonNull String provider) {
        if ("llm".equals(provider)) {
            String llmKeys = AyuSecrets.getSecret(AyuSecrets.KEY_LLM_API_KEYS);
            return new AyuTranslatorSecrets(llmKeys != null ? llmKeys : "", "");
        }
        if ("deepl".equals(provider)) {
            String deepLKey = AyuSecrets.getSecret(AyuSecrets.KEY_DEEPL_API_KEY);
            return new AyuTranslatorSecrets("", deepLKey != null ? deepLKey : "");
        }
        return EMPTY_SECRETS;
    }

    @NonNull
    private static List<AyuTextSpan> extractSupportedSpans(
            @NonNull String text,
            @NonNull List<TLRPC.MessageEntity> entities
    ) {
        ArrayList<AyuTextSpan> spans = new ArrayList<>(entities.size());
        int textLen = text.length();
        for (int i = 0, n = entities.size(); i < n; i++) {
            TLRPC.MessageEntity e = entities.get(i);
            if (e == null || e.offset < 0 || e.length <= 0 || e.offset > textLen || e.length > textLen - e.offset) {
                continue;
            }
            String tag;
            String href = null;
            String lang = null;
            boolean noTranslate = false;

            if (e instanceof TLRPC.TL_messageEntityBold) {
                tag = "b";
            } else if (e instanceof TLRPC.TL_messageEntityItalic) {
                tag = "i";
            } else if (e instanceof TLRPC.TL_messageEntityUnderline) {
                tag = "u";
            } else if (e instanceof TLRPC.TL_messageEntityStrike) {
                tag = "s";
            } else if (e instanceof TLRPC.TL_messageEntitySpoiler) {
                tag = "tg-spoiler";
            } else if (e instanceof TLRPC.TL_messageEntityCode) {
                tag = "code";
                noTranslate = true;
            } else if (e instanceof TLRPC.TL_messageEntityPre) {
                tag = "pre";
                lang = e.language;
                noTranslate = true;
            } else if (e instanceof TLRPC.TL_messageEntityBlockquote) {
                tag = "blockquote";
            } else if (e instanceof TLRPC.TL_messageEntityTextUrl) {
                tag = "a";
                href = e.url;
            } else if (e instanceof TLRPC.TL_messageEntityUrl
                    || e instanceof TLRPC.TL_messageEntityEmail
                    || e instanceof TLRPC.TL_messageEntityMention
                    || e instanceof TLRPC.TL_messageEntityHashtag
                    || e instanceof TLRPC.TL_messageEntityCashtag
                    || e instanceof TLRPC.TL_messageEntityBotCommand
                    || e instanceof TLRPC.TL_messageEntityPhone
                    || e instanceof TLRPC.TL_messageEntityBankCard
                    || e instanceof TLRPC.TL_messageEntityMentionName) {
                tag = "span";
                noTranslate = true;
            } else {
                continue;
            }

            spans.add(new AyuTextSpan(e.offset, e.length, tag, href, lang, noTranslate, i));
        }
        return spans;
    }

    @NonNull
    private static TLRPC.TL_textWithEntities buildTranslatedTlText(
            @NonNull String translatedRaw,
            boolean htmlMode,
            @NonNull List<AyuTextSpan> sourceSpans,
            @NonNull List<TLRPC.MessageEntity> sourceEntities
    ) {
        TLRPC.TL_textWithEntities out = new TLRPC.TL_textWithEntities();
        out.entities = new ArrayList<>();
        if (!htmlMode) {
            out.text = translatedRaw;
            return out;
        }

        AyuDecodedHtmlResult decoded = AyuTranslatorProtocol.decodeHtmlWithSpans(translatedRaw, sourceSpans);
        String plainText = decoded.getText();
        out.text = plainText;
        int plainLen = plainText.length();

        List<AyuTextSpan> decodedSpans = decoded.getSpans();
        for (int i = 0, n = decodedSpans.size(); i < n; i++) {
            AyuTextSpan span = decodedSpans.get(i);
            if (span.getStart() < 0 || span.getLength() <= 0
                    || span.getStart() > plainLen || span.getLength() > plainLen - span.getStart()) {
                continue;
            }
            TLRPC.MessageEntity entity = null;
            int srcIdx = span.getSourceIndex();
            if (srcIdx >= 0 && srcIdx < sourceEntities.size()) {
                TLRPC.MessageEntity orig = sourceEntities.get(srcIdx);
                if (orig != null) {
                    entity = cloneEntityWithRange(orig, span.getStart(), span.getLength());
                }
            }
            if (entity == null) {
                entity = createFallbackEntity(span);
            }
            if (entity != null) {
                out.entities.add(entity);
            }
        }
        return out;
    }

    @Nullable
    private static TLRPC.MessageEntity createFallbackEntity(@NonNull AyuTextSpan span) {
        TLRPC.MessageEntity entity;
        switch (span.getTag()) {
            case "b":
                entity = new TLRPC.TL_messageEntityBold();
                break;
            case "i":
                entity = new TLRPC.TL_messageEntityItalic();
                break;
            case "u":
                entity = new TLRPC.TL_messageEntityUnderline();
                break;
            case "s":
                entity = new TLRPC.TL_messageEntityStrike();
                break;
            case "tg-spoiler":
                entity = new TLRPC.TL_messageEntitySpoiler();
                break;
            case "code":
                entity = new TLRPC.TL_messageEntityCode();
                break;
            case "pre":
                entity = new TLRPC.TL_messageEntityPre();
                entity.language = span.getLanguage() != null ? span.getLanguage() : "";
                break;
            case "blockquote":
                entity = new TLRPC.TL_messageEntityBlockquote();
                break;
            case "a":
                if (TextUtils.isEmpty(span.getHref())) {
                    return null;
                }
                entity = new TLRPC.TL_messageEntityTextUrl();
                entity.url = span.getHref();
                break;
            default:
                return null;
        }
        entity.offset = span.getStart();
        entity.length = span.getLength();
        return entity;
    }

    @Nullable
    private static TLRPC.MessageEntity cloneEntity(@NonNull TLRPC.MessageEntity src, int offsetDelta) {
        return cloneEntityWithRange(src, src.offset + offsetDelta, src.length);
    }

    @Nullable
    private static TLRPC.MessageEntity cloneEntityWithRange(
            @NonNull TLRPC.MessageEntity src,
            int newOffset,
            int newLength
    ) {
        TLRPC.MessageEntity copy;
        if (src instanceof TLRPC.TL_messageEntityBold) {
            copy = new TLRPC.TL_messageEntityBold();
        } else if (src instanceof TLRPC.TL_messageEntityItalic) {
            copy = new TLRPC.TL_messageEntityItalic();
        } else if (src instanceof TLRPC.TL_messageEntityUnderline) {
            copy = new TLRPC.TL_messageEntityUnderline();
        } else if (src instanceof TLRPC.TL_messageEntityStrike) {
            copy = new TLRPC.TL_messageEntityStrike();
        } else if (src instanceof TLRPC.TL_messageEntitySpoiler) {
            copy = new TLRPC.TL_messageEntitySpoiler();
        } else if (src instanceof TLRPC.TL_messageEntityCode) {
            copy = new TLRPC.TL_messageEntityCode();
        } else if (src instanceof TLRPC.TL_messageEntityPre) {
            copy = new TLRPC.TL_messageEntityPre();
            copy.language = src.language;
        } else if (src instanceof TLRPC.TL_messageEntityBlockquote) {
            copy = new TLRPC.TL_messageEntityBlockquote();
            copy.collapsed = src.collapsed;
        } else if (src instanceof TLRPC.TL_messageEntityTextUrl) {
            copy = new TLRPC.TL_messageEntityTextUrl();
            copy.url = src.url;
        } else if (src instanceof TLRPC.TL_messageEntityUrl) {
            copy = new TLRPC.TL_messageEntityUrl();
        } else if (src instanceof TLRPC.TL_messageEntityEmail) {
            copy = new TLRPC.TL_messageEntityEmail();
        } else if (src instanceof TLRPC.TL_messageEntityMention) {
            copy = new TLRPC.TL_messageEntityMention();
        } else if (src instanceof TLRPC.TL_messageEntityHashtag) {
            copy = new TLRPC.TL_messageEntityHashtag();
        } else if (src instanceof TLRPC.TL_messageEntityCashtag) {
            copy = new TLRPC.TL_messageEntityCashtag();
        } else if (src instanceof TLRPC.TL_messageEntityBotCommand) {
            copy = new TLRPC.TL_messageEntityBotCommand();
        } else if (src instanceof TLRPC.TL_messageEntityPhone) {
            copy = new TLRPC.TL_messageEntityPhone();
        } else if (src instanceof TLRPC.TL_messageEntityBankCard) {
            copy = new TLRPC.TL_messageEntityBankCard();
        } else if (src instanceof TLRPC.TL_messageEntityTonAddress) {
            copy = new TLRPC.TL_messageEntityTonAddress();
        } else if (src instanceof TLRPC.TL_messageEntityMentionName) {
            TLRPC.TL_messageEntityMentionName mn = new TLRPC.TL_messageEntityMentionName();
            mn.user_id = ((TLRPC.TL_messageEntityMentionName) src).user_id;
            copy = mn;
        } else if (src instanceof TLRPC.TL_inputMessageEntityMentionName) {
            TLRPC.TL_inputMessageEntityMentionName imn = new TLRPC.TL_inputMessageEntityMentionName();
            imn.user_id = ((TLRPC.TL_inputMessageEntityMentionName) src).user_id;
            copy = imn;
        } else if (src instanceof TLRPC.TL_messageEntityCustomEmoji) {
            TLRPC.TL_messageEntityCustomEmoji ce = new TLRPC.TL_messageEntityCustomEmoji();
            TLRPC.TL_messageEntityCustomEmoji srcCe = (TLRPC.TL_messageEntityCustomEmoji) src;
            ce.document_id = srcCe.document_id;
            ce.document = srcCe.document;
            copy = ce;
        } else if (src instanceof TLRPC.TL_messageEntityFormattedDate) {
            TLRPC.TL_messageEntityFormattedDate fd = new TLRPC.TL_messageEntityFormattedDate();
            TLRPC.TL_messageEntityFormattedDate srcFd = (TLRPC.TL_messageEntityFormattedDate) src;
            fd.relative = srcFd.relative;
            fd.short_time = srcFd.short_time;
            fd.long_time = srcFd.long_time;
            fd.short_date = srcFd.short_date;
            fd.long_date = srcFd.long_date;
            fd.day_of_week = srcFd.day_of_week;
            fd.date = srcFd.date;
            copy = fd;
        } else if (src instanceof TLRPC.TL_messageEntityDiffInsert) {
            copy = new TLRPC.TL_messageEntityDiffInsert();
        } else if (src instanceof TLRPC.TL_messageEntityDiffDelete) {
            copy = new TLRPC.TL_messageEntityDiffDelete();
        } else if (src instanceof TLRPC.TL_messageEntityDiffReplace) {
            TLRPC.TL_messageEntityDiffReplace dr = new TLRPC.TL_messageEntityDiffReplace();
            dr.old_text = ((TLRPC.TL_messageEntityDiffReplace) src).old_text;
            copy = dr;
        } else if (src instanceof TLRPC.TL_messageEntityUnknown) {
            copy = new TLRPC.TL_messageEntityUnknown();
        } else {
            return null;
        }
        copy.flags = src.flags;
        copy.offset = newOffset;
        copy.length = newLength;
        return copy;
    }
}
