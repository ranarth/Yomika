package ranarth.yomika.app.features.manga

import android.content.Context
import ranarth.yomika.translator.TranslationManager
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Plain build: manga translation is not part of this APK. The reader's ports fall back to their
 * defaults, no engine code is linked, and every entry point here is inert.
 */
object MangaFeature {
    fun createImpl(
        context: Context,
        sourcePage: suspend (url: String) -> File?,
        pageUrlsFor: suspend (bookUrl: String, chapterIndex: Int) -> List<String>,
        targetFor: (bookUrl: String) -> MangaTranslationTarget?,
        manager: () -> TranslationManager?,
    ): MangaArtifacts = error("plain build has no manga impl")

    fun compiledIn(): Boolean = false

    fun available(context: Context): Boolean = false

    fun warmUp(context: Context) = Unit

    fun installTrace(context: Context) = Unit

    fun artifactsBytes(context: Context): Long = 0L

    fun clearArtifacts(context: Context) = Unit

    fun onArtifactsCleared(context: Context) = Unit

    fun letteredPage(context: Context, pageUrl: String): File? = null

    fun translateChapter(context: Context, bookUrl: String, chapterIndex: Int, chapterUrl: String): Boolean = false

    suspend fun retranslateChapter(context: Context, bookUrl: String, chapterIndex: Int, chapterUrl: String): MangaRetranslateResult =
        MangaRetranslateResult.Unsupported

    suspend fun clearChapter(context: Context, bookUrl: String, chapterIndex: Int, chapterUrl: String) = Unit

    fun chapterStates(context: Context): StateFlow<Map<String, MangaChapterState>> = EmptyStates

    fun progress(context: Context): StateFlow<Pair<Int, Int>?> = EmptyProgress

    fun supportedSources(context: Context): List<String> = emptyList()

    fun downloadModels(
        context: Context,
        onProgress: (Int, String) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = onDone(false)

    data class OcrModelUnit(
        val id: String,
        val sources: List<String>,
        val installed: Boolean,
        val bytes: Long,
    )

    fun ocrModelUnits(context: Context): List<OcrModelUnit> = emptyList()

    fun downloadOcrModel(
        context: Context,
        unitId: String,
        onProgress: (Int, String) -> Unit,
        onDone: (Boolean) -> Unit,
    ) = onDone(false)

    fun deleteOcrModel(context: Context, unitId: String, onDone: (Boolean) -> Unit) = onDone(false)

    fun deleteEngineModels(context: Context, onDone: (Boolean) -> Unit) = onDone(false)

    data class UiState(
        val modelsPresent: Boolean,
        val artifactsBytes: Long,
        val sources: List<String>,
        val anyModelsPresent: Boolean = false,
    )

    fun uiState(context: Context): UiState = UiState(false, 0L, emptyList())

    fun knownSources(): List<String> = emptyList()

    private val EmptyStates = MutableStateFlow<Map<String, MangaChapterState>>(emptyMap())
    private val EmptyProgress = MutableStateFlow<Pair<Int, Int>?>(null)
}
