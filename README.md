<div align="center">

<a href="https://lektvo.pages.dev/">
  <img src="docs/assets/logo.svg" alt="Lektvo Logo" width="84" height="84" />
</a>

<h1>Lektvo</h1>

<p><strong>本地优先的 Android 长篇小说阅读器 · 杂志书架，黑白阅读</strong></p>

<p>
  专注百 MB 级中文 TXT 流畅排版、顺手翻页与防剧透阅读记忆；默认纯离线运行，按需兼容 Legado 书源与订阅源，并提供默认关闭的可选 AI 书童。
</p>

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
  <a href="#界面与新设计预览">界面预览</a> ·
  <a href="#核心特性">核心特性</a> ·
  <a href="#性能实测">性能实测</a> ·
  <a href="#快速安装">快速安装</a> ·
  <a href="#隐私与联网边界">隐私边界</a> ·
  <a href="#从源码构建与开发">开发构建</a> ·
  <a href="#路线图">路线图</a> ·
  <a href="#常见问题">FAQ</a>
</p>

<br />

<img src="docs/design/edition-mono/Lektvo-Edition-Mono.png" alt="Lektvo Edition + Mono：彩色书架、黑白沉浸正文与夜间人物回溯" width="92%" />

</div>

---

## 为什么做 Lektvo？

读完一本几百万字的长篇小说，真正让人中断的往往不是没有书源，而是三个很具体的小问题：

- **隔一周再打开，忘了人物和伏笔** → Lektvo 自动记录**真正读过的正文区间**，提供零剧透的选词回溯、临时原文回看、「留意 / 眉批 / 重逢」线索追踪，以及断网可用的离线前情回顾。
- **百 MB 中文 TXT 乱码、卡顿、翻页别扭** → 流式扫描分章与高命中编码识别，配合无重影抽页式跟手覆盖翻页、跨章无缝连续滚动、可选沉浸全屏与显式跳章一步撤回。
- **只想安静看书，不想被迫联网或上传记录** → 默认**纯本地离线**运行，不内置任何书源或订阅源，不收集阅读数据，且禁用系统自动云备份（`allowBackup="false"`）。

> [!IMPORTANT]
> 本项目不内置任何书源或订阅源，不提供或代理任何第三方站点内容。所有联网能力仅在你主动导入书源 / 订阅源，或显式开启对应功能后才会触发。

---

## 界面与新设计预览

围绕「先认出正在读的书 → 翻两句旧文 → 一步回到刚才那一行」，我们完成了 **Edition + Mono（杂志书架与黑白阅读）** 28 屏视觉与交互改版定稿：书色只留在书架装帧、详情顶栏与书笺，正文回归纯黑白沉浸阅读。

| 彩色杂志书架 | 原位前情短摘 | 黑白沉浸正文 | 夜间人物回溯 |
| :---: | :---: | :---: | :---: |
| <img src="docs/design/edition-mono/thumb/cover.png" alt="彩色书架" width="190" /> | <img src="docs/design/edition-mono/thumb/recap.png" alt="原位前情短摘" width="190" /> | <img src="docs/design/edition-mono/thumb/reading.png" alt="黑白沉浸正文" width="190" /> | <img src="docs/design/edition-mono/thumb/recallDark.png" alt="夜间人物回溯" width="190" /> |
| 通栏书色 + 本地生成装帧 | 封面原位翻出上次停读句 | 去装饰章首，只留正文 | 不遮原句，仅查已读原文 |

<details>
<summary><strong>展开查看更多新版界面（阅读工具 / 排版面板 / 月度阅历 / 装帧完本书笺）</strong></summary>

<br />

| 阅读工具 | 紧凑排版面板 | 月度阅历 | 装帧完本书笺 |
| :---: | :---: | :---: | :---: |
| <img src="docs/design/edition-mono/thumb/controls.png" alt="阅读工具" width="190" /> | <img src="docs/design/edition-mono/thumb/type.png" alt="紧凑排版面板" width="190" /> | <img src="docs/design/edition-mono/thumb/profile.png" alt="月度阅历" width="190" /> | <img src="docs/design/edition-mono/thumb/keepsake.png" alt="装帧完本书笺" width="190" /> |
| 实时章号联动与快捷入口 | 保留半屏以上正文实时预览 | 按自然月统计时长与天数 | 延续书封装帧，导出 1080px PNG |

</details>

