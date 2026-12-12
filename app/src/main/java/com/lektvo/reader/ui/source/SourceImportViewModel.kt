package com.lektvo.reader.ui.source

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.ImportSummary
import com.lektvo.reader.data.source.LegadoImport
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 源导入（任务 4.4 ~ 4.7）。
 *
 * 三种入口共用一条导入路径：链接 / 粘贴的 JSON / 本地文件，
 * 差别只在「怎么拿到 InputStream」，解析、判别、去重、统计完全不重复。
 */
class SourceImportViewModel(private val container: AppContainer) : ViewModel() {

    data class UiState(
        val input: String = "",
        val request: LegadoImport.Request? = null,
        val rejection: String? = null,
        val busy: Boolean = false,
        val progress: Int = 0,
        val summary: ImportSummary? = null,
        val error: String? = null,
        val bookCount: Int = 0,
        val rssCount: Int = 0,
    ) {
        val canImport: Boolean
            get() = !busy && rejection == null && (
                request?.supported == true && !request.src.isNullOrBlank() ||
                    input.isNotBlank() && request == null
                )
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        refreshCounts()
    }

    fun onInputChange(text: String) {
        _state.update { it.copy(input = text, request = null, rejection = null, error = null) }
    }

    /** 解析输入：legado 链接 / 直链 / 什么都不像。 */
    fun analyzeInput() {
        val text = _state.value.input.trim()
        if (text.isEmpty()) {
            _state.update { it.copy(request = null, rejection = "请输入链接或 JSON") }
            return
        }

        val parsed = LegadoImport.parse(text)
        if (parsed != null) {
            _state.update { it.copy(request = parsed, rejection = parsed.rejection) }
            return
        }

        if (LegadoImport.isDirectJsonUrl(text)) {
            _state.update {
                it.copy(
                    request = LegadoImport.Request(LegadoImport.Kind.BOOK, text, text),
                    rejection = null,
                )
            }
            return
        }

        _state.update { it.copy(request = null, rejection = null) }
    }

    /** 从 `legado://import/...` 链接进入（Intent 或粘贴）。 */
    fun acceptLink(link: String) {
        val parsed = LegadoImport.parse(link)
        _state.update {
            it.copy(
                input = link,
                request = parsed,
                // 注意不能写 `parsed?.rejection ?: "..."`：
                // 解析成功时 rejection 本身就是 null，会被 elvis 覆盖成错误文案，按钮永远点不动
                rejection = if (parsed == null) "无法识别的链接" else parsed.rejection,
                error = null,
            )
        }
    }

    fun importFromInput() {
        val current = _state.value
        analyzeInput()
        val request = _state.value.request
        val text = current.input.trim()

        when {
            request != null && request.supported && !request.src.isNullOrBlank() -> startImport(
                request = request,
                run = { onProgress -> container.sources.importUrl(request.src!!, onProgress) },
            )

            text.startsWith("{") || text.startsWith("[") -> startImport(
                request = null,
                run = { onProgress -> container.sources.import(text, onProgress) },
            )

            else -> _state.update { it.copy(error = "请输入 legado:// 导入链接、JSON 地址，或直接粘贴 JSON") }
        }
    }

    fun importFromUri(uri: Uri) {
        startImport(
            request = null,
            run = { onProgress ->
                val stream = container.appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("无法读取所选文件")
                stream.use { container.sources.import(it, onProgress) }
            },
        )
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(busy = false) }
    }

    fun clearResult() {
        _state.update { it.copy(summary = null, error = null) }
    }

    private fun startImport(request: LegadoImport.Request?, run: suspend ((Int) -> Unit) -> ImportSummary) {
        if (job?.isActive == true) return
        _state.update {
            it.copy(
                busy = true,
                progress = 0,
                summary = null,
                error = null,
                rejection = request?.rejection,
            )
        }

        job = viewModelScope.launch {
            try {
                val summary = run { done -> _state.update { it.copy(progress = done) } }
                _state.update { it.copy(busy = false, summary = summary) }
                refreshCounts()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(
                        busy = false,
                        error = failure.message ?: failure::class.simpleName,
                    )
                }
            }
        }
    }

    private fun refreshCounts() {
        viewModelScope.launch {
            val books = container.sources.count(SourceKind.BOOK)
            val rss = container.sources.count(SourceKind.RSS)
            _state.update { it.copy(bookCount = books, rssCount = rss) }
        }
    }
}
