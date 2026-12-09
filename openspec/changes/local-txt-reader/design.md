# Design

## Context

全新 Android 工程，无任何既有代码、数据或用户。范围见 `proposal.md`，行为契约见 `specs/`（`txt-import`、`reader-pagination`、`bookshelf`、`reading-progress`）。本文只记录技术选择与理由。

约束（来自方案讨论，已确认）：

- 仅 Android，`minSdk 26`；不做跨端下沉，不为 iOS 预留可移植性。
- 无网络、无服务端、无账号 → 所有状态本地，冲突与同步问题不存在。
- 导入的文件**复制进私有目录**，原文件不改动，卸载即删书。
- 单人开发，工期约 8~10 天到"自己能看书"。

## Goals / Non-Goals

**Goals:**

- 任意体积（2MB ~ 100MB+）的中文 TXT 都能导入并建立一个可用的章节索引，导入内存占用有界。
- 分页结果确定：同一排版参数下同一章切页完全可复现，进度以字符位置表达，不随排版漂移。
- 一轮导入到开读不超过两次点击（选文件 → 确认目录预览）。
- 从第一天起就把"章节正文从哪来"隔离在一个接口后面，接书源时不需要改阅读器。

**Non-Goals:**

- 不做 HTML/EPUB 解析、不做 XML/CSS 排版模型 —— 正文一律是纯文本行。
- 不做图文混排（Phase 2 的 EPUB 会引入，届时分页层需扩展，见 Risks）。
- 不做竖排、注音、繁简转换。
- 不做防截屏、阅读统计、云备份。
- 不做多模块拆分 —— 单模块 + 分包足够，模块边界等第二个人进来再谈。

## Decisions

### D1 工程结构：单模块 + 分层分包

```
app/src/main/java/<pkg>/
  data/        Room DAO、文件读写、SharedPreferences/DataStore
  domain/      纯 Kotlin：Book/Chapter 模型、ChapterContentSource、
               编码识别、分章扫描、分页测量（无 Android UI 依赖，
               仅依赖 android.text 的排版测量能力）
  ui/
    bookshelf/ 书架、空态、搜索
    import/    目录预览、编码选择、分章规则选择
    reader/    阅读器、设置面板、目录抽屉
    common/    主题、通用组件
```

- **不用多模块**：本变更的边界不会因为模块化变清晰，反而是单次构建 + 一次改名就能重构的东西。代价是编译期单向依赖靠纪律维持 —— 用 `domain` 不 import `ui`、不 import Room 注解这两条作为 review 规则。
- **不用严格 MVI**：每个屏一个 `ViewModel` + `StateFlow<UiState>`，事件是普通方法调用而不是 `Action` 密封类。理由：屏数少、无跨屏共享状态机，reducer 带来的样板多过收益。
- **不用 Hilt**：手写一个 `AppContainer`，在 `Application` 里持有。依赖图约 15 个对象，KSP/Hilt 的构建时间成本目前不划算。切 Hilt 的迁移成本是逐个 `@Inject` 构造器，随时可做。

### D2 存储布局：原样保存字节，索引记字节偏移

```
files/books/{bookId}/source.txt     <- 原始字节，未转码，未改一行
```

`bookId = sha256(fileBytes).take(16)`，即内容哈希前 16 位十六进制。

- **不转码成 UTF-8 存储**。转码需要同时保留原字节才能支持"编码切换"，等于占两倍空间；而按原字节保存时，切换编码只需**重扫索引**，不用重新拷贝。代价是读章时要按编码解码，这本来就是一次 IO 内的事。
- **不原地引用 SAF URI**。会让"用户挪了文件 → 书打不开"成为常态故障，且需要处理持久化权限失效的引导流程。
- 章节索引表 `chapter(bookId, ordinal, title, byteStart, byteLength, charCount)`。`charCount` 在扫描时顺手累计，进度百分比靠它加权重，避免每次打开书都重算全书字数。
- `charCount` 而非 `byteLength` 做权重：GBK 与 UTF-8 的字节/字比不同，但同一本书内一致，实际上两者都能用；选字符数是为了显示"总字数"给用户看。

