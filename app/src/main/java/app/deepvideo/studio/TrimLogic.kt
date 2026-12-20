package app.deepvideo.studio

const val MIN_PART_US = 100_000L

data class Seg(val start: Long, val end: Long, val id: Long = System.nanoTime())

fun mergeRanges(segs: List<Seg>, durationUs: Long): List<LongArray> {
    val sorted = segs.map { longArrayOf(it.start.coerceIn(0L, durationUs), it.end.coerceIn(0L, durationUs)) }
        .filter { it[1] - it[0] >= MIN_PART_US / 2 }
        .sortedBy { it[0] }
    val out = ArrayList<LongArray>()
    for (r in sorted) {
        val last = out.lastOrNull()
        if (last != null && r[0] <= last[1]) {
            if (r[1] > last[1]) last[1] = r[1]
        } else {
            out.add(longArrayOf(r[0], r[1]))
        }
    }
    return out
}

fun invertRanges(ranges: List<LongArray>, durationUs: Long): List<LongArray> {
    val out = ArrayList<LongArray>()
    var cursor = 0L
    for (r in ranges) {
        if (r[0] - cursor >= MIN_PART_US) out.add(longArrayOf(cursor, r[0]))
        cursor = r[1]
    }
    if (durationUs - cursor >= MIN_PART_US) out.add(longArrayOf(cursor, durationUs))
    return out
}

fun parseTime(text: String): Long? {
    val parts = text.trim().split(":")
    if (parts.isEmpty() || parts.size > 3) return null
    var seconds = 0.0
    for (p in parts) {
        val v = p.trim().toDoubleOrNull() ?: return null
        if (v < 0) return null
        seconds = seconds * 60 + v
    }
    return (seconds * 1_000_000).toLong()
}
