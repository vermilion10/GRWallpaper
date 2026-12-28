package dev.grwallpaper.app

import android.content.Context
import android.text.format.DateUtils
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.updatePreferences: DataStore<Preferences> by preferencesDataStore("updates")

class UpdateState(private val context: Context) {
    private val preferences = context.applicationContext.updatePreferences

    val version: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    val automatic = preferences.data.map { it[AUTOMATIC] ?: true }

    var releases by mutableStateOf<List<Release>?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var offered by mutableStateOf<Release?>(null)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set

    suspend fun setAutomatic(value: Boolean) {
        preferences.edit { it[AUTOMATIC] = value }
    }

    suspend fun checkOnOpen() {
        val stored = preferences.data.first()
        val sinceLast = abs(System.currentTimeMillis() - (stored[LAST_CHECK] ?: 0L))
        if (stored[AUTOMATIC] == false || sinceLast < DateUtils.DAY_IN_MILLIS) return
        val latest = fetch()
        if (latest == null) {
            status = null
            return
        }
        if (latest.version != stored[DISMISSED]) offered = latest else rememberCheck()
    }

    suspend fun check() {
        val latest = fetch()
        if (latest != null) offered = latest else if (status == null) status = "You have the latest version."
    }

    suspend fun loadReleases() {
        if (releases == null) fetch()
    }

    suspend fun dismiss() {
        val version = offered?.version ?: return
        offered = null
        preferences.edit { it[DISMISSED] = version }
        rememberCheck()
    }

    suspend fun install(release: Release) {
        val apk = release.apk ?: return
        if (progress != null) return
        progress = 0f
        status = null
        try {
            val file = withContext(Dispatchers.IO) { download(apk) }
            withContext(Dispatchers.IO) { UpdateInstaller.install(context, file) }
            offered = null
        } catch (error: IOException) {
            Log.w(TAG, "Could not download the update", error)
            status = "The update could not be downloaded. Check your connection and free space, then try again."
        } finally {
            progress = null
        }
    }

    private suspend fun rememberCheck() {
        preferences.edit { it[LAST_CHECK] = System.currentTimeMillis() }
    }

    private suspend fun fetch(): Release? {
        if (checking) return null
        checking = true
        status = null
        try {
            val found = withContext(Dispatchers.IO) { Release.parse(open(RELEASES).use { it.inputStream.reader().readText() }) }
            releases = found
            val latest = found.firstOrNull()?.takeIf { it.apk != null && Release.isNewer(it.version, version) }
            if (latest == null) rememberCheck()
            return latest
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not check for updates", error)
            status = "GitHub could not be reached. Check your connection and try again."
            return null
        } finally {
            checking = false
        }
    }

    private suspend fun download(apk: Release.Apk): File {
        val file = File(context.cacheDir, "update.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        open(apk.url).use { connection ->
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: apk.size
            connection.inputStream.use { source ->
                file.outputStream().use { target ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        target.write(buffer, 0, count)
                        hash.update(buffer, 0, count)
                        done += count
                        if (total > 0) progress = (done.toFloat() / total).coerceAtMost(1f)
                    }
                }
            }
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        if (apk.sha256 != null && !actual.equals(apk.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("The download does not match its checksum")
        }
        return file
    }

    private fun open(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.setRequestProperty("User-Agent", "GRWallpaper")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("GitHub answered ${connection.responseCode}")
        }
        return connection
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T = try {
        block(this)
    } finally {
        disconnect()
    }

    companion object {
        const val REPOSITORY = "https://github.com/vermilion10/GRWallpaper"
        private const val RELEASES = "https://api.github.com/repos/vermilion10/GRWallpaper/releases?per_page=20"
        private const val TAG = "GRWallpaper"
        private const val TIMEOUT_MILLIS = 15_000
        private const val BUFFER_BYTES = 64 * 1024
        private val AUTOMATIC = booleanPreferencesKey("automatic")
        private val LAST_CHECK = longPreferencesKey("last_check")
        private val DISMISSED = stringPreferencesKey("dismissed")
    }
}
