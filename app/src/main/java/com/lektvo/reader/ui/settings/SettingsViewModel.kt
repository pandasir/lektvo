package com.lektvo.reader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.AppearanceMode
import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantException
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val appearance: AppearanceMode = AppearanceMode.SYSTEM,
    val bookCount: Int = 0,
    val storageBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val versionName: String = "",
    val assistantConfig: AssistantConfig = AssistantConfig(),
    val assistantHasApiKey: Boolean = false,
    val assistantStatusMessage: String? = null,
    val assistantTesting: Boolean = false,
    val assistantFetchingModels: Boolean = false,
    val assistantModels: List<String> = emptyList(),
    val assistantModelsCacheKey: String? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()
    private var fetchModelsJob: Job? = null

    init {
        viewModelScope.launch {
            container.settings.appearanceMode.collect { mode ->
                _state.update { it.copy(appearance = mode) }
            }
        }
        viewModelScope.launch {
            container.settings.assistantConfig.collect { config ->
                _state.update {
                    it.copy(
                        assistantConfig = config,
                        assistantHasApiKey = container.assistantSecrets.hasApiKey(),
                    )
                }
            }
        }
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) { container.books.count() }
            val bytes = withContext(Dispatchers.IO) { container.files.storageBytes() }
            val free = withContext(Dispatchers.IO) { container.files.freeBytes() }
            _state.update { it.copy(bookCount = count, storageBytes = bytes, freeBytes = free) }
        }
        _state.update {
            it.copy(
                versionName = readVersionName(),
                assistantHasApiKey = container.assistantSecrets.hasApiKey(),
            )
        }
    }

    fun setAppearance(mode: AppearanceMode) {
        viewModelScope.launch { container.settings.setAppearanceMode(mode) }
    }

    fun setAssistantProvider(kind: AssistantProviderKind) {
        if (_state.value.assistantConfig.providerKind == kind) return
        fetchModelsJob?.cancel()
        fetchModelsJob = null
        viewModelScope.launch {
            container.settings.updateAssistantConfig { it.copy(providerKind = kind, enabled = false) }
            val hint = if (kind == AssistantProviderKind.ON_DEVICE) {
                "已切换为设备端，请开启「启用书童」确认披露后使用"
            } else {
                "已切换为${kind.label}，填写地址后请开启「启用书童」确认披露"
            }
            _state.update {
                it.copy(
                    assistantStatusMessage = hint,
                    assistantFetchingModels = false,
                    assistantModels = emptyList(),
                    assistantModelsCacheKey = null,
                )
            }
        }
    }

    fun saveAssistantEndpoint(endpoint: String, modelName: String) {
        viewModelScope.launch {
            val previous = _state.value.assistantConfig
            val trimmedEndpoint = endpoint.trim()
            val trimmedModel = modelName.trim()
            val endpointChanged = previous.endpoint.trim() != trimmedEndpoint
            container.settings.updateAssistantConfig {
                it.copy(
                    endpoint = trimmedEndpoint,
                    modelName = trimmedModel,
                )
            }
            val msg = if (endpointChanged || !previous.isReadyForRequests()) {
                "已保存服务配置，请开启「启用书童」确认披露后使用"
            } else {
                "已保存服务配置"
            }
            _state.update { it.copy(assistantStatusMessage = msg) }
        }
    }

    fun saveAssistantApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            val msg = if (_state.value.assistantHasApiKey) {
                "未输入新密钥，已保留现有密钥"
            } else {
                "请先输入 API 密钥"
            }
            _state.update { it.copy(assistantStatusMessage = msg) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            container.assistantSecrets.saveApiKey(trimmed)
            val hasKey = container.assistantSecrets.hasApiKey()
            _state.update {
                it.copy(
                    assistantHasApiKey = hasKey,
                    assistantStatusMessage = if (hasKey) "已安全保存密钥" else "保存密钥失败",
                )
            }
        }
    }

    fun clearAssistantApiKey() {
        viewModelScope.launch(Dispatchers.IO) {
            container.assistantSecrets.clearApiKey()
            val hasKey = container.assistantSecrets.hasApiKey()
            _state.update {
                it.copy(
                    assistantHasApiKey = hasKey,
                    assistantStatusMessage = "已清除密钥",
                )
            }
        }
    }

    fun reportAssistantNotice(message: String) {
        _state.update { it.copy(assistantStatusMessage = message) }
    }

    fun confirmAndEnableAssistant() {
        viewModelScope.launch {
            container.settings.confirmAndEnableAssistant()
            _state.update { it.copy(assistantStatusMessage = "书童已启用") }
        }
    }

    fun disableAssistant() {
        viewModelScope.launch {
            container.readingAssistant.cancelAllActive()
            container.settings.disableAssistant()
            _state.update { it.copy(assistantStatusMessage = "书童已停用，离线回顾仍可正常使用") }
        }
    }

    fun disableAndClearAssistantRecords() {
        fetchModelsJob?.cancel()
        fetchModelsJob = null
        viewModelScope.launch {
            container.settings.disableAssistant()
            container.readingAssistant.clearAll()
            _state.update {
                it.copy(
                    assistantStatusMessage = "已停用书童并清理全部生成记录",
                    assistantFetchingModels = false,
                    assistantModels = emptyList(),
                    assistantModelsCacheKey = null,
                )
            }
        }
    }

    fun modelsCacheKey(kind: AssistantProviderKind, endpoint: String): String =
        "${kind.name}|${endpoint.trim().trimEnd('/')}"

    fun fetchAssistantModels(
        endpointOverride: String? = null,
        apiKeyOverride: String? = null,
        onLoaded: () -> Unit = {},
    ) {
        fetchModelsJob?.cancel()
        fetchModelsJob = viewModelScope.launch {
            _state.update { it.copy(assistantFetchingModels = true, assistantStatusMessage = "正在获取模型列表…") }
            val baseConfig = _state.value.assistantConfig
            val config = baseConfig.copy(
                endpoint = endpointOverride?.trim() ?: baseConfig.endpoint,
            )
            val apiKey = apiKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: withContext(Dispatchers.IO) { container.assistantSecrets.readApiKey() }
            try {
                val models = container.assistantClient.fetchModels(config, apiKey)
                val cacheKey = modelsCacheKey(config.providerKind, config.endpoint)
                if (models.isEmpty()) {
                    _state.update {
                        it.copy(
                            assistantFetchingModels = false,
                            assistantModels = emptyList(),
                            assistantModelsCacheKey = null,
                            assistantStatusMessage = "服务未返回可用模型，请手动输入模型名称",
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            assistantFetchingModels = false,
                            assistantModels = models,
                            assistantModelsCacheKey = cacheKey,
                            assistantStatusMessage = "已获取 ${models.size} 个模型",
                        )
                    }
                    onLoaded()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AssistantException) {
                _state.update {
                    it.copy(
                        assistantFetchingModels = false,
                        assistantStatusMessage = e.message ?: "获取模型列表失败，请手动输入模型名称",
                    )
                }
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        assistantFetchingModels = false,
                        assistantStatusMessage = "获取模型列表失败，请手动输入模型名称",
                    )
                }
            }
        }
    }

    fun testAssistantConnection(
        endpointOverride: String? = null,
        modelOverride: String? = null,
        apiKeyOverride: String? = null,
    ) {
        viewModelScope.launch {
            _state.update { it.copy(assistantTesting = true, assistantStatusMessage = "正在检测服务…") }
            val baseConfig = _state.value.assistantConfig
            val config = baseConfig.copy(
                endpoint = endpointOverride?.trim() ?: baseConfig.endpoint,
                modelName = modelOverride?.trim() ?: baseConfig.modelName,
            )
            val apiKey = apiKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: withContext(Dispatchers.IO) { container.assistantSecrets.readApiKey() }
            val result = container.assistantClient.checkAvailability(config, apiKey)
            val message = when (result) {
                is AssistantAvailability.Available -> result.detail
                is AssistantAvailability.Unsupported -> result.reason
                is AssistantAvailability.Unavailable -> result.reason
            }
            val cachedModels = (result as? AssistantAvailability.Available)?.models.orEmpty()
            _state.update {
                it.copy(
                    assistantTesting = false,
                    assistantStatusMessage = message,
                    assistantModels = if (cachedModels.isNotEmpty()) cachedModels else it.assistantModels,
                    assistantModelsCacheKey = if (cachedModels.isNotEmpty()) {
                        modelsCacheKey(config.providerKind, config.endpoint)
                    } else {
                        it.assistantModelsCacheKey
                    },
                )
            }
        }
    }

    private fun readVersionName(): String = runCatching {
        val context = container.appContext
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")
}
