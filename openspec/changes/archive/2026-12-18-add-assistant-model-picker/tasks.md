# Tasks

## 1. 领域层模型分类与排序

- [x] 1.1 在 `app/src/main/java/com/lektvo/reader/domain/assistant/AssistantModels.kt`（或同包文件）新增 `PartitionedAssistantModels` 与纯函数 `partitionAssistantModels(models: List<String>)`，实现去空、去重、忽略大小写字典序排序，以及对明显非对话模型（embedding、whisper、tts、transcribe、dall-e、flux、imagen、stable-diffusion、moderation、rerank 等）的保守分组，并在 `app/src/test/java/com/lektvo/reader/domain/assistant/` 补充单元测试覆盖对话模型、非对话模型、去重排序与多模态对话模型不误判；运行 `./gradlew testDebugUnitTest --tests "*AssistantModel*"` 验证通过。

## 2. 客户端模型列表拉取与检测复用

- [x] 2.1 在 `app/src/main/java/com/lektvo/reader/data/assistant/AssistantClient.kt` 为 `AssistantClient`、`OnDeviceAssistantClient`、`CompositeAssistantClient` 和 `OpenAiCompatibleAssistantClient` 新增 `fetchModels(config, apiKey)`，与 `checkAvailability` 共享 `GET {endpoint}/models` 地址与安全校验（LAN 限制、公网 HTTPS、禁重定向）、`executeCancellable` 与 `readBoundedBody`（2MB 上限），支持解析标准 `data[].id` 及轻量兼容 `models[].name`/`models[].id`，并在错误（401/403/404/3xx/超时/网络/超大响应）时返回明确的 `AssistantException`。
- [x] 2.2 在 `app/src/test/java/com/lektvo/reader/data/assistant/AssistantClientTest.kt` 补充 `fetchModels` 单元测试，覆盖标准 OpenAI 响应解析、兼容 `models[]` 解析、LAN/HTTPS 拦截、Bearer 密钥不落日志、401/404/空列表/超大响应处理及设备端零网络请求；运行 `./gradlew testDebugUnitTest --tests "*AssistantClientTest*"` 验证通过。

## 3. 设置页状态管理与交互界面

- [x] 3.1 在 `app/src/main/java/com/lektvo/reader/ui/settings/SettingsViewModel.kt` 新增模型列表拉取状态与按 `providerKind + endpoint` 隔离的内存缓存（`assistantFetchingModels`、`assistantModels`、`assistantModelsCacheKey`），实现 `fetchAssistantModels(endpointOverride, apiKeyOverride)` 与可取消任务管理；切换服务方或清理书童记录时清空缓存并取消在途请求；更新 `testAssistantConnection` 以支持草稿密钥并在检测成功时顺带更新模型缓存与提示数量；运行 `./gradlew compileDebugKotlin` 验证编译通过。
- [x] 3.2 在 `app/src/main/java/com/lektvo/reader/ui/settings/SettingsScreen.kt` 保持现有书童配置表单顺序不变，仅在 `providerKind != ON_DEVICE` 时的「模型名称」区域新增「获取模型 / 选择模型」按钮及带搜索框与「刷新」按钮的 `ModalBottomSheet`：默认展示对话模型并高亮当前已选模型，将明显非对话模型默认折叠在底部可展开区块中，搜索时跨全部分组匹配，点选后回填 `modelDraft` 并关闭抽屉，失败或列表为空时保留手动输入；运行 `./gradlew compileDebugKotlin` 验证编译通过。

## 4. 集成验证

- [x] 4.1 运行 `./gradlew testDebugUnitTest` 确认全部单元测试通过，并执行 `openspec validate add-assistant-model-picker --strict` 确认 OpenSpec 变更校验通过。
