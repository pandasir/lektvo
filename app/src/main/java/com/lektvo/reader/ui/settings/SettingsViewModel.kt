package com.lektvo.reader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.AppearanceMode
import kotlinx.coroutines.Dispatchers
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
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.settings.appearanceMode.collect { mode ->
                _state.update { it.copy(appearance = mode) }
            }
        }
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) { container.books.count() }
            val bytes = withContext(Dispatchers.IO) { container.files.storageBytes() }
            val free = withContext(Dispatchers.IO) { container.files.freeBytes() }
            _state.update { it.copy(bookCount = count, storageBytes = bytes, freeBytes = free) }
        }
        _state.update { it.copy(versionName = readVersionName()) }
    }

    fun setAppearance(mode: AppearanceMode) {
        viewModelScope.launch { container.settings.setAppearanceMode(mode) }
    }

    private fun readVersionName(): String = runCatching {
        val context = container.appContext
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")
}
