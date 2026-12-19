package dev.renakoni.voicebox.webdav

import android.content.Context
import dev.renakoni.voicebox.AppSettingsRepository.WebDavPriority
import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.core.i18n.UiText
import dev.renakoni.voicebox.core.i18n.errorUi
import dev.renakoni.voicebox.core.i18n.userText
import dev.renakoni.voicebox.studio.StudioVoice
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal data class WebDavStartupCheck(
    val performed: Boolean,
    val summary: WebDavDiffSummary? = null,
    val error: UiText? = null,
)

internal enum class WebDavSyncOutcome { CHANGED, UNCHANGED }

private val SAFE_OBJECT_NAME = Regex("[A-Za-z0-9._-]{1,256}")

internal fun unreferencedObjectNames(manifest: SyncManifest, names: List<String>): List<String> {
    val referenced = manifest.referencedObjectShas()
    return names.filter { name ->
        name !in referenced && SAFE_OBJECT_NAME.matches(name) && name != "." && name != ".."
    }
}

internal data class WebDavConnectionTestResult(
    val ok: Boolean,
    val error: UiText? = null,
)

internal class WebDavSyncManager private constructor(app: Context) {
    private val context = app.applicationContext
    private val lock = Any()
    private val cache = FileHashCache(File(context.filesDir, "voicebag-webdav/hash-cache.json"))
    private val local = LocalSyncData(context, cache)

    fun testConnection(config: WebDavConfig): WebDavConnectionTestResult {
        val base = normalizedBaseUrl(config.url)
            ?: return WebDavConnectionTestResult(false, UiText(R.string.webdav_error_config))
        return try {
            val client = client(base, config)
            webDav { client.testConnection() }
            WebDavConnectionTestResult(true)
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            WebDavConnectionTestResult(
                false,
                error.userText() ?: UiText(R.string.webdav_error_generic),
            )
        }
    }

    fun checkOnColdStart(config: WebDavConfig, selected: Set<WebDavCategory>): WebDavStartupCheck {
        if (!startupCheckDone.compareAndSet(false, true)) return WebDavStartupCheck(performed = false)
        if (selected.isEmpty()) return WebDavStartupCheck(performed = true)
        val base = normalizedBaseUrl(config.url)
            ?: return WebDavStartupCheck(performed = true, error = UiText(R.string.webdav_error_config))
        synchronized(lock) {
            return try {
                val client = client(base, config)
                val remoteBytes = webDav {
                    client.getBytes(WEBDAV_MANIFEST_PATH, WEBDAV_MANIFEST_MAX_BYTES)
                }
                val remote = decode(remoteBytes)
                val snapshot = snapshot(selected)
                val comparison = SyncMerge.compare(snapshot.manifest, remote ?: SyncManifest(), selected)
                WebDavStartupCheck(
                    performed = true,
                    summary = comparison.summary().takeIf { comparison.differs },
                )
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                WebDavStartupCheck(
                    performed = true,
                    error = error.userText() ?: UiText(R.string.webdav_error_generic),
                )
            } finally {
                runCatching { cache.save() }
            }
        }
    }

    fun sync(
        config: WebDavConfig,
        priority: WebDavPriority,
        selected: Set<WebDavCategory>,
        onProgress: (Int?) -> Unit = {},
    ): WebDavSyncOutcome {
        if (selected.isEmpty()) return WebDavSyncOutcome.UNCHANGED
        val base = normalizedBaseUrl(config.url) ?: errorUi(UiText(R.string.webdav_error_config))
        synchronized(lock) {
            try {
                val client = client(base, config)
                val remoteFile = webDav {
                    client.getBytesWithMetadata(WEBDAV_MANIFEST_PATH, WEBDAV_MANIFEST_MAX_BYTES)
                }
                val remoteBytes = remoteFile?.bytes
                val remote = decode(remoteBytes)?.let { manifest ->
                    if (manifest.hasMissingTimestamps()) {
                        manifest.withFallbackTimestamp(remoteFile?.lastModified)
                    } else {
                        manifest
                    }
                }
                val snapshot = snapshot(selected)
                val plan = SyncMerge.plan(snapshot.manifest, remote, priority, selected)
                val revealModels = plan.revealedDefaultVoiceModels()
                if (!hasWork(plan) && priority != WebDavPriority.LOCAL_OVERWRITE) {
                    local.revealDefaultVoices(revealModels)
                    return WebDavSyncOutcome.UNCHANGED
                }
                val session = SyncSession(client, snapshot, plan, remoteBytes, onProgress)
                val outcome = session.run()
                // Do not restore voice visibility when the manifest could not be applied.
                local.revealDefaultVoices(revealModels)
                return outcome
            } finally {
                runCatching { cache.save() }
            }
        }
    }

