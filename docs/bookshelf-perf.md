# 书架负载实测（200 本书）

设备：Honor PPG-AN00（Android 16），数据由 `app/src/androidTest/.../ShelfLoadTest.kt` 通过生产
代码路径（真实导入 + 真实 Room 库）写入，测试用「手工装 APK + `am instrument`」的方式跑，
跑完数据留在库里供人工看界面。

## 数据

```
IMPORT_200            books=200 elapsedMs=1781  perBook=8ms
SHELF_FIRST_EMISSION  books=200 items=200 elapsedMs=19.6
CHAPTERS_QUERY        count=12  elapsedMs=0.9
```

- **逐本导入 8ms**（复制 + 编码识别 + 分章 + 入库，每本 12 章 × ~1KB）。
- **书架首次发出 200 项 19.6ms**：`observeShelf()` 是 `book` 与 `reading_progress` 两张表的
  `combine`，200 本时仍在 20ms 内，说明首屏不受书籍数量拖累。
- **单本章节查询 0.9ms**。
- 界面上 200 本以三列宫格正常渲染、可滚动、筛选与排序即时生效（人工确认）。

## 滚动帧率

本机 `dumpsys gfxinfo` 采集不到该应用的 HWUI 帧数据，因此改用应用内探针测「Choreographer 实际
产出的帧数」（`withFrameNanos` 每秒计数一次，测完已移除）：

```
连续上滑 12 次（每次 200ms 滑动）：shelf_fps=85 60 60 78 117 114 122
```

即滚动期间 60~122 fps，无卡顿感。分辨率是 144Hz（`/sys` 报告支持 60/144 两档），
低值出现在惯性滑动收尾与列表项图片未复用的瞬间。

## 附：为什么不用 gfxinfo

本机 `dumpsys gfxinfo` 对该应用只统计到个位数帧（`Total frames rendered: 3`），
`dumpsys SurfaceFlinger --latency <layer>` 只返回刷新周期 `16666666`，取不到 buffer 时间戳；
`gfxinfo framestats` 同样只有 3 行。判断是 ROM（MagicOS 9 / Android 16）没有为这个应用开启
HWUI 帧统计，不是应用本身的问题。

因此 gfxinfo 这条路走不通。可行的替代办法：

1. Android Studio Profiler 的 Frame Timeline（需要连机 + 手动操作）；
2. `perfetto` 抓 10 秒 trace 后统计 `Choreographer#doFrame` 与 `DrawFrame` 的耗时分布：
   ```
   adb shell perfetto -o /data/misc/perfetto-traces/shelf.perfetto-trace -t 10s \
       sched freq idle am wm gfx view
   ```
3. 打开系统自带的「开发者选项 → GPU 渲染模式分析」，人工看条形图。

## 东方纸韵前后对照（2026-12-14）

荣耀 PPG-AN00，Android 16，使用独立包名的 Debug APK。旧版导入 100 本本地书和 100 本带缓存的模拟网络书，覆盖升级后恢复同样的 200 本集合。通过 `am start -W -S` 采集启动时间，启动稳定后重置该包的 `gfxinfo`，向上连续滑动 12 次，每次 200ms，等待 1 秒后读取帧统计与 `dumpsys meminfo`。本次设备返回了帧数据。

| 版本 | 冷启动 ms | 帧数 | P50 / P95 / P99 ms | Janky frames | 总 PSS KiB |
| --- | ---: | ---: | --- | ---: | ---: |
| 旧版 | 473 | 466 | 10 / 21 / 26 | 12.66% | 203675 |
| 东方纸韵 | 496 | 463 | 7 / 16 / 20 | 10.37% | 307195 |

新版首次采样 PSS 368624 KiB。共享模板位图、在 Android 9 及以上复用文字绘制指令后，最终采样约 300 MiB，仍较旧版增加约 101 MiB。抽查封面、长标题及快速切换字体的渲染，补充对比底色后文字可辨。单次采样用于记录趋势，系统冷启动时间包含进程与窗口启动开销。实际安装用的 Lean 包尚未做同条件内存采样。

## Edition + Mono 实测对照（2027-01-02）

同机荣耀 PPG-AN00（Android 16，独立包名 `com.lektvo.reader.preview`），按相同口径写入 100 本本地 TXT 与 100 本带缓存模拟网络书（共 200 本，`observeShelf()` 首次发出耗时 `13.6 ms`）。采用 `am start -W -S` 采集冷启动，稳定 2 秒后重置 `gfxinfo`，连续横滑续读卡 4 次 + 向上连续滑动 12 次（每次 200ms），等待 1 秒读取帧统计与 `dumpsys meminfo`：

| 版本 | 冷启动 ms | 帧数 | P50 / P95 / P99 ms | Janky frames | 总 PSS KiB |
| --- | ---: | ---: | --- | ---: | ---: |
| 旧版（Debug） | 473 | 466 | 10 / 21 / 26 | 12.66% | 203675 |
| 东方纸韵（Debug） | 496 | 463 | 7 / 16 / 20 | 10.37% | 307195 |
| Edition + Mono（Debug） | 556 | 483 | 7 / 24 / 34 | 7.45% | 160310 |
| Edition + Mono（Lean） | 142 | 555 | 5 / 8 / 10 | 0.36% | 102076 |

将默认离线封面由整幅水墨位图切换为矢量几何/字素装帧后，Debug 包总 PSS 由 300 MiB 降至 **156.6 MiB**（降幅约 48%，且低于旧版约 42 MiB），Janky 比例降至 7.45%；开启 R8 优化的 Lean 包冷启动 **142 ms**、P99 帧耗时 **10 ms**、Janky **0.36%**、200 本混合书库总 PSS 仅 **99.7 MiB**。
