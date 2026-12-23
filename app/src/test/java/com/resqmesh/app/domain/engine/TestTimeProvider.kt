package com.resqmesh.app.domain.engine

/**
 * Deterministic [TimeProvider] for unit testing.
 * Allows instant time travel without thread sleeps.
 */
class TestTimeProvider(
    var currentTime: Long = 1_000_000L
) : TimeProvider {
    override fun currentTimeMillis(): Long = currentTime

    fun advanceBy(millis: Long) {
        currentTime += millis
    }
}
