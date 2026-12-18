# Lektvo

本地优先的 Android 小说阅读器（Kotlin · Jetpack Compose · Material 3）。

默认**纯本地离线**运行，专注大体积中文 TXT 的流式解析、纸感排版阅读与长篇阅读记忆（拾遗、前情回顾、阅历与藏书印）；导入第三方 [Legado](https://github.com/gedoor/legado) 书源或订阅源后，才按需联网抓取，并以 **Cache-First** 方式复用同一套分页与阅读体验；另提供连载养书计划与默认关闭、严守已读边界的可选 AI 书童。应用不内置任何书源，也不代理任何站点。

## 核心特性

### 本地 TXT 阅读
- **安全导入与去重**：通过系统文件选择器复制到应用私有目录，不修改原文件；按文件内容哈希去重。
- **自动编码识别**：覆盖 `UTF-8`、`UTF-8 BOM`、`UTF-16LE`、`UTF-16BE`、`GBK`、`GB18030`，低置信度时提示并支持手动切换编码重建目录。
- **流式分章索引**：流式扫描仅持久化章名与字节偏移，支持百 MB 级 TXT 按需读取正文，不将全书载入内存。

### 纸感界面与沉浸式阅读
- **纸本视觉与昼夜外观**：宣纸日景 / 松墨夜景双套应用外观，内置思源宋体（Source Han Serif）排版；阅读器主题独立切换；底部四入口一级导航（书架、搜书与订阅、拾遗、我的）。
- **可复现精准分页**：基于 `StaticLayout` 切页，支持首屏前缀快速出页与后台全章分页；字号、行距、段距、页边距、首行缩进、主题配色或窗口尺寸变化时自动重排并锚定当前字符位置。
- **多种翻页与无缝滚动**：支持覆盖、滑动与**跨章无缝连续滚动**三种模式，提供点击分区、音量键翻页与全高目录浮层。
- **书房书架管理**：宫格 / 列表视图切换、按阅读状态筛选与排序、本地搜索、真实封面缓存与水墨风格内置封面、元信息编辑；本地书与网络书统一管理。

### Legado 书源与订阅源
- **多入口导入**：支持接管 `legado://import/bookSource` 与 `legado://import/rssSource` 链接，以及粘贴 JSON、粘贴链接、选择本地文件导入；流式 JSON 解码可处理大体积源包，按 URL 自动去重。
- **纯 Kotlin 规则引擎**：支持 CSS 选择器（Jsoup）、正则管道（`##匹配##替换`）、URL 模板、`&&` / `||` 组合与最小 JSONPath（`$.a.b`）；**刻意不内置 JS 引擎**，含 `<js>` / `@js:` 的源会自动标记并按可剥离规则降级提示。
- **Cache-First 网络阅读**：搜索 → 详情 → 目录 → 正文四段抓取，支持**搜索结果免入架试读**及结果聚合去重；正文优先读本地缓存、未命中再联网落盘，支持整本批量缓存；阅读进度以章节 URL 为锚点，目录更新后自动重映射。
- **订阅源阅读**：支持分类与文章列表抓取，有正文规则时抽正文阅读，否则通过内置 WebView 打开；订阅阅读记录与小说阅读统计相互隔离。

### 长篇阅读记忆与拾遗
- **防剧透已读边界与会话统计**：按阅读轮次分段记录正式阅读的已读正文范围（排除跳章、预加载、试读与快速拖动），支持旧进度手动补录与撤回；统计有效阅读时长与个人阅读速度。
- **原文回溯、留意与眉批**：选中正文可在当前轮次已读范围内回溯初次、最近与全部出现记录；支持为人物、物品、伏笔添加「留意」（可关联别名、记录猜想与提醒间隔）及写「眉批」，后续读到时触发「重逢」提示并可标为「已经揭晓」；提供单书与跨书全局「拾遗册」。
- **离线前情回顾**：按离开天数呈现上次阅读片段、近期读过章节与未解线索，断网离线即可打开，支持临时回看原文或一键续读。

### 连载养书计划
- **多样养书目标**：为已入架网络书设置攒章数、目标日期、字数、预计阅读时长、卷末或完结目标，支持修改目标、提前阅读、解除与开启新一轮。
- **更新趋势与达标提醒**：按计划起点与目录变更计算真实积攒量，结合历史样本提供更新趋势与预计达标日期；支持手动刷新与定时检查，每轮达标提醒一次。

### 阅历、藏书印与完本书笺
- **多轮阅读与时间轴**：独立记录初读与每次重读的日期、进度与统计；在「阅历」时间轴按时间汇总初读、重逢、久别续读、读毕与重读事件。
- **藏书印与完本书笺**：提供读毕、重温、三阅、珍藏、追更等封面印记（可统一隐藏）；读毕生成「完本书笺」，支持编辑感想、汇总相伴天数与有效时长，并导出为纪念图片。

### 可选 AI 书童（默认关闭）
- **完全由用户控制**：默认关闭；支持设备端、局域网自建服务或 OpenAI 兼容接口，启用前明确披露处理位置、接收方与发送范围，随时可停用并清理本地生成记录。
- **严守已读边界与出处核验**：仅发送当前轮次已读且核验过的正文片段（不发送未读章节、半章未读后文、私人眉批、留意猜想与书笺），提供逐章增量摘要、人物/事件/线索梳理与书内问答；每条剧情陈述均关联可回看的已读原文，依据不足时明确提示「已读内容中暂未找到依据」。

## 技术栈与架构

- **UI**：Jetpack Compose · Material 3 · Navigation Compose
- **持久化**：Room（含 AutoMigration 与入库 schema）· DataStore Preferences
- **网络与解析**：OkHttp · Jsoup · `kotlinx-serialization-json`

```text
app/src/main/java/com/lektvo/reader/
├── domain/        纯 Kotlin 领域层（模型、编码、分章、分页、规则、记忆、养书、书笺、书童证据核验）
│   ├── assistant/
│   ├── chapter/
│   ├── encoding/
│   ├── import/
│   ├── keepsake/
│   ├── memory/
│   ├── model/
│   ├── nurture/
│   ├── reader/
│   └── source/
├── data/          数据与实现细节层（Room、文件读写、DataStore、HTTP 抓取、HTML 求值、缓存、养书提醒、书童客户端）
│   ├── assistant/
│   ├── db/
│   ├── importer/
│   ├── keepsake/
│   ├── nurture/
│   └── source/
└── ui/            Compose 界面层
    ├── bookshelf/
    ├── common/
    ├── import/
    ├── keepsake/
    ├── memory/
    ├── navigation/
    ├── reader/
    ├── recap/
    ├── rss/
    ├── settings/
    └── source/
```

**单向依赖纪律**：`ui -> domain`、`data -> domain`，`domain` 不依赖任何 UI 或持久化框架（由 `DomainBoundaryTest` 强制校验）：

- `domain` 禁止 import：`androidx.compose.*`、`androidx.room.*`、`androidx.datastore.*`、`androidx.navigation.*`、`androidx.activity.*`
- `domain` 允许使用：`android.text`（分页测量依赖 `StaticLayout`）以及 `java.*`、`kotlin.*`

## 开发环境

| 组件 | 版本 / 位置 | 说明 |
|---|---|---|
| JDK | 21（`/opt/homebrew/opt/openjdk@21`） | 由 `gradle.properties` 的 `org.gradle.java.home` 固定，不依赖 shell 的 `JAVA_HOME` |
| Android SDK | `/opt/homebrew/share/android-commandlinetools` | 由 `local.properties` 的 `sdk.dir` 指定（该文件不入库） |
| Gradle | 8.14.3（wrapper） | 无需全局安装 |
| AGP / Kotlin | 8.7.3 / 2.1.0 | |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 | 升级 `targetSdk` 时需同步安装对应 Android 平台 |

首次准备（macOS / Homebrew）：

```bash
brew install openjdk@21 android-commandlinetools
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
printf 'sdk.dir=%s\n' "$(brew --prefix)/share/android-commandlinetools" > local.properties
```

## 常用命令

```bash
./gradlew assembleDebug          # 构建 Debug APK（app/build/outputs/apk/debug/app-debug.apk）
./gradlew testDebugUnitTest      # 运行 JVM 单元测试（domain 规则、分页、导入、迁移、引擎等）
./gradlew installDebug           # 安装到已连接的设备或模拟器
./gradlew lint                   # Android Lint 检查
```

### 安装到手机用 lean 包

`lean` = release 的 R8 优化 + debug 签名，与 debug 包同 `applicationId`、同签名，可直接覆盖安装并保留数据。

```bash
./gradlew assembleLean           # 产物：app/build/outputs/apk/lean/app-lean.apk
adb install -r app/build/outputs/apk/lean/app-lean.apk
```

debug 包没做任何裁剪：仅 `material-icons-extended` 就带进约 45 MB dex，设备上会以几十 MB 的 app vdex 计入进程内存（实测书架 120 MB vs lean 包 69 MB）。所以日常装机走 lean，需要断点/`run-as` 提数据或 Compose 预览时再临时装 debug。

## 规范与文档

本项目采用 OpenSpec 驱动开发，核心能力的行为契约与实测记录均随库维护：

- **能力规范（Specs）**：[`openspec/specs/`](openspec/specs/)
  - 界面与导航：`app-navigation`
  - 本地阅读：`txt-import` · `reader-pagination` · `reading-progress` · `bookshelf`
  - 书源与订阅：`legado-import` · `book-source` · `rss-source`
  - 阅读记忆与成长：`reading-history` · `book-memory` · `reading-recap` · `serial-plans` · `reading-keepsakes` · `reading-assistant`
- **技术与实测文档**：[`docs/`](docs/)
  - 书源规则支持范围与实测：[`docs/legado-sources.md`](docs/legado-sources.md)
  - 编码识别说明：[`docs/encoding-notes.md`](docs/encoding-notes.md)
  - 分章规则说明：[`docs/chapter-rules.md`](docs/chapter-rules.md)
  - 书架性能实测：[`docs/bookshelf-perf.md`](docs/bookshelf-perf.md)
  - 验收与真机清单：[`docs/acceptance.md`](docs/acceptance.md) · [`docs/legado-acceptance.md`](docs/legado-acceptance.md)
