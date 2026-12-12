# 书源与订阅源实测记录

对应变更 `add-legado-sources`（`openspec/changes/add-legado-sources/`），行为契约见 `specs/legado-import`、`specs/book-source`、`specs/rss-source`，技术决策见该变更的 `design.md`。

本文只记实测数据与离线可核对的事实，不重复 spec 的条文。

## 依赖与安装包体积

| 依赖 | 版本 | 用途 |
|---|---|---|
| `kotlinx-serialization-json` | 1.7.3 | 源包的流式逐条解码（20MB 包不整块进内存，见 design D8） |
| `okhttp` | 4.12.0 | 抓取：共享 CookieJar、连接池、重定向、超时 |
| `jsoup` | 1.18.3 | HTML 求值（CSS 选择器） |

debug 包体积（未混淆，`./gradlew :app:assembleDebug`）：

| 时点 | 字节 | 变化 |
|---|---|---|
| 变更前 | 18,390,657 | — |
| 加入上述依赖后 | 18,827,304 | +436,647（约 +426 KB，+2.4%） |

release 未开启 `isMinifyEnabled`（现状），因此 release 体积差异与上表接近；后续若开混淆，okhttp/jsoup 的保留规则需单独验证。

## 环境注意

本机 `gradle.properties` 的 `org.gradle.java.home` 指向 `brew` 的 openjdk@21，但该路径在这台机器上不存在（只装了 JDK 25）。构建时用命令行覆盖，不改仓库配置：

```bash
./gradlew -Dorg.gradle.java.home=/Applications/PhpStorm.app/Contents/jbr/Contents/Home testDebugUnitTest
```

换机器时按 README 安装 openjdk@21 即可恢复无参构建。

## 数据库 schema（v1 → v2）

本变更全部是加列与加表，用 `@Database(autoMigrations = [AutoMigration(1, 2)])` 由 Room 生成迁移，不手写 SQL（手写 DDL 与实体声明只要差一个 `DEFAULT`，运行时 schema 校验就会在用户设备上炸）。

| 表 | 变化 |
|---|---|
| `book` | + `sourceId TEXT NULL`、`sourceBookUrl TEXT NULL`、`cachedChapters INTEGER NOT NULL DEFAULT 0` |
| `chapter` | + `remoteUrl TEXT NULL` |
| `reading_progress` | + `chapterUrl TEXT NULL` |
| `source` | 新建：`url` 主键、`kind`（BOOK/RSS）、`name`、`groupName`、`enabled`、`needsScript`、`ruleJson`、`lastImportedAt`、`customOrder` |
| `article` | 新建：主键 (`sourceId`,`url`)、`title`、`publishedAt`、`summary`、`imageUrl`、`readAt`、`fetchedAt`，外键级联删除 |

设计理由见变更 `design.md` D9；`cachedChapters` 用计数而非枚举的理由见 D9 最后一条。

### 迁移验证

```bash
./gradlew -Dorg.gradle.java.home=/Applications/PhpStorm.app/Contents/jbr/Contents/Home \
  :app:testDebugUnitTest --tests "com.lektvo.reader.data.db.DatabaseMigrationTest"
```

`DatabaseMigrationTest` 用 v1 的实际 DDL（照抄 `app/schemas/.../1.json`）手工造一个旧库、写入书 / 章节 / 进度，再用 Room 打开：

- 旧数据字段逐项相等；
- 新列为 null / 0，且 `BookEntity.toDomain()` 对本地书把 `cachedChapters` 补成 `chapterCount`（避免旧书被误判成「部分缓存」）；
- `source` / `article` 两表可写，删源级联删文章。

### 回滚

代码回滚安全：本地 TXT 全链路不读新增列，旧版本逻辑不受影响。但**数据库回滚不安全**：装回旧版 APK 会因 `version 2 > 1` 拒绝打开（Room 没有降级迁移），需要卸载重装、书库丢失。因此回归旧版前先导出书目，或保留旧包内测渠道。

