<div align="center">

<h1>Lektvo</h1>

<p><strong>本地优先的 Android 长篇小说阅读器 · 杂志书架，黑白阅读</strong></p>

<p>
  <a href="https://lektvo.pages.dev/">
    <img src="https://img.shields.io/badge/Website-lektvo.pages.dev-FF593D?style=flat-square" alt="Website" />
  </a>
  <a href="https://github.com/pandasir/lektvo/releases/latest">
    <img src="https://img.shields.io/github/v/release/pandasir/lektvo?style=flat-square&label=Release&color=121214" alt="Latest Release" />
  </a>
  <a href="https://github.com/pandasir/lektvo/actions/workflows/release.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/pandasir/lektvo/release.yml?style=flat-square&label=Release%20CI" alt="Release CI" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MITNC--1.0-FF593D?style=flat-square" alt="License MITNC-1.0" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.1" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
</p>

<p>
  <a href="https://lektvo.pages.dev/">官网</a> ·
  <a href="#edition--mono-新版设计">新版设计</a> ·
  <a href="#功能特性">功能特性</a> ·
  <a href="#快速安装">快速安装</a> ·
  <a href="#隐私与联网说明">隐私与联网</a> ·
  <a href="#从源码构建">从源码构建</a> ·
  <a href="#技术栈与目录结构">技术与架构</a> ·
  <a href="#常见问题">常见问题</a>
</p>

</div>

