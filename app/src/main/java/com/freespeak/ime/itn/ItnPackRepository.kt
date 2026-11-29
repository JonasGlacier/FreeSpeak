package com.freespeak.ime.itn

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ItnPackState(
    val packs: List<ItnPack> = emptyList(),
    val installed: Map<String, Long> = emptyMap(),
    val activeLanguage: String? = null,
    val queuedLanguages: Set<String> = emptySet(),
    val downloadedBytes: Long? = null,
    val errors: Map<String, String> = emptyMap(),
)

/**
 * Manages built-in (`en`, `zh`) and on-demand downloadable ITN language packs.
 * Network downloads are strictly initiated from the main/settings app (never from the IME service).
 */
class ItnPackRepository(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root = File(appContext.filesDir, "itn").apply { mkdirs() }
    private val diskLock = Any()
    private val queueLock = Any()
    private val operations = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    private val catalogPacksByLanguage: Map<String, ItnPack>
    private val downloadQueue = LinkedHashSet<String>()
    private var workerJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var activeDownloadLanguage: String? = null

    private val mutableState = MutableStateFlow(ItnPackState())
    val state = mutableState.asStateFlow()

    init {
        // Recover any interrupted atomic directory replacement.
        ItnPackCatalog.languages.forEach { language ->
            val destination = File(root, language)
            val backup = File(root, "$language.old")
            if (!destination.exists() && backup.exists()) backup.renameTo(destination)
        }
        val catalog = appContext.assets.open("itn/catalog.json")
            .bufferedReader()
            .use { ItnPackCatalog.parse(it.readText()) }
        catalogPacksByLanguage = catalog.packs.associateBy { it.language }
        evictStalePacks()
        mutableState.value = ItnPackState(
            packs = catalog.packs,
            installed = computeInstalledMap(),
        )
        // Warm built-in English & Chinese packs onto disk asynchronously on startup.
        scope.launch {
            for (lang in ItnPackCatalog.bundledLanguages) {
                runCatching { withInstalled(lang) { _, _ -> true } }
            }
        }
    }

    private fun evictStalePacks() = synchronized(diskLock) {
        for ((language, expected) in catalogPacksByLanguage) {
            val directory = File(root, language)
            if (!directory.exists()) continue
            if (!isDirectoryValidLocked(directory, expected)) {
                directory.deleteRecursively()
            }
        }
    }

    private fun isDirectoryValidLocked(directory: File, expected: ItnPack): Boolean {
        val local = runCatching {
            ItnPackCatalog.parse(File(directory, "pack.json").readText()).packs.single()
        }.getOrNull() ?: return false
        return local.language == expected.language &&
            local.engine == expected.engine &&
            local.revision == expected.revision &&
            expected.files.all { File(directory, it.name).length() == it.bytes }
    }

    private fun computeInstalledMap(): Map<String, Long> = synchronized(diskLock) {
        ItnPackCatalog.languages.mapNotNull { language ->
            val expected = catalogPacksByLanguage[language] ?: return@mapNotNull null
            if (expected.isBundled || isDirectoryValidLocked(File(root, language), expected)) {
                language to expected.diskBytes
            } else {
                null
            }
        }.toMap()
    }

    /**
     * Provides safe access to an installed (or built-in) pack directory.
     * Built-in `en` and `zh` packs are extracted atomically from APK assets if not yet unpacked.
     */
    fun <T> withInstalled(language: String, block: (ItnPack, File) -> T): T? = synchronized(diskLock) {
        val expected = catalogPacksByLanguage[language] ?: return@synchronized null
        val directory = File(root, language)
        if (!isDirectoryValidLocked(directory, expected)) {
            if (!expected.isBundled || !extractBundledPackLocked(expected)) {
                return@synchronized null
            }
        }
        block(expected, directory)
    }

    private fun extractBundledPackLocked(pack: ItnPack): Boolean = runCatching {
        val stage = File(root, "${pack.language}.bundled.tmp")
        stage.deleteRecursively()
        check(stage.mkdirs())
        try {
            for (file in pack.files) {
                appContext.assets.open("itn/${pack.language}/${file.name}").use { input ->
                    File(stage, file.name).outputStream().use { output ->
                        input.copyTo(output, bufferSize = 65536)
                    }
                }
                check(File(stage, file.name).length() == file.bytes) {
                    "Bundled ITN asset size mismatch for ${pack.language}/${file.name}"
                }
            }
            File(stage, "pack.json").writeText(
                ItnPackCatalog.json.encodeToString(ItnPackCatalog(packs = listOf(pack)))
            )
            publishStageLocked(stage, pack.language)
            true
        } finally {
            stage.deleteRecursively()
        }
    }.getOrDefault(false)

    private fun publishStageLocked(stage: File, language: String) {
        val destination = File(root, language)
        val backup = File(root, "$language.old")
        backup.deleteRecursively()
        if (destination.exists()) check(destination.renameTo(backup))
        if (!stage.renameTo(destination)) {
            backup.renameTo(destination)
            error("Could not install ITN pack")
        }
        backup.deleteRecursively()
    }

    /**
     * Enqueues one or more downloadable ITN packs (`de`, `fr`, `es`, `ja`, `ru`, `pt`) in the
     * background. Safe to call repeatedly when users toggle multiple languages in Models → Languages.
     */
    fun enqueueInstall(language: String) {
        val code = language.lowercase(Locale.ROOT).trim()
        if (code !in ItnPackCatalog.downloadableLanguages) return
        val expected = catalogPacksByLanguage[code] ?: return
        val alreadyInstalled = synchronized(diskLock) { isDirectoryValidLocked(File(root, code), expected) }
        if (alreadyInstalled) return

        synchronized(queueLock) {
            if (activeDownloadLanguage == code || code in downloadQueue) return
            downloadQueue.add(code)
            mutableState.value = mutableState.value.copy(
                queuedLanguages = downloadQueue.toSet(),
                errors = mutableState.value.errors - code,
            )
            if (workerJob?.isActive != true) {
                workerJob = scope.launch { drainDownloadQueue() }
            }
        }
    }

    fun enqueueMissingForLanguages(languages: Collection<String>) {
        for (lang in languages) {
            enqueueInstall(lang)
        }
    }

    fun cancelDownload(language: String) {
        val code = language.lowercase(Locale.ROOT).trim()
        synchronized(queueLock) {
            if (downloadQueue.remove(code)) {
                mutableState.value = mutableState.value.copy(queuedLanguages = downloadQueue.toSet())
            }
            if (activeDownloadLanguage == code) {
                activeDownloadJob?.cancel()
            }
        }
    }

    private suspend fun drainDownloadQueue() {
        while (true) {
            val nextLanguage = synchronized(queueLock) {
                val first = downloadQueue.firstOrNull() ?: return
                downloadQueue.remove(first)
                activeDownloadLanguage = first
                mutableState.value = mutableState.value.copy(
                    queuedLanguages = downloadQueue.toSet(),
                )
                first
            }

            val job = scope.launch {
                downloadSinglePack(nextLanguage)
            }
            synchronized(queueLock) {
                activeDownloadJob = job
            }
            job.join()
            synchronized(queueLock) {
                if (activeDownloadLanguage == nextLanguage) activeDownloadLanguage = null
                activeDownloadJob = null
            }
        }
    }

    private suspend fun downloadSinglePack(language: String) = withContext(Dispatchers.IO) {
        operations.withLock {
            val pack = catalogPacksByLanguage[language] ?: return@withLock
            if (pack.isBundled) return@withLock
            if (synchronized(diskLock) { isDirectoryValidLocked(File(root, language), pack) }) {
                mutableState.value = mutableState.value.copy(installed = computeInstalledMap())
                return@withLock
            }

            mutableState.value = mutableState.value.copy(
                activeLanguage = language,
                downloadedBytes = 0L,
                errors = mutableState.value.errors - language,
            )
            val stage = File(root, "${pack.language}.partial")
            stage.deleteRecursively()
            try {
                check(stage.mkdirs())
                var done = 0L
                for (file in pack.files) {
                    withResponse(file.url) { response ->
                        check(response.isSuccessful) { "ITN download failed: HTTP ${response.code}" }
                        check(response.request.url.isHttps) { "ITN download must use HTTPS" }
                        val digest = MessageDigest.getInstance("SHA-256")
                        var bytes = 0L
                        checkNotNull(response.body).byteStream().use { input ->
                            File(stage, file.name).outputStream().use { output ->
                                val buffer = ByteArray(65536)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    bytes += count
                                    check(bytes <= file.bytes) { "ITN file exceeds declared size" }
                                    output.write(buffer, 0, count)
                                    digest.update(buffer, 0, count)
                                    mutableState.value = mutableState.value.copy(downloadedBytes = done + bytes)
                                }
                            }
                        }
                        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                        check(bytes == file.bytes && actualSha == file.sha256) { "ITN file integrity check failed" }
                        done += bytes
                    }
                }
                currentCoroutineContext().ensureActive()
                File(stage, "pack.json").writeText(
                    ItnPackCatalog.json.encodeToString(ItnPackCatalog(packs = listOf(pack)))
                )
                synchronized(diskLock) {
                    publishStageLocked(stage, pack.language)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                mutableState.value = mutableState.value.copy(
                    errors = mutableState.value.errors + (language to (e.message ?: "ITN download failed"))
                )
            } finally {
                stage.deleteRecursively()
                mutableState.value = mutableState.value.copy(
                    activeLanguage = null,
                    downloadedBytes = null,
                    installed = computeInstalledMap(),
                )
            }
        }
    }

    suspend fun delete(language: String) = withContext(Dispatchers.IO) {
        val code = language.lowercase(Locale.ROOT).trim()
        require(code in ItnPackCatalog.downloadableLanguages) { "Built-in language pack cannot be deleted" }
        cancelDownload(code)
        operations.withLock {
            synchronized(diskLock) {
                File(root, "$code.old").deleteRecursively()
                File(root, code).deleteRecursively()
            }
            mutableState.value = mutableState.value.copy(
                errors = mutableState.value.errors - code,
                installed = computeInstalledMap(),
            )
        }
    }

    private suspend fun <T> withResponse(url: String, block: suspend (Response) -> T): T = coroutineScope {
        val call = client.newCall(Request.Builder().url(url).build())
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { block(it) }
        } finally {
            cancellation.cancel()
        }
    }
}
