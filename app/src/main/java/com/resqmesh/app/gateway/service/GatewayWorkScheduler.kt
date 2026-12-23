package com.resqmesh.app.gateway.service

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

interface GatewayWorkScheduler {
    fun scheduleDurableUpload()
    fun cancelDurableUpload()
}

/**
 * Standard WorkManager scheduler enforcing network constraints and unique job execution.
 */
class AndroidGatewayWorkScheduler(
    private val context: Context
) : GatewayWorkScheduler {

    override fun scheduleDurableUpload() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val uploadRequest = OneTimeWorkRequestBuilder<GatewayUploadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                15,
                TimeUnit.SECONDS
            )
            .addTag(TAG_GATEWAY_UPLOAD)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            GatewayUploadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            uploadRequest
        )
    }

    override fun cancelDurableUpload() {
        WorkManager.getInstance(context).cancelUniqueWork(GatewayUploadWorker.UNIQUE_WORK_NAME)
    }

    companion object {
        const val TAG_GATEWAY_UPLOAD = "tag_resqmesh_gateway_upload"
    }
}
