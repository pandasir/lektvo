# Proposal

## Why

Lektvo 现在只能读本地 TXT。但中文网文用户的实际取书渠道是 Legado（「阅读」）生态的书源与订阅源——社区源包（如 `aoaostar/legado`，单包 3907 条书源）通过 `legado://import/...` 链接一站分发。不接这个渠道，用户就得先自己找 TXT 再导入，本地阅读器的价值被卡在入口上。

对 3907 条真实书源统计后可以确定可行性边界：73.5% 具备完整的「搜索 + 目录 + 正文」三段规则，其中 **63.0% 的核心规则不含 JS**，43.5% 是纯 CSS + 正则。也就是说，不做 JS 引擎就能覆盖六成以上的源，这是本项目唯一合理的取舍点。

## What Changes

**新增三条能力：**

- 导入 Legado 源：接管 `legado://import/bookSource`、`legado://import/rssSource` 链接，并提供粘贴 JSON、粘贴链接、选本地文件三条不依赖自定义 scheme 的入口；按字段自动判别书源 / 订阅源；按 `bookSourceUrl` / `sourceUrl` 去重；导入结果给出新增、更新、跳过、不支持的分类计数。`theme`、`httpTTS`、`replaceRule`、`readConfig`（zip）四类明确拒绝并说明原因。
- 书源规则引擎与抓取阅读：把规则字符串解析成 AST（选择器、取值器、正则管道、URL 模板、`&&`/`||` 组合、JSONPath），对 HTML 求值；实现搜索 → 书籍详情 → 目录 → 正文四段抓取；正文 **cache-first**（先查本地章缓存，未命中才联网并落盘），并提供「缓存全本」批处理。不支持 `<js>` / `@js:` 规则，遇到时降级为纯选择器解析并明确提示。
- 订阅源阅读：解析 `sortUrl` 分类与 `ruleArticles` 列表，呈现文章列表；有 `ruleContent` 时抽正文走滚动阅读页，无 `ruleContent` 时用内置 WebView 打开。

**修改两条既有能力：**

- `bookshelf`：书架容纳第二种书（网络书），需要来源标记、抓取失败态、目录更新入口；书卡的「未读 / 进度」语义对未缓存章节成立。
- `reading-progress`：网络书的阅读位置以章节 URL 为身份，目录刷新后按 URL 重映射，而不是依赖章节序号。

**配套改动：**

- `AndroidManifest.xml` 增加 `INTERNET`、`ACCESS_NETWORK_STATE` 与 `legado://import/*` intent-filter。
- 设置页与空书架引导的「不联网 / 纯本地」文案改为「默认纯本地；导入书源后才会访问你添加的站点」。
- Room schema 升级（新增源表、网络书绑定字段、文章表），需要迁移。

### 非目标

- 不实现 JS 规则引擎（`<js>`、`@js:`、`mainJs`）。这类源导入后标记为「需要 JS，暂不支持」，不尝试执行。
- 不实现 `exploreUrl`「发现」分类页、段评 `ruleReview`、音频源、图片源、登录流程。
- 不改分页引擎、排版设置、翻页方式——cache-first 让网络章在阅读器眼里就是本地章。
- 不做源的内置或预置：应用不带任何默认源，也不代理任何站点。

## Capabilities

### New Capabilities

- `legado-import`: 从 Legado 导入书源与订阅源——`legado://` 链接接管、JSON 判别与去重、导入结果反馈、源列表的管理（启用/禁用/删除/查看规则）、不支持类型的明确拒绝。
- `book-source`: 书源规则的解析与求值、四段抓取流程、正文章节缓存与批量缓存、抓取失败的可见反馈与逐章重试。
- `rss-source`: 订阅源分类与文章列表的抓取、文章阅读（抽正文或 WebView）、文章级已读状态。

### Modified Capabilities

- `bookshelf`: 新增「书架容纳网络书」要求——来源标记、抓取失败态、目录更新入口、删除时清理缓存与源绑定。
- `reading-progress`: 新增「网络书进度以章节 URL 为身份」要求——目录刷新后重映射、缓存章节按字数计入加权百分比。

## Impact

**新增代码**

- `domain/source/`：`SourceKind`、`BookSource`、`RssSource`、`Rule`（AST）、`RuleParser`、`SourceCatalog` 接口。纯 Kotlin，可用 JVM 单测覆盖解析与组合逻辑。
- `data/source/`：`SourceJson`（容错解析）、`SourceRepository`（导入/去重/管理）、`HttpFetcher`（共享 CookieJar、header、超时重试、并发限流）、`HtmlEvaluator`（Jsoup）、`ChapterCache`、`LegadoImport`（链接解析与分发）。
- `ui/source/`：源管理页、导入面板、规则调试面板。
- `ui/rss/`：订阅列表、文章页。

**修改代码**

- `AppContainer`：新增 `sources`、`fetcher`、`chapterCache`、`cachedSource`。
- `LektvoNavHost`：新增 source / rss 路由。
- `MainActivity`：处理 `legado://import` intent 并转交导入流程。
- `domain/model/Book.kt`、`Chapter.kt`、`ReadingProgress.kt`：增加可空字段（`sourceId`、`sourceBookUrl`、`remoteUrl`、`chapterUrl`），不改既有字段语义。
- `data/db/`：三张新表 + 迁移；`data/BookRepository` 增加网络书写入与缓存清理。
- `ui/bookshelf/`、`ui/settings/`：来源标记与文案。

**依赖**

- 新增 `okhttp`（网络）、`jsoup`（HTML 求值）；JSONPath 若只覆盖 `$.a.b` 形态，用自研最小实现，不引第三方库。

**不受影响**

- 分页引擎、排版、翻页动画、本地 TXT 导入链路（`TxtImporter`）、单测与 domain 边界约束（`DomainBoundaryTest` 保持不变，规则解析仍在纯 Kotlin 内）。
