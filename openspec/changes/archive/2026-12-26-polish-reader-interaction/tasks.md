# Tasks

## 1. 阅读偏好扩展与持久化

- [x] 1.1 在 `ReaderSettings.kt` 新增默认关闭的 `fullscreen: Boolean = false`（不纳入 `configHash()`），在 `SettingsStore.kt` 补充 `reader_fullscreen` 读写持久化，并在 `ReaderViewModel.kt` 新增 `toggleFullscreen()`；在 `SettingsStoreTest.kt` 补充默认关闭与持久化往返用例，运行 `./gradlew testDebugUnitTest --tests "com.lektvo.reader.data.SettingsStoreTest"` 验证通过。

## 2. 分页跟手翻页状态机与经典抽页式渲染

- [x] 2.1 新建 `app/src/main/java/com/lektvo/reader/ui/reader/PageTurner.kt`，实现 `PageSnapshot`、支持 `Idle / Dragging / Settling` 三态与中断连点重入的 `PageTurnerState`，以及纯函数 `shouldCommitPageTurn`、边界阻尼与剩余动画时长计算；新增 `PageTurnerTest.kt` 覆盖位移提交、速度提交、拖回取消、零宽边界与中断连点行为，运行 `./gradlew testDebugUnitTest --tests "com.lektvo.reader.ui.reader.PageTurnerTest"` 验证通过。
- [x] 2.2 扩展 `ReaderViewModel.kt`：将 `maybePrefetchNext()` 升级为 `maybePrefetchAdjacent()`（章末预取下一章、章首 `pageIndex <= 1` 预取上一章并独立防失败循环），提供同步查询 `peekAdjacentPage(forward: Boolean): PageSnapshot?` 供章边界拖拽复用缓存并避免每帧重复打包；运行 `./gradlew testDebugUnitTest --tests "com.lektvo.reader.ui.reader.ReaderProgressTest"` 验证既有分页与进度单测通过。
- [x] 2.3 改造 `ReaderScreen.kt` 的 `PagedReader` 与 `drawPage()`：实现 `FlipMode.COVER` 经典抽页式（向后当前页携带 `palette.background` 底色与 `16.dp` 横向渐变阴影向左滑出，向前上一页携带底色与渐变阴影从左侧滑入覆盖，消除双页重影），接入 `awaitHorizontalTouchSlopOrCancellation` + `VelocityTracker` 实现覆盖与滑动模式的实时跟手拖拽、阻尼边界、拖回取消与连点不吞点击，并确保 `selection != null` 划词与 `pageDragging` 稳定态协同无回归；运行 `./gradlew compileDebugKotlin` 验证通过。

## 3. 沉浸全屏模式与视口稳定

- [x] 3.1 在 `ReaderScreen.kt` 接入基于 `settings.fullscreen`（非试读模式）的 `WindowInsetsControllerCompat` 系统栏显隐（阅读态隐藏、控件/弹窗打开时显示、`onDispose` 必恢复）、API 28+ `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` 短边延展，以及恒定 `WindowInsets.displayCutout` 留白（替代动态 `safeDrawingPadding()`）确保控制栏显隐不触发重排或跳行；在 `AppearanceTab` 新增「沉浸全屏」开关；运行 `./gradlew compileDebugKotlin` 并复核 `controlsVisible` 切换路径不改变正文容器尺寸约束。

## 4. 页眉章节名、单章进度滑块与一步跳章撤回

- [x] 4.1 在 `ReaderViewModel.kt` 与 `ReaderUiState` 新增 `JumpOrigin`、单章 `jumpToPage()`、`undoJump()` 与 `clearFloatingUndo()`，记录显式跳转前的章节与字符偏移（控制栏单次打开内连续拖动保留首次起点），并在手动翻页、跨章滚动或 `MemoryPassage` 切位时清空；新增 `ReaderJumpUndoTest.kt` 验证目录跳章、连续滑块拖动、单章跳页、撤回恢复原字符偏移与清空规则，运行 `./gradlew testDebugUnitTest --tests "com.lektvo.reader.ui.reader.ReaderJumpUndoTest"` 验证通过。
- [x] 4.2 更新 `ReaderScreen.kt`：将 `PageHeader` 标题切换为 `state.chapterTitle.ifBlank { state.book?.title.orEmpty() }`；修正 `ReaderBottomBar` 拖动滑块时上方章号实时同步，并在全书仅单章且分页模式下退化为章内页进度；在底栏内与目录关闭后的屏幕底部接入「回到原位置」撤回入口（悬浮条 6 秒自动淡出且可手动关闭）；运行 `./gradlew compileDebugKotlin` 验证通过。

## 5. 控制栏动效、紧凑设置面板、亮度同步与选区打磨

- [x] 5.1 为 `ReaderControls` 补齐遮罩淡入淡出与顶/底栏轻位移 `AnimatedVisibility` 过渡；重构 `ReaderSettingsSheet` 移除固定 `fillMaxHeight(0.62f)` 改为自适应内容高度且上限屏高 48%，将 `TypesettingTab` 字体选择改为展示真实宋体/黑体字样的分段胶囊；运行 `./gradlew compileDebugKotlin` 验证通过。
- [x] 5.2 优化 `AppearanceTab` 亮度调节与选区细节：新增系统亮度读取与归一化工具（钳制 `[0.05f, 1.0f]`、异常回退 `0.5f`）作为跟随系统时的滑块初值并配「跟随系统」开关；将 `screenBrightness` 同步绑定至 `ReaderSettingsSheet` 所在 `DialogWindowProvider.window` 并恢复原值；为选区「复制」补充 `"已复制"` 轻提示与自动收起选区，并将试读模式下禁用的「回溯」按钮置灰；新增系统亮度归一化单测并运行 `./gradlew testDebugUnitTest` 验证通过。

## 6. 全量验证与回归检查

- [x] 6.1 运行 `./gradlew testDebugUnitTest assembleDebug`，确认 `DomainBoundaryTest`、全部新增与既有单元测试全绿且 Debug APK 构建成功。
