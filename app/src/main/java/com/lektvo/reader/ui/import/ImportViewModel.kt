package com.lektvo.reader.ui.import

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.importer.ImportException
import com.lektvo.reader.data.importer.ImportFailure
import com.lektvo.reader.data.importer.ImportPreview
import com.lektvo.reader.data.importer.ImportStage
import com.lektvo.reader.data.importer.PrepareOutcome
import com.lektvo.reader.domain.chapter.ChapterRule
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.encoding.TextEncoding
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChapterText(val title: String, val text: String)

data class ImportUiState(
    val busy: Boolean = false,
    val stage: ImportStage? = null,
    val progress: Float = 0f,
    val fileName: String = "",
    val preview: ImportPreview? = null,
    val title: String = "",
    val author: String = "",
    val ruleId: String? = null,
    val customRegex: String = "",
    val customRegexError: String? = null,
    val failure: ImportFailure? = null,
    val duplicateTitle: String? = null,
    val chapterText: ChapterText? = null,
    val message: String? = null,
)

sealed interface ImportEvent {
    data class Committed(val bookId: String) : ImportEvent
    data object Cancelled : ImportEvent
}

class ImportViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private val eventsChannel = Channel<ImportEvent>(Channel.BUFFERED)
    val events: Flow<ImportEvent> = eventsChannel.receiveAsFlow()

    private var previewJob: kotlinx.coroutines.Job? = null
    private var committing = false
    private var cancelling = false
    private val importer = container.importer
    private val resolver = container.appContext.contentResolver

    val availableRules: List<ChapterRule> = importer.availableRules()

    fun import(uri: Uri) {
        val (name, size) = queryMeta(uri)
        _state.update {
            it.copy(busy = true, failure = null, duplicateTitle = null, fileName = name, progress = 0f)
        }
        previewJob = viewModelScope.launch {
            try {
                val outcome = importer.prepare(
                    fileName = name,
                    expectedSize = size,
                    open = { resolver.openInputStream(uri) ?: error("open failed") },
                    onStage = { stage, progress ->
                        _state.update { it.copy(stage = stage, progress = progress) }
                    },
                )
                when (outcome) {
                    is PrepareOutcome.Ready -> {
                        val preview = outcome.preview
                        _state.update {
                            it.copy(
                                busy = false,
                                stage = null,
                                progress = 1f,
                                preview = preview,
                                title = preview.title,
                                author = preview.author.orEmpty(),
                                ruleId = null,
                            )
                        }
                    }

                    is PrepareOutcome.Duplicate -> _state.update {
                        it.copy(busy = false, stage = null, duplicateTitle = outcome.title)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: ImportException) {
                _state.update { it.copy(busy = false, stage = null, failure = e.failure) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, stage = null, failure = ImportFailure.UNREADABLE) }
            }
        }
    }

    fun changeEncoding(encoding: TextEncoding) {
        if (previewJob?.isActive == true || committing || cancelling) return
        val preview = _state.value.preview ?: return
        if (preview.encoding == encoding) return
        rescan(encoding = encoding)
    }

    fun changeRule(ruleId: String?) {
        if (previewJob?.isActive == true || committing || cancelling) return
        _state.update { it.copy(ruleId = ruleId, customRegexError = null) }
        val rule = ruleId?.let { ChapterRules.byId(it) }
        rescan(rule = rule)
    }

    fun applyCustomRegex(raw: String) {
        if (previewJob?.isActive == true || committing || cancelling) return
        val pattern = raw.trim()
        if (pattern.isEmpty()) {
            _state.update { it.copy(customRegexError = "请输入正则") }
            return
        }
        val regex = runCatching { Regex(pattern) }.getOrNull()
        if (regex == null) {
            _state.update { it.copy(customRegex = raw, customRegexError = "正则语法有误") }
            return
        }
        _state.update { it.copy(customRegex = raw, customRegexError = null, ruleId = CUSTOM_RULE_ID) }
        rescan(rule = ChapterRule(CUSTOM_RULE_ID, "自定义正则", regex))
    }

    fun updateTitle(value: String) { _state.update { it.copy(title = value) } }

    fun updateAuthor(value: String) { _state.update { it.copy(author = value) } }

    fun openChapter(ordinal: Int) {
        if (previewJob?.isActive == true || committing || cancelling) return
        val preview = _state.value.preview ?: return
        val chapter = preview.chapters.getOrNull(ordinal) ?: return
        previewJob = viewModelScope.launch {
            val text = importer.readChapter(preview, ordinal)
            _state.update { it.copy(chapterText = ChapterText(chapter.title, text)) }
        }
    }

    fun dismissChapterText() { _state.update { it.copy(chapterText = null) } }

    fun confirm() {
        if (previewJob?.isActive == true || committing || cancelling) return
        val preview = _state.value.preview ?: return
        committing = true
        val title = _state.value.title.trim().ifEmpty { preview.fileName }
        val author = _state.value.author.trim().ifBlank { null }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val book = importer.commit(preview.copy(title = title, author = author))
            _state.update { it.copy(busy = false) }
            eventsChannel.send(ImportEvent.Committed(book.id))
        }
    }

    fun cancel() {
        if (committing || cancelling) return
        cancelling = true
        viewModelScope.launch {
            previewJob?.cancel()
            previewJob?.join()
            _state.value.preview?.let { importer.discard(it) }
            eventsChannel.send(ImportEvent.Cancelled)
        }
    }

    fun clearFailure() { _state.update { it.copy(failure = null, duplicateTitle = null) } }

    fun dismissMessage() { _state.update { it.copy(message = null) } }

    private fun rescan(encoding: TextEncoding? = null, rule: ChapterRule? = null) {
        val preview = _state.value.preview ?: return
        _state.update { it.copy(busy = true) }
        previewJob = viewModelScope.launch {
            val updated = importer.rescan(
                preview = preview,
                encoding = encoding ?: preview.encoding,
                rule = rule,
            )
            _state.update {
                it.copy(
                    busy = false,
                    preview = updated,
                    message = if (updated.usedFallback) "没有找到可靠的章节标题，已按每 ${ChapterRules.FALLBACK_CHARS_PER_CHAPTER} 字切分" else null,
                )
            }
        }
    }

    private fun queryMeta(uri: Uri): Pair<String, Long?> {
        var name = "imported.txt"
        var size: Long? = null
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.let { name = it }
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        return name to size
    }

    companion object {
        const val CUSTOM_RULE_ID = "custom"
    }
}