网络书侧的回滚是行为级的：禁用或删除源，网络书进入「源已失效」态，已缓存章节仍可读，不影响本地书。

## 规则语法的支持范围

关于「裸规则」的语义，结论来自读 Legado 的 `AnalyzeByJSoup`，不是猜的：

- 值规则按**最后一个** `@` 切成「选择器 + 取值」；没有 `@` 时整段是**当前元素的属性名**。
  所以裸写的 `href`（真实源里 613 条）是「当前元素的 href」，不是「选择 href 标签」。
- 列表规则整段是选择器；空列表规则 = 当前节点自身。
- `&&` 顺序拼接、`||` 取第一个非空、`%%` 交错合并（暂不支持，标记为不可用而不是悄悄按 `&&` 处理）。
- `##匹配##替换` 是正则管道，可串联；末尾多一个 `##` 表示只替换首个匹配；`##匹配##` 表示删除匹配。
- 纯正则规则（整条以 `##` 开头）作用于当前文本——真实源里有 100+ 条这种写法。

| 写法 | 支持 | 说明 |
|---|---|---|
| `selector@text` / `@textNodes` / `@ownText` / `@html` / `@all` | ✅ | 六种取值 |
| `selector@属性名` | ✅ | 任意属性 |
| 裸 `href` / `text` / `url` | ✅ | 当前元素的属性或文本 |
| `@CSS:` / `@@` 前缀 | ✅ | 剥离前缀 |
| `&&` / `\|\|` | ✅ | `&&` 比 `\|\|` 结合更紧 |
| `%%` | ❌ | 交错合并，标记不支持 |
| `##正则##替换`（可串联、可 firstOnly） | ✅ | 坏正则保留原值 |
| `{{key}}` / `{{page}}` / `{{(page-1)*20}}` | ✅ | 整数四则运算 + 小括号 |
| `{{java.encodeURI(key)}}` 等脚本取值 | ❌ | 解析为空串，调试面板显示原文 |
| `$.a.b[0].c` 与 `@json:` | ✅（第 3 组落地） | 最小 JSON 路径 |
| `@XPath:` / `//` | ❌ | 标记不支持 |
| `<js>` / `@js:` | ❌ | 不执行；能剥离就剥离，剥完为空则整条不可用 |

### 语料回归

`app/src/test/resources/legado-rules-corpus.json` 是从 3907 条真实源的 10 个核心字段去重出的 4629 条规则原文（601KB，只在测试包里）。`RuleCorpusTest` 保证：

- 任何一条真实规则都不会让解析器抛异常；
- 整体可用率 ≥ 70%（当前 **94%**）；
- 目录链接规则可用率 ≥ 85%（当前 210/235 = 89%，其余都是 `href<js>…</js>` 这类脚本改写）；
- 每条「不支持」的规则都能在原文里找到 `<js>` / `@js:` / `%%` / `//` / `@XPath` 特征——不存在「普通规则被判死」。

当前分布（`RuleCorpusTest` 输出）：

| 字段 | 规则数 | 可用 | 需脚本 | 不支持 |
|---|---|---|---|---|
| `ruleSearch.bookList` | 657 | 645 | 42 | 12 |
| `ruleSearch.name` | 447 | 442 | 12 | 5 |
| `ruleSearch.author` | 462 | 459 | 10 | 3 |
| `ruleSearch.bookUrl` | 407 | 382 | 70 | 25 |
| `ruleToc.chapterList` | 771 | 745 | 51 | 26 |
| `ruleToc.chapterName` | 236 | 226 | 32 | 10 |
| `ruleToc.chapterUrl` | 235 | 210 | 77 | 25 |
| `ruleContent.content` | 719 | 631 | 177 | 88 |
| `ruleContent.nextContentUrl` | 86 | 74 | 21 | 12 |
| `ruleBookInfo.intro` | 609 | 580 | 43 | 29 |

