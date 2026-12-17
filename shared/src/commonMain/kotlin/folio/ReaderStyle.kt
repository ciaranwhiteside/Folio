package folio

internal data class ReaderStyle(val design: ReadingDesign, val serif: Boolean, val size: Int) {
    fun encode() = "${design.encode()}|$serif|$size"

    companion object {
        fun read(raw: String?): ReaderStyle? {
            val fields = raw?.split('|') ?: return null
            if (fields.size != 3) return null
            val design = ReadingDesign.read(fields[0])
            if (design.encode() != fields[0]) return null
            val serif = fields[1].toBooleanStrictOrNull() ?: return null
            val size = fields[2].toIntOrNull()?.takeIf { it in 80..180 } ?: return null
            return ReaderStyle(design, serif, size)
        }
    }
}

internal fun readerStyles(paper: Paper) = listOf(
    "Book" to ReaderStyle(ReadingDesign(Paper.Warm), true, 110),
    "Study" to ReaderStyle(ReadingDesign(Paper.Mist, 2, 1), false, 100),
    "Evening" to ReaderStyle(ReadingDesign(Paper.Dusk, 2, 1), true, 110),
    "Compact" to ReaderStyle(ReadingDesign(Paper.Auto, 0, 0), false, 100),
    "Large print" to ReaderStyle(ReadingDesign(paper, 2, 0), false, 130),
)
