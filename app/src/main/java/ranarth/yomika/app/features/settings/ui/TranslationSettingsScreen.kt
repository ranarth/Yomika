package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ranarth.yomika.app.R
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.AppCenteredDialog
import ranarth.yomika.uikit.ChipOption
import ranarth.yomika.uikit.ChipRow
import ranarth.yomika.uikit.MiruChipFlow
import ranarth.yomika.uikit.MiruFilterChip
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.uikit.SettingsRadioRow
import ranarth.yomika.uikit.SettingsSliderRow
import ranarth.yomika.uikit.SettingsSwitchRow
import ranarth.yomika.uikit.SettingsTextField
import ranarth.yomika.uikit.SettingsValueRow
import ranarth.yomika.uikit.SheetHeaderAction
import ranarth.yomika.uikit.SheetSection
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import ranarth.yomika.app.YomikaApp
import ranarth.yomika.app.features.manga.MangaFeature
import ranarth.yomika.app.features.library.data.LibraryDataProvider
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.LimitTemplate
import ranarth.yomika.app.features.translation.data.PartialTranslationCache
import ranarth.yomika.app.features.translation.data.TranslationLogStore
import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.BatchTranslationRequest
import ranarth.yomika.translator.LanguageCode
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationUnit
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruCard
import ranarth.yomika.uikit.MiruRadius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.Locale
import ranarth.yomika.uikit.MiruTextField

private val GeminiModels = listOf(
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    // Kept as a fallback: not deprecated, but limited to accounts that already
    // used it, so it is no longer the default.
    "gemini-2.5-flash-lite",
)
private val OpenAiModels = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "deepseek-chat", "mistral-small-latest")

private enum class PromptSheetTarget { System, Manga }

private enum class ProviderSheetTarget { Primary, Fallback }

private enum class GlobalTranslationTab { Provider, Manga, Prompts, Logs }