「需脚本」与「可用」会重叠：规则里既有一段能用的选择器、又有一段被丢弃的脚本——这类源能跑，但要提示结果可能不完整。

## 导入实测

用 aoaostar 站点上的真实源包跑 `SourceImporterTest.realPackIfAvailable`（提供 `LEKTVO_SOURCE_PACK` 环境变量时执行，否则跳过）：

```bash
LEKTVO_SOURCE_PACK=/path/to/sources.json ./gradlew \
  -Dorg.gradle.java.home=/Applications/PhpStorm.app/Contents/jbr/Contents/Home \
  :app:testDebugUnitTest --tests "*SourceImporterTest.realPackIfAvailable" --rerun-tasks -i
```

| 源包 | 大小 | 条目 | 新增 | 需脚本 | 跳过 | 堆增长 |
|---|---|---|---|---|---|---|
| `3bb7b751.json`（全量的一部分） | 10MB | 2117 | 1963 | 414 | 143 | 12MB |
| `b778fe6b.json`（全量书源） | 20MB | 3907 | 2432 | 782 | 193 | 41MB |

「新增 2432 / 总 3907」的差额是**包内重复地址**：聚合包会把同一个 `bookSourceUrl` 收多次，按地址 upsert 后只留一条（这正是 spec 要求的去重）。

堆增长与包体积大致线性于「单条记录大小 × 并行度」，而不是条目数：20MB 包不出现「整包进内存」的百兆级尖峰。

### 导入行为

| 行为 | 取值 | 原因 |
|---|---|---|
| 新源默认状态 | 禁用 | 3907 条全启用会让第一次搜索直接超时（design D5） |
| 重复导入 | 更新规则，保留用户的启用状态与排序 | 用户调过的状态不该被第三方包覆盖 |
| 类型判别 | `bookSourceUrl` → 书源；`sourceUrl` → 订阅源 | 与 Legado 主键一致 |
| `bookSourceType != 0` | 拒绝 | 音频/图片/文件/视频源本应用不支持 |
| 主题 / 朗读引擎 / 净化规则 / 排版配置 | 拒绝并给出具体类型 | 静默失败会被当成应用坏了 |
| 单条坏数据 | 计入「跳过」，不影响其余条目 | 一个聚合包里总有几条烂的 |
| 取消 | 已提交条目保留 | 逐条提交，不存在半条记录 |
| 规则原文 | 存原始 JSON（不做归一化） | 调试面板要显示用户真正看到的字段 |

### 开通渠道

- `legado://import/bookSource|rssSource?src=...`：`AndroidManifest` 注册 `scheme=legado, host=import`，`MainActivity` 解析后交给 `AppContainer.offerLegadoLink`，由 `NavHost` 导航到导入页。
- 浏览器经常拦掉自定义 scheme，所以导入页并列提供：粘贴链接、粘贴 JSON、选本地文件。三条入口共用同一个 `SourceImporter`。
- 只加了 `INTERNET` 与 `ACCESS_NETWORK_STATE`；未启用任何源时，启动 / 书架 / TXT 导入全链路没有网络调用。

## 网络书的阅读路径

```
ReaderViewModel ──> BookContentSource ──┬─ 本地章 ──> LocalTxtSource（文件偏移）
                                        └─ 网络章 ──> CachedChapterSource
                                                          ├─ 命中缓存 → 直接返回（零请求）
                                                          └─ 未命中 → NetChapterSource → 落盘
```

### 章节缓存（D3）

```
files/books/{bookId}/chapters/{sha256(章节地址) 前 12 字节}.txt
```

- 文件名取地址哈希：目录刷新、插章不会让缓存错位；
- 写入 `xxx.txt.tmp` → `rename`：进程被杀不会留下「半章」被当成有效内容；
- 命中缓存时零请求（`ChapterCacheTest.secondReadDoesNotHitNetwork` 用计数桩断言）；
- 写盘失败仍返回正文，只是这次不计入缓存（下次再存）。

