# 验收状态

本文件记录 `specs/` 四个 capability 的每条 scenario 目前的验证情况。

验证手段分三档：

- **JVM 单测**：纯逻辑，`./gradlew testDebugUnitTest` 可重复验证。
- **Robolectric**：需要 Android 框架对象（Room、DataStore、StaticLayout），在 JVM 上跑真实实现。
- **待设备**：需要在真机或模拟器上看界面/测帧率/测耗时。**当前开发机没有可用设备与模拟器**，这一档全部未验收。

## txt-import

| Scenario | 状态 |
|---|---|
| 成功导入 / 原文件之后被移除 / 复制中断 | 部分：`TxtImportPipelineTest.commitWritesBookAndChaptersAndMovesFiles` 覆盖导入与文件落位；中断清理由 `unreadableSourceIsReportedAndStagingCleaned`、`emptyFileIsRejectedAndLeavesNothingBehind` 覆盖 staging 清理；「原文件被删后仍可读」属于设备端行为，待验收 |
| 按内容去重（三条） | JVM：`duplicateContentIsDetectedAndStagingRemoved`、`sameNameDifferentContentCreatesTwoBooks` |
| 编码识别与切换（三条） | JVM：`EncodingDetectorTest`、`RealWorldEncodingTest`、`TxtImportPipelineTest.rescanWithAnotherEncodingAndRule` |
| 流式分章与索引（两条） | JVM：`ChapterScannerMemoryTest`（20MB 文件保留内存 1.4MB）、`ChapterScannerTest` |
| 分章规则与目录预览（六条） | JVM：`ChapterScannerTest` 覆盖常见格式、卷名/番外、误判、无标题回退、换规则；「预览可点开看正文」为 UI 行为，待设备 |
| 书名与作者推断（两条） | JVM：`BookNameParserTest` |
| 导入失败反馈（三条） | 部分：空文件、二进制、读取失败三种由单测覆盖；「空间不足」只有代码路径，没有构造真实磁盘不足场景 |

## reader-pagination

| Scenario | 状态 |
|---|---|
| 分页保真（三条） | JVM/Robolectric：`PaginationEngineTest.pagesCoverWholeDisplayTextWithoutGaps`、`PageBreakerTest`；「改参数后定位到同一字符」由 `ReaderProgressTest.sourceOffsetSurvivesLayoutChange` 覆盖映射层 |
| 章间衔接与边界（三条） | 代码实现；待设备 |
| 三种翻页方式（三条） | 代码实现；翻页方式的持久化由 `SettingsStoreTest` 覆盖，动画与手感待设备 |
| 点击区域与实体键（两条） | 代码实现；待设备 |
| 排版参数与配色（三条） | 持久化由 `SettingsStoreTest` 覆盖；视觉待设备 |
| 正文段落规范化（两条） | JVM：`DisplayTextTest` |
| 超长章节可用性（两条） | 结构已验证：`ProgressivePaginationTest`（前缀排版 partial 标记、段边界截断、补全后整章覆盖、增量装页页码连续）；「可感知的短时间」与真机耗时待设备 |

## bookshelf

| Scenario | 状态 |
|---|---|
| 布局与视图切换（两条） | 视图持久化：`SettingsStoreTest.shelfViewModeRoundTrip`；滚动性能待设备 |
| 筛选与排序（三条） | JVM：`ShelfProjectionTest` |
| 书籍卡片信息（两条） | 部分：`ShelfProjectionTest` 覆盖「未读」标签与进度；占位封面视觉待设备 |
| 空书架引导（两条） | 代码实现；待设备 |
| 书籍元信息编辑（一条） | 代码实现 + DAO 路径；待设备 |
| 删除书籍（三条） | JVM：`TxtImportPipelineTest.deletingBookRemovesFilesAndRows` |
| 书架内搜索（一条） | DAO `search` 已实现；端到端待设备 |

## reading-progress

| Scenario | 状态 |
|---|---|
| 章与字符偏移（两条） | JVM：`ReaderProgressTest`（偏移往返、排版变化后映射稳定） |
| 退出与恢复（三条） | 部分：保存/读取由 `TxtImportPipelineTest.progressRoundTripAndAbsoluteChars` 覆盖；「被系统回收后恢复」待设备 |
| 百分比按字数加权（两条） | JVM：`ReaderProgressTest.progressPercentIsWeightedByCharsNotChapters`、`finishedOnlyAtLastChapterLastChar` |
| 目录进度标记（两条） | 代码实现；待设备 |
| 分章重建（两条） | JVM：`ReaderProgressTest.rescanningChaptersResetsProgress`；提示文案待设备 |
| 多本独立（两条） | 由 bookId 主键保证；未单独测试 |

## 真机验证

已在 Honor PPG-AN00（Android 16）上完成导入、排版、翻页、目录、设置、主题、滚动模式、旋转、进程恢复、卸载重装的验证，数据见 `docs/device-verification.md`。该文件同时记录了期间发现并修掉的 6 个真机问题。

## 仍然缺的验证（需要设备）

1. 三种翻页的动画掉帧（任务 7.10）：本机 gfxinfo 采集不到 Compose 的帧，需 Studio Profiler。
2. 200 本书书架的滚动性能（任务 5.8）。
3. 分屏与折叠屏下的位置保持（任务 9.2 剩下的部分）。