> [!NOTE]
> **当前落地进度**：**Edition + Mono** 全套 28 屏 Android Compose 界面、自适应应用图标与官网均已落地合入 `main` 分支，对应规格变更已归档至 [`openspec/changes/archive/2027-01-02-redesign-edition-mono-ui/`](openspec/changes/archive/2027-01-02-redesign-edition-mono-ui/)。克隆仓库后用浏览器直接打开 [`docs/design/edition-mono/index.html`](docs/design/edition-mono/index.html) 即可离线交互浏览全部 28 屏设计稿（高清原图包见 [`Lektvo-Edition-Mono-28.zip`](docs/design/edition-mono/Lektvo-Edition-Mono-28.zip)）。

---

## 核心特性

### 1. 百 MB 级本地 TXT 与精准分章
- **安全导入与去重**：经系统文件选择器复制到内部存储，不修改原文件并自动按内容去重。
- **高命中编码识别**：自动识别 `UTF-8`、`UTF-8 (BOM)`、`UTF-16 LE/BE`、`GBK`、`GB18030`；遇到低置信度或乱码可手动切换编码并重新分章。
- **流式加载大文件**：按需读取正文与流式扫描目录，支持内置中文章节规则与自定义正则重扫。

### 2. 舒适排版与顺手翻页交互
- **独立阅读主题与预设**：内置思源宋体（可选宋体 / 黑体），提供 6 套独立阅读配色（纯白、羊皮纸、护眼、暖灰、夜灰 / 松墨、纯黑）及紧凑 / 舒适 / 宽松三档预设；调字号、行距、段距、边距与首行缩进后自动锚定源字符位置。
- **4 种翻页模式与跟手手感**：
  - **抽页式覆盖翻页**：顶层先绘实心底色彻底消除双页文字重影，柔边横向渐变阴影，支持横向拖拽实时跟手与连点不吞点击。
  - **滑动**、**跨章无缝连续滚动**与**无动画**翻页，支持章边界预排缓存与轻阻尼反馈，以及点击分区和音量键翻页。
- **可选沉浸全屏**（默认关闭）：阅读态隐藏系统状态栏与导航栏，基于刘海安全留白固定正文视口高度，呼出控制栏与显隐系统栏时正文不重排、不跳行。
- **显式跳章一步撤回 & 紧凑面板**：目录选章、拖拽进度滑块（上方实时联动「第 X/Y 章」）或切换上下章后提供一步「回到原位置」撤回；页眉统一显示章节名；紧凑设置面板保留半屏以上正文预览；亮度「跟随系统」读取真实系统亮度防骤暗并同步弹窗 Window。

### 3. 防剧透长篇阅读记忆与拾遗
- **真实已读边界**：过滤跳章与快速翻动，仅记录有效阅读时长与真正读过的正文区间，从底层杜绝剧透。
- **选词回溯 & 临时回看**：阅读中选中人名、物品或关键词，即刻在已读范围内回溯历史出场，支持只读「临时原文回看」并一键返回原句，不污染正式进度。
- **留意 · 眉批 · 重逢 · 拾遗册**：为线索添加「留意」（别名、猜想、提醒间隔）或「眉批」，隔章再遇触发「重逢」提示，揭晓后可归档至单书或全局拾遗册。
- **纯离线前情回顾**：间隔多日重拾长篇时，断网也能查看上次停读片段、近期章节与未解线索。

### 4. 连载养书与 Legado 生态兼容
- **连载养书计划**：支持攒章数、目标日期、字数、预计阅读时长、本卷结束、全书完结 6 类目标，统计真实新增章节并估算达标趋势，支持后台定时检查与通知提醒。
- **Legado 书源与订阅源**：兼容不含 JS 脚本的 Legado 书源与订阅源（CSS 选择器、浅层 JSONPath、正则替换），支持 `legado://` 一键导入、粘贴 JSON / 订阅 URL / 本地文件导入、免加书架直接试读、已读自动缓存、整本批量缓存与独立订阅文章阅读。

### 5. 阅历、完本书笺与可选 AI 书童
- **多轮阅历与完本书笺**：初读与多轮重读独立记录时间轴与状态标记（读毕 / 重温 / 三阅 / 珍藏 / 追更，可隐藏）；读毕生成完本书笺（支持隐藏读后感）并导出高清 PNG 纪念图。
- **可选 AI 书童（默认关闭）**：支持设备端、局域网自建服务与 OpenAI 兼容接口，可拉取并筛选远端模型列表；回答附原文出处标签，支持引用预览与跳转回看；可随时停用并清空本地生成记录。

---

## 性能实测

以下数据全部来自仓库 [`docs/`](docs/) 下的实测与基准记录，可对照文档或运行对应单测复现：

