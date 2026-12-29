package com.audmist.core

/** Every failure the app knows how to explain to the user. */
sealed interface AppError {
    val cause: Throwable?

    data class FileNotFound(override val cause: Throwable? = null) : AppError
    data class PermissionDenied(override val cause: Throwable? = null) : AppError
    data class UnsupportedFormat(override val cause: Throwable? = null) : AppError
    data class CorruptedData(override val cause: Throwable? = null) : AppError
    /** Made by a newer version of the app. */
    data class NewerVersion(override val cause: Throwable? = null) : AppError
    data class NoSpaceLeft(override val cause: Throwable? = null) : AppError
    data class Io(override val cause: Throwable? = null) : AppError
    data class Unexpected(override val cause: Throwable? = null) : AppError
}