// Translation (ported from NoveLA's translation settings): the global pair and
// switch, provider, provider keys/models, the LLM prompt, per-novel prompts,
// LLM limits and the per-novel / per-plugin overrides. Per-novel pairs live on
// the book page, per-plugin ones in the plugin settings; this screen is the
// global level they inherit from. Only the provider block that matches the
// choice is shown.
@Composable
fun TranslationSettingsScreen(
    contentPadding: PaddingValues,
    onOpen: (route: String) -> Unit,
    libraryProvider: LibraryDataProvider? = null,
) {
    val s = AppSettings
    var promptTarget by remember { mutableStateOf<PromptSheetTarget?>(null) }
    var tabName by rememberSaveable { mutableStateOf(GlobalTranslationTab.Provider.name) }
    val tab = GlobalTranslationTab.entries.firstOrNull { it.name == tabName } ?: GlobalTranslationTab.Provider
    var confirmClearPartial by remember { mutableStateOf(false) }
    var limitTemplateOpen by remember { mutableStateOf(false) }
    var providerSheet by remember { mutableStateOf<ProviderSheetTarget?>(null) }
    var partialCleared by remember { mutableStateOf(false) }
    val partialBlockCount by PartialTranslationCache.blockCount().collectAsState()
    val settingsScope = rememberCoroutineScope()
    val providerOption = TranslationProviderOption.from(s.provider)
    val isLlm = providerOption.isLlm
    // Both editable OpenAI base URLs carry the key and chapter text, so the
    // shared endpoint policy guards them alike: a LAN host needs Android 17's
    // local-network grant, a public http host is rejected.
    val endpointProvider = when (providerOption) {
        TranslationProviderOption.OpenAi -> ProviderId.OPENAI
        TranslationProviderOption.OpenAiCompatible -> ProviderId.OPENAI_COMPATIBLE
        else -> ProviderId.GOOGLE_PA
    }
    val endpointBaseUrl = when (providerOption) {
        TranslationProviderOption.OpenAi -> s.openAiBaseUrl
        TranslationProviderOption.OpenAiCompatible -> s.openAiCompatibleBaseUrl
        else -> ""
    }
    val localNetwork = rememberLocalNetworkPermission(
        provider = endpointProvider,
        baseUrl = endpointBaseUrl,
    )
    // The global switch is only meaningful once a target language is set.
    val hasGlobalPair = s.globalTarget.isNotBlank()
    val mangaContext = LocalContext.current
    val mangaAvailable = MangaFeature.available(mangaContext)

    SettingsPage(contentPadding) {
        item(key = "mode") {
            MiruCard(
                shape = RoundedCornerShape(MiruRadius.Xl),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.st_tr_global_switch),
                    subtitle = stringResource(
                        if (hasGlobalPair) R.string.st_tr_global_switch_desc else R.string.st_tr_global_needs_pair,
                    ),
                    checked = s.translationGlobalMode && hasGlobalPair,
                    onChange = { s.translationGlobalMode = it },
                    enabled = hasGlobalPair,
                )
                // Same pair editor as the per-novel and per-plugin levels.
                // At the global level a blank side is simply "not set", not
                // an inherited value.
                Column(
                    modifier = Modifier.padding(
                        horizontal = MiruSpace.L,
                        vertical = MiruSpace.S,
                    ),
                ) {
                    TranslationPairControls(
                        source = s.globalSource,
                        target = s.globalTarget,
                        onPairChange = { source, target ->
                            s.globalSource = source
                            s.globalTarget = target
                            // The global mode can never stay on without a target.
                            if (s.globalTarget.isBlank()) s.translationGlobalMode = false
                        },
                        isGlobal = true,
                        sectionTitle = stringResource(R.string.st_tr_pair),
                    )
                }
            }
        }
        item(key = "tabs") {
            ChipRow(
                options = buildList {
                    add(ChipOption(GlobalTranslationTab.Provider.name, stringResource(R.string.st_tr_tab_provider)))
                    if (mangaAvailable) add(ChipOption(GlobalTranslationTab.Manga.name, stringResource(R.string.st_tr_tab_manga)))
                    add(ChipOption(GlobalTranslationTab.Prompts.name, stringResource(R.string.st_tr_tab_prompts)))
                    add(ChipOption(GlobalTranslationTab.Logs.name, stringResource(R.string.st_tr_tab_logs)))
                },
                selectedIds = setOf(tab.name),
                onToggle = { tabName = it },
                pill = true,
                contentPadding = PaddingValues(0.dp),
            )
        }
        if (mangaAvailable && tab == GlobalTranslationTab.Manga) {
            item(key = "manga") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_manga_title),
                    description = stringResource(R.string.st_manga_desc),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    MangaTranslationSection(
                        showPerformance = true,
                        onOpenOcrModels = { onOpen(SettingsRoutes.OcrModels) },
                    )
                }
            }
        }
        if (tab == GlobalTranslationTab.Provider) item(key = "provider") {
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_provider),
                description = stringResource(R.string.st_tr_provider_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                // Stitch: one selected-provider field; the list opens on tap
                // and only the chosen provider's fields follow below. The
                // fallback provider is optional: blank means off, and a
                // chapter that fails mid-way resumes its remaining chunks
                // on the backup instead of stopping.
                Column(
                    Modifier.padding(horizontal = MiruSpace.L, vertical = MiruSpace.M),
                ) {
                    ProviderPillField(
                        label = stringResource(R.string.st_tr_selected_provider),
                        value = stringResource(providerOption.label),
                        onClick = { providerSheet = ProviderSheetTarget.Primary },
                    )
                    Spacer(Modifier.height(MiruSpace.M))
                    ProviderPillField(
                        label = stringResource(R.string.st_tr_fallback_provider),
                        value = if (s.fallbackProvider.isBlank()) {
                            stringResource(R.string.st_tr_fallback_provider_off)
                        } else {
                            stringResource(
                                TranslationProviderOption.from(s.fallbackProvider).label,
                            )
                        },
                        onClick = { providerSheet = ProviderSheetTarget.Fallback },
                    )
                    Spacer(Modifier.height(MiruSpace.S))
                    Text(
                        text = stringResource(R.string.st_tr_fallback_provider_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
        }
        if (tab == GlobalTranslationTab.Provider) when (providerOption) {
            TranslationProviderOption.GooglePa -> item(key = "pa") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_tr_pa_keys),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_keys_label),
                        value = s.googlePaKeys,
                        onChange = { s.googlePaKeys = it },
                        placeholder = "AIzaSy…\nAIzaSy…",
                        tip = stringResource(R.string.st_tr_pa_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                }
            }
            TranslationProviderOption.Gemini -> item(key = "gemini") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_gemini),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_gemini_key),
                        value = s.geminiKeys,
                        onChange = { s.geminiKeys = it },
                        placeholder = "AIzaSy…\nAIzaSy…",
                        tip = stringResource(R.string.st_tr_gemini_key_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_model),
                        value = s.geminiModel,
                        onChange = { s.geminiModel = it },
                        tip = stringResource(R.string.st_tr_gemini_model_tip),
                    )
                    ModelChips(models = GeminiModels, selected = s.geminiModel, onPick = { s.geminiModel = it })
                    MiruRowDivider()
                    FallbackModelsRow(
                        value = s.geminiFallbackModels,
                        primaryModel = s.geminiModel,
                        placeholder = "gemini-3.1-flash-lite",
                        onChange = { s.geminiFallbackModels = it },
                    )
                    MiruRowDivider()
                    DeepThinkingRow()
                    MiruRowDivider()
                    TranslationTuningField(
                        value = s.geminiTranslationTuningExtraBody,
                        tipRes = R.string.st_tr_translation_tuning_tip_gemini,
                        placeholder = "{\"topP\": 0.8}",
                        onChange = { s.geminiTranslationTuningExtraBody = it },
                    )
                }
            }
            TranslationProviderOption.OpenAi -> item(key = "openai") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_openai),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_openai_url),
                        value = s.openAiBaseUrl,
                        onChange = { s.openAiBaseUrl = it },
                        tip = stringResource(R.string.st_tr_openai_url_tip),
                        error = localNetwork.errorRes?.let { stringResource(it) },
                    )
                    if (localNetwork.required) {
                        MiruRowDivider()
                        SettingsValueRow(
                            title = stringResource(R.string.st_tr_local_network_allow),
                            subtitle = stringResource(
                                if (localNetwork.denied) {
                                    R.string.st_tr_local_network_denied
                                } else {
                                    R.string.st_tr_local_network_allow_desc
                                },
                            ),
                            value = stringResource(R.string.st_tr_local_network_grant),
                            onClick = localNetwork.request,
                        )
                    }
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_openai_keys),
                        value = s.openAiKeys,
                        onChange = { s.openAiKeys = it },
                        placeholder = "sk-…\nsk-…",
                        tip = stringResource(R.string.st_tr_openai_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_model),
                        value = s.openAiModel,
                        onChange = { s.openAiModel = it },
                        tip = stringResource(R.string.st_tr_openai_model_tip),
                    )
                    ModelChips(models = OpenAiModels, selected = s.openAiModel, onPick = { s.openAiModel = it })
                    MiruRowDivider()
                    FallbackModelsRow(
                        value = s.openAiFallbackModels,
                        primaryModel = s.openAiModel,
                        placeholder = "gpt-4o",
                        onChange = { s.openAiFallbackModels = it },
                    )
                    MiruRowDivider()
                    DeepThinkingRow()
                    MiruRowDivider()
                    TranslationTuningField(
                        value = s.openAiTranslationTuningExtraBody,
                        tipRes = R.string.st_tr_translation_tuning_tip_openai,
                        placeholder = "{\"temperature\": 0.3}",
                        onChange = { s.openAiTranslationTuningExtraBody = it },
                    )
                }
            }
            TranslationProviderOption.OpenAiCompatible -> item(key = "openai_compatible") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_openai_compatible),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_openai_url),
                        value = s.openAiCompatibleBaseUrl,
                        onChange = { s.openAiCompatibleBaseUrl = it },
                        tip = stringResource(R.string.st_tr_openai_compatible_url_tip),
                        error = localNetwork.errorRes?.let { stringResource(it) },
                    )
                    if (localNetwork.required) {
                        MiruRowDivider()
                        SettingsValueRow(
                            title = stringResource(R.string.st_tr_local_network_allow),
                            subtitle = stringResource(
                                if (localNetwork.denied) {
                                    R.string.st_tr_local_network_denied
                                } else {
                                    R.string.st_tr_local_network_allow_desc
                                },
                            ),
                            value = stringResource(R.string.st_tr_local_network_grant),
                            onClick = localNetwork.request,
                        )
                    }
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_openai_keys),
                        value = s.openAiCompatibleKeys,
                        onChange = { s.openAiCompatibleKeys = it },
                        placeholder = "sk-…\nsk-…",
                        tip = stringResource(R.string.st_tr_openai_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_model),
                        value = s.openAiCompatibleModel,
                        onChange = { s.openAiCompatibleModel = it },
                        tip = stringResource(R.string.st_tr_openai_compatible_model_tip),
                    )
                    MiruRowDivider()
                    FallbackModelsRow(
                        value = s.openAiCompatibleFallbackModels,
                        primaryModel = s.openAiCompatibleModel,
                        placeholder = "gpt-4o-mini",
                        onChange = { s.openAiCompatibleFallbackModels = it },
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_response_path),
                        value = s.openAiCompatibleResponsePath,
                        onChange = { s.openAiCompatibleResponsePath = it },
                        placeholder = "choices[0].message.content",
                        tip = stringResource(R.string.st_tr_response_path_tip),
                    )
                    MiruRowDivider()
                    DeepThinkingRow()
                    MiruRowDivider()
                    TranslationTuningField(
                        value = s.translationTuningExtraBody,
                        tipRes = R.string.st_tr_translation_tuning_tip,
                        placeholder = "{\"temperature\": 0.3}",
                        onChange = { s.translationTuningExtraBody = it },
                    )
                    MiruRowDivider()
                    OpenAiCompatibleTestRow()
                }
            }
            TranslationProviderOption.Anthropic -> item(key = "anthropic") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_anthropic),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_anthropic_keys),
                        value = s.anthropicKeys,
                        onChange = { s.anthropicKeys = it },
                        placeholder = "sk-ant-…\nsk-ant-…",
                        tip = stringResource(R.string.st_tr_anthropic_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_model),
                        value = s.anthropicModel,
                        onChange = { s.anthropicModel = it },
                        tip = stringResource(R.string.st_tr_anthropic_model_tip),
                    )
                    MiruRowDivider()
                    FallbackModelsRow(
                        value = s.anthropicFallbackModels,
                        primaryModel = s.anthropicModel,
                        placeholder = "claude-sonnet-5-5",
                        onChange = { s.anthropicFallbackModels = it },
                    )
                    MiruRowDivider()
                    DeepThinkingRow()
                    MiruRowDivider()
                    TranslationTuningField(
                        value = s.anthropicTranslationTuningExtraBody,
                        tipRes = R.string.st_tr_translation_tuning_tip_anthropic,
                        placeholder = "{\"temperature\": 0.3}",
                        onChange = { s.anthropicTranslationTuningExtraBody = it },
                    )
                }
            }
            TranslationProviderOption.DeepL -> item(key = "deepl") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_deepl),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_deepl_keys),
                        value = s.deeplKeys,
                        onChange = { s.deeplKeys = it },
                        placeholder = "…:fx\n…:fx",
                        tip = stringResource(R.string.st_tr_deepl_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                }
            }
            TranslationProviderOption.YandexCloud -> item(key = "yandex_cloud") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_provider_yandex_cloud),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_yandex_cloud_keys),
                        value = s.yandexCloudKeys,
                        onChange = { s.yandexCloudKeys = it },
                        placeholder = "AQVN…\nAQVN…",
                        tip = stringResource(R.string.st_tr_yandex_cloud_keys_tip),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        revealable = true,
                    )
                    MiruRowDivider()
                    SettingsTextField(
                        label = stringResource(R.string.st_tr_yandex_cloud_folder),
                        value = s.yandexCloudFolderId,
                        onChange = { s.yandexCloudFolderId = it },
                        tip = stringResource(R.string.st_tr_yandex_cloud_folder_tip),
                    )
                }
            }
            TranslationProviderOption.GoogleFree,
            TranslationProviderOption.YandexFree,
            TranslationProviderOption.YandexPa -> Unit
        }
        // The prompt editors stay reachable whatever provider is selected:
        // hiding them for non-LLM providers made the system prompt look
        // deleted when switching providers. Only the token limit below is
        // LLM-specific.
        if (tab == GlobalTranslationTab.Prompts) {
            item(key = "prompts") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_tr_prompts),
                    description = stringResource(R.string.st_tr_prompts_desc),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsValueRow(
                        title = stringResource(R.string.st_tr_system_prompt),
                        value = if (s.activePrompt.isBlank()) {
                            stringResource(R.string.st_tr_prompt_default)
                        } else {
                            stringResource(R.string.st_tr_prompt_custom)
                        },
                        onClick = { promptTarget = PromptSheetTarget.System },
                    )
                    if (mangaAvailable) {
                        MiruRowDivider()
                        SettingsValueRow(
                            title = stringResource(R.string.st_tr_manga_prompt),
                            subtitle = stringResource(R.string.st_tr_manga_prompt_desc),
                            value = if (s.mangaPrompt.isBlank()) {
                                stringResource(R.string.st_tr_prompt_default)
                            } else {
                                stringResource(R.string.st_tr_prompt_custom)
                            },
                            onClick = { promptTarget = PromptSheetTarget.Manga },
                        )
                    }
                    MiruRowDivider()
                    SettingsValueRow(
                        title = stringResource(R.string.st_tr_novel_prompts),
                        subtitle = stringResource(R.string.st_tr_novel_prompts_desc),
                        value = stringResource(R.string.st_tr_novel_prompts_count_fmt, s.novelPrompts.size),
                        onClick = { onOpen(SettingsRoutes.NovelPrompts) },
                    )
                }
            }
            if (isLlm) item(key = "limits") {
                SettingsSectionCard(
                    title = stringResource(R.string.st_tr_limits),
                    description = stringResource(R.string.st_tr_limits_desc),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    SettingsSliderRow(
                        title = stringResource(R.string.st_tr_tokens),
                        subtitle = stringResource(R.string.st_tr_tokens_desc),
                        valueText = if (s.maxOutputTokens == 0) {
                            stringResource(R.string.st_tr_tokens_auto)
                        } else {
                            s.maxOutputTokens.toString()
                        },
                        value = s.maxOutputTokens.toFloat(),
                        range = 0f..16_000f,
                        steps = 15,
                        onChange = { s.maxOutputTokens = it.toInt() / 1000 * 1000 },
                    )
                }
            }
        }
        if (tab == GlobalTranslationTab.Prompts) item(key = "glossary") {
            SettingsSectionCard(
                title = stringResource(R.string.st_glossary),
                description = stringResource(R.string.st_glossary_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsValueRow(
                    title = stringResource(R.string.st_glossary),
                    value = stringResource(R.string.st_glossary_count_fmt, s.glossary.size),
                    onClick = { onOpen(SettingsRoutes.Glossary) },
                )
            }
        }
        if (tab == GlobalTranslationTab.Prompts) item(key = "advanced") {
            val maxConcurrency = providerOption.maxChunkConcurrency
            val concurrency = s.chunkConcurrency.coerceIn(1, maxConcurrency)
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_advanced),
                description = stringResource(R.string.st_tr_advanced_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsSliderRow(
                    title = stringResource(R.string.st_tr_timeout),
                    subtitle = stringResource(R.string.st_tr_timeout_desc),
                    valueText = stringResource(R.string.st_tr_seconds_fmt, s.timeoutSeconds),
                    value = s.timeoutSeconds.toFloat(),
                    range = 30f..600f,
                    steps = 56,
                    onChange = {
                        s.timeoutSeconds = ((it.toInt() + 5) / 10 * 10).coerceIn(30, 600)
                    },
                )
                MiruRowDivider()
                SettingsSliderRow(
                    title = stringResource(R.string.st_tr_attempts),
                    subtitle = stringResource(R.string.st_tr_attempts_desc),
                    valueText = s.maxAttempts.toString(),
                    value = s.maxAttempts.toFloat(),
                    range = 1f..10f,
                    steps = 8,
                    onChange = { s.maxAttempts = it.toInt() },
                )
                MiruRowDivider()
                SettingsSliderRow(
                    title = stringResource(R.string.st_tr_max_chars),
                    subtitle = stringResource(R.string.st_tr_max_chars_desc),
                    valueText = if (s.maxCharsPerRequest == 0) {
                        stringResource(R.string.st_tr_tokens_auto)
                    } else {
                        s.maxCharsPerRequest.toString()
                    },
                    value = s.maxCharsPerRequest.toFloat(),
                    range = 0f..50_000f,
                    steps = 49,
                    onChange = { s.maxCharsPerRequest = it.toInt() / 1_000 * 1_000 },
                )
                MiruRowDivider()
                SettingsSliderRow(
                    title = stringResource(R.string.st_tr_concurrency),
                    subtitle = stringResource(R.string.st_tr_concurrency_desc),
                    valueText = concurrency.toString(),
                    value = concurrency.toFloat(),
                    range = 1f..maxConcurrency.toFloat(),
                    steps = maxConcurrency - 2,
                    onChange = { s.chunkConcurrency = it.toInt().coerceIn(1, maxConcurrency) },
                )
                val currentTemplate = LimitTemplate.matching(
                    timeoutSeconds = s.timeoutSeconds,
                    retryAttempts = s.maxAttempts,
                    maxCharsPerRequest = s.maxCharsPerRequest,
                    parallelRequests = concurrency,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
                ) {
                    MiruFilterChip(
                        selected = false,
                        onClick = { limitTemplateOpen = true },
                        label = stringResource(R.string.st_tr_limit_template),
                        leadingIcon = Icons.Filled.Tune,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = currentTemplate?.let { limitTemplateLabel(it) }
                            ?: stringResource(R.string.st_tr_limit_template_custom),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
        }
        if (tab == GlobalTranslationTab.Prompts) item(key = "display") {
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_display),
                description = stringResource(R.string.st_tr_display_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                // NoveLA semantics: off / translation first / original first.
                // One horizontally scrolling chip line, never a wrapping row.
                ChipRow(
                    options = listOf(
                        ChipOption("off", stringResource(R.string.st_off)),
                        ChipOption("translation", stringResource(R.string.st_tr_order_translation)),
                        ChipOption("original", stringResource(R.string.st_tr_order_original)),
                    ),
                    selectedIds = setOf(
                        when {
                            !s.parallelEnabled -> "off"
                            s.parallelOrder == "TRANSLATION_FIRST" -> "translation"
                            else -> "original"
                        },
                    ),
                    onToggle = { id ->
                        when (id) {
                            "off" -> s.parallelEnabled = false
                            "translation" -> {
                                s.parallelEnabled = true
                                s.parallelOrder = "TRANSLATION_FIRST"
                            }
                            else -> {
                                s.parallelEnabled = true
                                s.parallelOrder = "ORIGINAL_FIRST"
                            }
                        }
                    },
                    contentPadding = PaddingValues(MiruSpace.L),
                )
            }
        }
        if (tab == GlobalTranslationTab.Logs) item(key = "novels") {
            // Per-novel overrides sit next to the global pair they inherit
            // from; the per-plugin overrides follow below.
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_novels),
                description = stringResource(R.string.st_tr_novels_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsValueRow(
                    title = stringResource(R.string.st_tr_novels_open),
                    value = stringResource(
                        R.string.st_tr_novels_enabled_fmt,
                        s.novelTranslation.values.count { it.enabled },
                    ),
                    onClick = { onOpen(SettingsRoutes.NovelTranslation) },
                )
            }
        }
        if (tab == GlobalTranslationTab.Logs) item(key = "plugins") {
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_plugins),
                description = stringResource(R.string.st_tr_plugins_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsValueRow(
                    title = stringResource(R.string.st_tr_plugins_open),
                    value = stringResource(
                        R.string.st_tr_plugins_enabled_fmt,
                        s.pluginTranslation.values.count { it.enabled },
                    ),
                    onClick = { onOpen(SettingsRoutes.PluginTranslation) },
                )
            }
        }
        if (tab == GlobalTranslationTab.Logs) item(key = "logs") {
            val logCount by TranslationLogStore.entries.collectAsState()
            SettingsSectionCard(
                title = stringResource(R.string.st_tr_logs),
                description = stringResource(R.string.st_tr_logs_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.st_tr_logs_fab),
                    subtitle = stringResource(R.string.st_tr_logs_fab_desc),
                    checked = s.translationLogsFabEnabled,
                    onChange = { s.translationLogsFabEnabled = it },
                )
                SettingsValueRow(
                    title = stringResource(R.string.st_tr_logs_open),
                    value = stringResource(R.string.st_tr_logs_count_fmt, logCount.size),
                    onClick = { onOpen(SettingsRoutes.TranslationLogs) },
                )
                SettingsSliderRow(
                    title = stringResource(R.string.st_tr_partial_cache_ttl),
                    subtitle = stringResource(R.string.st_tr_partial_cache_ttl_desc),
                    valueText = when {
                        s.partialCacheTtlMinutes < 60 -> stringResource(
                            R.string.st_interval_minutes_fmt,
                            s.partialCacheTtlMinutes,
                        )
                        s.partialCacheTtlMinutes < 1_440 -> stringResource(
                            R.string.st_tr_partial_cache_hours_fmt,
                            s.partialCacheTtlMinutes / 60,
                        )
                        else -> stringResource(
                            R.string.st_tr_partial_cache_days_fmt,
                            s.partialCacheTtlMinutes / 1_440,
                        )
                    },
                    value = s.partialCacheTtlMinutes.toFloat(),
                    range = 20f..4_320f,
                    steps = 214,
                    onChange = {
                        s.partialCacheTtlMinutes =
                            (it.toInt() / 20 * 20).coerceIn(20, 4_320)
                    },
                )
                SettingsValueRow(
                    title = stringResource(R.string.st_tr_partial_cache_clear),
                    value = if (partialCleared && partialBlockCount == 0) {
                        stringResource(R.string.st_tr_partial_cache_cleared)
                    } else {
                        stringResource(
                            R.string.st_tr_partial_cache_count_fmt,
                            partialBlockCount,
                        )
                    },
                    onClick = { confirmClearPartial = true },
                )
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        PartialTranslationCache.require().refreshCount()
    }
    if (confirmClearPartial) {
        AppBottomSheet(
            title = stringResource(R.string.st_tr_partial_cache_clear),
            description = stringResource(
                R.string.st_tr_partial_cache_clear_desc,
                partialBlockCount,
            ),
            onClose = { confirmClearPartial = false },
            doneLabel = stringResource(R.string.st_delete),
            onDone = {
                settingsScope.launch { PartialTranslationCache.require().clearAll() }
                partialCleared = true
                confirmClearPartial = false
            },
            doneDanger = true,
        ) {
            Spacer(modifier = Modifier.height(MiruSpace.Xs))
        }
    }

    if (limitTemplateOpen) {
        LimitTemplateDialog(
            current = LimitTemplate.matching(
                timeoutSeconds = s.timeoutSeconds,
                retryAttempts = s.maxAttempts,
                maxCharsPerRequest = s.maxCharsPerRequest,
                parallelRequests = s.chunkConcurrency
                    .coerceIn(1, providerOption.maxChunkConcurrency),
            ),
            onClose = { limitTemplateOpen = false },
            onApply = { template ->
                s.timeoutSeconds = template.timeoutSeconds
                s.maxAttempts = template.retryAttempts
                s.maxCharsPerRequest = template.maxCharsPerRequest
                s.chunkConcurrency = template.parallelRequests
                limitTemplateOpen = false
            },
        )
    }

    providerSheet?.let { target ->
        val fallback = target == ProviderSheetTarget.Fallback
        AppBottomSheet(
            title = stringResource(
                if (fallback) {
                    R.string.st_tr_fallback_provider
                } else {
                    R.string.st_tr_provider
                },
            ),
            description = stringResource(
                if (fallback) {
                    R.string.st_tr_fallback_provider_desc
                } else {
                    R.string.st_tr_provider_desc
                },
            ),
            onClose = { providerSheet = null },
        ) {
            if (fallback) {
                SettingsRadioRow(
                    title = stringResource(R.string.st_tr_fallback_provider_off),
                    subtitle = stringResource(R.string.st_tr_fallback_provider_off_desc),
                    selected = s.fallbackProvider.isBlank(),
                    onClick = {
                        s.fallbackProvider = ""
                        providerSheet = null
                    },
                )
            }
            TranslationProviderOption.entries.forEachIndexed { index, option ->
                if (index > 0 || fallback) MiruRowDivider()
                SettingsRadioRow(
                    title = stringResource(option.label),
                    subtitle = stringResource(option.description),
                    selected = if (fallback) {
                        s.fallbackProvider == option.key
                    } else {
                        s.provider == option.key
                    },
                    onClick = {
                        if (fallback) {
                            s.fallbackProvider = option.key
                        } else {
                            s.provider = option.key
                            s.chunkConcurrency =
                                s.chunkConcurrency.coerceAtMost(option.maxChunkConcurrency)
                        }
                        providerSheet = null
                    },
                )
            }
        }
    }

    when (promptTarget) {
        PromptSheetTarget.System -> PromptManagerSheet(onClose = { promptTarget = null })
        PromptSheetTarget.Manga -> PromptManagerSheet(
            onClose = { promptTarget = null },
            titleRes = R.string.st_tr_manga_prompt,
            descriptionRes = R.string.st_tr_manga_prompt_sheet_desc,
            initialText = s.mangaPrompt,
            onSaveText = { s.mangaPrompt = it },
        )
        null -> Unit
    }
}

