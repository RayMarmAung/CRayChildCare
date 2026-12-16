package com.cray.childcare.shared.ui

import kotlin.math.max
import kotlin.math.min

/**
 * Smart offline answer matcher for Class Review Sheets:
 * Supports exact MCQ/numbers, fill-in-the-blank vocabulary (with typo tolerance),
 * parent-provided alternatives ("happy / joyful"), built-in kid vocabulary synonyms,
 * and short sentences with similar meaning!
 */
object AnswerMatcher {

    private val STOP_WORDS = setOf(
        "a", "an", "the", "is", "are", "was", "were", "am", "be", "been",
        "to", "of", "in", "on", "at", "for", "with", "by", "from", "as",
        "it", "its", "this", "that", "these", "those", "and", "or", "but",
        "us", "we", "our", "they", "them", "their", "he", "she", "his", "her"
    )

    private val SYNONYM_GROUPS: List<Set<String>> = listOf(
        setOf("happy", "glad", "joyful", "cheerful", "delighted", "excited"),
        setOf("sad", "unhappy", "upset", "gloomy", "sorrowful"),
        setOf("big", "large", "huge", "giant", "enormous", "great"),
        setOf("small", "little", "tiny", "mini", "short"),
        setOf("fast", "quick", "rapid", "speedy", "swift"),
        setOf("slow", "sluggish", "gradual"),
        setOf("smart", "clever", "bright", "intelligent", "wise"),
        setOf("angry", "mad", "furious", "annoyed"),
        setOf("begin", "start", "commence"),
        setOf("end", "finish", "complete", "stop", "done"),
        setOf("look", "see", "watch", "observe", "view"),
        setOf("speak", "talk", "say", "tell", "chat"),
        setOf("make", "create", "build", "form", "produce"),
        setOf("help", "assist", "support", "aid"),
        setOf("cold", "chilly", "cool", "freezing", "icy"),
        setOf("hot", "warm", "heat", "boiling", "sunny"),
        setOf("good", "great", "nice", "fine", "awesome", "excellent"),
        setOf("bad", "poor", "terrible", "awful", "horrible"),
        setOf("easy", "simple", "effortless"),
        setOf("hard", "difficult", "tough", "tricky"),
        setOf("beautiful", "pretty", "lovely", "cute", "gorgeous"),
        setOf("run", "jog", "sprint", "dash"),
        setOf("sleep", "rest", "nap", "slumber"),
        setOf("eat", "consume", "chew", "dine"),
        setOf("drink", "sip", "gulp"),
        setOf("house", "home", "dwelling"),
        setOf("kid", "child", "children", "baby"),
        setOf("mom", "mother", "mama", "mommy"),
        setOf("dad", "father", "papa", "daddy"),
        setOf("friend", "pal", "buddy", "mate"),
        setOf("give", "provide", "supply", "offer", "bring"),
        setOf("light", "bright", "shine", "sunlight", "glow"),
        setOf("water", "liquid", "h2o"),
        setOf("true", "t", "yes", "correct", "right"),
        setOf("false", "f", "no", "wrong", "incorrect")
    )

    private val CANONICAL_MAP: Map<String, String> = buildMap {
        for (group in SYNONYM_GROUPS) {
            val root = group.first()
            for (word in group) put(word, root)
        }
    }

    fun isAnswerCorrect(childRaw: String, expectedRaw: String): Boolean {
        val childClean = normalize(childRaw)
        if (childClean.isBlank()) return false

        // Support parent-provided alternatives separated by '/' or '|'
        val alternatives = expectedRaw.split("/", "|")
            .map { normalize(it) }
            .filter { it.isNotBlank() }

        return alternatives.any { expected -> matchesSingleExpected(childClean, expected) }
    }

    private fun matchesSingleExpected(child: String, expected: String): Boolean {
        // 1. Exact normalized match
        if (child == expected) return true

        // 2. Pure numbers or single-letter MCQ must match strictly
        if (expected.length == 1 || expected.all { it.isDigit() || it == '.' || it == '-' }) {
            return canonical(child) == canonical(expected)
        }

        val childWords = tokenize(child)
        val expectedWords = tokenize(expected)
        if (childWords.isEmpty() || expectedWords.isEmpty()) return false

        // 3. Single vocabulary word: exact, synonym, or small spelling typo tolerance
        if (expectedWords.size == 1) {
            val expWord = expectedWords.first()
            return childWords.any { cw -> wordsMatch(cw, expWord) }
        }

        // 4. Phrase or short sentence: compare meaningful content words with synonym + typo tolerance
        val expContent = expectedWords.filterNot { it in STOP_WORDS }.ifEmpty { expectedWords }
        val childContent = childWords.filterNot { it in STOP_WORDS }.ifEmpty { childWords }

        var matchedExpected = 0
        for (ew in expContent) {
            if (childContent.any { cw -> wordsMatch(cw, ew) }) {
                matchedExpected++
            }
        }
        val recall = matchedExpected.toFloat() / expContent.size.toFloat()

        // Also ensure child didn't just spam 20 unrelated words (precision >= 0.5)
        var matchedChild = 0
        for (cw in childContent) {
            if (expContent.any { ew -> wordsMatch(cw, ew) }) {
                matchedChild++
            }
        }
        val precision = matchedChild.toFloat() / childContent.size.toFloat()

        return recall >= 0.70f && precision >= 0.50f
    }

    private fun wordsMatch(a: String, b: String): Boolean {
        if (a == b) return true
        val stemA = simpleStem(a)
        val stemB = simpleStem(b)
        if (stemA == stemB) return true
        if (canonical(a) == canonical(b) || canonical(stemA) == canonical(stemB)) return true

        // Kid-friendly spelling typo tolerance (Levenshtein distance)
        val maxLen = max(stemA.length, stemB.length)
        val maxEdits = when {
            maxLen <= 3 -> 0
            maxLen <= 6 -> 1
            else -> 2
        }
        return levenshtein(stemA, stemB) <= maxEdits
    }

    private fun canonical(word: String): String = CANONICAL_MAP[word] ?: word

    private fun simpleStem(word: String): String {
        return when {
            word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
            word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
            word.length > 4 && word.endsWith("es") -> word.dropLast(2)
            word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
            word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
            else -> word
        }
    }

    private fun normalize(text: String): String {
        return text.lowercase()
            // Preserve all Unicode letters (\p{L}), combining marks (\p{M}, e.g. Myanmar vowels/medials), and digits (\p{N})
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s.-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenize(clean: String): List<String> {
        return clean.split(" ").filter { it.isNotBlank() }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