### D3 编码识别：BOM 优先 → ICU 检测 → 汉字占比复核 → 手动兜底

```
读取前 64KB
  |
  v
BOM 存在？ --是--> 直接采用（UTF-8/UTF-16LE/UTF-16BE）
  |
 否
  v
android.icu.text.CharsetDetector（系统内置，无需第三方依赖）
  |
  v
候选集逐个试解码 4KB 样本，打分：
    score = 常用汉字数 / 有效字符数           (主项)
          - 替换字符(U+FFFD)占比 * 2          (惩罚)
          - 不可打印控制字符占比 * 1          (惩罚)
  |
  v
最高分 < 0.60 或与次高分差 < 0.05  -->  标记"低置信"，导入后提示可切换
```

- **「像哪类正文」做复核**是这套方案的关键：中文看汉字占比，西文看可打印 ASCII 占比，两者都不像就判低置信：ICU 的检测器在短样本和纯中文长文上都会给 UTF-8 与 GBK 打接近的分，而"能不能解出常用汉字"是中文小说的强信号。
- 备选方案 `juniversalchardet` 被否：多一个依赖，且在中文上准确率并不优于 ICU。
- 无论置信度多高，**都提供手动切换**。这是产品承诺（见 spec），也是承认自动方案没有 100%。

### D4 分章：流式解码扫描 + 覆盖率择优

扫描流程（64KB 块，`CharsetDecoder` 增量解码，全程不持有整个文件）：

```
ByteBuffer(64KB) --> CharsetDecoder --> CharBuffer --> 按行切分
                                           |
                                           v
                                    逐行匹配标题正则
                                           |
                                           v
              记录 (章名, 该行首字符在文件中的字节偏移)
```

两个实现要点：

- **字节偏移怎么算准**：解码器只告诉我们"消费了多少字节"，不告诉我们"第 N 个字符在第几字节"。做法是每命中一个标题行，把本块中该行之前的前缀重新编码一次取长度：`prefix.toByteArray(encoding).size`，加上块起始字节偏移。对 64KB 块来说这个开销可忽略，且不做任何边界猜测。
- **为什么不必担心切进多字节字符**：标题行必然以 `\n`(0x0A) 之后开始；UTF-8 的后续字节均 ≥ 0x80，GBK/GB18030 的尾字节范围是 0x40–0x7E 与 0x80–0xFE，都不含 0x0A。所以按行首切出的字节偏移天然落在字符合法边界上。UTF-16 由解码器给出的精确偏移对齐，不受此推理影响。

规则择优：内置 5~6 条正则（`第[0-9一二三四五六七八九十百千零〇两]+[章节回卷篇]`、全角数字变体、`卷[0-9一二三...]`、`(楔子|序章|尾声|番外|后记)`），对全书扫描时统计每条规则的命中数，然后：

```
采用条件：命中数 >= 8  且  平均章节间隔在 [800B, 200KB]
否则换下一条；全部不满足 → 回退按固定字符数切分（3000 字/章，标题"第N节"）
```

`命中数 >= 8` 用来挡掉"正文里偶然出现一次'第一章'"的误判；间隔条件挡掉"把目录页的连续标题当成章节"（间隔为 0 字节）。

一次扫描同时统计**所有**候选规则，才能"择优"，而不是"第一条能匹配就用"。代价是多几次正则匹配，换来的是导入时不需要重读文件。

切换规则或自定义正则时：重扫 → 事务内重建 `chapter` 表 → 进度重置（见 `reading-progress` spec）。

### D5 分页：StaticLayout 整章测量 + 贪心装满

