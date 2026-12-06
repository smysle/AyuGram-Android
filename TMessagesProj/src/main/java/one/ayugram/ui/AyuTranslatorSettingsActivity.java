package one.ayugram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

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

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.ayuTranslationSettingsChanged);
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
        refreshList();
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

        // Section 1: General
        items.add(UItem.asHeader(getString(R.string.AyuTranslatorGeneralHeader)));
        items.add(UItem.asButton(
                ID_PROVIDER,
                getString(R.string.AyuTranslationProvider),
                formatProviderName(s.getTranslationProvider())
        ));
        items.add(UItem.asCheck(ID_KEEP_ORIGINAL, getString(R.string.AyuKeepOriginalAfterTranslation))
                .setChecked(s.getKeepOriginalAfterTranslation()));
        items.add(UItem.asShadow(getString(R.string.AyuTranslatorGeneralInfo)));

        // Section 2: DeepL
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
                formatMaskedSingleSecret(AyuSecrets.getSecret(AyuSecrets.KEY_DEEPL_API_KEY))
        ));
        items.add(UItem.asShadow(getString(R.string.AyuDeepLInfo)));

        // Section 3: LLM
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
                formatMaskedMultiSecret(AyuSecrets.getSecret(AyuSecrets.KEY_LLM_API_KEYS))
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

        // Section 4: Test (only shown when a custom translation provider is active)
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
                showProviderSelectorDialog();
                break;
            case ID_KEEP_ORIGINAL:
                AyuConfig.setKeepOriginalAfterTranslation(!s.getKeepOriginalAfterTranslation());
                notifyTranslatorSettingsChanged();
                break;
            case ID_DEEPL_MODE:
                showDeepLModeSelectorDialog();
                break;
            case ID_DEEPL_FORMALITY:
                showDeepLFormalitySelectorDialog();
                break;
            case ID_DEEPLX_ENDPOINT:
                showTextInputDialog(
                        getString(R.string.AyuDeepLxCustomApi),
                        getString(R.string.AyuDeepLxCustomApiHint),
                        s.getDeepLxCustomApi(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                        null,
                        value -> {
                            AyuConfig.setDeepLxCustomApi(value.trim());
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_DEEPL_API_KEY:
                showTextInputDialog(
                        getString(R.string.AyuDeepLApiKey),
                        getString(R.string.AyuDeepLApiKeyHint),
                        AyuSecrets.getSecret(AyuSecrets.KEY_DEEPL_API_KEY),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                        getString(R.string.Clear),
                        value -> {
                            final String trimmed = value.trim();
                            AyuSecrets.putSecret(AyuSecrets.KEY_DEEPL_API_KEY, trimmed.isEmpty() ? null : trimmed);
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_API_FORMAT:
                showLlmFormatSelectorDialog();
                break;
            case ID_LLM_API_URL:
                showTextInputDialog(
                        getString(R.string.AyuLlmApiUrl),
                        getString(R.string.AyuLlmApiUrlHint),
                        s.getLlmApiUrl(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                        getString(R.string.Reset),
                        value -> {
                            final String trimmed = value.trim();
                            AyuConfig.setLlmApiUrl(trimmed.isEmpty() ? AyuSettingsModel.DEFAULT.getLlmApiUrl() : trimmed);
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_MODEL:
                showTextInputDialog(
                        getString(R.string.AyuLlmModel),
                        getString(R.string.AyuLlmModelHint),
                        s.getLlmModel(),
                        false,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                        getString(R.string.Reset),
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
                showTextInputDialog(
                        getString(R.string.AyuLlmApiKeys),
                        getString(R.string.AyuLlmApiKeysHint),
                        AyuSecrets.getSecret(AyuSecrets.KEY_LLM_API_KEYS),
                        true,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                        getString(R.string.Clear),
                        value -> {
                            final String trimmed = value.trim();
                            AyuSecrets.putSecret(AyuSecrets.KEY_LLM_API_KEYS, trimmed.isEmpty() ? null : trimmed);
                            notifyTranslatorSettingsChanged();
                        }
                );
                break;
            case ID_LLM_SYSTEM_PROMPT:
                showTextInputDialog(
                        getString(R.string.AyuLlmSystemPrompt),
                        getString(R.string.AyuLlmSystemPromptHint),
                        s.getLlmSystemPrompt(),
                        true,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                        getString(R.string.Reset),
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

    private void showProviderSelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String[] keys = new String[]{"telegram", "google", "yandex", "deepl", "llm"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuProviderTelegram),
                getString(R.string.AyuProviderGoogle),
                getString(R.string.AyuProviderYandex),
                getString(R.string.AyuProviderDeepL),
                getString(R.string.AyuProviderLlm)
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuTranslationProvider));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < keys.length) {
                AyuConfig.setTranslationProvider(keys[which]);
                notifyTranslatorSettingsChanged();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showDeepLModeSelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String[] keys = new String[]{"free", "pro", "deeplx"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuDeepLModeFree),
                getString(R.string.AyuDeepLModePro),
                getString(R.string.AyuDeepLModeDeepLX)
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuDeepLMode));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < keys.length) {
                AyuConfig.setDeepLMode(keys[which]);
                notifyTranslatorSettingsChanged();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showDeepLFormalitySelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String[] keys = new String[]{"default", "more", "less"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuDeepLFormalityDefault),
                getString(R.string.AyuDeepLFormalityMore),
                getString(R.string.AyuDeepLFormalityLess)
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuDeepLFormality));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < keys.length) {
                AyuConfig.setDeepLFormality(keys[which]);
                notifyTranslatorSettingsChanged();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showLlmFormatSelectorDialog() {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final String[] keys = new String[]{"openai_chat", "openai_responses", "anthropic", "custom"};
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.AyuLlmFormatOpenAiChat),
                getString(R.string.AyuLlmFormatOpenAiResponses),
                getString(R.string.AyuLlmFormatAnthropic),
                getString(R.string.AyuLlmFormatCustom)
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuLlmApiFormat));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < keys.length) {
                AyuConfig.setLlmApiFormat(keys[which]);
                notifyTranslatorSettingsChanged();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showTextInputDialog(
            @NonNull String title,
            @NonNull String hint,
            @Nullable String currentValue,
            boolean multiline,
            int inputType,
            @Nullable String neutralButtonLabel,
            @NonNull Utilities.Callback<String> onSave
    ) {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = createStyledEditText(context, hint, currentValue, multiline, inputType);
        container.addView(editText, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                multiline ? LayoutHelper.WRAP_CONTENT : 42
        ));

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(title);
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String text = editText.getText() != null ? editText.getText().toString() : "";
            onSave.run(text);
        });
        if (!TextUtils.isEmpty(neutralButtonLabel)) {
            builder.setNeutralButton(neutralButtonLabel, (dialog, which) -> onSave.run(""));
        }
        builder.setNegativeButton(getString(R.string.Cancel), null);
        final AlertDialog alertDialog = builder.create();
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(alertDialog);
    }

    private void showTemperatureDialog(double currentTemperature) {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), dp(4));

        final EditTextBoldCursor editText = createStyledEditText(
                context,
                getString(R.string.AyuLlmTemperatureHint),
                String.format(Locale.US, "%.2f", currentTemperature),
                false,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
        );
        container.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 42));

        final TextView errorView = new TextView(context);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        errorView.setTextColor(Theme.getColor(Theme.key_text_RedRegular, getResourceProvider()));
        errorView.setVisibility(View.GONE);
        container.addView(errorView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (errorView.getVisibility() == View.VISIBLE) {
                    errorView.setVisibility(View.GONE);
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.AyuLlmTemperature));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            final String raw = editText.getText() != null ? editText.getText().toString().trim() : "";
            final double parsed;
            try {
                parsed = Double.parseDouble(raw);
            } catch (NumberFormatException e) {
                errorView.setText(getString(R.string.AyuLlmTemperatureInvalid));
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            if (!Double.isFinite(parsed) || parsed < 0.0 || parsed > 2.0) {
                errorView.setText(getString(R.string.AyuLlmTemperatureInvalid));
                errorView.setVisibility(View.VISIBLE);
                AndroidUtilities.shakeView(editText);
                return;
            }
            AyuConfig.setLlmTemperature(parsed);
            notifyTranslatorSettingsChanged();
            dialog.dismiss();
        });
        builder.setNeutralButton(getString(R.string.Reset), (dialog, which) -> {
            AyuConfig.setLlmTemperature(AyuSettingsModel.DEFAULT.getLlmTemperature());
            notifyTranslatorSettingsChanged();
            dialog.dismiss();
        });
        builder.setNegativeButton(getString(R.string.Cancel), (dialog, which) -> dialog.dismiss());

        final AlertDialog alertDialog = builder.create();
        alertDialog.setDismissDialogByButtons(false);
        alertDialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(alertDialog);
    }

    private EditTextBoldCursor createStyledEditText(
            @NonNull Context context,
            @NonNull String hint,
            @Nullable String currentValue,
            boolean multiline,
            int inputType
    ) {
        final EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setHintColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        editText.setHintText(hint);
        editText.setLineColors(
                Theme.getColor(Theme.key_dialogInputField, getResourceProvider()),
                Theme.getColor(Theme.key_dialogInputFieldActivated, getResourceProvider()),
                Theme.getColor(Theme.key_text_RedBold, getResourceProvider())
        );
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setCursorSize(dp(20));
        editText.setCursorWidth(1.5f);
        editText.setSingleLine(!multiline);
        if (multiline) {
            editText.setMinLines(3);
            editText.setMaxLines(8);
            editText.setGravity(Gravity.START | Gravity.TOP);
        } else {
            editText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        editText.setInputType(inputType);
        editText.setText(currentValue != null ? currentValue : "");
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
        return editText;
    }

    private void fetchLlmModels() {
        if (fetchingModels) {
            return;
        }
        fetchingModels = true;
        refreshList();
        AyuTranslateBridge.fetchLlmModels((models, error) -> {
            fetchingModels = false;
            refreshList();
            final Context context = getParentActivity();
            if (context == null || getFragmentView() == null) {
                return;
            }
            if (!TextUtils.isEmpty(error)) {
                BulletinFactory.of(this)
                        .createErrorBulletin(formatString(R.string.AyuLlmFetchModelsFailed, error))
                        .show();
                return;
            }
            if (models == null || models.isEmpty()) {
                BulletinFactory.of(this)
                        .createErrorBulletin(getString(R.string.AyuLlmNoModelsFound))
                        .show();
                return;
            }
            final CharSequence[] items = models.toArray(new CharSequence[0]);
            final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
            builder.setTitle(getString(R.string.AyuLlmSelectModelTitle));
            builder.setItems(items, (dialog, which) -> {
                if (which >= 0 && which < models.size()) {
                    AyuConfig.setLlmModel(models.get(which));
                    notifyTranslatorSettingsChanged();
                }
            });
            builder.setNegativeButton(getString(R.string.Cancel), null);
            showDialog(builder.create());
        });
    }

    private void runTestTranslation() {
        if (testingConnection || !AyuTranslateBridge.isCustomProviderActive()) {
            return;
        }
        testingConnection = true;
        refreshList();
        AyuTranslateBridge.testConnection((translated, error) -> {
            testingConnection = false;
            refreshList();
            final Context context = getParentActivity();
            if (context == null || getFragmentView() == null) {
                return;
            }
            final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
            if (!TextUtils.isEmpty(error)) {
                builder.setTitle(getString(R.string.AyuTestTranslationFailedTitle));
                builder.setMessage(error);
            } else {
                builder.setTitle(getString(R.string.AyuTestTranslationSuccessTitle));
                builder.setMessage(formatString(R.string.AyuTestTranslationResult, translated != null ? translated : ""));
            }
            builder.setPositiveButton(getString(R.string.OK), null);
            showDialog(builder.create());
        });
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
