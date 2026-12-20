package pl.mobilemanagement.izarzadca.receptionist

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Durable, network-constrained cleanup of an AI Receptionist FCM subscription.
 * The tenant ID identifies an immutable cleanup record, never the active link.
 */
class ReceptionistFcmUnregisterWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val tenantId = inputData.getString("tenant_id")
            ?.takeIf { it.isNotBlank() } ?: return Result.failure()
        return try {
            if (ReceptionistApi.retryPendingFcmUnregistration(applicationContext, tenantId)) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
