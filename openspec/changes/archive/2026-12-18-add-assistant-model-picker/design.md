# Design

## Context

`OpenAiCompatibleAssistantClient.checkAvailability()` 已通过 `GET {endpoint}/models` 检测远端服务连通性，并具备完整的地址校验（`parseValidEndpoint`、`isLikelyLanEndpoint`、公网强制 HTTPS、禁重定向）、2MB 响应体上限（`readBoundedBody`）、协程可取消执行（`executeCancellable`）和脱敏日志（`AssistantSafeLogger`）。目前 `SettingsScreen` 中书童配置的「模型名称」仅支持纯手打，表单顺序为：接口地址 -> 模型名称 -> 保存地址 -> API 密钥 -> 保存/清除密钥 -> 检测服务可用性。需求动机见 [proposal.md](proposal.md)，行为契约见 [specs/reading-assistant/spec.md](specs/reading-assistant/spec.md)。

## Goals / Non-Goals

**Goals:**
- 复用现有 `GET {endpoint}/models` 通道，提供统一的模型列表拉取与解析能力，并与服务可用性检测共享内存缓存。
- 提供纯领域层的非对话模型分类与排序，便于单测验证且不误伤常见对话模型。
- 保持 `SettingsScreen` 现有表单字段顺序与按钮布局不变，仅在「模型名称」处增加「获取/选择模型」入口及带搜索的底部抽屉。
- 在拉取模型和检测连通性时兼容用户刚填入但尚未点击「保存密钥」的草稿密钥，减少 401 误报。

**Non-Goals:**
- 不调整 `SettingsScreen` 现有表单字段顺序（不移动 API 密钥或合并保存按钮）。
- 不持久化模型列表到数据库或 DataStore（仅会话内按地址内存缓存）。
- 不为设备端（`ON_DEVICE`）模式新增远端模型拉取或本地模型下载管理。
- 不探测 `/api/tags` 等非 OpenAI 路径的二次回退请求（避免额外隐式网络请求）。

## Decisions

### 1. Client 层共享 `GET /models` 通道与响应解析
- **选择**：在 `AssistantClient` 接口新增 `suspend fun fetchModels(config: AssistantConfig, apiKey: String?): List<String>`（或封装含可用性信息的内部辅助方法），让 `OpenAiCompatibleAssistantClient.checkAvailability()` 与 `fetchModels()` 共享同一套地址合法性校验、`buildEndpointUrl(..., "/models", "/models")`、请求构造、`executeCancellable` 和 `readBoundedBody(MAX_RESPONSE_BYTES)`。
- **响应解析**：优先解析标准 OpenAI 格式 `{"data": [{"id": "..."}]}`；若无 `data` 数组，轻量回退解析 `{"models": [{"id"|"name": "..."}]}` 或顶层字符串/对象数组；统一 `trim()`、过滤空白、去重并按字典序（忽略大小写）排序。
- **替代方案**：单独新建独立的 HTTP 客户端或只解析严格 `data[].id`。拒绝原因：复用 `OpenAiCompatibleAssistantClient` 可自动继承 LAN/HTTPS/重定向/2MB 上限与脱敏日志约束；轻量兼容 `models[]` 成本极低，能覆盖部分自建兼容代理。

### 2. 非对话模型分类策略（保守归类 + 默认折叠 + 全局搜索）
- **选择**：在 `domain/assistant` 新增纯函数 `partitionAssistantModels(models: List<String>): PartitionedModels(chatModels, otherModels)`。采用保守的关键词匹配（忽略大小写，按常见分隔符或子串判断）将明显非对话模型归入 `otherModels`：
  - 向量嵌入：`embedding`、`embed`、`bge-`、`text-similarity`、`text-search`
  - 语音转写/合成：`whisper`、`tts`、`transcribe`、`asr`、`paraformer`、`sensevoice`、`cosyvoice`
  - 图像/视频生成：`dall-e`、`dalle`、`imagen`、`flux`、`stable-diffusion`、`sdxl`、`midjourney`、`sora`、`cogview`、`wanx`、`kolors`、`seedream`
  - 审核/重排：`moderation`、`rerank`
  - 刻意不匹配过于宽泛的 `audio`、`vision`、`omni` 等词，避免把多模态对话模型误判为非对话模型。
- **替代方案**：直接过滤隐藏非对话模型。拒绝原因：模型命名五花八门，直接隐藏会导致误判时用户无法选中；默认折叠在底部且搜索时跨全部分组匹配，兼顾列表清爽与 100% 可选性。

### 3. ViewModel 状态、缓存与草稿密钥处理
- **选择**：在 `SettingsUiState` 新增：
  - `assistantFetchingModels: Boolean = false`
  - `assistantModels: List<String> = emptyList()`
  - `assistantModelsCacheKey: String? = null`（由 `providerKind` + 规范化 `endpoint` 组成）
- 切换 `providerKind` 或调用 `disableAndClearAssistantRecords()` 时立即清空内存缓存并取消在途拉取任务。
- `fetchAssistantModels(endpointDraft, apiKeyDraft)` 取消上一次在途拉取后发起新请求；`apiKeyDraft.trim().ifEmpty { container.assistantSecrets.readApiKey() }` 仅在本次内存请求中使用，不落库、不进日志。
- `testAssistantConnection(endpointDraft, modelDraft, apiKeyDraft)` 在检测成功时同步解析并写入 `assistantModels` 与 `assistantModelsCacheKey`，并在状态提示中展示获取到的模型数量（若响应包含模型）。

### 4. UI 呈现：保持原表单结构 + 带搜索的 `ModalBottomSheet`
- **选择**：仅在 `providerKind != AssistantProviderKind.ON_DEVICE` 时，在「模型名称」区域增加「获取模型 / 选择模型」按钮（正在拉取时显示加载态并禁用重复点击）。
  - 若当前 `endpointDraft` 命中有效内存缓存且非空，点击可直接弹出 `ModalBottomSheet`（抽屉右上角提供「刷新」按钮随时重拉）；否则先发起拉取，成功后自动打开抽屉，失败则通过现有 `assistantStatusMessage` 提示并保留手动输入。
  - 抽屉内包含：标题 + 刷新按钮、搜索框、`LazyColumn`（展示 `chatModels`、已选高亮标记，以及底部默认折叠的可展开「其他模型（非对话 · N 个）」区块；搜索词非空时直接展示全部匹配项）。
  - 点击任意模型后回填 `modelDraft` 并关闭抽屉，用户可继续编辑或点击「保存地址」。
- **替代方案**：使用 `ExposedDropdownMenu`。拒绝原因：`SettingsScreen` 外层已有 `verticalScroll`，且中转站常返回数百个模型，内联下拉难以支持搜索与长列表流畅滚动。

## Risks / Trade-offs

- [部分兼容服务不开放 `/models` 或需要额外权限] → 明确返回可读错误提示（如 404/403/401），不清空用户已填写内容，始终保留手动输入模型名称。
- [聚合平台返回数百甚至上千个模型] → `readBoundedBody` 限制 2MB 响应上限，底部抽屉使用 `LazyColumn` + 搜索过滤 + 非对话模型默认折叠，保证渲染与查找性能。
- [启发式规则可能把极少数特殊命名的对话模型归入「其他模型」] → 非对话模型仅默认折叠而非删除，且搜索框跨全部分组匹配，用户随时可展开或搜出。
- [用户修改了 `endpointDraft` 但未保存即点「选择模型」] → 缓存 key 绑定当前规范化 `endpointDraft`，地址变化自动判定缓存失效并重新拉取，避免选到旧服务的模型。
