package io.nekohasekai.sfa.utils

import android.content.Context
import libbox.Libbox
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.database.Profile
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.database.TypedProfile
import java.util.Date

object RemoteProfileUpdater {
    sealed class UpdateResult {
        object Updated : UpdateResult()
        object NotModified : UpdateResult()
        data class Error(val message: String) : UpdateResult()
    }

    suspend fun update(context: Context, profile: Profile): UpdateResult {
        if (!isRemoteProfile(profile)) {
            return UpdateResult.Error(context.getString(R.string.error_unsupported_format))
        }
        val url =
            profile.typed.sourceUrl?.takeIf { it.isNotBlank() }
                ?: profile.typed.remoteURL.takeIf { it.isNotBlank() }
                ?: return UpdateResult.Error(context.getString(R.string.error_invalid_url))

        profile.typed.sourceType = TypedProfile.SourceType.REMOTE_URL
        profile.typed.sourceUrl = url
        profile.typed.remoteURL = url

        val fetcher = SubscriptionFetcher()
        val result = fetcher.fetch(url, profile.typed.etag, profile.typed.lastModified)
        val now = System.currentTimeMillis()
        when (result) {
            is SubscriptionFetcher.Result.NotModified -> {
                profile.typed.lastFetchedAt = now
                ProfileManager.update(profile)
                return UpdateResult.NotModified
            }
            is SubscriptionFetcher.Result.Error -> {
                return UpdateResult.Error(result.message)
            }
            is SubscriptionFetcher.Result.Success -> {
                val config = result.json
                try {
                    Libbox.checkConfig(config)
                } catch (e: Exception) {
                    return UpdateResult.Error(
                        context.getString(R.string.error_invalid_configuration_ru, e.message ?: ""),
                    )
                }

                ProfileConfigCache.ensureConfigPath(context, profile)
                val file = ProfileConfigCache.configFile(context, profile)
                val previousContent =
                    profile.typed.configCache
                        ?: if (file.exists()) file.readText() else null

                val contentChanged = previousContent != config
                profile.typed.configCache = config
                profile.typed.lastFetchedAt = now
                profile.typed.etag = result.etag
                profile.typed.lastModified = result.lastModified
                if (contentChanged) {
                    profile.typed.lastUpdated = Date(now)
                }

                if (contentChanged || !file.exists()) {
                    ProfileConfigCache.writeConfig(context, profile, config)
                }

                ProfileManager.update(profile)

                return if (contentChanged) UpdateResult.Updated else UpdateResult.NotModified
            }
        }
    }

    private fun isRemoteProfile(profile: Profile): Boolean {
        return profile.typed.sourceType == TypedProfile.SourceType.REMOTE_URL ||
            profile.typed.type == TypedProfile.Type.Remote
    }
}