@Composable
private fun limitTemplateLabel(template: LimitTemplate): String = when (template) {
    LimitTemplate.Default -> stringResource(R.string.st_tr_limit_template_default)
    // Brand names stay untranslated in every locale.
    LimitTemplate.OpenRouter -> "OpenRouter"
    LimitTemplate.Gemini -> "Gemini"
    LimitTemplate.PaidApi -> stringResource(R.string.st_tr_limit_template_paid_api)
    LimitTemplate.SlowerFreeApi ->
        stringResource(R.string.st_tr_limit_template_slower_free_api)
}

// Stitch Limit Template selection: centered dialog, single-select preset
// chips, Cancel/APPLY at the end of the action row. Nothing is written
// until APPLY; a Custom current state starts with no chip selected.
@Composable
private fun LimitTemplateDialog(
    current: LimitTemplate?,
    onClose: () -> Unit,
    onApply: (LimitTemplate) -> Unit,
) {
    var selected by remember(current) { mutableStateOf(current) }
    AppCenteredDialog(
        title = stringResource(R.string.st_tr_limit_template),
        description = stringResource(R.string.st_tr_limit_template_desc),
        onClose = onClose,
        closeLabel = stringResource(R.string.st_cancel),
        doneLabel = stringResource(R.string.st_tr_limit_template_apply),
        doneEnabled = selected != null,
        actionsAtEnd = true,
        onDone = { selected?.let(onApply) },
    ) {
        Spacer(Modifier.height(MiruSpace.M))
        MiruChipFlow {
            LimitTemplate.entries.forEach { template ->
                MiruFilterChip(
                    selected = selected == template,
                    onClick = { selected = template },
                    label = limitTemplateLabel(template),
                )
            }
        }
    }
}

