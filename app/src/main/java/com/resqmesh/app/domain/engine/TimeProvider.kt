package com.resqmesh.app.domain.engine

/**
 * Clock abstraction to allow deterministic, time-travel unit testing without sleeps.
 */
fun interface TimeProvider {
    fun currentTimeMillis(): Long
}

/**
 * Production implementation backed by the system wall clock.
 */
class SystemTimeProvider : TimeProvider {
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
