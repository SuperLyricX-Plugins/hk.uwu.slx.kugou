/*
 * Copyright (C) 2025-2026 HChenX
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package hk.uwu.slx.kugou

import com.hchen.superlyricx.plugin.api.AppHookContext
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val SUCCESS = "com.kugou.android.music.lyrloadsuccess"
private const val EMPTY = "com.kugou.android.music.lyrloadempty"
private const val LOAD = "pushLyric-loadLyric:%s"
private const val CACHE_KEY = "kugou_anchors_v1"

internal class KuGouAnchors private constructor(descriptors: List<String>, loader: ClassLoader) {
    val show = DexMethod(descriptors[0]).getMethodInstance(loader)
    private val getter: Method = DexMethod(descriptors[1]).getMethodInstance(loader, true).apply { isAccessible = true }
    private val krc = descriptors[2].field(loader)
    private val path = descriptors[3].field(loader)
    private val error = show.parameterTypes.first().declaredFields.single {
        it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers)
    }.apply { isAccessible = true }

    private fun String.field(loader: ClassLoader): Field? = takeIf { it.isNotEmpty() }?.let {
        DexField(it).getFieldInstance(loader).apply { isAccessible = true }
    }

    fun playingHash(): String? = usableHash(getter.invoke(null) as? String)

    fun event(hash: String, result: Any?, explicitEmpty: Boolean): LyricEvent? {
        val failed = result == null || error.getBoolean(result)
        val text = if (failed) null else krc?.get(result) as? String
        val file = if (failed) null else path?.get(result) as? String
        return lyricEvent(hash, failed, explicitEmpty, text, file)
    }

    companion object {
        fun resolve(context: AppHookContext, version: Long): KuGouAnchors {
            val cache = context.dexKit.cacheFor(context.packageName, version)
            val loader = context.appClassLoader
            cache.getString(CACHE_KEY)?.let { saved ->
                runCatching { KuGouAnchors(saved.split('\n'), loader) }
                    .onSuccess { return it }
                    .onFailure { cache.remove(CACHE_KEY) }
            }
            val descriptors = context.dexKit.open(context.applicationInfo.sourceDir).use { scan(it) }
            val anchors = KuGouAnchors(descriptors, loader)
            cache.putString(CACHE_KEY, descriptors.joinToString("\n"))
            return anchors
        }

        private fun scan(dex: DexKitBridge): List<String> {
            val show = dex.findClass { matcher { usingEqStrings(SUCCESS, EMPTY) } }
                .flatMap { it.methods }
                .singleOrNull {
                    it.paramTypeNames.drop(2).take(6) == listOf(
                        "boolean", "boolean", "int", "java.lang.String", "boolean", "java.lang.String",
                    ) && SUCCESS in it.usingStrings && EMPTY in it.usingStrings
                } ?: error("KuGou lyric callback not found")

            // 概念版还会读取歌曲哈希；只有播放哈希同时出现在加载端。
            val candidates = show.invokes.distinct().filter {
                Modifier.isStatic(it.modifiers) && it.paramCount == 0 && it.returnTypeName == "java.lang.String"
            }
            val getter = candidates.singleOrNull() ?: run {
                val controller = dex.findClass { matcher { usingEqStrings(LOAD) } }.singleOrNull()
                val finish = controller?.methods?.singleOrNull { LOAD in it.usingStrings }
                candidates.singleOrNull { finish != null && it in finish.invokes }
            } ?: error("KuGou playback hash not found")

            val info = show.paramTypeNames.first()
            val strings = dex.getClassData(info)?.fields.orEmpty().filter { it.typeName == "java.lang.String" }
            val text = strings.singleOrNull { field ->
                field.writers.any { it.returnTypeName == "java.lang.String" && it.paramTypeNames == listOf(info, "byte[]") }
            }
            val path = strings.singleOrNull { field ->
                field.writers.any { writer ->
                    writer.paramTypeNames == listOf("java.io.File") && writer.invokes.any {
                        it.className == "java.io.File" && it.name == "getAbsolutePath"
                    }
                } && field.readers.none { it.className == info && it.name == "toString" }
            }
            check(text != null || path != null) { "KuGou lyric payload not found" }
            return listOf(show.descriptor, getter.descriptor, text?.descriptor.orEmpty(), path?.descriptor.orEmpty())
        }
    }
}
