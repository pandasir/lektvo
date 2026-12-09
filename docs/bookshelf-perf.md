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

## 没有测到的部分：滚动帧率

本机 `dumpsys gfxinfo` 对该应用只统计到个位数帧（`Total frames rendered: 3`），
`dumpsys SurfaceFlinger --latency <layer>` 只返回刷新周期 `16666666`，取不到 buffer 时间戳；
`gfxinfo framestats` 同样只有 3 行。判断是 ROM（MagicOS 9 / Android 16）没有为这个应用开启
HWUI 帧统计，不是应用本身的问题。

因此「滚动帧率」这一项**未验收**。可行的替代办法：

1. Android Studio Profiler 的 Frame Timeline（需要连机 + 手动操作）；
2. `perfetto` 抓 10 秒 trace 后统计 `Choreographer#doFrame` 与 `DrawFrame` 的耗时分布：
   ```
   adb shell perfetto -o /data/misc/perfetto-traces/shelf.perfetto-trace -t 10s \
       sched freq idle am wm gfx view
   ```
3. 打开系统自带的「开发者选项 → GPU 渲染模式分析」，人工看条形图。
