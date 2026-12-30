/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.kugou

import android.app.Application
import android.app.Instrumentation
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.os.Handler
import android.os.HandlerThread
import com.hchen.hooktool.kt.hook
import com.hchen.superlyricx.plugin.api.AppHookContext
import com.hchen.superlyricx.plugin.api.AppHookPlugin
import com.hchen.superlyricx.plugin.api.SubmitOptions
import com.hchen.superlyricx.plugin.api.TrackSnapshot

class KuGouPlugin : AppHookPlugin {
    override fun onHookPackage(context: AppHookContext) {
        if (context.packageName != KUGOU && context.packageName != KUGOU_LITE) return
        val process = Application.getProcessName()
        if (!process.endsWith(":support") && !process.endsWith(".support")) return

        // 此时应用尚未创建，在 onCreate 前取实际版本号并安装播放服务回调。
        hook(Instrumentation::class.java) {
            method("callApplicationOnCreate", Application::class.java) {
                before {
                    val app = arg(0) as? Application ?: return@before
                    if (app.packageName != context.packageName) return@before
                    runCatching {
                        val version = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
                        KuGouHooks(context, KuGouAnchors.resolve(context, version)).install()
                    }.onFailure { context.logger.w("Cannot install KuGou lyric hooks", it) }
                }
            }
        }
    }
}

private class KuGouHooks(private val context: AppHookContext, private val anchors: KuGouAnchors) {
    private val playback = KuGouPlayback()
    private val worker by lazy { Handler(HandlerThread("KuGouLyrics").apply { start() }.looper) }
    private val retryDelays = longArrayOf(100, 200, 400, 800, 1000, 1000)
    private var attempt = 0

    fun install() {
        hook(MediaSession::class.java) {
            method("setMetadata", MediaMetadata::class.java) {
                after {
                    val metadata = arg(0) as? MediaMetadata
                    val local = metadata?.let {
                        TrackSnapshot(
                            packageName = context.packageName,
                            mediaId = it.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                            title = it.getString(MediaMetadata.METADATA_KEY_TITLE)
                                ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty(),
                            artist = it.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
                            durationMs = it.getLong(MediaMetadata.METADATA_KEY_DURATION),
                        )
                    }
                    playback.update(local, runCatching { anchors.playingHash() }.getOrNull())
                    schedule()
                }
            }
        }
        hook(anchors.show) {
            before {
                if (arg(6) == true) return@before
                val hash = usableHash(arg(7) as? String) ?: return@before
                val event = runCatching { anchors.event(hash, arg(0), arg(2) == true && arg(3) == false) }
                    .onFailure { context.logger.w("Cannot read KuGou lyric callback", it) }
                    .getOrNull() ?: return@before
                playback.offer(event)
                schedule()
            }
        }
    }

    @Synchronized
    private fun schedule() {
        worker.removeCallbacks(resolve)
        attempt = 0
        worker.post(resolve)
    }

    // 宿主通过跨进程媒体会话更新快照，可能稍晚于本地回调。文件和解析均留在工作线程。
    private val resolve = Runnable {
        runCatching { resolvePending() }.onFailure { context.logger.w("Cannot process KuGou lyrics", it) }
    }

    @Synchronized
    private fun retry() {
        if (attempt < retryDelays.size && !worker.hasCallbacks(resolve)) {
            worker.postDelayed(resolve, retryDelays[attempt++])
        }
    }

    private fun resolvePending() {
        if (!playback.hasPendingTrack()) return
        val event = playback.candidate(anchors.playingHash()) ?: return retry()
        val track = context.bridge.currentTrack() ?: return retry()
        if (!playback.matches(event, anchors.playingHash(), track)) return retry()
        val doc = when (event) {
            is LyricEvent.Empty -> null
            is LyricEvent.Payload -> event.parse(context.parser, track) ?: return playback.finish(event, false)
        }
        val options = SubmitOptions(
            enableCoreOffsetCalibration = context.config.getBoolean("enable_core_calibration", false),
            sourceLabel = if (context.packageName == KUGOU) "酷狗音乐" else "酷狗概念版",
        )
        val current = context.bridge.currentTrack()
        if (!playback.matches(event, anchors.playingHash(), current)) return retry()
        val accepted = if (doc == null) {
            context.bridge.submitPureMusic(track.packageName, track.title, track.artist, track.durationMs)
        } else {
            context.bridge.submitLyric(track.packageName, doc, options)
        }
        if (accepted) playback.finish(event, true) else retry()
    }
}
