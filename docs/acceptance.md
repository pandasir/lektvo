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

## 东方纸韵快速验收（2026-12-14）

使用荣耀 PPG-AN00、Android 16、1264 × 2800，独立应用 ID `com.lektvo.reader.papertest` 覆盖安装，使用测试数据。真机测试用例和截图为本轮本地验收记录，仓库保留导航测试与 JVM 回归用例。

- 书架通过日夜外观、三列与列表切换、本地搜索、未读筛选、长按多选、批量删除取消和 200 本混合数据升级检查。验证了手选图片、切换模板、书名过长、英文及扩展汉字的显示。空书架和 TXT 路径结合导航测试、导入预览与单元测试核对。重扫后立即取消曾引发临时文件缺失，等待扫描任务结束再清理后复测通过。
- 详情通过有无简介、编辑取消、保存、目录查询、浏览返回保持进度、选章后退出及从阅读器返回。旧版网络缓存可读，联网回归使用手机回环服务。
- 阅读检查了章首印记、长章分段、覆盖、滑动、无动画、滚动模式的跨章定位，快速切换字体、恢复系统亮度、常亮设置、日夜往返和字符位置。以新预设及换行段距更新分页快照。阅读面板改用细滑杆和主题对应的状态栏文字。
- 对照图 01–06 验收书架、夜间、详情、阅读、排版和搜书。设备显示宽度约 360dp，书卡补充来源和章节，第二排说明需滚动查看。另在 Compose 中模拟 320dp 宽、1.5 倍字体及 320dp 高横向窗口，核对长标题底色、导航、导入键语义与安全区。关闭窗口动画后导航测试通过。读屏检查覆盖语义节点，完整 TalkBack 人工遍历留待专项测试。
