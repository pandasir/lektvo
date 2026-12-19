package com.lektvo.reader.data.db

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.model.ReadingProgress
import com.lektvo.reader.domain.source.Article
import com.lektvo.reader.domain.source.Source
import com.lektvo.reader.domain.source.SourceKind

fun BookEntity.toDomain(): Book {
    val remote = sourceId != null
    return Book(
        id = id,
        title = title,
        author = author,
        sourceFileName = sourceFileName,
        encoding = TextEncoding.entries.firstOrNull { it.name == encoding } ?: TextEncoding.UTF8,
        totalChars = totalChars,
        chapterCount = chapterCount,
        createdAt = createdAt,
        lastOpenedAt = lastOpenedAt,
        sourceId = sourceId,
        sourceBookUrl = sourceBookUrl,
        // 本地书的每一章都在文件里，不存在「部分缓存」；列上的值只对网络书有意义
        cachedChapters = if (remote) cachedChapters else chapterCount,
        coverUrl = coverUrl,
        intro = intro,
        coverTemplate = coverTemplate,
        coverMode = coverMode,
        currentRound = currentRound.coerceAtLeast(1),
        manualSeal = manualSeal,
        hideCoverSeal = hideCoverSeal,
    )
}

fun Book.toEntity(): BookEntity = BookEntity(
    id = id,
    title = title,
    author = author,
    sourceFileName = sourceFileName,
    encoding = encoding.name,
    totalChars = totalChars,
    chapterCount = chapterCount,
    createdAt = createdAt,
    lastOpenedAt = lastOpenedAt,
    sourceId = sourceId,
    sourceBookUrl = sourceBookUrl,
    cachedChapters = cachedChapters,
    coverUrl = coverUrl,
    intro = intro,
    coverTemplate = coverTemplate,
    coverMode = coverMode,
    currentRound = currentRound.coerceAtLeast(1),
    manualSeal = manualSeal,
    hideCoverSeal = hideCoverSeal,
)

fun ChapterEntity.toDomain(): Chapter = Chapter(
    bookId = bookId,
    ordinal = ordinal,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    charCount = charCount,
    remoteUrl = remoteUrl,
)

fun Chapter.toEntity(): ChapterEntity = ChapterEntity(
    bookId = bookId,
    ordinal = ordinal,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    charCount = charCount,
    remoteUrl = remoteUrl,
)

fun ProgressEntity.toDomain(): ReadingProgress = ReadingProgress(
    bookId = bookId,
    chapterOrdinal = chapterOrdinal,
    charOffset = charOffset,
    absoluteChars = absoluteChars,
    updatedAt = updatedAt,
    chapterUrl = chapterUrl,
)

fun ReadingProgress.toEntity(): ProgressEntity = ProgressEntity(
    bookId = bookId,
    chapterOrdinal = chapterOrdinal,
    charOffset = charOffset,
    absoluteChars = absoluteChars,
    updatedAt = updatedAt,
    chapterUrl = chapterUrl,
)

fun SourceEntity.toDomain(): Source = Source(
    url = url,
    kind = SourceKind.entries.firstOrNull { it.name == kind } ?: SourceKind.BOOK,
    name = name,
    group = groupName,
    enabled = enabled,
    needsScript = needsScript,
    ruleJson = ruleJson,
    lastImportedAt = lastImportedAt,
    customOrder = customOrder,
)

fun SourceSummaryRow.toDomain(): Source = Source(
    url = url,
    kind = SourceKind.entries.firstOrNull { it.name == kind } ?: SourceKind.BOOK,
    name = name,
    group = groupName,
    enabled = enabled,
    needsScript = needsScript,
    ruleJson = "",
    lastImportedAt = lastImportedAt,
    customOrder = customOrder,
)

fun Source.toEntity(): SourceEntity = SourceEntity(
    url = url,
    kind = kind.name,
    name = name,
    groupName = group,
    enabled = enabled,
    needsScript = needsScript,
    ruleJson = ruleJson,
    lastImportedAt = lastImportedAt,
    customOrder = customOrder,
)

fun ArticleEntity.toDomain(): Article = Article(
    sourceId = sourceId,
    url = url,
    title = title,
    publishedAt = publishedAt,
    summary = summary,
    imageUrl = imageUrl,
    readAt = readAt,
    fetchedAt = fetchedAt,
)

fun Article.toEntity(): ArticleEntity = ArticleEntity(
    sourceId = sourceId,
    url = url,
    title = title,
    publishedAt = publishedAt,
    summary = summary,
    imageUrl = imageUrl,
    readAt = readAt,
    fetchedAt = fetchedAt,
)
