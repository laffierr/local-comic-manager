package com.example.comiclibrary.util

import java.security.MessageDigest

private const val MAX_DIRECTORY_BYTES = 240
private const val RESERVED = "<>:\"/\\|?*"

/** Preserve the display name and derive one stable folder name when the provider cannot store it. */
internal fun authorDirectoryName(author: String): String {
    val cleaned = author.map { if (it in RESERVED || it.isISOControl()) '＿' else it }
        .joinToString("").trim().trim('.')
    if (cleaned == author && author.isNotEmpty() && author.toByteArray().size <= MAX_DIRECTORY_BYTES) return author
    val digest = MessageDigest.getInstance("SHA-256").digest(author.toByteArray())
        .take(8).joinToString("") { "%02x".format(it) }
    val suffix = " [$digest]"
    val maxPrefixBytes = MAX_DIRECTORY_BYTES - suffix.length
    var end = 0
    var bytes = 0
    while (end < cleaned.length) {
        val next = end + Character.charCount(cleaned.codePointAt(end))
        bytes += cleaned.substring(end, next).toByteArray().size
        if (bytes > maxPrefixBytes) break
        end = next
    }
    val prefix = cleaned.substring(0, end).trimEnd(' ', '.').ifBlank { "作者" }
    return prefix + suffix
}