### 字数与进度估算

已缓存章节记真实字数并写回 `chapter.charCount`，全书字数按：

```
totalChars = 已知章节字数之和 + 未缓存章数 × 已知章节平均字数
```

随缓存推进收敛到真实值。`RemoteBookRepositoryTest.cachedChapterUpdatesEstimatedTotal` 用 2000 章样本断言：只缓存 10 章（各 500 字）时全书估算 1,000,000 字、进度落在 (0,1) 之间；缓存全本后等于真实字数。

### 进度重映射（D10）

`ChapterLocator` 四级降级：地址精确 → 同标题 ±20 章内取最近 → 序号夹取 → 章首。
`ChapterLocatorTest` 覆盖「头部插入 2 章」「地址整体改版」「标题超出窗口」「章节被删光」。

### 书架上的五种状态（6.4）

| 状态 | 判据 | 显示 |
|---|---|---|
| `LOCAL` | `sourceId == null` | 无标记 |
| `NO_CACHE` | 网络书且缓存 0 章 | 「需联网」 |
| `PARTIAL` | 0 < 缓存 < 总章数 | 「部分缓存」 |
| `FULL` | 缓存 ≥ 总章数 | 「可离线」 |
| `SOURCE_MISSING` | 源被删除或停用 | 「源已失效」 |

`CacheStateTest` 覆盖五种。

### 失败提示（6.7）

`FailureMessages` 把失败分成四类且文案不同：网络超时 / 站点返回码 / 网络不可达 / 规则未命中（含「该源需要脚本」）。
正文区在失败时显示面板 + 「重试」，不把用户留在空白页。

### 待设备验证

- 3907 条源的列表滚动帧率与首屏时间（5.1）
- 规则调试面板的交互（5.3）
- 从浏览器点 `legado://` 链接唤起应用（4.4）
- 断网重开部分缓存的书（6.8）

## 与代码逐条对应的常量

任务 9.4 要求文档与代码常量一致，下表是对照点（改代码时同步改这里）：

| 常量 | 值 | 位置 |
|---|---|---|
| `SourceSearchLimit.MAX_SOURCES` | 30 | `ui/source/SourceListViewModel.kt` |
| `RequestLimiter.DEFAULT_CONCURRENCY` | 6 | `data/source/RequestLimiter.kt` |
| `RequestLimiter.DEFAULT_INTERVAL_MS` | 300 | 同上 |
| `HttpFetcher.DEFAULT_TIMEOUT_MS` | 10_000 | `data/source/HttpFetcher.kt` |
| 抓取重试次数 | 1（仅网络错误与 5xx） | `HttpFetcher` 构造参数 `retries` |
| 导入默认启用 | `false` | `SourceRepository.import` → `defaultEnabled = false` |
| 目录/正文翻页上限 | 5 页 | `BookSourceEngine.maxPages` |
| 正文字数下限 | 20 字（订阅文章 10 字） | `ContentCleaner.tooShort` |
| 缓存空间估算 | 3 字节/字 | `BookCacheManager.BYTES_PER_CHAR` |

### 明确不支持的

- 脚本：`<js>`、`@js:`、`mainJs`、`webJs`（导入时标记「需脚本」，使用时提示）
- `%%` 交错合并、XPath 选择器
- 应用内登录、验证码、WebView Cookie 引导
- `exploreUrl`「发现」分类页、`ruleReview` 段评
- 音频/图片/文件/视频类书源（`bookSourceType != 0`）
- 主题、朗读引擎、净化规则、排版配置（zip）

## 真实站点冒烟（任务 9.1）

`LiveSourceSmokeTest` 默认跳过，本地有外网时执行：

