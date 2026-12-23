package com.resqmesh.app.gateway.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.resqmesh.app.ResQMeshApplication

/**
 * Background WorkManager worker providing durable, reboot-resilient upload scheduling.
 *
 * Guarantees:
 * - Executes only when NetworkType.CONNECTED is satisfied.
 * - Enqueued with ExistingWorkPolicy.KEEP to prevent overlapping upload loops.
 * - Automatically reschedules on device reboot or process termination.
 * - Uses exponential backoff on transient failures.
 */
class GatewayUploadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ResQMeshApplication
        val uploadManager = app?.gatewayUploadManager ?: return Result.success()

        if (!uploadManager.roleRepository.isGatewayEnabled()) {
            return Result.success()
        }

        return try {
            // Recover any stuck in-flight records before processing
            uploadManager.recoverIncompleteUploads()

            // Execute bounded batch upload
            uploadManager.triggerUploadBatch()

            val remainingPending = uploadManager.outboxRepository.getPendingCount()
            if (remainingPending > 0) {
                // More records remain or are in RETRY_PENDING -> tell WorkManager to retry with backoff
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "resqmesh_gateway_upload_work"
    }
}
