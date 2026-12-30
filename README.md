# 酷狗音乐和酷狗概念版 · SuperLyricX

通过Hook的方式为SuperLyricX 提供 酷狗音乐和酷狗概念版 的歌词

插件 `hk.uwu.slx.kugou` 接收酷狗播放服务提供的歌词，由 SuperLyricX 解析 KRC 文本及 KRC、LRC 文件。逐字时间和译文取决于原始歌词。

## 使用

1. 在 SuperLyricX 的插件页面点击右上角 `+`，导入 `.slxp` 并启用。
2. 确认 LSPosed 作用域包含你使用的酷狗音乐（`com.kugou.android`）或酷狗概念版（`com.kugou.android.lite`），完全退出并重新打开对应应用。
3. 播放有同步歌词的歌曲。需要校准播放延迟时，在插件设置中开启歌词偏移校准。

插件按播放哈希核对当前曲目，不从其他曲库匹配同名歌曲。切歌等待窗口为 3.5 秒，之后仍可接收当前歌曲的迟到歌词。仅当酷狗明确报告无歌词时才提交纯音乐状态；无法确认曲目、文件不可读或解析失败时不提交。

## 本地构建

准备 JDK 21、Android SDK 36 和 Build Tools，配置 `ANDROID_HOME` 或在 `local.properties` 设置 `sdk.dir`。

```bash
./gradlew checkLicenseHeaders testDebugUnitTest packageSlxp
```

插件和校验文件输出到 `build/outputs/slxp/`。Windows 可使用 `gradlew.bat`。

## 许可

本插件使用 [GPL-3.0](LICENSE)。SuperLyricX 构建模板保留其 [MIT 许可](LICENSE-MIT)。