```bash
LEKTVO_LIVE_SOURCE_JSON=/tmp/one-source.json LEKTVO_LIVE_KEYWORD=斗破 \
./gradlew -Dorg.gradle.java.home=/Applications/PhpStorm.app/Contents/jbr/Contents/Home \
  :app:testDebugUnitTest --tests "*LiveSourceSmokeTest" --rerun-tasks -i
```

`one-source.json` 放任意一条书源对象即可。测试会依次跑 搜索 → 详情 → 目录 → 正文，并打印每阶段结果。

**当前环境实测**：从源包里筛出 1014 条「三段齐全、不含脚本」的源，逐个探测域名，中文站点在本机网络下全部不可达（`000` / `403`），因此这一步未能在本机完成。它必须在能访问目标站点的机器上跑，属于待环境项。

## 搜索与加入书架（组 10）

入口：书架「更多 → 搜书」，或书源列表右上角搜索图标。

| 项 | 取值 | 说明 |
|---|---|---|
| 参与搜索的源 | 仅「已启用」的书源 | 未启用的源不会发起任何请求 |
| 单次最多使用源数 | 30（`SourceSearchService.MAX_SOURCES`） | 超出时结果页显示「只用了前 30/总数 个启用源」 |
| 并发 | 全部源同时在途，由 `RequestLimiter` 全局限 6 并发、单源 300ms 间隔 | 源多时不会一次性打爆网络 |
| 单源失败 | 记一条 `SearchFailure`，不影响其它源 | 失败原因按 `FailureMessages` 分类显示 |
| 空结果 | 区分「没有找到匹配的书」与「所有源都没返回」 | 后者通常意味着源失效或网络不可用 |
| 加入书架 | 抓目录 → 入库为网络书；按 (源, 书页地址) 去重 | 重复点不会产生第二本 |

搜索地址是相对路径时会基于源地址补全（`/search?q=` 这类写法在真实源里占多数）。

## 真机实测（2026-12-12，Huawei PPG-AN00 / Android 17）

### 导入（真机）

| 用例 | 结果 |
|---|---|
| `legado://import/bookSource?...4dc410d1.json`（128 条） | 成功：读取 128 / 新增 121 / 需脚本 24 / 跳过 7，与 JVM 层一致 |
| 全量包 `b778fe6b.json`（20MB / 3907 条） | 成功：读取 3907 / 新增 2432 / 更新 1282（包内重复）/ 需脚本 782 / 跳过 193，**与 JVM 结果逐项一致** |
| 冷启动 | `am start -W` TotalTime 681ms |

### 源列表性能（2432 条）

`dumpsys gfxinfo` 统计 12 次滑动的结果：

| 指标 | 值 |
|---|---|
| 渲染帧数 | 600 |
| Janky 帧 | 2（0.33%） |
| p50 / p90 / p95 / p99 | 5 / 7 / 8 / 10 ms |
| Missed Vsync | 0 |

### 搜索（真机，90 个启用源）

关键词 `1984`：30 个源被使用，**0 结果 / 26 个源失败 / 4 个源正常但无结果**。
失败原因分布（正是 `FailureMessages` 要区分的那几类）：

- 网络不可达、网络超时：多数
- `站点要求登录或验证（本应用暂不支持应用内登录）`：403 被正确归类
- `该源的规则语法本应用不支持（li!0）`：Legado 的下标写法，已转成中文提示

也就是说：**在这台机器的网络下，30 个源里约 13% 能正常响应**。这与预期一致——真实可用率必须按站点逐个测。

### 订阅源：一个真实限制

导入 `c5791307.json`（「阅读APP源 - AOAOSTAR」订阅源）后，列表返回 0 条。
核对站点 HTML：首页只有 `id="id_0..id_5"` 锚点，**没有任何 `<h3>`**——该站是脚本渲染的，
而源里写的 `id.content@h3` 只能匹配静态 HTML。这不是解析错误，而是「站点需要执行 JS」这一类限制。

