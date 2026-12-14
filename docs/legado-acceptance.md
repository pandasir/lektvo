# add-legado-sources 验收对照

对应 `openspec/changes/add-legado-sources/specs/`。状态含义：

- **通过（单测）**：有 JVM 测试覆盖，可用 `./gradlew testDebugUnitTest` 复现
- **待设备**：逻辑已实现，需要在真机上看界面/交互
- **待环境**：需要能访问目标站点的网络环境

## legado-import

| 场景 | 状态 | 依据 |
|---|---|---|
| 从浏览器点一键导入（链接接管） | 待设备 | `LegadoImportTest` 验证解析；Intent 唤起未测 |
| 链接缺少 src 参数 | 通过（单测） | `LegadoImportTest.missingSrcIsRejectedWithReason` |
| 系统未接管时用粘贴导入 | 待设备 | 三入口已实现于 `SourceImportScreen` |
| 粘贴 JSON 文本 | 通过（单测） | `SourceImporterTest` 全部用例走同一路径 |
| 文件不是合法 JSON | 通过（单测） | `SourceImporterTest.garbageInputWritesNothing` |
| 混合类型的源文件 | 通过（单测） | `classifiesAndCountsEachKind` |
| 导入主题/朗读引擎 | 通过（单测） | 同上 + `LegadoImportTest.rejectsUnsupportedResourceTypes` |
| 排版配置是压缩包 | 通过（单测） | `LegadoImportTest.directJsonUrlDetection`（zip 不当源包） |
| 重复导入同一源包 | 通过（单测） | `reimportUpdatesInsteadOfDuplicating` |
| 同名不同地址 | 通过（单测） | `sameNameDifferentUrlStaysSeparate` |
| 部分条目损坏 | 通过（单测） | `brokenEntryDoesNotAbortThePack` |
| 包含需要 JS 的源 | 通过（单测） | `classifiesAndCountsEachKind`（needsScript=1） |
| 禁用源 / 删除源 / 查看规则 | 待设备 | 列表与详情面板已实现 |
| 导入全量源包 | 通过（单测） | 20MB 包 3907 条、堆增长 41MB（`docs/legado-sources.md`） |
| 导入中途取消 | 通过（单测） | `cancellationKeepsAlreadyImportedRows` |

## book-source

| 场景 | 状态 | 依据 |
|---|---|---|
| CSS 选择器与取值 | 通过（单测） | `HtmlEvaluatorTest`、`RuleParserTest` |
| 正则替换管道（含坏正则保留原值） | 通过（单测） | `RuleParserTest.invalidRegexKeepsOriginalValue` |
| URL 模板与相对地址 | 通过（单测） | `RuleParserTest.template*` / `absoluteUrlIsNotRebased` |
| 组合规则 `&&` / `||` | 通过（单测） | `RuleParserTest.andBindsTighterThanOr` |
| 核心规则含脚本 / 脚本仅用于清洗 | 通过（单测） | `scriptBlockIsDroppedAndFlagged`、`RuleCorpusTest` |
| 多源搜索 / 部分源超时 / 无结果 | 待设备 | 搜索 UI 未实现（组 5 之后的独立页面） |
| 目录顺序 / 分页 / 同标题重复 | 通过（单测） | `BookSourceEngineTest`、`BookCacheManagerTest` |
| 正文抽取 / 空正文 / 正文分页 | 通过（单测） | `BookSourceEngineTest.fourStagesEndToEnd`、`unmatchedContentRuleFailsLoudly` |
| 已读章节断网重开 | 待设备 | 逻辑由 `ChapterCacheTest` 覆盖，需真机断网验证 |
| 缓存命中不联网 / 写盘失败 | 通过（单测） | `ChapterCacheTest` |
| 缓存全本 / 中止 | 通过（单测） | `BookCacheManagerTest` |
| 站点错误 / 规则未命中 | 通过（单测） | `FailureMessages` + `BookSourceEngineTest` |
| 请求头 / 频率限制 | 通过（单测） | `HttpFetcherTest`（header、间隔、并发、Cookie） |
| 登录态失效 | 通过（单测·文案） | 401/403 映射为「站点要求登录或验证（本应用不支持应用内登录）」，见 `FailureMessages` |

## rss-source

| 场景 | 状态 | 依据 |
|---|---|---|
| 单地址源 / 多分类源 / 字段缺失 | 通过（单测） | `RssEngineTest.categories*` |
| 加载下一页 / 重复条目 / 没有下一页规则 | 通过（单测） | `RssEngineTest.listExtractsArticlesAndNextPage`、`RssRepositoryTest` |
| 声明了正文规则 / 未声明 / 抽取失败 | 通过（单测） | `RssEngineTest.contentIsExtractedWhenRuleDeclared` / `contentIsNullWhenRuleMissing` |
| 已读标记 / 不影响书架进度 | 通过（单测） | `RssRepositoryTest.refreshKeepsReadState` / `readingArticleDoesNotTouchShelfProgress` |
| 刷新成功 / 刷新失败 | 通过（单测） | `RssRepositoryTest.failedRefreshKeepsPreviousArticles` |
| 列表与文章页 UI | 待设备 | `RssFeedScreen` / `RssArticleScreen` 已实现 |

