package one.ayugram.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import one.ayugram.AyuConfig;
import one.ayugram.AyuSecrets;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.core.AyuTranslatorProtocol;
import one.ayugram.translator.AyuTranslateBridge;

public class AyuTranslatorSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_PROVIDER = 1;
    private static final int ID_KEEP_ORIGINAL = 2;

    private static final int ID_DEEPL_MODE = 10;
    private static final int ID_DEEPL_FORMALITY = 11;
    private static final int ID_DEEPLX_ENDPOINT = 12;
    private static final int ID_DEEPL_API_KEY = 13;

    private static final int ID_LLM_API_FORMAT = 20;
    private static final int ID_LLM_API_URL = 21;
    private static final int ID_LLM_MODEL = 22;
    private static final int ID_LLM_FETCH_MODELS = 23;
    private static final int ID_LLM_API_KEYS = 24;
    private static final int ID_LLM_SYSTEM_PROMPT = 25;
    private static final int ID_LLM_TEMPERATURE = 26;
    private static final int ID_LLM_USE_CONTEXT = 27;

    private static final int ID_TEST_TRANSLATION = 30;

    private boolean fetchingModels;
    private boolean testingConnection;
    private boolean loadingSecretDialog;

    private volatile String cachedDeepLApiKeySummary;
    private volatile String cachedLlmApiKeysSummary;
    private boolean secretsLoaded;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuTranslationSettingsChanged);
        loadSecretSummariesAsync();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.ayuTranslationSettingsChanged);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshList();
        loadSecretSummariesAsync();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.ayuTranslationSettingsChanged) {
            refreshList();
        }
    }

    private void refreshList() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void notifyTranslatorSettingsChanged() {
        AyuTranslateBridge.clearCache();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuTranslationSettingsChanged);
    }

    private boolean canShowDialog() {
        return !isFinishing()
                && !isFinished
                && !isPaused()
                && getParentActivity() != null
                && getFragmentView() != null
                && (parentLayout == null || parentLayout.getLastFragment() == this);
    }

    private void loadSecretSummariesAsync() {
        final WeakReference<AyuTranslatorSettingsActivity> ref = new WeakReference<>(this);
        Utilities.globalQueue.postRunnable(() -> {
            final String deepLSummary = formatMaskedSingleSecret(AyuSecrets.getSecret(AyuSecrets.KEY_DEEPL_API_KEY));
            final String llmSummary = formatMaskedMultiSecret(AyuSecrets.getSecret(AyuSecrets.KEY_LLM_API_KEYS));
            AndroidUtilities.runOnUIThread(() -> {
                final AyuTranslatorSettingsActivity act = ref.get();
                if (act == null || act.isFinishing() || act.isFinished) {
                    return;
                }
                final boolean changed = !act.secretsLoaded
                        || !TextUtils.equals(act.cachedDeepLApiKeySummary, deepLSummary)
                        || !TextUtils.equals(act.cachedLlmApiKeysSummary, llmSummary);
                act.cachedDeepLApiKeySummary = deepLSummary;
                act.cachedLlmApiKeysSummary = llmSummary;
                act.secretsLoaded = true;
                if (changed) {
                    act.refreshList();
                }
            });
        });
    }

    private void openSecretEditorAsync(
            @NonNull String secretKey,
            @NonNull String title,
            @NonNull String hint,
            boolean multiline,
            int inputType
    ) {
        if (loadingSecretDialog) {
            return;
        }
        loadingSecretDialog = true;
        final WeakReference<AyuTranslatorSettingsActivity> ref = new WeakReference<>(this);
        Utilities.globalQueue.postRunnable(() -> {
            final String currentSecret = AyuSecrets.getSecret(secretKey);
            AndroidUtilities.runOnUIThread(() -> {
                final AyuTranslatorSettingsActivity act = ref.get();
                if (act == null) {
                    return;
                }
                act.loadingSecretDialog = false;
                if (!act.canShowDialog()) {
                    return;
                }
                AyuUiDialogs.showTextInputDialog(
                        act,
                        title,
                        hint,
                        currentSecret,
                        multiline,
                        inputType,
                        null,
                        getString(R.string.Clear),
                        () -> act.saveSecretAsync(secretKey, ""),
                        value -> act.saveSecretAsync(secretKey, value)
                );
            });
        });
    }

    private void saveSecretAsync(@NonNull String secretKey, @NonNull String rawValue) {
        final WeakReference<AyuTranslatorSettingsActivity> ref = new WeakReference<>(this);
        final String trimmed = rawValue.trim();
        final String toStore = trimmed.isEmpty() ? null : trimmed;
        Utilities.globalQueue.postRunnable(() -> {
            AyuSecrets.putSecret(secretKey, toStore);
            final String updatedSummary = AyuSecrets.KEY_DEEPL_API_KEY.equals(secretKey)
                    ? formatMaskedSingleSecret(toStore)
                    : formatMaskedMultiSecret(toStore);
            AndroidUtilities.runOnUIThread(() -> {
                final AyuTranslatorSettingsActivity act = ref.get();
                if (act != null && !act.isFinishing() && !act.isFinished) {
                    if (AyuSecrets.KEY_DEEPL_API_KEY.equals(secretKey)) {
                        act.cachedDeepLApiKeySummary = updatedSummary;
                    } else if (AyuSecrets.KEY_LLM_API_KEYS.equals(secretKey)) {
                        act.cachedLlmApiKeysSummary = updatedSummary;
                    }
                    act.secretsLoaded = true;
                }
                AyuTranslateBridge.clearCache();
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.ayuTranslationSettingsChanged);
            });
        });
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
        return getString(R.string.AyuTranslatorSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AyuSettingsModel s = AyuConfig.getSettings();

        items.add(UItem.asHeader(getString(R.string.AyuTranslatorGeneralHeader)));
        items.add(UItem.asButton(
                ID_PROVIDER,
                getString(R.string.AyuTranslationProvider),
                formatProviderName(s.getTranslationProvider())
        ));
        items.add(UItem.asCheck(ID_KEEP_ORIGINAL, getString(R.string.AyuKeepOriginalAfterTranslation))
                .setChecked(s.getKeepOriginalAfterTranslation()));
        items.add(UItem.asShadow(getString(R.string.AyuTranslatorGeneralInfo)));

        items.add(UItem.asHeader(getString(R.string.AyuDeepLHeader)));
        items.add(UItem.asButton(
                ID_DEEPL_MODE,
                getString(R.string.AyuDeepLMode),
                formatDeepLMode(s.getDeepLMode())
        ));
        items.add(UItem.asButton(
                ID_DEEPL_FORMALITY,
                getString(R.string.AyuDeepLFormality),
                formatDeepLFormality(s.getDeepLFormality())
        ));
        if ("deeplx".equals(s.getDeepLMode())) {
            items.add(UItem.asButton(
                    ID_DEEPLX_ENDPOINT,
                    getString(R.string.AyuDeepLxCustomApi),
                    formatShortValue(s.getDeepLxCustomApi())
            ));
        }
        items.add(UItem.asButton(
                ID_DEEPL_API_KEY,
                getString(R.string.AyuDeepLApiKey),
                secretsLoaded && cachedDeepLApiKeySummary != null ? cachedDeepLApiKeySummary : "…"
        ));
        items.add(UItem.asShadow(getString(R.string.AyuDeepLInfo)));

        items.add(UItem.asHeader(getString(R.string.AyuLlmHeader)));
        items.add(UItem.asButton(
                ID_LLM_API_FORMAT,
                getString(R.string.AyuLlmApiFormat),
                formatLlmApiFormat(s.getLlmApiFormat())
        ));
        items.add(UItem.asButton(
                ID_LLM_API_URL,
                getString(R.string.AyuLlmApiUrl),
                formatShortValue(s.getLlmApiUrl())
        ));
        items.add(UItem.asButton(
                ID_LLM_MODEL,
                getString(R.string.AyuLlmModel),
                formatShortValue(s.getLlmModel())
        ));
        items.add(UItem.asButton(
                ID_LLM_FETCH_MODELS,
                R.drawable.msg_retry,
                getString(fetchingModels ? R.string.AyuLlmFetchingModels : R.string.AyuLlmFetchModels)
        ).accent().setEnabled(!fetchingModels));
        items.add(UItem.asButton(
                ID_LLM_API_KEYS,
                getString(R.string.AyuLlmApiKeys),
                secretsLoaded && cachedLlmApiKeysSummary != null ? cachedLlmApiKeysSummary : "…"
        ));
        items.add(UItem.asButton(
                ID_LLM_SYSTEM_PROMPT,
                getString(R.string.AyuLlmSystemPrompt),
                TextUtils.isEmpty(s.getLlmSystemPrompt())
                        ? getString(R.string.AyuValueDefault)
                        : getString(R.string.AyuValueCustom)
        ));
        items.add(UItem.asButton(
                ID_LLM_TEMPERATURE,
                getString(R.string.AyuLlmTemperature),
                String.format(Locale.US, "%.2f", s.getLlmTemperature())
        ));
        items.add(UItem.asCheck(ID_LLM_USE_CONTEXT, getString(R.string.AyuLlmUseContext))
                .setChecked(s.getLlmUseContext()));
        items.add(UItem.asShadow(getString(R.string.AyuLlmInfo)));

        if (AyuTranslateBridge.isCustomProviderActive()) {
            items.add(UItem.asHeader(getString(R.string.AyuTranslatorTestHeader)));
            items.add(UItem.asButton(
                    ID_TEST_TRANSLATION,
                    R.drawable.msg_translate,
                    getString(testingConnection ? R.string.AyuTestingTranslation : R.string.AyuTestTranslation)
            ).accent().setEnabled(!testingConnection));
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final AyuSettingsModel s = AyuConfig.getSettings();
        switch (item.id) {
            case ID_PROVIDER:
                showProviderSelectorDialog(s.getTranslationProvider());
                break;
            case ID_KEEP_ORIGINAL:
                AyuConfig.setKeepOriginalAfterTranslation(!s.getKeepOriginalAfterTranslation());
                notifyTranslatorSettingsChanged();
                break;
            case ID_DEEPL_MODE:
                showDeepLModeSelectorDialog(s.getDeepLMode());
                break;
            case ID_DEEPL_FORMALITY:
                showDeepLFormalitySelectorDialog(s.getDeepLFormality());
                break;
            case ID_DEEPLX_ENDPOINT:
                AyuUiDialogs.showTextInputDialog(
                        this,
                        getString(R.string.AyuDeepLxCustomApi),
                        getString(R.string.AyuDeepLxCustomApiHint),
                        s.getDeepLxCustomApi(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                        null,
                        null,
                        null,
                        value -> {
                            AyuConfig.setDeepLxCustomApi(value.trim());
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_DEEPL_API_KEY:
                openSecretEditorAsync(
                        AyuSecrets.KEY_DEEPL_API_KEY,
                        getString(R.string.AyuDeepLApiKey),
                        getString(R.string.AyuDeepLApiKeyHint),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                );
                break;
            case ID_LLM_API_FORMAT:
                showLlmFormatSelectorDialog(s.getLlmApiFormat());
                break;
            case ID_LLM_API_URL:
                AyuUiDialogs.showTextInputDialog(
                        this,
                        getString(R.string.AyuLlmApiUrl),
                        getString(R.string.AyuLlmApiUrlHint),
                        s.getLlmApiUrl(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                        null,
                        getString(R.string.Reset),
                        () -> {
                            AyuConfig.setLlmApiUrl(AyuSettingsModel.DEFAULT.getLlmApiUrl());
                            notifyTranslatorSettingsChanged();
                        },
                        value -> {
                            final String trimmed = value.trim();
                            AyuConfig.setLlmApiUrl(trimmed.isEmpty() ? AyuSettingsModel.DEFAULT.getLlmApiUrl() : trimmed);
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_MODEL:
                AyuUiDialogs.showTextInputDialog(
                        this,
                        getString(R.string.AyuLlmModel),
                        getString(R.string.AyuLlmModelHint),
                        s.getLlmModel(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                        null,
                        getString(R.string.Reset),
                        () -> {
                            AyuConfig.setLlmModel(AyuSettingsModel.DEFAULT.getLlmModel());
                            notifyTranslatorSettingsChanged();
                        },
                        value -> {
                            final String trimmed = value.trim();
                            AyuConfig.setLlmModel(trimmed.isEmpty() ? AyuSettingsModel.DEFAULT.getLlmModel() : trimmed);
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_FETCH_MODELS:
                fetchLlmModels();
                break;
            case ID_LLM_API_KEYS:
                openSecretEditorAsync(
                        AyuSecrets.KEY_LLM_API_KEYS,
                        getString(R.string.AyuLlmApiKeys),
                        getString(R.string.AyuLlmApiKeysHint),
                        true,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                );
                break;
            case ID_LLM_SYSTEM_PROMPT:
                AyuUiDialogs.showTextInputDialog(
                        this,
                        getString(R.string.AyuLlmSystemPrompt),
                        getString(R.string.AyuLlmSystemPromptHint),
                        s.getLlmSystemPrompt(),
                        true,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                        null,
                        getString(R.string.Reset),
                        () -> {
                            AyuConfig.setLlmSystemPrompt("");
                            notifyTranslatorSettingsChanged();
                        },
                        value -> {
                            AyuConfig.setLlmSystemPrompt(value.trim());
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_TEMPERATURE:
                showTemperatureDialog(s.getLlmTemperature());
                break;
            case ID_LLM_USE_CONTEXT:
                AyuConfig.setLlmUseContext(!s.getLlmUseContext());
                notifyTranslatorSettingsChanged();
                break;
            case ID_TEST_TRANSLATION:
                runTestTranslation();
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showProviderSelectorDialog(@Nullable String currentProvider) {
        final String[] keys = new String[]{"telegram", "google", "yandex", "deepl", "llm"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuProviderTelegram),
                getString(R.string.AyuProviderGoogle),
                getString(R.string.AyuProviderYandex),
                getString(R.string.AyuProviderDeepL),
                getString(R.string.AyuProviderLlm)
        };
        AyuUiDialogs.showSingleChoiceDialog(
                this,
                getString(R.string.AyuTranslationProvider),
                labels,
                indexOfKey(keys, currentProvider, 0),
                which -> {
                    AyuConfig.setTranslationProvider(keys[which]);
                    notifyTranslatorSettingsChanged();
                }
        );
    }

    private void showDeepLModeSelectorDialog(@Nullable String currentMode) {
        final String[] keys = new String[]{"free", "pro", "deeplx"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuDeepLModeFree),
                getString(R.string.AyuDeepLModePro),
                getString(R.string.AyuDeepLModeDeepLX)
        };
        AyuUiDialogs.showSingleChoiceDialog(
                this,
                getString(R.string.AyuDeepLMode),
                labels,
                indexOfKey(keys, currentMode, 0),
                which -> {
                    AyuConfig.setDeepLMode(keys[which]);
                    notifyTranslatorSettingsChanged();
                }
        );
    }

    private void showDeepLFormalitySelectorDialog(@Nullable String currentFormality) {
        final String[] keys = new String[]{"default", "more", "less"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuDeepLFormalityDefault),
                getString(R.string.AyuDeepLFormalityMore),
                getString(R.string.AyuDeepLFormalityLess)
        };
        AyuUiDialogs.showSingleChoiceDialog(
                this,
                getString(R.string.AyuDeepLFormality),
                labels,
                indexOfKey(keys, currentFormality, 0),
                which -> {
                    AyuConfig.setDeepLFormality(keys[which]);
                    notifyTranslatorSettingsChanged();
                }
        );
    }

    private void showLlmFormatSelectorDialog(@Nullable String currentFormat) {
        final String[] keys = new String[]{"openai_chat", "openai_responses", "anthropic", "custom"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuLlmFormatOpenAiChat),
                getString(R.string.AyuLlmFormatOpenAiResponses),
                getString(R.string.AyuLlmFormatAnthropic),
                getString(R.string.AyuLlmFormatCustom)
        };
        AyuUiDialogs.showSingleChoiceDialog(
                this,
                getString(R.string.AyuLlmApiFormat),
                labels,
                indexOfKey(keys, currentFormat, 0),
                which -> {
                    AyuConfig.setLlmApiFormat(keys[which]);
                    notifyTranslatorSettingsChanged();
                }
        );
    }

    private void showTemperatureDialog(double currentTemperature) {
        AyuUiDialogs.showValidatedTextInputDialog(
                this,
                getString(R.string.AyuLlmTemperature),
                getString(R.string.AyuLlmTemperatureHint),
                String.format(Locale.US, "%.2f", currentTemperature),
                false,
                false,
                1,
                1,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                null,
                getString(R.string.Reset),
                () -> {
                    AyuConfig.setLlmTemperature(AyuSettingsModel.DEFAULT.getLlmTemperature());
                    notifyTranslatorSettingsChanged();
                },
                value -> {
                    final String normalized = value.trim().replace(',', '.');
                    final double parsed;
                    try {
                        parsed = Double.parseDouble(normalized);
                    } catch (NumberFormatException e) {
                        return getString(R.string.AyuLlmTemperatureInvalid);
                    }
                    if (Double.isNaN(parsed) || Double.isInfinite(parsed) || parsed < 0.0 || parsed > 2.0) {
                        return getString(R.string.AyuLlmTemperatureInvalid);
                    }
                    AyuConfig.setLlmTemperature(parsed);
                    notifyTranslatorSettingsChanged();
                    return null;
                }
        );
    }

    private void fetchLlmModels() {
        if (fetchingModels) {
            return;
        }
        fetchingModels = true;
        refreshList();
        final WeakReference<AyuTranslatorSettingsActivity> ref = new WeakReference<>(this);
        AyuTranslateBridge.fetchLlmModels((models, error) -> {
            final AyuTranslatorSettingsActivity act = ref.get();
            if (act == null) {
                return;
            }
            act.fetchingModels = false;
            if (act.isFinishing() || act.isFinished) {
                return;
            }
            act.refreshList();
            if (!act.canShowDialog()) {
                return;
            }
            if (!TextUtils.isEmpty(error)) {
                BulletinFactory.of(act)
                        .createErrorBulletin(formatString(R.string.AyuLlmFetchModelsFailed, error))
                        .show();
                return;
            }
            if (models == null || models.isEmpty()) {
                BulletinFactory.of(act)
                        .createErrorBulletin(getString(R.string.AyuLlmNoModelsFound))
                        .show();
                return;
            }
            final String currentModel = AyuConfig.getSettings().getLlmModel();
            final CharSequence[] items = new CharSequence[models.size()];
            int selectedIndex = -1;
            for (int i = 0; i < models.size(); i++) {
                final String model = models.get(i);
                items[i] = model;
                if (TextUtils.equals(model, currentModel)) {
                    selectedIndex = i;
                }
            }
            AyuUiDialogs.showSingleChoiceDialog(
                    act,
                    getString(R.string.AyuLlmSelectModelTitle),
                    items,
                    selectedIndex,
                    which -> {
                        AyuConfig.setLlmModel(models.get(which));
                        act.notifyTranslatorSettingsChanged();
                    }
            );
        });
    }

    private void runTestTranslation() {
        if (testingConnection || !AyuTranslateBridge.isCustomProviderActive()) {
            return;
        }
        testingConnection = true;
        refreshList();
        final WeakReference<AyuTranslatorSettingsActivity> ref = new WeakReference<>(this);
        AyuTranslateBridge.testConnection((translated, error) -> {
            final AyuTranslatorSettingsActivity act = ref.get();
            if (act == null) {
                return;
            }
            act.testingConnection = false;
            if (act.isFinishing() || act.isFinished) {
                return;
            }
            act.refreshList();
            if (!act.canShowDialog()) {
                return;
            }
            final Context context = act.getParentActivity();
            if (context == null) {
                return;
            }
            final AlertDialog.Builder builder = new AlertDialog.Builder(context, act.getResourceProvider());
            if (!TextUtils.isEmpty(error)) {
                builder.setTitle(getString(R.string.AyuTestTranslationFailedTitle));
                builder.setMessage(error);
            } else {
                builder.setTitle(getString(R.string.AyuTestTranslationSuccessTitle));
                builder.setMessage(formatString(R.string.AyuTestTranslationResult, translated != null ? translated : ""));
            }
            builder.setPositiveButton(getString(R.string.OK), null);
            act.showDialog(builder.create());
        });
    }

    private static int indexOfKey(@NonNull String[] keys, @Nullable String value, int defaultIndex) {
        if (value != null) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(value)) {
                    return i;
                }
            }
        }
        return defaultIndex;
    }

    static String formatProviderName(@Nullable String provider) {
        if ("google".equals(provider)) {
            return getString(R.string.AyuProviderGoogle);
        } else if ("yandex".equals(provider)) {
            return getString(R.string.AyuProviderYandex);
        } else if ("deepl".equals(provider)) {
            return getString(R.string.AyuProviderDeepL);
        } else if ("llm".equals(provider)) {
            return getString(R.string.AyuProviderLlm);
        }
        return getString(R.string.AyuProviderTelegram);
    }

    private static String formatDeepLMode(@Nullable String mode) {
        if ("pro".equals(mode)) {
            return getString(R.string.AyuDeepLModePro);
        } else if ("deeplx".equals(mode)) {
            return getString(R.string.AyuDeepLModeDeepLX);
        }
        return getString(R.string.AyuDeepLModeFree);
    }

    private static String formatDeepLFormality(@Nullable String formality) {
        if ("more".equals(formality)) {
            return getString(R.string.AyuDeepLFormalityMore);
        } else if ("less".equals(formality)) {
            return getString(R.string.AyuDeepLFormalityLess);
        }
        return getString(R.string.AyuDeepLFormalityDefault);
    }

    private static String formatLlmApiFormat(@Nullable String format) {
        if ("openai_responses".equals(format)) {
            return getString(R.string.AyuLlmFormatOpenAiResponses);
        } else if ("anthropic".equals(format)) {
            return getString(R.string.AyuLlmFormatAnthropic);
        } else if ("custom".equals(format)) {
            return getString(R.string.AyuLlmFormatCustom);
        }
        return getString(R.string.AyuLlmFormatOpenAiChat);
    }

    private static String formatShortValue(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return getString(R.string.AyuValueNotSet);
        }
        final String trimmed = value.trim();
        if (trimmed.length() > 28) {
            return trimmed.substring(0, 27) + "…";
        }
        return trimmed;
    }

    private static String formatMaskedSingleSecret(@Nullable String secret) {
        if (secret == null || secret.trim().isEmpty()) {
            return getString(R.string.AyuSecretNotSet);
        }
        final String trimmed = secret.trim();
        if (trimmed.length() >= 8) {
            return formatString(R.string.AyuSecretConfiguredMasked, trimmed.substring(trimmed.length() - 4));
        }
        return getString(R.string.AyuSecretConfigured);
    }

    private static String formatMaskedMultiSecret(@Nullable String rawSecrets) {
        if (rawSecrets == null || rawSecrets.trim().isEmpty()) {
            return getString(R.string.AyuSecretNotSet);
        }
        final List<String> parsed = AyuTranslatorProtocol.parseApiKeys(rawSecrets);
        if (parsed.isEmpty()) {
            return getString(R.string.AyuSecretNotSet);
        }
        if (parsed.size() == 1) {
            return getString(R.string.AyuSecretKeysCountOne);
        }
        return formatString(R.string.AyuSecretKeysCount, parsed.size());
    }
}