因此订阅源列表的空状态改为明确提示「站点靠网页脚本渲染或规则失效，可用测试规则核对」，
不再只显示「这个源还没有文章」。

## 真机补充验证（2026-12-12 晚）

### 修掉的两个真机缺陷

| 缺陷 | 现象 | 修复 |
|---|---|---|
| **明文流量被禁** | 真实源里 38.8%（805/2073）是 `http://`，Android 默认禁止明文 → 这些源一律「网络不可达」 | 加 `res/xml/network_security_config.xml`，`cleartextTrafficPermitted=true`，仅本应用抓取流量 |
| 加载失败时章节标题不切 | 从目录跳第三章失败，页眉仍显示「第一章」 | 失败分支同时更新 `chapterIndex` / `chapterTitle` |

### 确定性验证（本地 HTTP 服务器 + `adb reverse`）

为摆脱「真实站点随时失效」的干扰，用本机起的 8899 端口服务模拟一个书源（`/tmp/source-server.py`，未入库），
通过 `adb reverse tcp:8899 tcp:8899` 让手机访问 `http://127.0.0.1:8899`。这样每个阶段都可控：

| 验证项 | 操作 | 结果 |
|---|---|---|
| 搜索 → 加入书架 | 关键词 `x`（本地源对任意关键词返回一本书） | 1 个结果；点「加入书架」直接进入阅读器首章 |
| 网络章抓取 | 打开小说第一章 | 正文正确渲染、站点广告行被清洗，页脚 `1/1 / 100%` |
| 断网重读（6.8） | `kill` 服务器后重新打开该书 | **第一章照常显示**（来自缓存），零请求 |
| 失败分类（6.7） | 让 `/c3` 返回 500，跳到第三章 | 「站点返回 500，可能暂时不可用」+ 重试；页眉正确显示「第三章」 |
| 网络不可达（6.7） | 关掉服务器再跳到第三章 | 「网络不可达，请检查网络后重试」+ 重试 |
| 重试（6.7） | 重启服务器后点「重试」 | 第三章正常加载，进度 66% |

### 仍未验证

- **4.5 文件选择器（已通过，但有 OEM 差异）**：选文件 → 导入成功（读取 2 / 新增 2），证明 SAF →
  `importFromUri` 链路正常。注意 Huawei DocumentsUI 的「下载内容」只列文件夹，`.json` 只出现在底部
  「最近」预览条且点击会变成「使用以下方式打开」；换扩展名放到「文档」分类即可选中。
  这是 OEM 文件选择器行为，与应用无关；应用侧已把 MIME 过滤器改为单一 `*/*` 以减少这类过滤。
- **9.1 真实站点全链路**：真实源响应率约 13%，尚未遇到「搜索有结果且能连读三章」的源。

### 第三个真机发现的覆盖缺口：Legado 下标语法（已修）

统计 2117 条源的核心规则：**43.8%（928 条）使用下标语法**——`a.0@href`、`.author.0@text`、
`ul@li!0`、`p!0:-1`、`li!0:4:2`。之前这些写法被当成 CSS 直接交给 Jsoup，
结果要么报「规则语法不支持」要么静默取空。

现在 `SelectorIndex` 实现：`N` 单个下标（负数从末尾）、`a:b` 区间（`b=-1` 为末尾）、
`a:b:step` 步长。下标解析放在 domain（纯 Kotlin，可单测），求值层只负责套用。
`SelectorIndexTest` 7 个用例 + `HtmlEvaluatorTest.legadoIndexSyntaxSelectsByPosition` 覆盖。

### 真实源全链路（9.1）实测结论

| 尝试 | 结果 |
|---|---|
| 30 源搜 `1984` | 0 结果 / 26 源失败 / 4 源正常无结果（≈13% 响应） |
| 30 源搜 `斗破苍穹`（启用 99 源，取前 30） | **7 条结果，全部来自「52书库②」**；点「加入书架」→ 「章节或页面不存在（可能已下架）」 |
| 同源搜索 `x` | 20 条结果（说明搜索规则正常） |
| 站点探测 | `po5.net` 首页/搜索 301 跳转、书页 404 —— **源本身过期**，不是抓取问题 |

