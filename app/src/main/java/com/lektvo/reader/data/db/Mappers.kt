package com.lektvo.reader.data.db

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.model.ReadingProgress

fun BookEntity.toDomain(): Book = Book(
    id = id,
    title = title,
    author = author,
    sourceFileName = sourceFileName,
    encoding = TextEncoding.entries.firstOrNull { it.name == encoding } ?: TextEncoding.UTF8,
    totalChars = totalChars,
    chapterCount = chapterCount,
    createdAt = createdAt,
    lastOpenedAt = lastOpenedAt,
)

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
)

fun ChapterEntity.toDomain(): Chapter = Chapter(
    bookId = bookId,
    ordinal = ordinal,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    charCount = charCount,
)

fun Chapter.toEntity(): ChapterEntity = ChapterEntity(
    bookId = bookId,
    ordinal = ordinal,
    title = title,
    byteStart = byteStart,
    byteLength = byteLength,
    charCount = charCount,
)

fun ProgressEntity.toDomain(): ReadingProgress = ReadingProgress(
    bookId = bookId,
    chapterOrdinal = chapterOrdinal,
    charOffset = charOffset,
    absoluteChars = absoluteChars,
    updatedAt = updatedAt,
)

fun ReadingProgress.toEntity(): ProgressEntity = ProgressEntity(
    bookId = bookId,
    chapterOrdinal = chapterOrdinal,
    charOffset = charOffset,
    absoluteChars = absoluteChars,
    updatedAt = updatedAt,
)
