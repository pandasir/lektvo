# Design

## Context

当前阅读器核心交互集中在 [ReaderScreen.kt](../../../app/src/main/java/com/lektvo/reader/ui/reader/ReaderScreen.kt)（约 2500 行）与 [ReaderViewModel.kt](../../../app/src/main/java/com/lektvo/reader/ui/reader/ReaderViewModel.kt)，排版偏好通过 [ReaderSettings.kt](../../../app/src/main/java/com/lektvo/reader/domain/reader/ReaderSettings.kt) 和 [SettingsStore.kt](../../../app/src/main/java/com/lektvo/reader/data/SettingsStore.kt) 持久化。`DomainBoundaryTest` 约束 `domain/` 层不得依赖 Compose / Room / DataStore。

现状中存在几处关键机制约束：
- `PagedReader` 的 `drawPage()` 未在移动页上填充 `palette.background`，且横滑采用 `detectHorizontalDragGestures` 仅在松手判断 `56f` 原始像素阈值后触发固定 240ms 动画，`PageTurnerState.flip()` 在 `animating == true` 时直接丢弃新输入。
- `ReaderScreen` 外层始终挂着动态 `safeDrawingPadding()`，且从未控制 `WindowInsetsControllerCompat.hide/show`；`ModalBottomSheet` 运行在独立 Dialog Window 上，当前仅同步了系统栏图标明暗而未同步 `screenBrightness`。
- `ReaderViewModel` 目前只在接近章末（`pageIndex >= pageCount - 3`）预取下一章，未在章首预取上一章；显式跳章后没有保留跳转前位置。

需求动机见 [proposal.md](proposal.md)，行为契约见 [specs/reader-pagination/spec.md](specs/reader-pagination/spec.md)。

## Goals / Non-Goals

**Goals:**
- 建立统一的分页跟手拖拽与动画状态机，同时服务「覆盖（经典抽页式）」「滑动」「无动画」与连点快速翻页，消除重影与吞点击。
- 在不引入重排或跳行的前提下，支持默认关闭、可持久化的沉浸全屏模式。
- 修正页眉章节名展示、滑块实时联动与一步跳章撤回，且不干扰既有 `MemoryPassage` 临时回看与 `ReadingSessionTracker` 统计隔离。
- 精简设置面板高度以释放上半屏预览视野，修正亮度跟随系统起点与 Dialog Window 实时亮度同步，并补齐选区复制反馈与试读禁用态。

**Non-Goals:**
- 不改动现有左右中三等分点击热区（不新增单手点击热区配置）。
- 不改动 `PaginationEngine` / `DisplayText` / `PageBreaker` 排版算法，也不改动 `ScrollReader` 连续滚章核心机制。
- 不改动数据库表结构、拾遗批注渲染或书童交互入口。

## Decisions

### 1. 拆出独立的分页翻页状态机与纯决策函数（`ui/reader/PageTurner.kt`）
- **选择**：将 `PageTurnerState`、`PageSnapshot` 及纯函数 `shouldCommitPageTurn(dragPx, velocityPxPerSec, widthPx, velocityThresholdPxPerSec)` 从 `ReaderScreen.kt` 抽离到同包 `PageTurner.kt`。
  - **统一状态模型**：用单个 `offsetPx: Animatable<Float, ...>` 表示当前拖拽/动画位移（左滑/向后翻趋向 `-width`，右滑/向前翻趋向 `+width`），区分 `Idle`、`Dragging`、`Settling` 三态。
  - **经典抽页式渲染（`FlipMode.COVER`）**：
    - 向后翻（`offset < 0`）：底层在 `0f` 静止绘制下一页；顶层在 `offset` 先绘制不透明 `palette.background` 矩形，再绘制当前页，并在其右边缘绘制 `16.dp` 宽的 `Brush.horizontalGradient` 柔边投影。
    - 向前翻（`offset > 0`）：底层在 `0f` 静止绘制当前页；顶层在 `-width + offset` 先绘制不透明 `palette.background` 矩形，再绘制上一页，并在其右边缘绘制柔边投影。
  - **拖拽松手零闪烁提交**：
    - 拖拽期间 ViewModel 保持当前页不动，Canvas 用 `current` 与同步取到的 `adjacent` 两页实时跟随手指绘制；
    - 松手若满足提交条件（`|offset| >= width * 0.25f` 或同向速度 `>= 600.dp/s` 且位移 `>= 12.dp`），立即将旧页快照记为 `outgoing`、立刻调用 `onAdvance(forward)` 让 ViewModel 切到新页，同时把 `offsetPx` 从当前拖拽位置按剩余比例时长（`80ms..Motion.PAGE_TURN`）补间到 `±width`；未满足条件则平滑弹回 `0f` 取消。
    - 因为提交瞬间底层与顶层的页面角色与坐标完全连续，视觉零跳变；且 ViewModel 已是新页，动画期间若再次收到点击/拖拽/音量键，直接取消当前补间、清空 `outgoing` 并立刻开启下一跳，彻底消除连点吞输入。
  - **手势协同**：用 `awaitEachGesture` + `awaitHorizontalTouchSlopOrCancellation` + `VelocityTracker` 替代 `detectHorizontalDragGestures`，仅在越过水平 slop 后消费事件，避免干扰长按划词（`selectBodyText`）；`selection != null` 或面板打开时直接跳过。
  - **状态联动**：`Dragging` 与 `Settling` 期间统一上抛 `onPageDragging(true)`，复用现有 `stable` 条件暂停阅读记忆采样与重逢弹窗。