// Stitch selected-provider pill field, shared by the primary and the
// optional fallback provider rows.
@Composable
private fun ProviderPillField(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium
            .copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(MiruSpace.S))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(ranarth.yomika.uikit.miruCardSurface())
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                RoundedCornerShape(50),
            )
            .clickable { onClick() }
            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.M),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = LocalMiruExtraColors.current.muted,
        )
    }
}

// Fallback models (Stitch): pill container with a round "+" button on the
// left and the added models as removable chips scrolling horizontally.
// Max 5; stored one per line, tried in order when the primary fails.
// One row per LLM provider, each bound to that provider's own list.
@Composable
private fun FallbackModelsRow(
    value: String,
    primaryModel: String,
    placeholder: String,
    onChange: (String) -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    val scheme = MaterialTheme.colorScheme
    val models = value.lineSequence()
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5).toList()
    var adding by remember { mutableStateOf(false) }
    val atLimit = models.size >= 5

    Column(
        modifier = Modifier.padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.st_tr_fallback_models),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${models.size}/5",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = extra.muted,
            )
        }
        Spacer(Modifier.height(MiruSpace.S))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(scheme.surfaceVariant)
                .border(1.dp, extra.muted.copy(alpha = 0.60f), RoundedCornerShape(50))
                .padding(start = 6.dp, end = MiruSpace.M, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (atLimit) extra.muted.copy(alpha = 0.35f) else extra.accent,
                    )
                    .clickable(enabled = !atLimit) { adding = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.st_tr_fallback_add),
                    tint = extra.onAccent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
            ) {
                if (models.isEmpty()) {
                    Text(
                        text = stringResource(R.string.st_tr_fallback_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extra.muted,
                        maxLines = 1,
                    )
                }
                models.forEach { model ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(scheme.surface)
                            .border(
                                1.dp,
                                extra.muted.copy(alpha = 0.45f),
                                RoundedCornerShape(50),
                            )
                            .padding(start = MiruSpace.M, end = MiruSpace.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = model,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                        IconButton(
                            onClick = {
                                onChange(models.filter { it != model }.joinToString("\n"))
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(
                                    R.string.st_tr_fallback_remove,
                                ),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.st_tr_fallback_models_tip),
            style = MaterialTheme.typography.bodySmall,
            color = extra.muted,
            modifier = Modifier.padding(top = MiruSpace.Xs),
        )
    }

    if (adding) {
        var input by remember { mutableStateOf("") }
        val clean = input.trim()
        val duplicate = clean.isNotEmpty() &&
            (clean in models || clean == primaryModel.trim())
        AppCenteredDialog(
            title = stringResource(R.string.st_tr_fallback_add),
            description = stringResource(R.string.st_tr_fallback_add_desc),
            onClose = { adding = false },
            doneLabel = stringResource(R.string.st_tr_fallback_add_button),
            doneEnabled = clean.isNotEmpty() && !duplicate && !atLimit,
            onDone = {
                onChange((models + clean).take(5).joinToString("\n"))
                adding = false
            },
            closeLabel = stringResource(R.string.st_cancel),
        ) {
            MiruTextField(
                value = input,
                onValueChange = { input = it },
                label = stringResource(R.string.st_tr_model),
                placeholder = placeholder,
                isError = duplicate,
                supportingText = if (duplicate) {
                    stringResource(R.string.st_tr_fallback_duplicate)
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// Translation Tuning: extra JSON merged into the provider request (the
// body, or generationConfig for Gemini). One field per LLM provider, each
// bound to that provider's own JSON; the tip names its merge target.
@Composable
private fun TranslationTuningField(
    value: String,
    tipRes: Int,
    placeholder: String,
    onChange: (String) -> Unit,
) {
    SettingsTextField(
        label = stringResource(R.string.st_tr_translation_tuning),
        value = value,
        onChange = onChange,
        placeholder = placeholder,
        tip = stringResource(tipRes),
        error = if (
            value.isNotBlank() &&
            runCatching { org.json.JSONObject(value.trim()) }.isFailure
        ) {
            stringResource(R.string.st_tr_translation_tuning_invalid)
        } else {
            null
        },
        singleLine = false,
        minLines = 2,
        maxLines = 5,
    )
}

@Composable
private fun DeepThinkingRow() {
    val s = AppSettings
    val extra = LocalMiruExtraColors.current
    Column(
        modifier = Modifier.padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
    ) {
        Text(
            text = stringResource(R.string.st_tr_deep_thinking),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(R.string.st_tr_deep_thinking_tip),
            style = MaterialTheme.typography.bodySmall,
            color = extra.muted,
        )
    }
    MiruChipFlow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MiruSpace.L)
            .padding(bottom = MiruSpace.M),
    ) {
        MiruFilterChip(
            selected = s.deepThinkingEffort.isBlank(),
            onClick = { s.deepThinkingEffort = "" },
            label = stringResource(R.string.st_off),
        )
        listOf("low" to "Low", "medium" to "Medium", "high" to "High").forEach { (value, label) ->
            MiruFilterChip(
                selected = s.deepThinkingEffort == value,
                onClick = { s.deepThinkingEffort = value },
                label = label,
            )
        }
    }
}

@Composable
private fun ModelChips(models: List<String>, selected: String, onPick: (String) -> Unit) {
    MiruChipFlow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MiruSpace.L)
            .padding(bottom = MiruSpace.M),
    ) {
        models.forEach { model ->
            MiruFilterChip(selected = selected == model, onClick = { onPick(model) }, label = model)
        }
    }
}

// The LLM system prompt: editor with the two placeholders, saved presets
// (tap loads, cross deletes), "save as preset" by name, and the locale switch
// for the language names put into the placeholders. Applies on Apply.
@Composable
fun PromptManagerSheet(
    onClose: () -> Unit,
    titleRes: Int = R.string.st_tr_system_prompt,
    descriptionRes: Int = R.string.st_tr_prompt_sheet_desc,
    initialText: String = AppSettings.activePrompt,
    onSaveText: (String) -> Unit = { AppSettings.activePrompt = it },
) {
    val s = AppSettings
    var text by remember(initialText) { mutableStateOf(initialText) }
    var englishNames by remember { mutableStateOf(s.promptEnglishLocale) }
    var presetName by remember { mutableStateOf("") }
    val extra = LocalMiruExtraColors.current
    val clean = presetName.trim()

    AppBottomSheet(
        title = stringResource(titleRes),
        description = stringResource(descriptionRes),
        onClose = onClose,
        doneLabel = stringResource(R.string.st_apply),
        onDone = {
            onSaveText(text)
            s.promptEnglishLocale = englishNames
            onClose()
        },
        // Prompt reset is a header action, not a button at the bottom.
        headerAction = {
            SheetHeaderAction(
                label = stringResource(R.string.st_tr_prompt_reset),
                enabled = text.isNotEmpty(),
                onClick = { text = "" },
            )
        },
    ) {
        MiruTextField(
            value = text,
            onValueChange = { text = it },
            label = stringResource(R.string.st_tr_prompt_label),
            placeholder = stringResource(R.string.st_tr_prompt_placeholder),
            singleLine = false,
            minLines = 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.st_tr_prompt_placeholders),
            style = MaterialTheme.typography.bodySmall,
            color = extra.muted,
            modifier = Modifier.padding(top = MiruSpace.Xs),
        )
        SheetSection(title = stringResource(R.string.st_tr_presets)) {
            if (s.promptPresets.isEmpty()) {
                Text(
                    text = stringResource(R.string.st_tr_presets_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = extra.muted,
                )
            }
            // Stitch: each preset is its own pill card with a close icon.
            s.promptPresets.toList().forEach { (name, prompt) ->
                MiruCard(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(MiruRadius.Xl),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = MiruSpace.L,
                        end = MiruSpace.S,
                        top = MiruSpace.Xs,
                        bottom = MiruSpace.Xs,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = MiruSpace.S),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { text = prompt }, modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { s.promptPresets.removeAll { it.first == name } }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.st_delete),
                                tint = extra.muted,
                                modifier = Modifier.padding(0.dp),
                            )
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MiruSpace.S),
            ) {
                MiruTextField(
                    value = presetName,
                    onValueChange = { presetName = it.take(32) },
                    label = stringResource(R.string.st_tr_preset_name),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                MiruButton(
                    onClick = {
                        s.promptPresets.removeAll { it.first.equals(clean, ignoreCase = true) }
                        s.promptPresets.add(0, clean to text)
                        presetName = ""
                    },
                    enabled = clean.isNotEmpty() && text.isNotBlank(),
                ) {
                    Text(text = stringResource(R.string.st_tr_preset_save))
                }
            }
        }
        SettingsSwitchRow(
            title = stringResource(R.string.st_tr_english_names),
            subtitle = stringResource(R.string.st_tr_english_names_desc),
            checked = englishNames,
            onChange = { englishNames = it },
        )
    }
}

/**
 * Sends one sample sentence through the real OpenAI-compatible pipeline (current
 * field values, global language pair) and shows the result or error inline.
 * The request also lands in the translation logs like any other.
 */
@Composable
private fun OpenAiCompatibleTestRow() {
    val s = AppSettings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = LocalMiruExtraColors.current
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var testGeneration by remember { mutableStateOf(0) }
    // Editing the endpoint/model/path invalidates the previous result.
    val configKey = listOf(
        s.openAiCompatibleBaseUrl,
        s.openAiCompatibleModel,
        s.openAiCompatibleFallbackModels,
        s.openAiCompatibleResponsePath,
        s.openAiCompatibleKeys,
        s.deepThinkingEffort,
        s.translationTuningExtraBody,
    )
    androidx.compose.runtime.LaunchedEffect(configKey) {
        result = null
        failed = false
    }
    val configured = s.openAiCompatibleBaseUrl.isNotBlank() &&
        s.openAiCompatibleModel.isNotBlank()

    Column(
        modifier = Modifier.padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.st_tr_test_model),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = when {
                        testing -> stringResource(R.string.st_tr_test_model_running)
                        !configured ->
                            stringResource(R.string.st_tr_test_model_not_configured)
                        else -> stringResource(R.string.st_tr_test_model_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = extra.muted,
                )
            }
            MiruButton(
                onClick = {
                    testing = true
                    result = null
                    failed = false
                    val generation = ++testGeneration
                    scope.launch {
                      try {
                        val started = System.currentTimeMillis()
                        val source = runCatching { LanguageCode.parse(s.globalSource) }
                            .getOrNull() ?: LanguageCode.parse("en")
                        var target = runCatching { LanguageCode.parse(s.globalTarget) }
                            .getOrNull() ?: LanguageCode.parse("id")
                        if (target == source) {
                            target = LanguageCode.parse(
                                if (source.value == "en") "id" else "en",
                            )
                        }
                        val manager = (context.applicationContext as YomikaApp)
                            .translationGraph.manager
                        val outcome = manager.translateBatch(
                            BatchTranslationRequest(
                                bookId = 0,
                                chapterKey = "openai-compatible-test",
                                units = listOf(
                                    TranslationUnit("test", "Hello, this is a test."),
                                ),
                                source = source,
                                target = target,
                                provider = ProviderId.OPENAI_COMPATIBLE,
                            ),
                        )
                        val duration = formatTestDuration(
                            System.currentTimeMillis() - started,
                        )
                        when (outcome) {
                            is Outcome.Ok -> {
                                failed = false
                                result = outcome.value.translations["test"].orEmpty() to
                                    duration
                            }
                            is Outcome.Err -> {
                                failed = true
                                result = translationErrorText(outcome.error) to duration
                            }
                        }
                      } finally {
                        if (generation == testGeneration) testing = false
                      }
                    }
                },
                enabled = configured && !testing,
                busy = testing,
            ) {
                Text(text = stringResource(R.string.st_tr_test_model))
            }
        }
        result?.let { (text, duration) ->
            Text(
                text = stringResource(
                    if (failed) {
                        R.string.st_tr_test_model_failed_fmt
                    } else {
                        R.string.st_tr_test_model_ok_fmt
                    },
                    text,
                    duration,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    extra.muted
                },
                modifier = Modifier.padding(top = MiruSpace.S),
            )
        }
    }
}

private fun formatTestDuration(durationMs: Long): String =
    if (durationMs < 1_000) {
        "$durationMs ms"
    } else {
        String.format(Locale.US, "%.1f s", durationMs / 1_000.0)
    }

private fun translationErrorText(error: ranarth.yomika.core.api.MiruError): String =
    when (error) {
        is TranslationError.Auth -> error.message ?: "Authentication failed"
        is TranslationError.RateLimited -> error.message ?: "Rate limited"
        is TranslationError.Quota -> error.message ?: "Quota exceeded"
        is TranslationError.InvalidRequest -> error.message
        is TranslationError.ContentBlocked ->
            "Content blocked" + (error.finishReason?.let { ": $it" } ?: "")
        is TranslationError.Truncated ->
            "Expected ${error.expected} translations, got ${error.actual}"
        is TranslationError.InvalidResponse -> error.message
        is TranslationError.Network -> error.message ?: "Network error"
        is TranslationError.Server -> error.message ?: "HTTP ${error.status}"
        is TranslationError.LocalNetworkRequired -> "Local network access required"
        is TranslationError.CleartextNotAllowed ->
            "Plain HTTP is allowed only for a local network address"
        TranslationError.Cancelled -> "Cancelled"
        else -> error.toString()
    }