    private fun client(base: String, config: WebDavConfig): WebDavClient =
        try {
            WebDavClient(base, config.username, config.password)
        } catch (error: IllegalArgumentException) {
            errorUi(UiText(R.string.webdav_error_config))
        }

    private fun snapshot(selected: Set<WebDavCategory>): LocalSyncData.Snapshot =
        try {
            local.buildSnapshot(selected)
        } catch (error: MissingReferenceAudioException) {
            errorUi(UiText(R.string.webdav_error_missing_audio, error.voiceName))
        } catch (error: LocalSyncDataException) {
            errorUi(UiText(R.string.webdav_error_local_data, error.message.orEmpty()))
        } catch (error: IOException) {
            errorUi(UiText(R.string.webdav_error_local_data, error.message.orEmpty()))
        }

    private fun decode(bytes: ByteArray?): SyncManifest? {
        if (bytes == null) return null
        return try {
            SyncManifestCodec.decode(bytes.toString(Charsets.UTF_8).trimStart('\uFEFF'))
        } catch (error: SyncFormatException) {
            errorUi(UiText(R.string.webdav_error_manifest))
        }
    }

    private fun hasWork(plan: WebDavMergePlan): Boolean =
        plan.uploadComponents.isNotEmpty() || plan.downloadComponents.isNotEmpty() ||
            plan.uploadBaseModels.isNotEmpty() || plan.downloadBaseModels.isNotEmpty() ||
            plan.uploadVoices.isNotEmpty() || plan.downloadVoices.isNotEmpty() ||
            plan.uploadModels.isNotEmpty() || plan.downloadModels.isNotEmpty()

    private fun <T> webDav(block: () -> T): T =
        try {
            block()
        } catch (error: WebDavHttpException) {
            when (error.status) {
                401, 403 -> errorUi(UiText(R.string.webdav_error_auth))
                404 -> errorUi(UiText(R.string.webdav_error_not_found))
                405, 501 -> errorUi(UiText(R.string.webdav_error_unsupported))
                507 -> errorUi(UiText(R.string.webdav_error_cloud_full))
                else -> errorUi(UiText(R.string.webdav_error_http, error.status))
            }
        } catch (error: IOException) {
            errorUi(UiText(R.string.webdav_error_network))
        }

