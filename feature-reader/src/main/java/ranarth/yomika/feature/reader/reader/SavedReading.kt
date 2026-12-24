package ranarth.yomika.feature.reader

import ranarth.yomika.app.features.reader.document.ReadingAnchor

data class SavedReading(
    val anchor: ReadingAnchor?,
    val offsetPx: Int,
    val seq: Long,
    val updatedAt: Long,
)
