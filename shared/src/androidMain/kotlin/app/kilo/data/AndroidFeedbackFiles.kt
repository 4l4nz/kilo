package app.kilo.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Beta feedback notes and screenshots, in the app's private files under feedback/. */
class AndroidFeedbackFiles(context: Context) : FeedbackFiles {
    private val dir = File(context.applicationContext.filesDir, "feedback").apply { mkdirs() }

    private fun file(name: String): File? = File(dir, name).takeIf { it.parentFile == dir }

    override suspend fun read(name: String): ByteArray? = withContext(Dispatchers.IO) {
        file(name)?.takeIf { it.isFile }?.readBytes()
    }

    override suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val target = file(name) ?: return@withContext
        // Write beside it, then swap in, so a crash mid-write never leaves half an index.
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    override suspend fun delete(name: String) {
        withContext(Dispatchers.IO) { file(name)?.delete() }
    }
}

/** versionName of the installed build, e.g. 0.2.0-beta.1. */
fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
