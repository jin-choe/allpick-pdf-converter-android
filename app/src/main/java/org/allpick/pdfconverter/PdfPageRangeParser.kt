package org.allpick.pdfconverter

/**
 * Parses 1-based user page expressions like "1-3, 5, 8-10" into 0-based page indices.
 */
object PdfPageRangeParser {

    fun parse(input: String?, totalPages: Int, defaultAll: Boolean = true): List<Int> {
        if (totalPages <= 0) return emptyList()
        val trimmed = input?.trim().orEmpty()
        if (
            trimmed.isEmpty() ||
            trimmed.equals("all", ignoreCase = true) ||
            trimmed == "전체" ||
            trimmed == "全部" ||
            trimmed == "सभी"
        ) {
            return if (defaultAll) (0 until totalPages).toList() else listOf(0)
        }

        val result = LinkedHashSet<Int>()
        val tokens = trimmed.split(",", " ", ";").map { it.trim() }.filter { it.isNotEmpty() }
        for (token in tokens) {
            if (token.contains("-")) {
                val parts = token.split("-").map { it.trim() }
                if (parts.size != 2) continue
                val start = parts[0].toIntOrNull() ?: continue
                val end = parts[1].toIntOrNull() ?: continue
                val lo = minOf(start, end).coerceIn(1, totalPages)
                val hi = maxOf(start, end).coerceIn(1, totalPages)
                for (p in lo..hi) {
                    result.add(p - 1)
                }
            } else {
                val single = token.toIntOrNull() ?: continue
                if (single in 1..totalPages) {
                    result.add(single - 1)
                }
            }
        }
        return result.toList()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "${bytes}B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }
}