- **替代方案**：继续沿用「松手才播放固定动画」并只在 `drawPage` 里补背景色。拒绝原因：无法解决横滑不跟手、无法拖回取消、无法在连点时丝滑响应。

### 2. 章边界拖拽的邻章缓存与章首预取（`ReaderViewModel`）
- **选择**：
  - 将 `maybePrefetchNext()` 扩展为 `maybePrefetchAdjacent()`：保留章末（`pageIndex >= pageCount - 3`）预取下一章，同时在章首（`pageIndex <= 1`）预取上一章（各自维护 `nextPrefetchAttemptedKey` / `prevPrefetchAttemptedKey` 防止失败时循环请求）。
  - 在 `ReaderViewModel` 中维护同步查询 `peekAdjacentPage(forward: Boolean): PageSnapshot?`：同章直接返回 `pageIndex ± 1`；跨章时查询 `layoutCache`，命中则复用已打包的邻章 `Paginated`（轻量缓存最近邻章 `Paginated` 避免每帧重算 `pack`）并返回首/末页。
  - 邻章未命中缓存（如未缓存网络章）或已到全书边界时，`PageTurnerState` 对拖拽施加阻尼（`0.25f`~`0.35f` 缩放）并在松手越过阈值后触发正常 `nextPage()` / `prevPage()` 加载或边界提示。
- **替代方案**：在 `ReaderUiState` 中常驻三章完整 `Paginated` 对象。拒绝原因：分页模式不需要像滚动模式那样长期持有三章 `StaticLayout` 强引用，基于已有按字符数封顶的 `LruCache` 同步探测即可在低内存下实现流畅跨章跟手。

