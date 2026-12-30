/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.kugou

import com.hchen.superlyricx.plugin.api.LyricFormatHint
import com.hchen.superlyricx.plugin.api.PluginLyricDoc
import com.hchen.superlyricx.plugin.api.PluginLyricParser
import com.hchen.superlyricx.plugin.api.TrackSnapshot
import java.io.File

private const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024

internal fun lyricEvent(hash: String, failed: Boolean, explicitEmpty: Boolean, text: String?, path: String?): LyricEvent? =
    when {
        failed && explicitEmpty -> LyricEvent.Empty(hash)
        failed || (text.isNullOrBlank() && path.isNullOrBlank()) -> null
        else -> LyricEvent.Payload(hash, text, path)
    }

internal sealed class LyricEvent(val hash: String) {
    class Empty(hash: String) : LyricEvent(hash)
    class Payload(hash: String, val krc: String?, val path: String?) : LyricEvent(hash) {
        fun parse(parser: PluginLyricParser, track: TrackSnapshot): PluginLyricDoc? {
            val doc = with(track) {
                if (!krc.isNullOrBlank()) {
                    parser.parse(krc, LyricFormatHint.KRC, title, artist, album, durationMs, hash)
                } else {
                    val file = File(path ?: return null)
                    val format = file.lyricFormat() ?: return null
                    parser.parseBytes(file.readBytes(), format, title, artist, album, durationMs, hash)
                }
            }
            return doc?.takeIf { it.hasUsableTiming() }
        }
    }
}

internal fun File.lyricFormat(): LyricFormatHint? {
    if (!isAbsolute || !isFile || length() !in 1L..MAX_PAYLOAD_BYTES.toLong()) return null
    return when (extension.lowercase()) {
        "krc" -> LyricFormatHint.KRC
        "lrc" -> LyricFormatHint.LRC
        else -> null
    }
}

internal fun PluginLyricDoc.hasUsableTiming(): Boolean = lines.any { it.startMs > 0 && it.text.isNotBlank() }
