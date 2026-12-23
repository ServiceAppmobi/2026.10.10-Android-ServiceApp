package pl.mobilemanagement.izarzadca.receptionist

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Durable, network-constrained cleanup of an AI Receptionist FCM subscription.
 * Credentials and the last confirmed token are retained only until the server
 * confirms removal; WorkManager retries transient failures across process death.
 */
class ReceptionistFcmUnregisterWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            if (ReceptionistApi.retryPendingFcmUnregistration(applicationContext)) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