结论：**全链路的「代码路径」已在本地固定源上验证通过**（搜索→加入→读章节→缓存→断网→失败重试），
但「真实站点跑通一本」尚未做到——手上这批 99 个启用源里，唯一能搜到结果的源书页已失效。
这一步需要一条**当前健康**的源，属于数据问题而非工程问题。

### 真机上另外发现并修掉的

- 加载失败时页眉不切章（已修）
- 明文 http 被系统拦截（已修，见上）
- 文件选择器 MIME 数组导致 `.json` 被过滤（改为单一 `*/*`）

### 30 条真实源健康探测（任务 9.1，结果：0/30）

工具：`app/src/androidTest/.../SourceHealthProbeTest.kt`——在**设备上**跑（中文关键词写在代码里，不依赖 adb 注入），
从源包取前 30 条「无脚本、三段规则齐全」的源，依次跑 搜索 → 目录 → 正文，打印表格：

```bash
./gradlew :app:installDebugAndroidTest
adb shell am instrument -w -e class com.lektvo.reader.SourceHealthProbeTest \
  -e keyword 斗破苍穹 -e limit 30 \
  com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s HEALTH
```

| # | 源 | 阶段 | 详情 | 耗时 |
|---|---|---|---|---|
| 1 | 番薯小说 | 搜索失败 | 网络不可达 | 203ms |
| 2 | 爱青果 | 搜索失败 | 网络不可达 | 126ms |
| 3 | 番薯免费小说 | 搜索失败 | 网络不可达 | 161ms |
| 4 | 追书小说 | 搜索失败 | 规则语法不支持（`$.books`） | 469ms |
| 5 | 爱下电子书 | 搜索失败 | 网络超时 | 10132ms |
| 6 | 看书神 | 搜索失败 | 章节或页面不存在 | 771ms |
| 7 | 听小说 | 搜索失败 | 规则语法不支持（`$.data[*]`） | 1273ms |
| 8 | 企鹅听书 | 搜索失败 | 规则语法不支持（`$.books`） | 408ms |
| 9 | 猫耳小说 | 搜索失败 | 规则语法不支持（`$.books`） | 415ms |
| 10 | 必看悦读 | 搜索失败 | 站点要求登录或验证 | 738ms |
| 11 | 番茄小说① | 搜索失败 | 站点要求登录或验证 | 1622ms |
| 12 | 番茄小说② | 搜索失败 | 网络不可达 | 972ms |
| 13 | 八一中文① | 搜索失败 | 网络超时 | 13335ms |
| 14–28 | 无错/燃文/顶点/思路客/全本/笔趣阁 等 | 搜索失败 | 网络不可达或超时 | 1–25s |
| 29 | 笔趣阁③ | 搜索无结果 | 0 条 | 4003ms |
| 30 | 笔趣阁④ | 搜索失败 | 网络超时 | 10558ms |

**阶段分布**：搜索失败 29，搜索无结果 1，目录/正文 0。**通过 0/30**。

**失败原因分布**：

| 原因 | 条数 | 说明 |
|---|---|---|
| 网络不可达 | 15 | 站点在手机网络下不可达（域名停用/CDN 拦截） |
| 网络超时 | 5 | 站点响应过慢（>8s） |
| 规则语法不支持 | 4 | **全是 JSON 列表规则**：`$.books`、`$.data[*]` |
| 站点要求登录/验证 | 3 | 403/401，已按 spec 给出「不支持应用内登录」 |
| 页面不存在 | 2 | 书页 404（源过期） |
| 无结果 | 1 | 站点正常但没搜到 |