| 测试项 | 实测结果 | 详细记录 |
| --- | --- | --- |
| 公版长篇编码识别 | **10 / 10** 全部 `HIGH`（UTF-8 / UTF-16LE / GBK / GB18030） | [`docs/encoding-notes.md`](docs/encoding-notes.md) |
| 20 MB（13,276 章）流式扫章堆残留 | **1.4 MB**（文件体积翻 4 倍，retained 增幅 < 1.5 MB） | [`docs/chapter-rules.md`](docs/chapter-rules.md) |
| 200 本混合书架真机实测（Android 16 · Lean） | 冷启动 **142 ms** · 首次 emit **13.6 ms** · P99 **10 ms** · Janky **0.36%** · 总 PSS **99.7 MiB** | [`docs/bookshelf-perf.md`](docs/bookshelf-perf.md) |
| 单本 TXT 导入平均耗时 | **8 ms**（复制 + 编码 + 分章 + 入库，200 本共 1,781 ms） | [`docs/bookshelf-perf.md`](docs/bookshelf-perf.md) |
| 书源与订阅规则兼容性实测 | 覆盖主流无 JS Legado 源并发限流与解析边界 | [`docs/legado-sources.md`](docs/legado-sources.md) |

---

## 快速安装

**系统要求**：Android 8.0（API 26）及以上。

### 方式一：下载已签名 APK（推荐）

