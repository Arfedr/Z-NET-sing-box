package io.nekohasekai.sfa.utils

import android.content.Context
import io.nekohasekai.sfa.database.Profile
import java.io.File

object ProfileConfigCache {
    fun ensureConfigPath(context: Context, profile: Profile): Boolean {
        if (profile.typed.path.isNotBlank()) {
            return false
        }
        val directory = File(context.filesDir, "profiles").also { it.mkdirs() }
        val file = File(directory, "${profile.id}.json")
        profile.typed.path = file.path
        return true
    }

    fun configFile(context: Context, profile: Profile): File {
        val path = profile.typed.path
        if (path.isNotBlank()) {
            return File(path)
        }
        val directory = File(context.filesDir, "profiles").also { it.mkdirs() }
        return File(directory, "${profile.id}.json")
    }

    fun readConfig(context: Context, profile: Profile): String? {
        val cache = profile.typed.configCache
        val file = configFile(context, profile)
        if (!cache.isNullOrBlank()) {
            if (!file.exists() || file.readText() != cache) {
                file.parentFile?.mkdirs()
                file.writeText(cache)
            }
            return cache
        }
        return if (file.exists()) file.readText() else null
    }

    fun writeConfig(context: Context, profile: Profile, content: String) {
        val file = configFile(context, profile)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }
}
