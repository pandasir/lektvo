# Proposal

## Why

目前书童配置页面在局域网与兼容接口模式下仅支持手动输入模型名称，用户需要自行记忆或反复切换复制模型 ID（如 `deepseek-chat`、`qwen2.5:14b`、`gpt-4o-mini`），容易拼写错误。现有服务可用性检测其实已经请求 `GET {endpoint}/models`，但丢弃了响应体；利用该接口提供模型列表获取与选择能力，可以显著降低配置成本并保持零正文外发的隐私边界。

## What Changes

- 在 `AssistantClient` 层新增模型列表拉取能力，与服务可用性检测共享 `GET {endpoint}/models` 的地址校验、局域网/HTTPS 安全限制、2MB 响应上限与可取消请求机制，解析标准 OpenAI 兼容格式并轻量兼容常见自建格式。
- 新增纯领域层的非对话模型分类与排序逻辑，将明显的非对话模型（如 embedding、whisper、tts、文生图、rerank、moderation 等）默认归入次级分组。
- 在 `SettingsViewModel` 中管理模型列表拉取状态与按地址隔离的内存缓存；检测服务可用性成功时顺带更新模型缓存；拉取模型与检测连接时优先使用当前草稿中的 API 密钥（仅内存使用、不落日志），为空时回退已保存密钥。
- 在 `SettingsScreen` 保持现有书童配置表单顺序不变，仅在「模型名称」区域增加「获取/选择模型」入口，通过带搜索过滤的 `ModalBottomSheet` 展示模型列表：对话模型直接展示，明显的非对话模型默认折叠在底部，搜索时跨全部分组匹配，点选后回填至模型名称输入框并始终保留手动输入兜底。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `reading-assistant`: 扩展「用户控制模型服务」相关行为，允许在局域网/兼容接口配置阶段主动拉取并选择远端模型列表（不发送任何正文或阅读记录），默认折叠明显非对话模型，并在接口不支持或失败时保留手动输入兜底。

## Impact

- 领域层：`app/src/main/java/com/lektvo/reader/domain/assistant/AssistantModels.kt`（或同包新增模型分类与结果类型）
- 数据层：`app/src/main/java/com/lektvo/reader/data/assistant/AssistantClient.kt`
- 界面层：`app/src/main/java/com/lektvo/reader/ui/settings/SettingsViewModel.kt`、`app/src/main/java/com/lektvo/reader/ui/settings/SettingsScreen.kt`
- 单元测试：`app/src/test/java/com/lektvo/reader/data/assistant/AssistantClientTest.kt` 及新增的模型分类单元测试
- 无数据库迁移、无新增第三方依赖、无破坏性变更