### 3. 可选沉浸全屏与视口高度不变性
- **选择**：
  - `ReaderSettings` 新增 `val fullscreen: Boolean = false`（不纳入 `configHash()`，因为视口高度变化已进入 `cacheKey`）；`SettingsStore` 新增 `reader_fullscreen` 键（默认 `false`）。
  - 当 `settings.fullscreen && addPreview == null` 时：
    - 通过 `WindowInsetsControllerCompat` 设置 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`，在阅读态（`!controlsVisible && !tocOpen && !settingsOpen && !panelOpen`）隐藏 `Type.systemBars()`，呼出控件或弹窗时显示 `Type.systemBars()`；`DisposableEffect.onDispose` 无条件恢复显示系统栏。
    - API 28+ 临时设置 `window.attributes.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` 并在退出时恢复原值，避免挖孔屏顶部留黑边。
    - **视口不变性**：沉浸模式下外层容器不再使用随系统栏显隐而变化的 `safeDrawingPadding()`，改用硬件恒定的 `WindowInsets.displayCutout` 加上固定轻量上下留白（`maxOf(cutoutTop, 6.dp)` / `maxOf(cutoutBottom, 6.dp)`）；`ReaderControls` 作为浮层叠在最上方继续使用自身的 `statusBarsPadding()` 和 `navigationBarsPadding()`。如此一来，呼出/收起菜单及系统栏动画完全不会改变正文 `BoxWithConstraints` 尺寸，零重排、零跳行。
  - 当 `!settings.fullscreen || addPreview != null` 时保持现有 `safeDrawingPadding()` 行为不变，对既有测试与默认体验零侵入。
- **替代方案**：始终使用 `safeDrawingPadding()` 并忽略系统栏动画期间的 `onViewport`。拒绝原因：不同厂商 ROM 的系统栏 insets 回调时机不一致，极易造成正文先压扁再回弹或页眉钻进挖孔区。

### 4. 页眉章节名、单章滑块与一步跳章撤回
- **选择**：
  - `PageHeader` 展示 `state.chapterTitle.ifBlank { state.book?.title.orEmpty() }`，分页与滚动模式一致。
  - 在 `ReaderUiState` 新增轻量 `JumpOrigin(chapterIndex, sourceOffset, chapterTitle, showFloatingUndo)`：
    - `jumpToChapter(ordinal, recordUndo, showFloatingUndo)` 和单章 `jumpToPage(pageIndex, recordUndo)` 在目标位置与当前位置不同时记录跳转前位置；若用户在单次控制栏打开期间连续多次拖动滑块，保留**第一次拖动前的原始位置**而非被中间帧覆盖。
    - 滑块/上下章按钮跳转时控制栏保持打开，在 `ReaderBottomBar` 内提供紧凑的「回到原位置 · 第 X 章」撤回按钮；目录选章关闭控制栏后，在底部展示一条 6 秒自动淡出且可手动关闭的轻悬浮撤回胶囊。
    - 执行 `undoJump()` 时通过 `loadChapter(origin.chapterIndex, origin.sourceOffset)` 精确回到原字符位置并清空 `jumpOrigin`；用户手动翻页、跨章滚动或通过 `MemoryPassage` 切换位置时自动清空 `jumpOrigin`。
  - 单章书籍（`chapters.size <= 1` 且分页模式 `pageCount > 1`）时，`ReaderBottomBar` 滑块映射为 `0..(pageCount - 1)` 并显示 `第 X/Y 页`。
- **替代方案**：维护多步历史栈。拒绝原因：阅读场景主要是「防误触跳飞后一键回来」，一步撤回模型极简、心智成本低，且与拾遗 `MemoryPassage` 职责边界清晰。

### 5. 紧凑设置面板、亮度实时同步与选区细节
- **选择**：
  - `ReaderControls` 拆分为淡入淡出的遮罩层与带轻位移的顶/底栏 `AnimatedVisibility`（时长 `Motion.FAST`）。
  - `ReaderSettingsSheet` 移除固定 `fillMaxHeight(0.62f)`，改为自适应内容高度并限制上限为屏高 `48%`，让排版、亮度、更多三个页签都尽量紧凑；`TypesettingTab` 字体选择改为分段胶囊并分别以 `PaperSerif` / `SansSerif` 渲染字样。
  - **亮度平滑切入与双 Window 同步**：抽取工具函数读取系统当前亮度（`Settings.System.SCREEN_BRIGHTNESS / 255f`，异常回退 `0.5f`）作为 `brightness < 0f` 时滑块的视觉初值，同行提供「跟随系统」胶囊开关；在 `ReaderSettingsSheet` 的 `DialogWindowProvider.window` 上同样绑定 `DisposableEffect(state.settings.brightness)` 同步 `screenBrightness` 并恢复原值，确保拖动滑块时实时变亮/变暗。
  - **选区两处修复**：复制后置 `selection = null` 并展示短时长 Snackbar `"已复制"`；试读模式下禁用「回溯」按钮的文字色设为 `palette.secondary.copy(alpha = 0.45f)`。

## Risks / Trade-offs

- [部分定制 Android ROM 在隐藏/恢复系统栏时仍会短时抖动 `WindowInsets`] → 沉浸模式正文仅依赖硬件恒定的 `displayCutout` insets，与 `statusBars`/`navigationBars` 解耦，从根源屏蔽 ROM 抖动导致的重排。
- [长按划词与横滑翻页共用同一 Canvas，手势冲突风险] → 横滑使用 `awaitHorizontalTouchSlopOrCancellation` 仅在明确水平滑动时消费，且在 `selection != null` 时完全不注册/跳过；保留并复跑现有划词相关仪器测试和翻页逻辑单测。
- [连续快速翻页时跨到尚未预排完成的网络章] → `PageTurnerState` 在 `adjacent == null` 时立即结算上一动画并交给 `ViewModel.loadChapter()` 显示加载态，不卡死动画锁。
- [系统亮度在部分高亮度 HDR / 对数曲线机型上 `SCREEN_BRIGHTNESS` 可能大于 255] → 读取系统亮度时先规范化并钳制到 `[0.05f, 1.0f]`，避免滑块越界。
