package com.example.util

data class ExtractedGameArtifact(
    val title: String,
    val htmlCode: String
)

object GameHtmlExtractor {
    private val HTML_FENCE_REGEX = Regex("```(?:html|htm)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
    private val TITLE_TAG_REGEX = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val DOCTYPE_HTML_REGEX = Regex("(<!doctype\\s+html[\\s\\S]*?</html>)", RegexOption.IGNORE_CASE)
    private val RAW_HTML_REGEX = Regex("(<html[\\s\\S]*?</html>)", RegexOption.IGNORE_CASE)

    fun extract(rawOutput: String, fallbackTitle: String = "لعبة ذكاء اصطناعي"): ExtractedGameArtifact? {
        if (rawOutput.isBlank()) return null

        // 1. Prefer fenced HTML code block containing full document or canvas/script
        val fencedMatches = HTML_FENCE_REGEX.findAll(rawOutput).toList()
        for (match in fencedMatches) {
            val candidate = match.groupValues[1].trim()
            if (looksLikePlayableHtml(candidate)) {
                val html = normalizeHtmlDocument(candidate, fallbackTitle)
                return ExtractedGameArtifact(
                    title = extractTitle(html, fallbackTitle),
                    htmlCode = html
                )
            }
        }

        // 2. Fallback: raw <!DOCTYPE html> ... </html>
        DOCTYPE_HTML_REGEX.find(rawOutput)?.let { match ->
            val html = match.groupValues[1].trim()
            if (looksLikePlayableHtml(html)) {
                return ExtractedGameArtifact(
                    title = extractTitle(html, fallbackTitle),
                    htmlCode = html
                )
            }
        }

        // 3. Fallback: raw <html> ... </html>
        RAW_HTML_REGEX.find(rawOutput)?.let { match ->
            val html = "<!DOCTYPE html>\n" + match.groupValues[1].trim()
            if (looksLikePlayableHtml(html)) {
                return ExtractedGameArtifact(
                    title = extractTitle(html, fallbackTitle),
                    htmlCode = html
                )
            }
        }

        // 4. Fallback: unclosed fenced block during/after truncated generation
        val openFenceIdx = rawOutput.indexOf("```html", ignoreCase = true)
        if (openFenceIdx != -1) {
            val afterFence = rawOutput.substring(openFenceIdx + 7).trim()
            if (looksLikePlayableHtml(afterFence) && afterFence.contains("</html>", ignoreCase = true)) {
                val html = normalizeHtmlDocument(afterFence.substringBefore("```").trim(), fallbackTitle)
                return ExtractedGameArtifact(
                    title = extractTitle(html, fallbackTitle),
                    htmlCode = html
                )
            }
        }

        return null
    }

    fun stripHtmlFenceForDisplay(rawOutput: String): String {
        val cleaned = HTML_FENCE_REGEX.replace(rawOutput) { match ->
            if (looksLikePlayableHtml(match.groupValues[1])) "" else match.value
        }.trim()
        return cleaned.ifBlank { "تم تجهيز لعبتك بنجاح! اضغط على «العب الآن» لتجربتها فوراً." }
    }

    fun looksLikePlayableHtml(candidate: String): Boolean {
        if (candidate.length < 80) return false
        val lower = candidate.lowercase()
        val hasHtmlRoot = lower.contains("<!doctype html") || lower.contains("<html") || lower.contains("<body")
        val hasInteractiveElement = lower.contains("<canvas") || lower.contains("<script") || lower.contains("requestanimationframe") || lower.contains("<svg")
        return hasHtmlRoot && hasInteractiveElement
    }

    fun extractTitle(html: String, fallbackTitle: String): String {
        val raw = TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
        return if (!raw.isNullOrBlank()) raw.take(100) else fallbackTitle.take(100)
    }

    private fun normalizeHtmlDocument(candidate: String, fallbackTitle: String): String {
        val trimmed = candidate.trim()
        return if (trimmed.startsWith("<!doctype", ignoreCase = true)) {
            trimmed
        } else if (trimmed.startsWith("<html", ignoreCase = true)) {
            "<!DOCTYPE html>\n$trimmed"
        } else {
            """
            <!DOCTYPE html>
            <html lang="ar">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
              <title>$fallbackTitle</title>
            </head>
            <body>
            $trimmed
            </body>
            </html>
            """.trimIndent()
        }
    }
}
