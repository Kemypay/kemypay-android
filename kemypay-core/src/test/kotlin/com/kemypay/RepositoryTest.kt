package com.kemypay

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks of the published files: the SDK version, and words that must never appear in this public repository
 * (provider names are checked by fingerprint, never written here).
 */
class RepositoryTest {
    private val root = File(System.getProperty("kemypay.repoRoot") ?: "..").canonicalFile

    /** First 16 hex chars of SHA-256 of lowercase words that must never be published. */
    private val forbiddenFingerprints = setOf(
        "7f9f0fee24a32d38", "32c002a10b29b0e3", "e0cdb825437213f3", "6fc5dc837b912078", "697e7458abc07661",
        "e112c4b7454aa135", "95a5bde3268419e6", "cb4043b2b7f31179", "7584adda721543c1",
    )
    /** Same, for the regional positioning words that must never describe KemyPay (worldwide product). */
    private val regionalFingerprints = setOf(
        "3f5053b3ae70794b", "6f0831d7a692ac8d", "fb667a38e1128727", "a0e68880d1bb9ce5", "ec27fc4a6f37992f",
    )
    private val skippedDirectories = setOf(".git", ".gradle", "build", ".idea", ".kotlin")
    private val textExtensions = setOf("kt", "kts", "md", "toml", "properties", "xml", "json", "txt", "gitignore", "pro")

    private fun publishedFiles(): List<File> = root.walkTopDown()
        .onEnter { it.name !in skippedDirectories }
        .filter { it.isFile && it.name != "OPEN_QUESTIONS.md" && it.name != "local.properties" }
        .filter { it.extension in textExtensions || it.name in setOf("LICENSE", ".gitignore", "gradlew") }
        .toList()

    private fun fingerprint(word: String): String =
        MessageDigest.getInstance("SHA-256").digest(word.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    @Test
    fun `the version constant matches gradle properties`() {
        assertEquals(System.getProperty("kemypay.version"), KEMYPAY_VERSION)
        assertTrue(File(root, "CHANGELOG.md").readText().contains("## $KEMYPAY_VERSION"))
    }

    @Test
    fun `no provider name, no regional positioning, only the public contact email`() {
        val files = publishedFiles()
        assertTrue(files.size > 10, "the repository files were not found from $root")
        val problems = mutableListOf<String>()
        val email = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        for (file in files) {
            val text = file.readText()
            val lower = text.lowercase()
            val name = file.relativeTo(root).path
            // Every piece of 5 to 10 characters of every word, so a forbidden word inside a longer one is found too.
            val pieces = HashSet<String>()
            for (word in Regex("[a-z0-9.]+").findAll(lower).map { it.value }.toSet()) {
                for (length in 5..10) {
                    for (start in 0..word.length - length) pieces += word.substring(start, start + length)
                }
            }
            for (piece in pieces) {
                val print = fingerprint(piece)
                if (print in forbiddenFingerprints) problems += "$name: provider name (fingerprint $print)"
                if (print in regionalFingerprints) problems += "$name: regional positioning word (fingerprint $print)"
            }
            email.findAll(text).map { it.value }
                .filter { it != "hi@kemypay.com" && !it.startsWith("git@github.com") }
                .forEach { problems += "$name: e-mail address $it" }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test
    fun `fake keys never look like real ones`() {
        val realLooking = Regex("\\b(sk|pk)_(test|live)_[0-9]{2}[A-Za-z0-9]{10,}")
        val hits = publishedFiles().flatMap { file -> realLooking.findAll(file.readText()).map { "${file.name}: ${it.value}" } }
        assertTrue(hits.isEmpty(), hits.joinToString("\n"))
    }
}
