package ranarth.yomika.translator.internal

import ranarth.yomika.translator.LanguageCode
import ranarth.yomika.translator.PromptSpec
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationUnit

internal data class ProviderRequest(
    val units: List<TranslationUnit>,
    val source: LanguageCode?,
    val target: LanguageCode,
    val prompt: PromptSpec?,
)

internal data class ProviderResult(
    val translations: Map<String, String>,
    val model: String?,
    val detectedSource: LanguageCode? = null,
)

internal interface TranslationProvider {
    val id: ProviderId

    suspend fun translate(request: ProviderRequest): ProviderResult

    suspend fun detect(text: String): LanguageCode? = null
}
