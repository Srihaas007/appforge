package com.appforge.core.common

/**
 * A discriminated union representing either success (Ok) or failure (Err).
 * Used throughout AppForge for explicit error handling without exceptions.
 */
sealed class Result<out T, out E> {
    data class Ok<out T>(val value: T) : Result<T, Nothing>()
    data class Err<out E>(val error: E) : Result<Nothing, E>()

    val isOk: Boolean get() = this is Ok
    val isErr: Boolean get() = this is Err

    fun <R> map(transform: (T) -> R): Result<R, E> = when (this) {
        is Ok -> Ok(transform(value))
        is Err -> this
    }

    fun <R> mapErr(transform: (E) -> R): Result<T, R> = when (this) {
        is Ok -> this
        is Err -> Err(transform(error))
    }

    fun <R> flatMap(transform: (T) -> Result<R, @UnsafeVariance E>): Result<R, E> = when (this) {
        is Ok -> transform(value)
        is Err -> this
    }

    fun getOrNull(): T? = when (this) {
        is Ok -> value
        is Err -> null
    }

    fun getOrElse(default: @UnsafeVariance T): T = when (this) {
        is Ok -> value
        is Err -> default
    }

    fun getOrThrow(): T = when (this) {
        is Ok -> value
        is Err -> throw IllegalStateException("Result is Err: $error")
    }

    companion object {
        fun <T> success(value: T): Result<T, Nothing> = Ok(value)
        fun <E> failure(error: E): Result<Nothing, E> = Err(error)
    }
}

/**
 * Common error types used across AppForge.
 */
sealed class AppForgeError {
    data class IoError(val message: String, val path: String? = null) : AppForgeError()
    data class CompilationError(val message: String, val diagnostics: List<String> = emptyList()) : AppForgeError()
    data class SigningError(val message: String) : AppForgeError()
    data class PackagingError(val message: String) : AppForgeError()
    data class InstallationError(val message: String, val errorCode: Int? = null) : AppForgeError()
    data class ValidationError(val message: String, val field: String? = null) : AppForgeError()
    data class SecurityError(val message: String) : AppForgeError()
    data class NotFoundError(val resource: String, val id: String) : AppForgeError()
    data class UnknownError(val message: String, val cause: Throwable? = null) : AppForgeError()
}
