/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.kugou

import com.hchen.superlyricx.plugin.api.LyricFormatHint
import com.hchen.superlyricx.plugin.api.PluginLyricDoc
import com.hchen.superlyricx.plugin.api.PluginLyricLine
import com.hchen.superlyricx.plugin.api.TrackSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KuGouTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = KuGouPlayback()
    private val first = TrackSnapshot(KUGOU, title = "First", artist = "Band", durationMs = 210000)
    private val second = first.copy(title = "Second")
    private val a = LyricEvent.Payload("a", "first lyric", null)
    private val b = LyricEvent.Payload("b", "second lyric", null)

    @Test fun normalizesHashAndRejectsPlaceholders() {
        listOf(null, "", "  ", "0", "00000000", "-1", "NULL", "unknown", "none").forEach {
            assertNull(usableHash(it))
        }
        assertEquals("abc123", usableHash("  ABC123 "))
    }

    @Test fun earlyLyricsWaitForBothMediaSnapshotsWithoutMediaId() {
        state.offer(a)
        assertFalse(state.hasPendingTrack())
        assertNull(state.candidate("a"))
        state.update(first, "a")
        assertSame(a, state.candidate("a"))
        assertFalse(state.matches(a, "a", null))
        assertFalse(state.matches(a, "a", second))
        assertTrue(state.matches(a, "a", first.copy(positionMs = 400)))
    }

    @Test fun newHashCannotRebindOldMediaSession() {
        state.update(first, "a")
        state.offer(b)
        assertNull(state.candidate("b"))
        assertFalse(state.matches(b, "b", first))
        state.update(second, "b")
        assertSame(b, state.candidate("b"))
        assertFalse(state.matches(b, "b", first))
        assertTrue(state.matches(b, "b", second))
    }

    @Test fun newMetadataWaitsForUpdatedPlayingHash() {
        state.update(first, "a")
        state.update(second, "a")
        state.offer(b)
        state.offer(a)
        assertTrue(state.hasPendingTrack())
        assertNull(state.candidate(null))
        assertNull(state.candidate("a"))
        assertSame(b, state.candidate("b"))
        assertTrue(state.matches(b, "b", second))
    }

    @Test fun lateCallbackAndSwitchDuringParsingCannotPublishOldSong() {
        state.update(first, "a")
        state.offer(a)
        assertTrue(state.matches(a, "a", first))
        assertFalse(state.matches(a, "b", first))
        state.update(second, "b")
        state.offer(b)
        state.offer(LyricEvent.Empty("a"))
        assertFalse(state.matches(a, "a", first))
        assertSame(b, state.candidate("b"))
        state.update(null, null)
        assertFalse(state.matches(b, "b", second))
        assertNull(state.candidate("b"))
    }

    @Test fun wrongAppOrDifferentRecordingIsRejected() {
        val lite = first.copy(packageName = KUGOU_LITE, mediaId = "track-1")
        state.update(lite, "a")
        state.offer(a)
        assertFalse(state.matches(a, "a", first))
        assertFalse(state.matches(a, "a", lite.copy(artist = "Other")))
        assertFalse(state.matches(a, "a", lite.copy(durationMs = 250000)))
        assertFalse(state.matches(a, "a", lite.copy(mediaId = "track-2")))
        assertTrue(state.matches(a, "a", lite))
    }

    @Test fun pendingAndSubmittedLyricsOutrankLateEmpty() {
        state.update(first, "a")
        val empty = LyricEvent.Empty("a")
        state.offer(empty)
        assertSame(empty, state.candidate("a"))
        state.offer(a)
        state.offer(empty)
        assertFalse(state.matches(empty, "a", first))
        assertSame(a, state.candidate("a"))
        state.finish(a, true)
        state.offer(empty)
        assertNull(state.candidate("a"))
    }

    @Test fun missingPayloadAndReadFailuresDoNotMeanPureMusic() {
        assertNull(lyricEvent("a", true, false, null, null))
        assertNull(lyricEvent("a", false, true, "  ", null))
        assertTrue(lyricEvent("a", true, true, null, null) is LyricEvent.Empty)
        assertTrue(lyricEvent("a", false, true, "text", null) is LyricEvent.Payload)
    }

    @Test fun onlyBoundedTimedLyricFilesAreAccepted() {
        assertNull(File("relative.krc").lyricFormat())
        assertNull(folder.newFile("empty.krc").lyricFormat())
        assertNull(folder.newFile("unknown.txt").apply { writeText("text") }.lyricFormat())
        val file = folder.newFile("track.KRC").apply { writeText("text") }
        assertEquals(LyricFormatHint.KRC, file.lyricFormat())
        assertEquals(LyricFormatHint.LRC, folder.newFile("track.lrc").apply { writeText("text") }.lyricFormat())
        file.writeBytes(ByteArray(2 * 1024 * 1024 + 1))
        assertNull(file.lyricFormat())
    }

    @Test fun rejectsEmptyAndUntimedDocuments() {
        val line = PluginLyricLine(0, 500, "line")
        assertFalse(PluginLyricDoc(emptyList()).hasUsableTiming())
        assertFalse(PluginLyricDoc(listOf(line, line)).hasUsableTiming())
        assertFalse(PluginLyricDoc(listOf(line.copy(startMs = 500, text = " "))).hasUsableTiming())
        assertTrue(PluginLyricDoc(listOf(line.copy(startMs = 100))).hasUsableTiming())
    }
}