前往 [GitHub Releases](https://github.com/pandasir/lektvo/releases/latest) 下载最新的 `lektvo-vX.Y.Z.apk` 并直接安装。如需校验安装包完整性，可同时下载对应的 `.sha256` 文件：

```bash
sha256sum -c lektvo-vX.Y.Z.apk.sha256
# macOS 也可使用：
shasum -a 256 -c lektvo-vX.Y.Z.apk.sha256
```

### 方式二：从源码构建最新 `main` 分支

想要抢先体验最新的阅读交互打磨与新版图标，可直接从源码构建 `lean` 包，见下方 [从源码构建与开发](#从源码构建与开发)。

---

## 隐私与联网边界

- 在 `AndroidManifest.xml` 中设置 `android:allowBackup="false"`，防止阅读记录被自动云备份。
- 仅声明 3 项必要权限：`INTERNET`、`ACCESS_NETWORK_STATE`（按需抓取源与连接检测）、`POST_NOTIFICATIONS`（养书达标提醒）。

| 功能场景 | 是否联网 | 行为说明 |
| --- | :---: | --- |
| 本地 TXT 阅读、排版、翻页、记忆、回顾、阅历与书笺 | 否 | 全程在设备本地处理与存储 |
| 导入书源 / 订阅源、搜书、缓存与浏览订阅文章 | 是（仅主动触发） | 设备直连目标站点，无任何中转服务器 |
| 连载养书后台检查 | 是（仅开启后） | 仅检查已配置养书计划的网络书目录 |
| AI 书童（设备端） | 否 | 仅在本机端侧运行 |
| AI 书童（局域网 / OpenAI 兼容接口） | 是（显式启用后） | **仅发送**当前轮次已读正文片段与本次提问；**绝不发送**未读章节、半章后文、私人眉批、留意猜想或完本书笺 |

---

## 从源码构建与开发

### 环境要求
- **JDK 21**（编译目标 Java 17 字节码）
- **Android SDK**（Compile / Target SDK 35）

### 本地构建与安装

```bash
git clone https://github.com/pandasir/lektvo.git
cd lektvo

# 配置本机 Android SDK 路径（以 macOS Homebrew 为例）
printf "sdk.dir=/opt/homebrew/share/android-commandlinetools\n" > local.properties

# 构建 lean 包（与正式包相同的 R8 优化与资源压缩，debug 签名，可直接覆盖调试包保留数据）
./gradlew assembleLean

# 安装到已连接的 Android 设备
adb install -r app/build/outputs/apk/lean/app-lean.apk
```

> 若本机 JDK 21 不在 `gradle.properties` 默认的 `/opt/homebrew/opt/openjdk@21/...` 路径下，可在 `./gradlew` 后附加 `-Dorg.gradle.java.home=/path/to/jdk-21`。

### 常用命令

```bash
# 运行本地单元测试（JUnit 4 + Robolectric + MockWebServer）
./gradlew testDebugUnitTest

# 构建正式签名 Release APK（通过 gradle 属性或环境变量传入签名信息）
./gradlew assembleRelease
```

推送形如 `v*` 的标签（例如 `v0.2.0`）时，GitHub Actions 会自动执行 [`.github/workflows/release.yml`](.github/workflows/release.yml) 完成签名构建、`apksigner` 校验、SHA-256 与变更日志发布。

### 技术栈与目录结构

| 类别 | 技术选型 |
| --- | --- |
| 语言与 UI | Kotlin 2.1.0 · Jetpack Compose (BOM 2024.12.01) · Material 3 · Navigation Compose |
| 本地持久化 | Room 2.7.1（Schema v9，AutoMigration 1→9）· DataStore Preferences 1.1.1 |
| 网络与解析 | OkHttp 4.12.0 · Jsoup 1.18.3 · kotlinx.serialization JSON 1.7.3 |
| 构建与测试 | AGP 8.7.3 · KSP 2.1.0-1.0.29 · JUnit 4 · Robolectric · MockWebServer |

```text
lektvo/
├── app/src/main/java/com/lektvo/reader/
│   ├── domain/                  # 纯业务模型与核心算法（编码、分章、排版、记忆、养书、书笺、源与 AI 规则）
│   ├── data/                    # Room、DataStore、TXT 导入、书源抓取缓存、养书任务、书笺导出、AI 客户端
│   └── ui/                      # Compose 界面与 ViewModel（bookshelf / reader / memory / recap / rss / keepsake / source / settings）
├── docs/
│   ├── design/edition-mono/     # Edition + Mono 28 屏交互设计稿与原图包
│   └── *.md                     # 编码、分章、书源、书架性能实测文档
├── openspec/                    # 功能规格与改版设计提案
└── website/                     # 官网源码（Cloudflare Pages：https://lektvo.pages.dev/）
```

---

## 路线图

- [x] `v0.1.0` 本地百 MB TXT 流式阅读、Legado 书源 / 订阅兼容、防剧透阅读记忆、连载养书、完本书笺与可选 AI 书童
- [x] 阅读交互深度打磨（抽页式跟手覆盖翻页、可选沉浸全屏、跳章一步撤回、紧凑面板与无骤暗亮度同步，已合入 `main`）
- [x] **Edition + Mono** 28 屏交互设计稿定稿、自适应应用图标与官网焕新
- [x] **Edition + Mono** Android Compose 端界面落地（杂志书架、原位前情短摘、黑白正文、月度阅历与装帧书笺，已合入 `main`）
- [x] 发布 `v1.0.0` 正式签名 Release

---

## 常见问题

<details>
<summary><strong>Edition + Mono 新版设计与近期阅读打磨目前是什么状态？</strong></summary>
<p>抽页式跟手翻页、可选沉浸全屏、跳章一步撤回、紧凑排版面板与亮度同步，以及 <strong>Edition + Mono</strong> 全套 28 屏 Android Compose 界面与自适应应用图标，均已落地并合入 <code>main</code> 分支（可自行构建 <code>lean</code> 包体验，并将在下一次正式 Release 发布），升级后完整保留既有书库、阅读进度、自选封面与偏好设置。</p>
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
<p>两者启用了完全相同的 R8 混淆与资源压缩配置，体积和性能一致；区别在于 <code>lean</code> 使用 debug 签名以便本地构建和覆盖调试包保留数据，<code>release</code> 使用正式发布密钥签名（GitHub Releases 提供的是正式签名包）。</p>
</details>

---

## 参与贡献

欢迎通过 [Issues](https://github.com/pandasir/lektvo/issues) 反馈 Bug、编码 / 分章样本或交互建议，也欢迎直接提交 Pull Request：

1. Fork 本仓库并从 `main` 创建特性分支。
2. 修改涉及行为或规格调整时，请同步参考 [`openspec/`](openspec/) 中的对应规格。
3. 提交前请确保本地单元测试通过：`./gradlew testDebugUnitTest`。

## 致谢与许可

- 书源与订阅源格式兼容生态参考自开源项目 [Legado（阅读）](https://github.com/gedoor/legado)。
- 内置字体为 Adobe [Source Han Serif（思源宋体）](https://github.com/adobe-fonts/source-han-serif)，遵循 **SIL Open Font License 1.1**（完整许可见 [`app/src/main/res/raw/source_han_serif_license.txt`](app/src/main/res/raw/source_han_serif_license.txt)）。
- 本项目采用 **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)**（`LicenseRef-MITNC-1.0`，源码可见协议；除排除方外允许自由使用、修改、分发与商用，完整条款见根目录 [`LICENSE`](LICENSE)）。
