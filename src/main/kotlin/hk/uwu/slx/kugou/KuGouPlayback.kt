/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.kugou

import com.hchen.superlyricx.plugin.api.TrackSnapshot

internal const val KUGOU = "com.kugou.android"
internal const val KUGOU_LITE = "com.kugou.android.lite"

private val placeholders = setOf("0", "-1", "null", "unknown", "none")

internal fun usableHash(value: String?): String? = value?.trim()?.lowercase()?.takeUnless {
    it.isEmpty() || it in placeholders || it.all { char -> char == '0' }
}

// MEDIA_ID 并非播放哈希，且普通播放时可能缺失。仅作为会话之间的额外校验。
private fun TrackSnapshot.matches(other: TrackSnapshot): Boolean {
    if (packageName != other.packageName || title.isBlank() || title.trim() != other.title.trim()) return false
    if (artist.isNotBlank() && other.artist.isNotBlank() && artist.trim() != other.artist.trim()) return false
    if (durationMs > 0 && other.durationMs > 0 && durationMs != other.durationMs) return false
    return mediaId.isNullOrBlank() || other.mediaId.isNullOrBlank() || mediaId == other.mediaId
}

/** 回调、媒体会话和宿主快照没有固定先后顺序；只对已核实的同一轮播放提交。 */
internal class KuGouPlayback {
    private val pending = linkedMapOf<String, LyricEvent>()
    private var local: TrackSnapshot? = null
    private var boundHash: String? = null
    private var previousHash: String? = null
    private var submittedLyrics = false

    @Synchronized
    fun update(track: TrackSnapshot?, playingHash: String?) {
        if (track == null || local?.matches(track) == false) {
            previousHash = boundHash ?: previousHash
            boundHash?.let(pending::remove)
            boundHash = null
            submittedLyrics = false
            if (track == null) {
                previousHash = null
                pending.clear()
            }
        }
        local = track
        bind(playingHash)
    }

    private fun bind(playingHash: String?) {
        // 媒体会话先切歌时，getter 可能仍返回上一首；反向乱序时不能用新哈希重绑旧会话。
        if (local != null && boundHash == null && playingHash != previousHash) boundHash = playingHash
    }

    @Synchronized
    fun offer(event: LyricEvent) {
        if (event is LyricEvent.Empty && (pending[event.hash] is LyricEvent.Payload ||
                (event.hash == boundHash && submittedLyrics))) return
        pending.remove(event.hash)
        pending[event.hash] = event
        if (pending.size > 4) pending.remove(pending.keys.first())
    }

    @Synchronized
    fun hasPendingTrack(): Boolean = local != null && pending.isNotEmpty()

    @Synchronized
    fun candidate(playingHash: String?): LyricEvent? {
        bind(playingHash)
        if (playingHash == null || playingHash != boundHash) return null
        return pending[playingHash]
    }

    @Synchronized
    fun matches(event: LyricEvent, playingHash: String?, host: TrackSnapshot?): Boolean =
        host != null && local?.matches(host) == true && event.hash == playingHash &&
            boundHash == playingHash && pending[event.hash] === event

    @Synchronized
    fun finish(event: LyricEvent, submitted: Boolean) {
        if (pending[event.hash] === event) {
            pending.remove(event.hash)
            if (submitted && event is LyricEvent.Payload && boundHash == event.hash) submittedLyrics = true
        }
    }
}
