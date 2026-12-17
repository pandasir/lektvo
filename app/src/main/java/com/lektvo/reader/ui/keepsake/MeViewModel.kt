package com.lektvo.reader.ui.keepsake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.domain.keepsake.MilestoneEventType
import com.lektvo.reader.domain.keepsake.MonthlyTimelineGroup
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.ReadingStatsSummary
import com.lektvo.reader.domain.keepsake.TimelineEvent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class MeUiState(
    val stats: ReadingStatsSummary = ReadingStatsSummary(),
    val keepsakes: List<ReadingKeepsake> = emptyList(),
    val timeline: List<MonthlyTimelineGroup> = emptyList(),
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

class MeViewModel(container: AppContainer) : ViewModel() {
    val state: StateFlow<MeUiState> = combine(
        container.readingKeepsake.observeStats(),
        container.readingKeepsake.observeAllKeepsakes(),
        container.readingKeepsake.observeTimeline(),
    ) { stats, keepsakes, timeline ->
        MeUiState(
            stats = stats,
            keepsakes = keepsakes,
            timeline = timeline,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeUiState())
}
