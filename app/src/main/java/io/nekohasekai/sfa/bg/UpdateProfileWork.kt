package io.nekohasekai.sfa.bg

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Constraints
import androidx.work.NetworkType
import libbox.Libbox
import io.nekohasekai.sfa.Application
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.database.Settings
import io.nekohasekai.sfa.database.TypedProfile
import java.util.concurrent.TimeUnit
import io.nekohasekai.sfa.utils.RemoteProfileUpdater

class UpdateProfileWork {
    companion object {
        private const val WORK_NAME = "UpdateProfile"
        private const val DEFAULT_INTERVAL_HOURS = 12L

        suspend fun reconfigureUpdater() {
            runCatching {
                reconfigureUpdater0()
            }
        }

        private suspend fun reconfigureUpdater0() {
            val remoteProfiles =
                ProfileManager.list()
                    .filter { it.typed.sourceType == TypedProfile.SourceType.REMOTE_URL || it.typed.type == TypedProfile.Type.Remote }
            if (remoteProfiles.isEmpty()) {
                WorkManager.getInstance(Application.application).cancelUniqueWork(WORK_NAME)
                return
            }

            WorkManager.getInstance(Application.application).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateTask>(DEFAULT_INTERVAL_HOURS, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .build(),
            )
        }
    }

    class UpdateTask(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result {
            var selectedProfileUpdated = false
            val remoteProfiles =
                ProfileManager.list()
                    .filter { it.typed.sourceType == TypedProfile.SourceType.REMOTE_URL || it.typed.type == TypedProfile.Type.Remote }
            if (remoteProfiles.isEmpty()) return Result.success()
            var success = true
            val selectedProfile = Settings.selectedProfile
            for (profile in remoteProfiles) {
                try {
                    when (RemoteProfileUpdater.update(applicationContext, profile)) {
                        is RemoteProfileUpdater.UpdateResult.Updated -> {
                            if (profile.id == selectedProfile) {
                                selectedProfileUpdated = true
                            }
                        }
                        is RemoteProfileUpdater.UpdateResult.NotModified -> {}
                        is RemoteProfileUpdater.UpdateResult.Error -> {
                            success = false
                        }
                    }
                } catch (e: Exception) {
                    success = false
                }
            }
            if (selectedProfileUpdated) {
                runCatching {
                    Libbox.newStandaloneCommandClient().serviceReload()
                }
            }
            return if (success) {
                Result.success()
            } else {
                Result.retry()
            }
        }
    }
}