    private class ProgressReporter(
        private val totalBytes: Long,
        private val onProgress: (Int?) -> Unit,
    ) {
        private var doneBytes = 0L
        private var lastPercent = -1

        init {
            onProgress(if (totalBytes > 0) 0 else null)
        }

        fun add(bytes: Long) {
            if (totalBytes <= 0) return
            doneBytes = (doneBytes + bytes).coerceIn(0, totalBytes)
            val percent = ((doneBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
            if (percent != lastPercent) {
                lastPercent = percent
                onProgress(percent)
            }
        }

        fun finish() {
            if (totalBytes > 0) {
                lastPercent = 100
                onProgress(100)
            }
        }
    }

    private inner class SyncSession(
        private val client: WebDavClient,
        private val snapshot: LocalSyncData.Snapshot,
        private val plan: WebDavMergePlan,
        private val remoteBytes: ByteArray?,
        onProgress: (Int?) -> Unit,
    ) {
        private val objectSources = LinkedHashMap(snapshot.blobSourcesBySha)
        private val audioPathsBySha = LinkedHashMap(snapshot.audioPathsBySha)
        private val uploadShas = (
            objectShas(plan.uploadVoices, plan.uploadModels) +
                unitShas(plan.uploadComponents + plan.uploadBaseModels)
            ).toSet()
        private val processedUploadShas = HashSet<String>()
        private val stagedModels = LinkedHashMap<String, File>()
        private val stagingRoots = LinkedHashSet<File>()
        private val newReferenceFiles = ArrayList<File>()
        private var dirsReady = false
        private var voicesSaved = false
        private val progress: ProgressReporter

        init {
            val remoteObjects = LinkedHashMap<String, Long>()
            for (voice in plan.downloadVoices) {
                if (voice.hasAudio) remoteObjects.putIfAbsent(voice.audioSha256, voice.audioSize)
            }
            for (model in plan.downloadModels) {
                for (file in model.files) remoteObjects.putIfAbsent(file.sha256, file.size)
            }
            for (unit in plan.downloadComponents + plan.downloadBaseModels) {
                for (file in unit.files) remoteObjects.putIfAbsent(file.sha256, file.size)
            }
            val localObjectShas = snapshot.blobSourcesBySha.keys
            val uploadBytes = uploadShas.sumOf { snapshot.blobSourcesBySha[it]?.length() ?: 0L }
            val downloadBytes = remoteObjects.filterKeys { it !in localObjectShas }.values.sum()
            progress = ProgressReporter(uploadBytes + downloadBytes, onProgress)
        }

        fun run(): WebDavSyncOutcome {
            local.clearStaging()
            try {
                // Local overwrite mirrors checked content from this device and garbage-collects
                // cloud object blobs that are no longer referenced by the final manifest.
                val overwrite = plan.priority == WebDavPriority.LOCAL_OVERWRITE
                val objectNamesBeforeSync = if (overwrite) {
                    webDavCall { client.listFiles(WEBDAV_OBJECTS_PATH) }
                } else emptyList()
                uploadObjects(uploadShas(
                    plan.uploadVoices,
                    plan.uploadModels,
                    plan.uploadComponents + plan.uploadBaseModels,
                ))
                if (!overwrite) {
                    downloadRemote(
                        plan.downloadModels,
                        plan.downloadVoices,
                        plan.downloadComponents + plan.downloadBaseModels,
                    )
                    pruneCloudConflictUnits()
                    applyLocal()
                    if (plan.needsManifestUpload) uploadManifest()
                    progress.finish()
                    return WebDavSyncOutcome.CHANGED
                }
                val staleObjectNames = unreferencedObjectNames(plan.merged, objectNamesBeforeSync)
                val manifestUploaded = plan.needsManifestUpload
                if (!manifestUploaded && staleObjectNames.isEmpty()) {
                    progress.finish()
                    return WebDavSyncOutcome.UNCHANGED
                }
                if (manifestUploaded) uploadManifest() else confirmRemoteManifestUnchanged()
                var objectsDeleted = false
                for (name in staleObjectNames) {
                    if (webDavCall { client.delete("$WEBDAV_OBJECTS_PATH/$name") }) objectsDeleted = true
                }
                progress.finish()
                return if (manifestUploaded || objectsDeleted) {
                    WebDavSyncOutcome.CHANGED
                } else {
                    WebDavSyncOutcome.UNCHANGED
                }
            } catch (error: Throwable) {
                if (!voicesSaved) {
                    newReferenceFiles.forEach { runCatching { it.delete() } }
                }
                throw error
            } finally {
                cleanupStaging()
            }
        }

        private fun objectShas(voices: List<SyncVoice>, models: List<SyncModel>): Set<String> {
            val result = LinkedHashSet<String>()
            for (voice in voices) if (voice.hasAudio) result += voice.audioSha256
            for (model in models) for (file in model.files) result += file.sha256
            return result
        }

        private fun unitShas(units: List<SyncUnit>): Set<String> {
            val result = LinkedHashSet<String>()
            for (unit in units) for (file in unit.files) result += file.sha256
            return result
        }

        private fun uploadShas(
            voices: List<SyncVoice>,
            models: List<SyncModel>,
            units: List<SyncUnit>,
        ): Set<String> = LinkedHashSet<String>().apply {
            addAll(objectShas(voices, models))
            addAll(unitShas(units))
        }

        private fun ensureDirs() {
            if (dirsReady) return
            for (path in listOf("voicebagSync", WEBDAV_ROOT, WEBDAV_OBJECTS_PATH)) {
                webDavCall { client.mkcol(path) }
            }
            dirsReady = true
        }

        private fun uploadObjects(shas: Set<String>) {
            if (shas.isEmpty()) return
            ensureDirs()
            for (sha in shas) {
                if (!processedUploadShas.add(sha)) continue
                val source = snapshot.blobSourcesBySha[sha]
                    ?: errorUi(UiText(R.string.webdav_error_local_data, sha))
                if (!source.isFile) errorUi(UiText(R.string.webdav_error_local_data, source.name))
                val size = source.length()
                val remote = "$WEBDAV_OBJECTS_PATH/$sha"
                val stat = webDavCall { client.head(remote) }
                if (stat.exists && (stat.size == null || stat.size == size)) {
                    progress.add(size)
                    continue
                }
                // Objects are content-addressed and are referenced only after the atomic manifest move.
                // Uploading straight to their final name avoids a slow server-side MOVE per file.
                webDavCall {
                    client.putFile(remote, source, "application/octet-stream") { progress.add(it) }
                }
            }
        }

        private fun downloadRemote(models: List<SyncModel>, voices: List<SyncVoice>, units: List<SyncUnit>) {
            for (model in models) stageModel(model)
            for (voice in voices) ensureRemoteAudio(voice)
            for (unit in units) applyRemoteUnit(unit)
        }

        private fun applyRemoteUnit(unit: SyncUnit) {
            val ordered = unit.files.sortedWith(compareBy<SyncTreeFile>(
                { metadataRank(it.path) },
                { it.path },
            ))
            for (file in ordered) applyRemoteUnitFile(file)
            if (unit.updatedAt <= 0L) return
            // Keep the source's logical modification time so "newest" does not mistake a
            // download on this device for a newer local edit.
            for (file in unit.files) {
                val target = runCatching { local.targetFile(file.root, file.path) }.getOrNull() ?: continue
                if (target.isFile && target.setLastModified(unit.updatedAt)) {
                    cache.record(target, file.sha256)
                }
            }
        }

        private fun metadataRank(path: String): Int = when {
            path == "active.json" || path.endsWith("/active.json") -> 3
            path == ".voicebag-runtime" || path.endsWith("/.voicebag-runtime") -> 2
            path.endsWith(".imported-runtime.json") -> 1
            else -> 0
        }

        private fun applyRemoteUnitFile(file: SyncTreeFile) {
            val target = local.targetFile(file.root, file.path)
            if (target.isDirectory) throw IOException("Cannot replace a directory with a sync file")
            if (matchesExistingFile(target, file)) return
            val parent = target.parentFile ?: throw IOException("Invalid sync file target")
            if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create target directory")
            val temporary = File(parent, ".${target.name}.${UUID.randomUUID().toString().take(8)}.part")
            try {
                val source = objectSources[file.sha256]?.takeIf { source ->
                    source.isFile && source.absoluteFile != target.absoluteFile
                }
                if (source != null) {
                    copyFile(source, temporary)
                    if (temporary.length() != file.size || cache.sha256(temporary) != file.sha256) {
                        errorUi(UiText(R.string.webdav_error_cloud_file))
                    }
                } else {
                    downloadObject(file.sha256, file.size, temporary)
                }
                replaceFile(temporary, target)
                cache.record(target, file.sha256)
                objectSources[file.sha256] = target
            } catch (error: Throwable) {
                runCatching { temporary.delete() }
                throw error
            }
        }

        private fun matchesExistingFile(target: File, file: SyncTreeFile): Boolean {
            if (!target.isFile || target.length() != file.size) return false
            return cache.sha256(target) == file.sha256
        }

        private fun pruneCloudConflictUnits() {
            val conflicts = plan.remoteWonComponents + plan.remoteWonBaseModels
            for (conflict in conflicts) {
                val remotePaths = conflict.remote.files.mapTo(HashSet()) { it.root to it.path }
                for (file in conflict.local.files) {
                    if ((file.root to file.path) in remotePaths) continue
                    val target = runCatching { local.targetFile(file.root, file.path) }.getOrNull() ?: continue
                    if (target.isFile && !target.delete()) {
                        throw IOException("Cannot remove replaced sync file")
                    }
                }
            }
        }

        private fun stageModel(model: SyncModel) {
            val directory = local.stagingDirectoryFor(model.ref)
            stagingRoots += directory.parentFile!!
            for (file in model.files) {
                val target = File(directory, file.path)
                val parent = target.parentFile
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw IOException("Cannot create model staging directory")
                }
                val canonicalDirectory = directory.canonicalFile.toPath()
                if (!target.canonicalFile.toPath().startsWith(canonicalDirectory)) {
                    throw IOException("Invalid model path")
                }
                val source = objectSources[file.sha256]
                if (source != null && source.isFile) {
                    copyFile(source, target)
                } else {
                    downloadObject(file.sha256, file.size, target)
                    objectSources[file.sha256] = target
                }
            }
            stagedModels[model.key] = directory
        }

        private fun ensureRemoteAudio(voice: SyncVoice) {
            if (!voice.hasAudio) return
            val sha = voice.audioSha256
            audioPathsBySha[sha]?.let { path ->
                if (File(path).isFile) return
                audioPathsBySha.remove(sha)
            }
            val target = local.newReferenceFile(voice.audioExtension)
            val source = objectSources[sha]
            try {
                if (source != null && source.isFile) {
                    copyFile(source, target)
                } else {
                    downloadObject(sha, voice.audioSize, target)
                    objectSources[sha] = target
                }
                val actual = cache.sha256(target)
                if (actual != sha) throw IOException("Reference audio hash mismatch")
                cache.record(target, sha)
                audioPathsBySha[sha] = target.absolutePath
                newReferenceFiles += target
            } catch (error: Throwable) {
                runCatching { target.delete() }
                throw error
            }
        }

        private fun downloadObject(sha: String, expectedSize: Long, target: File) {
            try {
                val exists = webDavCall {
                    client.downloadToFile("$WEBDAV_OBJECTS_PATH/$sha", target) { progress.add(it) }
                }
                if (!exists) errorUi(UiText(R.string.webdav_error_cloud_missing))
                if (target.length() != expectedSize || cache.sha256(target) != sha) {
                    target.delete()
                    errorUi(UiText(R.string.webdav_error_cloud_file))
                }
            } catch (error: Throwable) {
                runCatching { target.delete() }
                throw error
            }
        }

        private fun copyFile(source: File, target: File) {
            if (source.canonicalFile == target.canonicalFile) return
            target.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Cannot create target directory") }
            try {
                source.inputStream().buffered(256 * 1024).use { input ->
                    target.outputStream().buffered(256 * 1024).use { output ->
                        input.copyTo(output, 256 * 1024)
                    }
                }
                if (target.length() != source.length()) throw IOException("Copied file length mismatch")
            } catch (error: Throwable) {
                runCatching { target.delete() }
                throw error
            }
        }

        private fun applyLocal() {
            for (model in plan.downloadModels) {
                val staged = stagedModels[model.key]
                    ?: errorUi(UiText(R.string.webdav_error_local_data, model.displayName))
                installModel(model, staged)
            }
            if (!plan.selected.contains(WebDavCategory.VOICES)) return
            val remoteVoiceIds = plan.downloadVoices.map { it.id }.toSet()
            if (remoteVoiceIds.isEmpty()) return
            val finalVoices = plan.merged.voices.map { voice ->
                if (voice.id in remoteVoiceIds) {
                    val audioPath = if (voice.hasAudio) {
                        audioPathsBySha[voice.audioSha256]
                            ?: errorUi(UiText(R.string.webdav_error_local_data, voice.id))
                    } else ""
                    StudioVoice(
                        id = voice.id,
                        name = voice.name,
                        model = voice.model,
                        audioPath = audioPath,
                        audioName = voice.audioName,
                        transcript = voice.transcript,
                        durationMs = voice.durationMs,
                        referenceLanguage = voice.referenceLanguage,
                        communityPreset = false,
                        updatedAt = voice.updatedAt,
                    )
                } else {
                    snapshot.localVoicesById[voice.id]
                        ?: errorUi(UiText(R.string.webdav_error_local_data, voice.id))
                }
            }
            local.saveVoices(finalVoices)
            voicesSaved = true
            local.cleanupReferences(snapshot.voiceAudioPaths.values.toSet(), finalVoices)
        }

        private fun installModel(model: SyncModel, staged: File) {
            val target = local.targetDirectory(model.ref)
            val parent = target.parentFile ?: throw IOException("Invalid model target")
            if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create model directory")
            val old = File(local.stagingRoot(model.ref), "old-${UUID.randomUUID()}")
            var movedOld = false
            try {
                if (target.exists()) {
                    movePath(target, old)
                    movedOld = true
                }
                movePath(staged, target)
            } catch (error: Throwable) {
                if (movedOld && !target.exists()) runCatching { movePath(old, target) }
                throw error
            }
            if (movedOld) runCatching { old.deleteRecursively() }
            for (file in model.files) {
                val installed = File(target, file.path)
                if (!installed.isFile) throw IOException("Installed model file is missing")
                if (model.updatedAt > 0L) installed.setLastModified(model.updatedAt)
                cache.record(installed, file.sha256)
            }
        }

        private fun replaceFile(source: File, target: File) {
            try {
                Files.move(
                    source.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }

        private fun movePath(source: File, target: File) {
            try {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (error: AtomicMoveNotSupportedException) {
                Files.move(source.toPath(), target.toPath())
            }
        }

        private fun confirmRemoteManifestUnchanged() {
            val currentBytes = webDavCall {
                client.getBytes(WEBDAV_MANIFEST_PATH, WEBDAV_MANIFEST_MAX_BYTES)
            }
            if (!sameBytes(currentBytes, remoteBytes)) errorUi(UiText(R.string.webdav_error_conflict))
        }

        private fun uploadManifest() {
            val currentBytes = webDavCall {
                client.getBytes(WEBDAV_MANIFEST_PATH, WEBDAV_MANIFEST_MAX_BYTES)
            }
            if (!sameBytes(currentBytes, remoteBytes)) errorUi(UiText(R.string.webdav_error_conflict))
            ensureDirs()
            val bytes = SyncManifestCodec.encode(plan.merged).toByteArray(Charsets.UTF_8)
            val temporary = "$WEBDAV_ROOT/manifest.${UUID.randomUUID().toString().take(8)}.tmp"
            try {
                webDavCall { client.putBytes(temporary, bytes, "application/json; charset=utf-8") }
                webDavCall { client.move(temporary, WEBDAV_MANIFEST_PATH) }
            } catch (error: Throwable) {
                runCatching { webDavCall { client.delete(temporary) } }
                throw error
            }
        }

        private fun sameBytes(left: ByteArray?, right: ByteArray?): Boolean =
            if (left == null || right == null) left == null && right == null else left.contentEquals(right)

        private fun cleanupStaging() {
            for (root in stagingRoots) runCatching { root.deleteRecursively() }
        }

        private fun <T> webDavCall(block: () -> T): T =
            try {
                block()
            } catch (error: WebDavHttpException) {
                when (error.status) {
                    401, 403 -> errorUi(UiText(R.string.webdav_error_auth))
                    404 -> errorUi(UiText(R.string.webdav_error_not_found))
                    405, 501 -> errorUi(UiText(R.string.webdav_error_unsupported))
                    507 -> errorUi(UiText(R.string.webdav_error_cloud_full))
                    else -> errorUi(UiText(R.string.webdav_error_http, error.status))
                }
            } catch (error: IOException) {
                errorUi(UiText(R.string.webdav_error_network))
            }
    }

    companion object {
        private val startupCheckDone = AtomicBoolean(false)

        @Volatile
        private var instance: WebDavSyncManager? = null

        fun get(context: Context): WebDavSyncManager =
            instance ?: synchronized(this) {
                instance ?: WebDavSyncManager(context).also { instance = it }
            }
    }
}
