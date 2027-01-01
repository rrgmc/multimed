package com.rangelreale.multimed.ui.settings

import android.content.Context
import com.rangelreale.multimed.R

/** A library in the app, and the text of its license. */
data class LibraryLicense(val name: String, val text: String)

/**
 * The licenses of the libraries in the app. The oss-licenses Gradle plugin collects them for every release build, so
 * the list follows the dependencies. A debug build only has a placeholder.
 */
fun loadLicenses(context: Context): List<LibraryLicense> {
    fun raw(id: Int) = context.resources.openRawResource(id).use { it.readBytes() }
    return parseLicenses(
        metadata = raw(R.raw.third_party_license_metadata).decodeToString(),
        texts = raw(R.raw.third_party_licenses),
        apacheLicense = raw(R.raw.apache_license_2_0).decodeToString(),
        protobufLicense = raw(R.raw.protobuf_license).decodeToString(),
    )
}

/**
 * Each line of [metadata] is `<offset>:<length> <name>`, a range of bytes in [texts]. Many libraries only give the
 * address of the Apache License; those get [apacheLicense] itself, so it can be read without a browser.
 *
 * Two libraries the plugin misses are added: Protocol Buffers, whose code is inside DataStore and Glance and whose
 * license ([protobufLicense]) must come with the app, and ListenableFuture, which names its license only in Guava.
 */
internal fun parseLicenses(
    metadata: String,
    texts: ByteArray,
    apacheLicense: String,
    protobufLicense: String,
): List<LibraryLicense> {
    val apache = apacheLicense.trim('\n')
    val protobuf = protobufLicense.trim()
    val collected = metadata.lines().filter { it.isNotBlank() }.map { line ->
        val (offset, length) = line.substringBefore(' ').split(':').map { it.toInt() }
        val name = line.substringAfter(' ').trim()
        val text = texts.decodeToString(offset, offset + length).trim()
        LibraryLicense(
            name = name,
            text = when {
                APACHE_ADDRESS.matches(text) -> apache
                text == BSD_ADDRESS && name.contains("Protobuf") -> protobuf
                else -> text
            },
        )
    }
    val missed = listOf(LibraryLicense("Guava ListenableFuture", apache), LibraryLicense("Protocol Buffers", protobuf))
    return (collected + missed).distinct().sortedBy { it.name.lowercase() }
}

private const val BSD_ADDRESS = "https://opensource.org/licenses/BSD-3-Clause"
private val APACHE_ADDRESS = Regex("""https?://(www\.)?apache\.org/licenses/LICENSE-2\.0(\.txt|\.html)?""")