结论：**通过率为 0 的主要原因不是解析器，而是源本身已大面积失效**（20/30 连不上）。
但其中 4 条（13%）暴露了一个真实缺口：**列表规则为 JSON 路径时未支持**。

### 下一个缺口：JSON 列表规则（约 13% 的源）

`ruleSearch.bookList: "$.books"` 这类源走的是 JSON 接口，`bookList` 本身是 JSONPath。
当前 `ListRule` 只有 CSS 选择器，所以这类源直接失败。
按语料统计，`bookList` 为 JSONPath 的源约 **205/1596 ≈ 12.8%**，`chapterList` 同理。
补法是：`ListRule` 增加 `jsonPath`，求值时把 JSON 数组的每个元素作为作用域交给取值规则（键名直接访问）。

## 实战：从 GitHub 源包里筛出「今天能用」的源

设备端工具 `app/src/androidTest/.../SourceVetTest.kt`——把源包整包灌进去，逐条跑
搜索 → 目录 → 前三章（每章 ≥800 字），把通过的源原样输出成可导入的 JSON。

```bash
# 1. 把源包塞进应用私有目录（-i / macOS 的 base64）
base64 -i tickmao-working.json | adb shell \
  "run-as com.lektvo.reader sh -c 'base64 -d > cache/vet-pack.json'"

# 2. 跑（40 条源约 1 分钟，300 条约 7 分钟）
adb shell am instrument -w -e class com.lektvo.reader.SourceVetTest \
  -e manual true -e pack vet-pack.json -e keyword 斗破苍穹 -e keyword2 凡人修仙传 \
  -e deepChapters 3 -e minChars 800 -e targetPass 60 -e budgetSec 900 \
  com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner

# 3. 取回结果（vet-passed.json 可直接导入）
adb exec-out run-as com.lektvo.reader cat files/vet-passed.json > verified.json
adb exec-out run-as com.lektvo.reader cat files/vet-report.json > report.json
```

### 2026-12-12 实测（tickmao/Novel `working.json`，360 条）

| 步骤 | 条数 |
|---|---|
| 候选（启用、无脚本、三段规则齐全） | 304 |
| 首章可读（3 个关键词轮试） | 54（17.8%） |
| 按站点去重 | 40 |
| **连读三章通过（≥800 字/章）** | **29** |
| 去掉内容重复的镜像站 | **23** |

失败分布（304 条）：搜索无结果 192、正文过短/为空 40（多为 500–700 字的防盗版节选）、
目录 0 章 12、规则语法不支持 3（JSON 列表规则）、网络不可达/超时 30。

结论：**维护良好的源包通过率约 18%，其中 2/3 能连读三章**。按站点去重后得到、
23 条互不重复的可用源，已导出为 `lektvo-verified-sources.json`。

### 配套维护工具

| 测试类 | 作用 | 需要 `-e manual true` |
|---|---|---|
| `SourceVetTest` | 整包筛源，输出 `files/vet-passed.json` | 是 |
| `SourceResetTest` | **清空全部书源/订阅源与订阅文章**，再导入一个包并可选启用 | 是 |
| `SourceHealthProbeTest` | 抽样 30 条，打印各阶段结果表 | 是 |

三者都带 `assumeTrue(manual)`，常规 `connectedDebugAndroidTest` 会自动跳过，不会误清数据。

```bash
# 清库 + 导入 + 启用（会先删掉所有源）
adb shell am instrument -w -e class com.lektvo.reader.SourceResetTest \
  -e manual true -e pack reset-pack.json -e enable true \
  com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner
```

清库前如需留退路，先备份数据库：
`adb exec-out run-as com.lektvo.reader cat databases/lektvo.db > backup.db`（WAL 未合并时还要取 `-wal`）。

### 复筛节奏建议

站点平均寿命以周计。建议每 1–2 周跑一次 `SourceVetTest`，通过的源重新导入即可；
源变差时先看「正文过短」占比，那是站点改版或加防盗版，不是解析器退化。
