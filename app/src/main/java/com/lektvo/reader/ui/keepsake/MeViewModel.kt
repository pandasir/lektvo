package com.lektvo.reader.ui.keepsake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.domain.keepsake.MilestoneEventType
import com.lektvo.reader.domain.keepsake.MonthlyReadingSummary
import com.lektvo.reader.domain.keepsake.MonthlyTimelineGroup
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.ReadingStatsSummary
import com.lektvo.reader.domain.keepsake.TimelineEvent
import com.lektvo.reader.domain.model.Book
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth

data class MeUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val availableMonths: List<YearMonth> = listOf(YearMonth.now()),
    val monthly: MonthlyReadingSummary = MonthlyReadingSummary(YearMonth.now()),
    val stats: ReadingStatsSummary = ReadingStatsSummary(),
    val keepsakes: List<ReadingKeepsake> = emptyList(),
    val timeline: List<MonthlyTimelineGroup> = emptyList(),
    val booksById: Map<String, Book> = emptyMap(),
    val loading: Boolean = true,
)

/** 阅历事件点击后的目标入口。 */
sealed interface TimelineDestination {
    data class Keepsake(val bookId: String, val round: Int) : TimelineDestination
    data class BookDetails(val bookId: String) : TimelineDestination
    data class Reader(val bookId: String) : TimelineDestination
}

fun destinationFor(event: TimelineEvent): TimelineDestination = when (event.type) {
    MilestoneEventType.FINISHED -> TimelineDestination.Keepsake(event.bookId, event.round)
    MilestoneEventType.REUNION -> TimelineDestination.BookDetails(event.bookId)
    MilestoneEventType.FIRST_READ,
    MilestoneEventType.LONG_AWAY_RESUME,
    MilestoneEventType.REREAD -> TimelineDestination.Reader(event.bookId)
}

@OptIn(ExperimentalCoroutinesApi::class)
class MeViewModel(container: AppContainer) : ViewModel() {
    private val selectedMonth = MutableStateFlow(YearMonth.now())

    private val monthlyFlow = selectedMonth.flatMapLatest { ym ->
        container.readingKeepsake.observeMonthlySummary(ym)
    }

    private val aggregateFlow = combine(
        container.readingKeepsake.observeStats(),
        container.readingKeepsake.observeAllKeepsakes(),
        container.readingKeepsake.observeTimeline(),
    ) { stats, keepsakes, timeline ->
        Triple(stats, keepsakes, timeline)
    }

    val state: StateFlow<MeUiState> = combine(
        selectedMonth,
        container.readingKeepsake.observeAvailableMonths(),
        monthlyFlow,
        aggregateFlow,
        container.books.observeShelf(),
    ) { month, availableMonths, monthly, aggregate, shelf ->
        val (stats, keepsakes, timeline) = aggregate
        val mergedMonths = (availableMonths + month).distinct().sortedDescending()
        MeUiState(
            selectedMonth = month,
            availableMonths = mergedMonths,
            monthly = monthly,
            stats = stats,
            keepsakes = keepsakes,
            timeline = timeline,
            booksById = shelf.associate { it.book.id to it.book },
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeUiState())

    fun selectMonth(yearMonth: YearMonth) {
        selectedMonth.value = yearMonth
    }

    fun stepMonth(deltaMonths: Long) {
        selectedMonth.value = selectedMonth.value.plusMonths(deltaMonths)
    }
}
