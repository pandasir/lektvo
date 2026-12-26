# Proposal

## Why

目前阅读器的核心排版与双模式阅读架构已经成熟，但在高频基础交互上仍有几处直接影响阅读体感的瑕疵：默认「覆盖」翻页因未给顶层页面填充底色而出现双页文字重影，横滑不跟手且连点翻页期间会吞点击；页眉实际显示书名而非「章节名」；底部进度滑块拖动时章号不联动且误触跳章后无法撤回；控制栏突兀显隐、设置面板写死 62% 屏高挤压正文预览、亮度跟随系统时滑块停在最左 5% 且 Dialog 窗口亮度未同步；同时缺少可选的隐藏系统栏沉浸全屏模式。集中打磨这些基础手感与细节，能让日常长文阅读达到稳定、顺滑、可预期的完成度。

## What Changes

- **覆盖翻页修复与实时跟手翻页**：
  - 将「覆盖」翻页（`FlipMode.COVER`）调整为经典抽页式：向后翻（左滑）时当前页随手指向左滑出、露出底下静止的下一页；向前翻（右滑）时上一页从左侧滑入覆盖当前页。顶层页面先绘制 `palette.background` 实心底色彻底消除文字重影，前沿使用柔边横向渐变阴影替换 6px 实心条。
  - 为覆盖与滑动模式补齐横向拖拽实时跟手预览，结合位移比例与滑动速度决定翻页或回弹取消；章边界拖拽优先复用 `layoutCache` 已预排的相邻章（并在章首同步预取上一章），未缓存时提供轻阻尼反馈并在松手后触发加载。
  - 翻页动画进行中收到新的点击、拖拽或音量键翻页时，立即结算上一跳并承接新一次翻页，不再丢弃连点。
- **可选的沉浸全屏模式（默认关闭）**：
  - 在 `ReaderSettings` 与 `SettingsStore` 新增持久化开关 `fullscreen`（默认 `false`），在「亮度与外观」面板提供「沉浸全屏」开关。
  - 开启后阅读态隐藏系统状态栏与导航栏、呼出控制栏时再显示系统栏；通过启用短边刘海延展并基于固定的 `displayCutout` 安全留白排版，确保呼出/收起控制栏和显隐系统栏时正文视口高度不变、不重排不跳行；离开阅读器时恢复系统栏状态。
- **页眉章节名与跳章撤回**：
  - 页眉统一显示当前章节名（章名为空时回退书名），与设置项「显示章节名、时间、电量与页码」一致，在分页与上下滚动模式下保持统一。
  - 底部进度滑块拖动期间上方「第 X/Y 章」随拖拽目标实时更新；全书仅单章时滑块退化为章内页进度。
  - 目录选章、进度条拖拽及点按「上一章/下一章」等显式跳转后，记录跳转前的 `(chapterIndex, sourceOffset, chapterTitle)`，提供一步「回到原位置」撤回入口（底栏内就近呈现，目录关闭后以自动淡出的轻悬浮条呈现），且与 `MemoryPassage` 临时回看互不冲突。
- **控制栏动效、设置面板瘦身与亮度/选区细节**：
  - `ReaderControls` 增加轻量淡入/滑入过渡动效；`ReaderSettingsSheet` 移除固定 `fillMaxHeight(0.62f)`，改为紧凑自适应高度，调排版时保留半屏以上正文实时预览；字体切换按钮以对应宋体/黑体呈现。
  - 亮度处于「跟随系统」态时读取当前系统亮度作为滑块初值并提供明确的「跟随系统」切换，避免一碰骤暗到 5%；同时将亮度同步写入 `ModalBottomSheet` 所在 Dialog Window，保证开着面板拖动时实时生效。
  - 正文选区点击「复制」后轻提示「已复制」并自动收起选区；试读模式下禁用的「回溯」按钮明确置灰。
- **明确不做**：本轮保持现有左右中三等分点击热区不变，不新增单手热区配置，不改动批注正文划线、目录倒序或数据库结构。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `reader-pagination`: 更新覆盖翻页物理方向与遮挡渲染要求，补充实时跟手拖拽与连点响应、默认关闭的沉浸全屏开关与视口不变性、页眉章节名展示、显式跳章的一步撤回、紧凑可预览设置面板与实时亮度调节，以及选区复制反馈与禁用态表现。

## Impact

- 领域层：`app/src/main/java/com/lektvo/reader/domain/reader/ReaderSettings.kt`
- 数据层：`app/src/main/java/com/lektvo/reader/data/SettingsStore.kt`
- 界面层：`app/src/main/java/com/lektvo/reader/ui/reader/ReaderScreen.kt`、`app/src/main/java/com/lektvo/reader/ui/reader/ReaderViewModel.kt`（必要时拆分翻页交互辅助状态到 `ui/reader/` 同包文件以保持清晰）
- 测试：`app/src/test/java/com/lektvo/reader/data/SettingsStoreTest.kt`、`app/src/test/java/com/lektvo/reader/ui/reader/` 新增翻页决策与跳章撤回单元测试，并验证既有阅读器单元测试与 UI 行为兼容
- 无数据库迁移、无新增第三方依赖；`ReaderSettings.fullscreen` 默认 `false` 保持升级兼容