默认**纯本地离线**运行，专注百 MB 级中文 TXT 的舒适排版、顺手翻页与长篇阅读记忆（拾遗、前情回顾、临时回看、阅历与完本书笺）。导入第三方 [Legado](https://github.com/gedoor/legado) 书源或订阅源后，可按需联网搜书、缓存与追更；同时提供连载养书计划，以及默认关闭的可选 AI 书童。

> [!IMPORTANT]
> 本应用不内置任何书源或订阅源，不代理任何站点请求，也不收集或上传阅读数据。所有网络能力仅在你主动导入源或开启对应功能后才会触发。

## Edition + Mono 新版设计

![Lektvo Edition + Mono：彩色书架、沉浸正文与夜间回溯](docs/design/edition-mono/Lektvo-Edition-Mono.png)

围绕「隔一周再打开长篇时先认出正在读的书，想不起人物翻两句旧文，再一步回到刚才那一行」，我们完成了全新的 **Edition + Mono** 视觉与交互改版定稿：

- **彩色杂志书架 + 原位前情短摘**：通栏书色大字与三列书库，无封面 TXT 本地生成字形与几何图形装帧；封面与「上次读到」短摘原位切换，续读按钮固定不动；夜间将高亮色收至局部。
- **黑白沉浸正文 + 不断线回溯路径**：移除章首装饰印章，正文回归纯净黑白；反色选词后底部四成高度先呈现最近与最早已读出处，点击进入只读「临时回看」（暂停计时与已读记录），底部「回到第 N 章」一步返回发起字符。
- **统一搜书与订阅 + 月度阅历与装帧书笺**：底栏收束为「书架 / 搜书 / 拾遗 / 我的」，搜书与订阅共享页头并各自恢复浏览状态；完本书笺延续该书装帧样式，预览与 1080px PNG 导出一致。

> [!NOTE]
> **当前进度**：新版 **Edition + Mono** 自适应应用图标（含 Android 13+ 单色主题层）与官网视觉已完成更新；全套 28 屏交互设计与规格已沉淀至 [`openspec/changes/redesign-edition-mono-ui/`](openspec/changes/redesign-edition-mono-ui/)，正在按模块推进 Android Compose 端实现。克隆仓库后用浏览器直接打开 [`docs/design/edition-mono/index.html`](docs/design/edition-mono/index.html) 即可离线体验全部 28 屏交互稿（原图打包见 [`Lektvo-Edition-Mono-28.zip`](docs/design/edition-mono/Lektvo-Edition-Mono-28.zip)）。

## 功能概览

| 模块 | 说明 |
| --- | --- |
| **本地 TXT** | 安全复制到内部存储并自动去重；自动识别 UTF-8 / GBK / GB18030 / UTF-16；流式按需加载大文件并快速分章 |
| **排版与翻页** | 内置思源宋体，6 套阅读主题、3 档排版预设、4 种翻页模式（含抽页式跟手覆盖与跨章无缝滚动）、可选沉浸全屏与跳章一步撤回 |
| **书源与订阅** | 兼容不含 JS 脚本的 Legado 书源与订阅源，支持 `legado://` 一键导入、免加书架试读、整本缓存与目录续接 |
| **阅读记忆** | 防剧透已读范围记录、选中词回溯出场、临时原文回看、「留意 / 眉批 / 重逢」线索追踪、拾遗册与离线前情回顾 |
| **连载养书** | 自定义攒章、字数、预计时长、目标日期、卷末或完结目标，统计真实更新趋势并后台定时提醒 |
| **阅历与书笺** | 多轮重读独立记录与时间轴、书籍状态印记、完本书笺导出清晰 PNG 纪念图 |
| **AI 书童** | 默认关闭；支持设备端、局域网与 OpenAI 兼容接口，可拉取远端模型列表，严守已读边界且附原文出处 |

## 功能特性

### 本地 TXT 阅读
- 通过系统文件选择器导入，复制到应用内部存储，不改动原文件并自动去重。
- 自动检测 UTF-8、UTF-8 (BOM)、UTF-16 LE/BE、GBK 与 GB18030；低置信度或遇到乱码时可手动切换编码并重新分章。
- 针对长篇大文件按需读取正文与扫描目录，支持内置分章规则与自定义正则重扫。

### 阅读排版与交互手感
- 内置思源宋体（可选宋体 / 黑体），阅读器独立提供 6 套配色主题（纯白、羊皮纸、护眼、暖灰、夜灰 / 松墨、纯黑）及紧凑 / 舒适 / 宽松排版预设；字号、行距、段距、页边距与首行缩进调整后自动保持当前源字符位置。
- **4 种翻页模式与实时跟手手感**：支持经典抽页式**覆盖**（顶层实心底色零重影、柔边横向渐变阴影）、**滑动**、**跨章无缝连续滚动**与**无动画**；覆盖与滑动均支持横向拖拽实时跟手预览、快速连点不吞点击、章边界预排缓存与轻阻尼反馈，同时支持点击分区与音量键翻页。
- **可选沉浸全屏模式**（默认关闭）：阅读态隐藏系统状态栏与导航栏，呼出控制栏时再平滑显示；基于刘海安全留白固定正文视口高度，显隐系统栏时正文不重排、不跳行。
- **显式跳章一步撤回 & 紧凑面板**：目录选章、拖动进度滑块（上方「第 X/Y 章」实时联动）或点按上/下一章后，自动记录原位置并就近提供一步「回到原位置」撤回，与临时回看互不冲突；页眉统一显示当前章节名；排版设置面板自适应瘦身保留半屏以上正文预览；亮度「跟随系统」防骤暗并同步弹窗 Window 实时生效。
- 书架统一管理本地书与网络书，支持宫格 / 列表视图切换、按状态筛选排序、本地搜索、真实封面缓存、默认封面及书籍信息编辑。

### Legado 书源与订阅源
- 支持 `legado://` 链接一键导入、粘贴 JSON、粘贴订阅 URL 或选择本地文件导入，按地址自动去重（不含 JavaScript 脚本规则的书源可直接使用）。
- 搜索结果支持**免加书架直接试读**；阅读过的章节自动本地缓存，支持整本批量缓存，目录更新后自动续接阅读进度。
- 订阅源支持分类浏览与文章阅读，记录与小说阅读进度互不干扰。

### 长篇阅读记忆与拾遗
- 自动记录真正读过的正文范围与有效阅读时长，过滤跳章与快速翻动，保证回溯、回顾与书童功能不剧透。
- 阅读时选中人名、物品或关键词，即可在已读范围内回溯历史出场并支持临时原文回看；可添加「留意」（关联别名、写下猜想、设置提醒间隔）或「眉批」。再次读到相关内容时触发「重逢」提示，线索揭晓后可归档至单书或全局「拾遗册」。
- 间隔较久重拾长篇时，断网也能通过离线前情回顾查看上次阅读片段、近期章节与未解线索，支持临时回看原文或一键续读。

### 连载养书计划
- 可为追更的网络书设定攒章数、目标日期、字数、预计阅读时长、卷末或完结目标，随时调整、提前开看或开启新一轮。
- 记录真实新增章节并估算更新趋势，支持手动刷新与后台定时检查，达标后发送系统通知提醒。

### 阅历与完本书笺
- 初读与每次重读分别记录日期、时长与进度，可在「阅历」时间轴中回顾每本书的阅读历程。
- 支持自动与手动阅读状态标记（读毕 / 重温 / 三阅 / 珍藏 / 追更，可隐藏）。
- 读完后可生成「完本书笺」，记录（或导出时选择隐藏）读后感并保存高清 PNG 纪念图。

### 可选 AI 书童（默认关闭）
- 支持接入设备端、局域网自建服务或 OpenAI 兼容接口；设置页支持拉取并筛选远端模型列表。
- 启用前明确披露服务地址、发送范围与排除项；仅发送当前已读正文与本次提问，绝不发送未读章节、半章后文、私人眉批、留意猜想或完本书笺。
- 生成的逐章摘要、人物线索梳理与书内问答附带原文出处标签，支持预览引用片段并一键跳转回看；可随时停用并清理本地生成记录。

## 快速安装

**系统要求**：Android 8.0（API 26）及以上。

### 方式一：下载已签名 APK（推荐）

前往 [GitHub Releases](https://github.com/pandasir/lektvo/releases/latest) 下载最新的 `lektvo-vX.Y.Z.apk` 并直接安装。

如需校验安装包完整性，可一并下载对应的 `.sha256` 文件后在终端执行：

```bash
sha256sum -c lektvo-vX.Y.Z.apk.sha256
# macOS 也可使用：shasum -a 256 -c lektvo-vX.Y.Z.apk.sha256
```

### 方式二：从源码构建（体验最新 `main` 分支）

详见下方 [从源码构建](#从源码构建) 章节。

## 隐私与联网说明

应用在 `AndroidManifest.xml` 中设置了 `android:allowBackup="false"`，避免阅读数据与本地记录被自动备份到第三方云端。权限与网络行为如下：

| 场景 | 是否联网 | 说明 |
| --- | --- | --- |
| 本地 TXT 阅读、排版、翻页、记忆、回顾、阅历与书笺 | 否 | 全程在设备本地处理与存储 |
| 导入书源 / 订阅源、搜书、缓存与浏览订阅文章 | 是（仅主动触发） | 直接请求你导入的目标站点；不经过任何中转服务器 |
| 连载养书定时检查 | 是（仅开启后） | 仅检查你设置了养书计划的网络书目录 |
| AI 书童（设备端） | 否 | 仅在本机端侧处理 |
| AI 书童（局域网 / OpenAI 兼容接口） | 是（仅显式启用并确认后） | 仅向你填写的地址发送已读正文片段与本次提问，不含未读内容与私人批注 |

应用声明的权限仅包括 `INTERNET`、`ACCESS_NETWORK_STATE`（用于按需抓取与连接状态判断）以及 `POST_NOTIFICATIONS`（用于养书达标提醒）。

## 从源码构建

### 环境要求
- **JDK 21**（编译目标为 Java 17 字节码）
- **Android SDK**（Compile / Target SDK 35，Build-Tools 对应版本）

### 构建步骤

1. 克隆仓库并在根目录创建 `local.properties`，填写本机 Android SDK 路径（以 macOS Homebrew 为例）：

   ```bash
   git clone https://github.com/pandasir/lektvo.git
   cd lektvo
   printf "sdk.dir=/opt/homebrew/share/android-commandlinetools\n" > local.properties
   ```

   > 若本机 JDK 21 不在 `gradle.properties` 默认的 `/opt/homebrew/opt/openjdk@21/...` 路径下，可在命令中附加 `-Dorg.gradle.java.home=/path/to/jdk-21`。

2. 构建精简安装包 `lean`（推荐日常使用：启用 R8 代码与资源压缩，并使用 debug 签名，与调试包共用 `applicationId`，可直接覆盖安装保留数据）：

   ```bash
   ./gradlew assembleLean
   ```

   产物路径：`app/build/outputs/apk/lean/app-lean.apk`

3. 通过 ADB 安装到手机（或将 APK 传输到手机后手动安装）：

   ```bash
   adb install -r app/build/outputs/apk/lean/app-lean.apk
   ```

### 常用 Gradle 命令

```bash
# 运行本地单元测试（JUnit + Robolectric + MockWebServer）
./gradlew testDebugUnitTest

# 构建正式签名 Release APK（需通过 gradle 属性或环境变量提供签名信息）
./gradlew assembleRelease
```

推送形如 `v*` 的标签（如 `v0.2.0`）时，GitHub Actions 会自动执行 [`.github/workflows/release.yml`](.github/workflows/release.yml) 构建签名 APK、校验签名、生成 SHA-256 与变更日志并发布 Release。

## 技术栈与目录结构

| 类别 | 技术选型 |
| --- | --- |
| 语言与 UI | Kotlin 2.1.0、Jetpack Compose（BOM 2024.12.01）、Material 3、Navigation Compose |
| 持久化 | Room 2.7.1（Schema v9，AutoMigration 1→9）、DataStore Preferences 1.1.1 |
| 网络与解析 | OkHttp 4.12.0、Jsoup 1.18.3、kotlinx.serialization JSON 1.7.3 |
| 构建与测试 | AGP 8.7.3、KSP 2.1.0-1.0.29、JUnit 4、Robolectric、MockWebServer |

仓库主要目录组织如下：

```text
lektvo/
├── app/src/main/java/com/lektvo/reader/
│   ├── domain/      # 纯业务模型与核心算法（编码检测、分章、排版、记忆、养书、书笺、书源与 AI 规则）
│   ├── data/        # Room 数据库、DataStore、TXT 导入、书源抓取缓存、养书任务、书笺导出、AI 客户端
│   └── ui/          # Compose 界面与 ViewModel（bookshelf、reader、memory、recap、rss、keepsake、source、settings）
├── docs/
│   ├── design/edition-mono/  # Edition + Mono 28 屏交互设计稿与高清原图
│   └── *.md                  # 编码、分章、书源、书架性能等真机与基准实测记录
├── openspec/        # 功能规格与改版提案（含 Edition + Mono 改版设计）
└── website/         # 官网源码（部署于 Cloudflare Pages：https://lektvo.pages.dev/）
```

延伸技术记录（实测数据与边界说明）：
- [编码识别实测记录](docs/encoding-notes.md)
- [分章规则与扫描实测](docs/chapter-rules.md)
- [书源与订阅源实测记录](docs/legado-sources.md)
- [书架性能记录](docs/bookshelf-perf.md)

## 常见问题

<details>
<summary><strong>Edition + Mono 新版设计与近期阅读打磨目前是什么状态？</strong></summary>
<p>抽页式跟手翻页、可选沉浸全屏、跳章一步撤回、紧凑排版面板与亮度同步等阅读交互打磨，以及新版 Edition + Mono 自适应应用图标，均已合入 <code>main</code> 分支（可从源码构建 <code>lean</code> 包体验，并将在下一次正式 Release 发布）。<strong>Edition + Mono</strong> 28 屏新界面已完成 OpenSpec 规格与设计稿定稿，正在按模块推进 Android 端实现，升级时将完整保留既有书库、阅读进度、自选封面与偏好设置。</p>
</details>

<details>
<summary><strong>为什么应用允许明文 HTTP 请求？</strong></summary>
<p>用户自行导入的第三方书源中仍有相当一部分使用 <code>http://</code> 协议。<code>network_security_config.xml</code> 放开明文流量仅用于避免这些源无法访问；应用本身不内置任何域名，也不主动发起请求。</p>
</details>

<details>
<summary><strong>支持所有 Legado 书源吗？</strong></summary>
<p>当前支持不含 JavaScript 脚本规则的 Legado 书源与订阅源，覆盖 CSS 选择器、浅层 JSON 路径（<code>$.a.b[0].c</code>）与正则替换等常见规则。包含 JS 脚本的书源在导入时会被识别并标记。</p>
</details>

<details>
<summary><strong>AI 书童会不会剧透或上传我的批注？</strong></summary>
<p>不会。AI 书童默认关闭，必须显式启用并确认披露说明后才会请求；构造上下文时严格限制在当前阅读轮次的已读正文范围内，不会发送未读章节、半章未读后文、私人眉批、留意猜想或完本书笺。</p>
</details>

<details>
<summary><strong><code>lean</code> 包和 <code>release</code> 包有什么区别？</strong></summary>
<p>两者都启用了相同的 R8 混淆与资源压缩配置，体积极接近且性能一致；区别在于 <code>lean</code> 使用 debug 签名以便本地构建和覆盖调试包保留数据，<code>release</code> 使用正式发布密钥签名（GitHub Releases 提供的即是签名后的 Release 包）。</p>
</details>

## 致谢与说明

- 书源与订阅源格式兼容生态参考自开源项目 [Legado（阅读）](https://github.com/gedoor/legado)。
- 内置字体为 Adobe [Source Han Serif（思源宋体）](https://github.com/adobe-fonts/source-han-serif)，遵循 SIL Open Font License 1.1（完整许可文本见 [`app/src/main/res/raw/source_han_serif_license.txt`](app/src/main/res/raw/source_han_serif_license.txt)）。
- 本项目采用 [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)（`LicenseRef-MITNC-1.0`，源码可见协议；除排除方外允许自由使用、修改、分发与商用，完整条款见根目录 [`LICENSE`](LICENSE)）。