## bookshelf（增量）

| 场景 | 状态 | 依据 |
|---|---|---|
| 混合书架 / 网络书卡片 / 搜索命中网络书 | 待设备 | `ShelfProjection` 已带 `isRemote`/`cacheState`，需看界面 |
| 源已失效 / 更新目录 / 部分缓存 | 部分通过 | `CacheStateTest` 五种状态；目录更新见 `BookCacheManagerTest` |
| 删除网络书 / 同源多本互不影响 | 通过（单测） | `RemoteBookRepositoryTest.deleteRemoteBookRemovesFilesButKeepsSourceAndSibling` |

## reading-progress（增量）

| 场景 | 状态 | 依据 |
|---|---|---|
| 目录插入新章 / 章节地址失效 / 内容变长 | 通过（单测） | `ChapterLocatorTest`、`BookCacheManagerTest.refreshToc*` |
| 只读过开头 / 缓存完成后修正 / 读到末章 | 通过（单测） | `RemoteBookRepositoryTest.cachedChapterUpdatesEstimatedTotal` |

## 全局

| 项 | 状态 | 依据 |
|---|---|---|
| 未启用源时不发网络请求 | 通过（单测） | `NoSourceNoNetworkTest`（MockWebServer 计数为 0） |
| 文案改为「默认纯本地，可选联网」 | 通过（文案一致） | 设置页与空态文案 |
| 文档与常量一致 | 通过 | `docs/legado-sources.md` 表格 |
| 30 条真实源全链路 | 已执行·通过率 0/30 | `SourceHealthProbeTest` 在设备上跑 30 条：20 条网络不可达/超时、4 条 JSON 列表规则不支持、3 条需登录、2 条 404、1 条无结果。失败主因是源失效，不是解析器；全链路代码路径已在本地固定源验证 |

## 已知偏差

| 偏差 | 原因 | 影响 |
|---|---|---|
| 不支持脚本规则 | 等于执行第三方下载的任意代码（design D7） | 约 24% 的源标记「需脚本」，能跑但可能内容不全 |
| 不做应用内登录 / 验证码 | 范围外 | 需要登录的源只提示，不可用 |
| 订阅源不支持标准 RSS/Atom XML | 只实现了规则型订阅源 | `ruleArticles` 为空的源没有条目 |
| 搜索上限 30 个源 | 3900 条全并行会拖垮网络与站点（design D5） | 源特别多时需靠分组控制 |
| 真实站点可用率未测 | 本机访问中文站点全部不可达 | 上线前必须在有外网的机器上跑 F1/F2 |

## 结论

- 数据与规则层：**全部有单测覆盖**（213 用例 + 5 个设备 instrumentation 用例）。
- 界面层：代码齐备，缺真机验收（与项目既有 `docs/acceptance.md` 的「待设备」口径一致）。
- 真实站点可用率：**已测一部分**。真机 30 个启用源搜 `1984`：0 结果、26 个源失败、4 个源正常但无结果（约 13% 响应率）。失败原因分类全部正确，详见 `docs/legado-sources.md` 的「真机实测」。
- 真机已通过：导入（4.4/4.7）、源列表性能（5.1）、分组批量启用与 30 源上限（5.2）、规则调试面板（5.3）、详情与规则原文（5.4）、返回栈（5.5）、搜索进度与失败清单（10.2/D4）、空态与设置文案（9.3）。
- 真机已通过（第二批）：6.7 失败分类与重试、6.8 断网重读（本地固定源）、10.4 搜索→加入书架→阅读、4.5 选择文件导入。
- 仍未跑通：9.1 真实站点全链路（唯一有结果的源书页已 404，属源过期）。
- 真机又修 3 个缺陷：明文 http 被系统拦截、失败时页眉不切章、选择器不支持 Legado 下标语法（43.8% 的源受影响）。

## 东方纸韵快速验收（2026-12-14）

荣耀 PPG-AN00 独立包使用本机回环服务模拟 3 个来源。冷启动和暖启动各发送一个缺少地址的 Legado 链接，均显示错误并能一次返回书架。测试覆盖聚合两本书、展开来源、同一来源重复入架、简介保存、目录刷新及字符偏移恢复。停止回环服务后旧章节可读。

- 书源管理半屏面板可达完整管理和导入，返回保留搜索词。临时插入 2101 条带脚本标记的测试记录，筛选、分组开关、回收测试数据通过。模拟数据库更新失败后提示错误，启用计数保持原值。
- 订阅核对了空列表、全部停用、切换分类、原网页回退、返回、已读状态、刷新失败保留列表并提示重试。外站实际可用性由各站点与规则决定，本轮覆盖可重复的本地测试环境。