```
chapter 文本 (String)
   |
   v
StaticLayout.Builder
   textSize / lineSpacingExtra / leadingMargin / setIndents(2字, 0)
   breakStrategy = HIGH_QUALITY
   justificationMode = JUSTIFICATION         (仅 API 29+，低版本退化为左对齐)
   includePad = false
   |
   v
lineCount 行，逐行 getLineBottom(i)
   |
   v
贪心装满：page 高 - 上下边距 内能放下多少行就放多少行
   |
   v
Page = (startChar, endChar)   <- 页只记字符区间，不记任何像素
```

- **不用 `TextPaint.breakText` 手工断行**。断行要正确处理避头尾、行尾连字符、中英混排、emoji 组合序列、字距，`StaticLayout` 已经在 `HIGH_QUALITY` 策略下做了这些；手工实现是几周的量且几乎必然出错。
- **Page 只存字符区间**是让"进度按字符偏移"能成立的基础，也让页缓存与像素尺寸解耦：旋转屏幕后重新算页面，但取页仍然直接。
- **整章一次性布局**（而不是分段布局）。分段会在段边界处切断行高累计、破坏首行缩进与避头尾，误差会随页数累积。十万字一章的 `StaticLayout` 构建在本机是百毫秒级，放在 `Dispatchers.Default`。
- **超长章节先排前缀**：正文超过 2 万字的章节，先把前 8000 字（在段落边界截断）排版并出页，首页立刻可见；整章排版在后台完成后替换，并用「当前页首字符」把阅读位置映射回去。前缀与整章的差异只体现在页尾的断点上，用户看到的是一页正常的开始。小章节走一次性整章排版，不做这个分叉。
  - 代价：极长章节的首页可能出现一次轻微重排（后台结果替换时）。取舍是「先看到字」优先于「绝不重排」，因为前者是可用性问题，后者只是观感。
  - 页缓存缓存的是**排版结果**（`ChapterLayout`）而不是页列表：装页只是浮点加法，重算一遍不到一毫秒，缓存排版才是真正省下的那部分。

页缓存：

```
LruCache<PageKey, List<Page>>     容量 3 章
PageKey = chapterId + configHash
configHash = hash(字体, 字号, 行距, 段距, 左右边距, 首行缩进, 可用宽, 可用高)
```

`configHash` 少一个维度，就会出现"改了字号后翻回上一章还是旧版式"这类最难查的 bug。

### D6 两种呈现路径：分页与滚动

spec 要求三种翻页方式，但它们不是同一套渲染：

- **覆盖 / 滑动**走分页路径：当前页 + 相邻页预渲染成 Bitmap 快照，翻页动画只做位图平移、遮罩与阴影，不重排。这样 120Hz 下不掉帧，且动画与排版解耦。
- **上下滚动**不分页：整章一个 `StaticLayout` 放在可滚动的画布里，跨章时衔接下一章。进度由当前滚动位置的字符偏移反推（`getLineForVertical` → `getLineStart`）。

不试图用一套逻辑统一两者 —— 强行统一的结果是滚动模式也被切页，用户体验会退化成"一次只能滚一屏"。

### D7 阅读进度：章内字符偏移是唯一真相

```
reading_progress(bookId PK, chapterOrdinal, charOffset, updatedAt)
```

- 写入时机：翻页、跳章、`onStop`、进程被杀前的 `onPause`；翻页路径上做 300ms 节流，`onStop` 立即写。
- 百分比 = `(Σ charCount[0..ordinal-1] + 当前页 startChar) / totalCharCount`，与章节数无关 —— 这直接满足 spec 里"章节长度不均时进度不准"的场景。
- 章内偏移落在"页首字符"，而不是"精确到行/像素"。这样字号变化后能稳定回到同一页开头，不会出现半行错位。

### D8 导入流程是一个可取消的状态流

```
selectFile(uri) --> copyToPrivate (进度 0→1, 可取消)
                --> detectEncoding
                --> scanChapters (进度 0→1, 可取消)
                --> 预览页（可换规则/换编码 → 只重跑 scanChapters）
                --> 确认入库：写 book + chapter（单事务） + 删除临时文件
```

