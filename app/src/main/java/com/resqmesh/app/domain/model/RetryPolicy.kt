package com.resqmesh.app.domain.model

import kotlin.math.min
import kotlin.math.pow

/**
 * Defines a bounded exponential retry and backoff policy for mesh transmissions.
 *
 * @param maxAttempts Maximum transmission attempts before marking delivery as FAILED.
 * @param baseDelayMillis Initial backoff delay before the first retry in milliseconds.
 * @param maxDelayMillis Ceiling backoff delay in milliseconds.
 * @param backoffMultiplier Exponential multiplier applied to successive retry delays.
 */
data class RetryPolicy(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val baseDelayMillis: Long = DEFAULT_BASE_DELAY_MILLIS,
    val maxDelayMillis: Long = DEFAULT_MAX_DELAY_MILLIS,
    val backoffMultiplier: Double = DEFAULT_MULTIPLIER
) {
    init {
        require(maxAttempts > 0) { "maxAttempts must be > 0 (was $maxAttempts)" }
        require(baseDelayMillis > 0) { "baseDelayMillis must be > 0 (was $baseDelayMillis)" }
        require(maxDelayMillis >= baseDelayMillis) {
            "maxDelayMillis ($maxDelayMillis) must be >= baseDelayMillis ($baseDelayMillis)"
        }
        require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0 (was $backoffMultiplier)" }
    }

    /**
     * Determines whether an operation can be retried given the number of attempts made so far.
     */
    fun canRetry(currentAttempts: Int): Boolean = currentAttempts < maxAttempts

    /**
     * Computes the backoff delay duration in milliseconds for the given attempt index.
     * Attempt 1 -> baseDelayMillis
     * Attempt 2 -> min(maxDelay, baseDelay * multiplier)
     */
    fun calculateDelayMillis(attempt: Int): Long {
        if (attempt <= 1) return baseDelayMillis
        val factor = backoffMultiplier.pow((attempt - 1).toDouble())
        val calculated = (baseDelayMillis * factor).toLong()
        return min(calculated, maxDelayMillis)
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_BASE_DELAY_MILLIS = 5_000L // 5 seconds
        const val DEFAULT_MAX_DELAY_MILLIS = 60_000L // 60 seconds
        const val DEFAULT_MULTIPLIER = 2.0
    }
}
