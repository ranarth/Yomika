package ranarth.yomika.feature.reader.session

import ranarth.yomika.feature.reader.api.ReaderContentSource

class ReadTracker(private val content: ReaderContentSource) {
    private val marked = mutableSetOf<String>()

    suspend fun markFinished(bookUrl: String, chapterIndex: Int) {
        if (marked.add("$bookUrl#$chapterIndex")) {
            content.markRead(bookUrl, chapterIndex, true)
        }
    }
}