用 `Flow<ImportState>` 暴露给 UI，任何一步取消或失败都清理临时目录 —— 这是 spec 里"不留半成品"的实现方式：**所有中间产物写在 `files/books/.staging/{uuid}/`，只有事务提交后才 rename 到 `files/books/{bookId}/`**。rename 是原子的，所以不存在"文件在了但索引没写"的中间态。

### D9 预留口子：`ChapterContentSource`

```kotlin
interface ChapterContentSource {
    suspend fun load(chapter: Chapter): String
}
class LocalTxtSource(...) : ChapterContentSource   // RandomAccessFile.seek + Charset 解码
```

阅读器、分页、进度三块只认这个接口。将来接书源时新增 `NetSource` 实现即可，不需要改阅读器。这条口子的成本是 10 行，但如果书源方向最终取消，删掉也没有任何损失。

注意这里**只隔离正文来源，不隔离目录来源**。本地书的目录来自索引表，网络书的目录来自抓取 —— 差异太大，过早抽象会变成两不像。等书源真正进来时按当时的需要设计。

### D10 平台版本策略

`minSdk 26` / `targetSdk` 当前稳定版。26 的理由：ICU `CharsetDetector` 从 24 起可用、`Files`/`java.nio` 能力完整、省掉旧机型的分支。已知退化：`justificationMode` 需要 29，`minSdk 26~28` 上段落只左对齐不做两端对齐，在 UI 里不提示（视觉差异轻微，提示反而是噪音）。

## Risks / Trade-offs

- **卸载即删书** → 导入页与"关于"页明示"原文件不会被修改"，用户随时可从原位置重导；真正的兜底（导出/WebDAV）排进下一阶段。
- **编码识别误判** → 手动切换 + 首章预览（导入后立刻能看到正文，乱码当场可见）。
- **分章在长尾格式上不准**（`第1章 标题` 后紧跟正文同一行、章节标题带前后缀符号）→ 自定义正则 + 预览确认 + 一键回退到固定字数切分。**不承诺 100% 准确**，承诺"错得可发现、可修正"。
- **StaticLayout 整章构建可能慢于预期**（超大章 + 低端机）→ 已有"首页优先"兜底；若实测首屏 > 800ms，退路是"按 5000 字分段布局 + 段间行高补偿"，代价是段边界可能多一个空行，届时在 design 里补记。
- **纯文本假设会在 EPUB 阶段被打破**（图片混排、超链接、内嵌样式）→ 分页层届时必须能处理 `Spanned`/`ReplacementSpan`。缓解：现在就只依赖 `StaticLayout` 的行数组，不假设"一行 = 若干等宽字符"，图片 span 天然可以混进来。这也是当初否掉 `breakText` 的另一层理由。
- **磁盘被大书占满** → 导入前比较剩余空间与文件大小，不足则拒绝并给出实际可释放路径；不做自动清理（用户的书不该被系统静默删除）。
- **单模块分包靠纪律维持** → `domain` 包禁止 import `ui` 与 Room 注解，用一条 lint/单测兜底（`domain` 下不允许出现 `androidx.compose`、`androidx.room` 的 import 断言）。

## Migration Plan

无既有数据，不存在迁移。回滚方式：删除 `files/books/` 与 Room 数据库即可回到初始状态；无远端副作用，无需撤销操作。

## Open Questions

- 滚动模式的进度精度：目前按"可见区域首行字符偏移"记录，快速甩动长章后可能回退一两行。是否值得为它加"精确到行号并吸附"需要看实测观感，暂不阻断实现。
- 书签与笔记的数据模型：`reading-progress` 只覆盖"读到哪"，书签是"多个点"。等主体可读性稳定后再设计，不影响当前表结构。
- 自定义字体导入（TTF/OTF）：涉及字体许可、内存与首次加载耗时，推迟到 Phase 2。