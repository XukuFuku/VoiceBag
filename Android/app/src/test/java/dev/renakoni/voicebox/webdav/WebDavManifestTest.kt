package dev.renakoni.voicebox.webdav

import dev.renakoni.voicebox.AppSettingsRepository.WebDavPriority
import dev.renakoni.voicebox.bridge.ModelRef
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavManifestTest {
    private val audioSha = "a".repeat(64)
    private val fileSha = "b".repeat(64)

    private fun voice(
        id: String,
        name: String = "Voice $id",
        transcript: String = "hello $id",
        audioSha256: String = audioSha,
        updatedAt: Long = 0,
    ) = SyncVoice(
        id = id,
        name = name,
        model = ModelRef("gptsovits", "v4", "official-v4"),
        audioName = "reference.wav",
        audioExtension = "wav",
        audioSha256 = audioSha256,
        audioSize = 1234,
        transcript = transcript,
        durationMs = 2345,
        referenceLanguage = "zh",
        updatedAt = updatedAt,
    )

    private fun model(id: String, marker: String = fileSha, updatedAt: Long = 0): SyncModel = SyncModel(
        ref = ModelRef("gptsovits", "v4", id),
        displayName = "Model $id",
        files = listOf(
            SyncFile("checkpoint-import.json", 10, marker),
            SyncFile("prompt_wav.json", 20, marker),
            SyncFile("prompt_wav/reference.wav", 30, marker),
            SyncFile("tts_models/model.ckpt", 100, marker),
        ),
        updatedAt = updatedAt,
    )

    private fun unit(
        id: String,
        marker: String = fileSha,
        name: String = "Unit $id",
        updatedAt: Long = 0,
    ): SyncUnit = SyncUnit(
        id = id,
        name = name,
        files = listOf(
            SyncTreeFile(SyncFileRoot.EXTERNAL, "RuntimeAssets/$id/config.json", 32, marker),
            SyncTreeFile(SyncFileRoot.NO_BACKUP, "model-runtimes/$id/active.json", 16, marker),
        ),
        updatedAt = updatedAt,
    )

    @Test
    fun manifestRoundTripKeepsAllSyncedFields() {
        val largeUnit = SyncUnit(
            id = "pack:gptsovits:common",
            name = "GPT-SoVITS common resources",
            files = listOf(
                SyncTreeFile(SyncFileRoot.EXTERNAL, "RuntimeAssets/.imported-runtime.json", 16, fileSha),
                SyncTreeFile(SyncFileRoot.EXTERNAL, "RuntimeAssets/config.json", 32, fileSha),
                SyncTreeFile(SyncFileRoot.FILES, "QualcommRuntime/.voicebag-runtime", 8, fileSha),
            ),
            updatedAt = 1_700_000_000_001L,
        )
        val manifest = SyncManifest(
            components = listOf(largeUnit, unit("bridge:gptsovits", updatedAt = 1_700_000_000_002L)),
            baseModels = listOf(unit("base:gptsovits:v2ProPlus:official-v2proplus", updatedAt = 1_700_000_000_003L)),
            voices = listOf(voice("voice-1", updatedAt = 1_700_000_000_004L)),
            models = listOf(model("custom-voice", updatedAt = 1_700_000_000_005L)),
        )

        assertEquals(manifest, SyncManifestCodec.decode(SyncManifestCodec.encode(manifest)))
    }

    @Test
    fun manifestRoundTripSupportsVoiceWithoutReferenceAudio() {
        val manifest = SyncManifest(
            voices = listOf(
                voice("voice-2", transcript = "").copy(
                    audioName = "",
                    audioExtension = "",
                    audioSha256 = "",
                    audioSize = 0,
                ),
            ),
        )

        assertEquals(manifest, SyncManifestCodec.decode(SyncManifestCodec.encode(manifest)))
    }

    @Test
    fun versionOneManifestsRemainReadable() {
        val original = SyncManifest(
            voices = listOf(voice("voice-1")),
            models = listOf(model("custom-voice")),
        )
        val old = JSONObject(SyncManifestCodec.encode(original))
        old.put("schemaVersion", 1)
        old.remove("components")
        old.remove("baseModels")

        assertEquals(original, SyncManifestCodec.decode(old.toString()))
    }

    @Test
    fun olderManifestsWithoutTimestampsRemainReadable() {
        val original = SyncManifest(
            components = listOf(unit("pack:test")),
            voices = listOf(voice("voice-1")),
            models = listOf(model("custom-voice")),
        )
        val old = JSONObject(SyncManifestCodec.encode(original))
        old.put("schemaVersion", 2)
        for (name in listOf("components", "voices", "models")) {
            val array = old.getJSONArray(name)
            for (index in 0 until array.length()) array.getJSONObject(index).remove("updatedAt")
        }

        assertEquals(original, SyncManifestCodec.decode(old.toString()))
    }

    @Test
    fun decodeRejectsUnsupportedSchemaAndWrongTypes() {
        val root = JSONObject(SyncManifestCodec.encode(SyncManifest(voices = listOf(voice("voice-1")))))
        root.put("schemaVersion", WEBDAV_SYNC_SCHEMA + 1)
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(root.toString()) }

        val broken = JSONObject(SyncManifestCodec.encode(SyncManifest(voices = listOf(voice("voice-1")))))
        broken.getJSONArray("voices").getJSONObject(0).put("audioSize", "1234")
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(broken.toString()) }

        val badTimestamp = JSONObject(SyncManifestCodec.encode(SyncManifest(voices = listOf(voice("voice-1")))))
        badTimestamp.getJSONArray("voices").getJSONObject(0).put("updatedAt", "soon")
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(badTimestamp.toString()) }
    }

    @Test
    fun decodeRejectsTraversalMissingFilesAndDuplicates() {
        val withModel = SyncManifest(models = listOf(model("custom-voice")))
        val traversal = SyncManifestCodec.encode(withModel)
            .replace("tts_models/model.ckpt", "tts_models/../../escape")
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(traversal) }

        val missing = SyncManifest(
            models = listOf(model("custom-voice").copy(
                files = listOf(SyncFile("tts_models/model.ckpt", 100, fileSha)),
            )),
        )
        assertThrows(SyncFormatException::class.java) {
            SyncManifestCodec.decode(SyncManifestCodec.encode(missing))
        }

        val duplicate = SyncManifest(voices = listOf(voice("voice-1"), voice("voice-1")))
        assertThrows(SyncFormatException::class.java) {
            SyncManifestCodec.decode(SyncManifestCodec.encode(duplicate))
        }
    }

    @Test
    fun decodeRejectsUnsafeOrDuplicateComponentFiles() {
        val unsafeRoot = JSONObject(SyncManifestCodec.encode(
            SyncManifest(components = listOf(unit("pack:test"))),
        ))
        unsafeRoot.getJSONArray("components").getJSONObject(0)
            .getJSONArray("files").getJSONObject(0).put("root", "cache")
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(unsafeRoot.toString()) }

        val traversal = SyncManifestCodec.encode(
            SyncManifest(components = listOf(unit("pack:test"))),
        ).replace("RuntimeAssets/pack:test/config.json", "RuntimeAssets/../../escape")
        assertThrows(SyncFormatException::class.java) { SyncManifestCodec.decode(traversal) }

        val file = SyncTreeFile(SyncFileRoot.EXTERNAL, "RuntimeAssets/config.json", 32, fileSha)
        val duplicateFile = SyncManifest(
            components = listOf(SyncUnit("pack:test", "Duplicate files", listOf(file, file))),
        )
        assertThrows(SyncFormatException::class.java) {
            SyncManifestCodec.decode(SyncManifestCodec.encode(duplicateFile))
        }

        val duplicateUnit = SyncManifest(components = listOf(unit("pack:test"), unit("pack:test")))
        assertThrows(SyncFormatException::class.java) {
            SyncManifestCodec.decode(SyncManifestCodec.encode(duplicateUnit))
        }
    }

    @Test
    fun comparisonAndPlanUseKazumiStyleOrder() {
        val local = SyncManifest(
            voices = listOf(voice("v1"), voice("v2", transcript = "local transcript")),
            models = listOf(model("model-local", "1".repeat(64)), model("model-both", "2".repeat(64))),
        )
        val remote = SyncManifest(
            voices = listOf(voice("v2", transcript = "remote transcript"), voice("v3")),
            models = listOf(model("model-both", "3".repeat(64)), model("model-remote", "4".repeat(64))),
        )

        val comparison = SyncMerge.compare(local, remote)
        val summary = comparison.summary()
        assertEquals(1, summary[WebDavCategory.VOICES].localOnly)
        assertEquals(1, summary[WebDavCategory.VOICES].remoteOnly)
        assertEquals(1, summary[WebDavCategory.VOICES].conflicts)
        assertEquals(1, summary[WebDavCategory.MODELS].localOnly)
        assertEquals(1, summary[WebDavCategory.MODELS].remoteOnly)
        assertEquals(1, summary[WebDavCategory.MODELS].conflicts)
        assertEquals(0, summary[WebDavCategory.COMPONENTS].localOnly)
        assertTrue(comparison.differs)

        val localPlan = SyncMerge.plan(local, remote, WebDavPriority.LOCAL)
        assertEquals(listOf("v1", "v2", "v3"), localPlan.merged.voices.map { it.id })
        assertEquals("local transcript", localPlan.merged.voices.first { it.id == "v2" }.transcript)
        assertEquals(listOf("model-both", "model-local", "model-remote"), localPlan.merged.models.map { it.key.removePrefix("gptsovits/v4/") })
        assertEquals(listOf("v2"), localPlan.comparison.voices.conflicts.map { it.local.id })
        assertEquals(listOf("v2"), localPlan.comparison.voices.conflicts.map { it.remote.id })
        assertEquals(listOf("v1", "v2"), localPlan.uploadVoices.map { it.id })
        assertEquals(listOf("v1"), localPlan.comparison.voices.localOnly.map { it.id })
        assertEquals(listOf("v3"), localPlan.downloadVoices.map { it.id })
        assertTrue(localPlan.needsManifestUpload)

        val cloudPlan = SyncMerge.plan(local, remote, WebDavPriority.CLOUD)
        assertEquals(listOf("v1", "v2", "v3"), cloudPlan.merged.voices.map { it.id })
        assertEquals("remote transcript", cloudPlan.merged.voices.first { it.id == "v2" }.transcript)
        assertEquals("3".repeat(64), cloudPlan.merged.models.first { it.key.endsWith("/model-both") }.files.first().sha256)
        assertEquals(listOf("v2"), cloudPlan.comparison.voices.conflicts.map { it.local.id })
        assertEquals(listOf("v1"), cloudPlan.uploadVoices.map { it.id })
        assertEquals(listOf("v3", "v2").toSet(), cloudPlan.downloadVoices.map { it.id }.toSet())
    }

    @Test
    fun cloudPriorityDoesNotRewriteManifestWhenCloudOnlyWinsConflicts() {
        val local = SyncManifest(voices = listOf(voice("v1", transcript = "local")))
        val remote = SyncManifest(voices = listOf(voice("v1", transcript = "remote")))

        val cloudPlan = SyncMerge.plan(local, remote, WebDavPriority.CLOUD)

        assertFalse(cloudPlan.needsManifestUpload)
        assertEquals(listOf("v1"), cloudPlan.comparison.voices.conflicts.map { it.remote.id })
        assertTrue(cloudPlan.uploadVoices.isEmpty())
    }

    @Test
    fun localOnlyItemsMakeAnUploadNecessary() {
        val local = SyncManifest(voices = listOf(voice("v1")))
        val plan = SyncMerge.plan(local, null, WebDavPriority.CLOUD)

        assertTrue(plan.needsManifestUpload)
        assertEquals(listOf("v1"), plan.uploadVoices.map { it.id })
        assertEquals(listOf("v1"), plan.merged.voices.map { it.id })
        assertTrue(plan.downloadVoices.isEmpty())
    }

    @Test
    fun unselectedCategoriesDoNotPromptOrUpload() {
        val local = SyncManifest(
            components = listOf(unit("pack:local", "1".repeat(64))),
            baseModels = listOf(unit("base:shared", "2".repeat(64))),
            voices = listOf(voice("v1", transcript = "local transcript")),
            models = listOf(model("model-local", "3".repeat(64))),
        )
        val remote = SyncManifest(
            components = listOf(unit("pack:remote", "4".repeat(64))),
            baseModels = listOf(unit("base:shared", "5".repeat(64), name = "Remote base")),
            voices = listOf(voice("v1", transcript = "remote transcript")),
            models = listOf(model("model-remote", "6".repeat(64))),
        )
        val selected = setOf(WebDavCategory.COMPONENTS, WebDavCategory.VOICES)

        val comparison = SyncMerge.compare(local, remote, selected)
        val summary = comparison.summary()
        assertEquals(listOf(WebDavCategory.COMPONENTS, WebDavCategory.VOICES), summary.categories.keys.toList())
        assertEquals(1, summary[WebDavCategory.COMPONENTS].localOnly)
        assertEquals(1, summary[WebDavCategory.COMPONENTS].remoteOnly)
        assertEquals(1, summary[WebDavCategory.VOICES].conflicts)
        assertTrue(comparison.baseModels.localOnly.isEmpty())
        assertTrue(comparison.baseModels.remoteOnly.isEmpty())
        assertTrue(comparison.baseModels.conflicts.isEmpty())
        assertTrue(comparison.models.localOnly.isEmpty())

        val cloudPlan = SyncMerge.plan(local, remote, WebDavPriority.CLOUD, selected)
        assertEquals(listOf("pack:local", "pack:remote"), cloudPlan.merged.components.map { it.id })
        assertEquals(listOf("v1"), cloudPlan.merged.voices.map { it.id })
        assertEquals("remote transcript", cloudPlan.merged.voices.single().transcript)
        assertEquals(remote.baseModels, cloudPlan.merged.baseModels)
        assertEquals(remote.models, cloudPlan.merged.models)
        assertTrue(cloudPlan.uploadBaseModels.isEmpty())
        assertTrue(cloudPlan.uploadModels.isEmpty())
        assertTrue(cloudPlan.downloadBaseModels.isEmpty())
        assertTrue(cloudPlan.downloadModels.isEmpty())
        assertTrue(cloudPlan.uploadVoices.isEmpty())
        assertEquals(listOf("v1"), cloudPlan.downloadVoices.map { it.id })
    }

    @Test
    fun selectedCategoryWithNoDifferencesHasNoPrompt() {
        val local = SyncManifest(voices = listOf(voice("v1", transcript = "local")))
        val remote = SyncManifest(voices = listOf(voice("v1", transcript = "remote")))
        val selected = setOf(WebDavCategory.MODELS)

        val comparison = SyncMerge.compare(local, remote, selected)
        assertFalse(comparison.differs)
        assertFalse(comparison.summary().hasDifferences)
        assertEquals(listOf(WebDavCategory.MODELS), comparison.summary().categories.keys.toList())
        assertTrue(comparison.summary()[WebDavCategory.MODELS].localOnly == 0 &&
            comparison.summary()[WebDavCategory.MODELS].remoteOnly == 0 &&
            comparison.summary()[WebDavCategory.MODELS].conflicts == 0)

        val plan = SyncMerge.plan(local, remote, WebDavPriority.LOCAL, selected)
        assertTrue(plan.uploadVoices.isEmpty())
        assertEquals(remote.voices, plan.merged.voices)
        assertFalse(plan.needsManifestUpload)
    }

    @Test
    fun newestPriorityResolvesEachConflictIndependently() {
        val local = SyncManifest(
            components = listOf(
                unit("pack:local-newer", marker = "1".repeat(64), updatedAt = 300),
                unit("pack:remote-newer", marker = "2".repeat(64), updatedAt = 100),
            ),
            voices = listOf(
                voice("v-local", transcript = "local", updatedAt = 300),
                voice("v-remote", transcript = "local", updatedAt = 100),
            ),
            models = listOf(
                model("m-local", marker = "3".repeat(64), updatedAt = 300),
                model("m-remote", marker = "4".repeat(64), updatedAt = 100),
            ),
        )
        val remote = SyncManifest(
            components = listOf(
                unit("pack:local-newer", marker = "5".repeat(64), updatedAt = 100),
                unit("pack:remote-newer", marker = "6".repeat(64), updatedAt = 300),
            ),
            voices = listOf(
                voice("v-local", transcript = "remote", updatedAt = 100),
                voice("v-remote", transcript = "remote", updatedAt = 300),
            ),
            models = listOf(
                model("m-local", marker = "7".repeat(64), updatedAt = 100),
                model("m-remote", marker = "8".repeat(64), updatedAt = 300),
            ),
        )

        val plan = SyncMerge.plan(local, remote, WebDavPriority.NEWEST)

        assertEquals(setOf("pack:local-newer"), plan.uploadComponents.map { it.id }.toSet())
        assertEquals(setOf("pack:remote-newer"), plan.downloadComponents.map { it.id }.toSet())
        assertEquals(setOf("pack:remote-newer"), plan.remoteWonComponents.map { it.remote.id }.toSet())
        assertEquals(listOf("v-local"), plan.uploadVoices.map { it.id })
        assertEquals(listOf("v-remote"), plan.downloadVoices.map { it.id })
        assertEquals(listOf("m-local"), plan.uploadModels.map { it.key.removePrefix("gptsovits/v4/") })
        assertEquals(listOf("m-remote"), plan.downloadModels.map { it.key.removePrefix("gptsovits/v4/") })
        assertEquals("local", plan.merged.voices.first { it.id == "v-local" }.transcript)
        assertEquals("remote", plan.merged.voices.first { it.id == "v-remote" }.transcript)
        assertEquals("1".repeat(64), plan.merged.components.first { it.id == "pack:local-newer" }.files.first().sha256)
        assertEquals("6".repeat(64), plan.merged.components.first { it.id == "pack:remote-newer" }.files.first().sha256)
        assertEquals("3".repeat(64), plan.merged.models.first { it.ref.modelId == "m-local" }.files.first().sha256)
        assertEquals("8".repeat(64), plan.merged.models.first { it.ref.modelId == "m-remote" }.files.first().sha256)
        assertTrue(plan.needsManifestUpload)
    }

    @Test
    fun newestPriorityFallsBackToLocalOnTies() {
        val local = SyncManifest(voices = listOf(voice("v1", transcript = "local", updatedAt = 100)))
        val remote = SyncManifest(voices = listOf(voice("v1", transcript = "remote", updatedAt = 100)))
        val tied = SyncMerge.plan(local, remote, WebDavPriority.NEWEST)
        assertEquals("local", tied.merged.voices.single().transcript)
        assertEquals(listOf("v1"), tied.uploadVoices.map { it.id })
        assertTrue(tied.downloadVoices.isEmpty())

        val unknown = SyncMerge.plan(
            local.copy(voices = listOf(voice("v1", transcript = "local"))),
            remote.copy(voices = listOf(voice("v1", transcript = "remote"))),
            WebDavPriority.NEWEST,
        )
        assertEquals("local", unknown.merged.voices.single().transcript)
        assertEquals(listOf("v1"), unknown.uploadVoices.map { it.id })
    }

    @Test
    fun diffSummaryItemsOnlyListChangedEntities() {
        val local = SyncManifest(
            components = listOf(unit("pack:same")),
            voices = listOf(
                voice("v-changed", name = "Changed"),
                voice("v-local", name = "Only here"),
            ),
            models = listOf(model("m-local").copy(displayName = "Local model")),
        )
        val remote = SyncManifest(
            components = listOf(unit("pack:same")),
            baseModels = listOf(unit("base:remote")),
            voices = listOf(voice("v-changed", name = "Changed", transcript = "remote transcript")),
        )

        val summary = SyncMerge.compare(local, remote).summary()
        assertEquals(
            listOf("Only here" to WebDavDiffKind.LOCAL_ONLY, "Changed" to WebDavDiffKind.CONFLICT),
            summary.items.filter { it.category == WebDavCategory.VOICES }.map { it.name to it.kind },
        )
        assertEquals(
            listOf("Local model" to WebDavDiffKind.LOCAL_ONLY),
            summary.items.filter { it.category == WebDavCategory.MODELS }.map { it.name to it.kind },
        )
        assertEquals(
            listOf("Unit base:remote" to WebDavDiffKind.REMOTE_ONLY),
            summary.items.filter { it.category == WebDavCategory.BASE_MODELS }.map { it.name to it.kind },
        )
        assertTrue(summary.items.none { it.category == WebDavCategory.COMPONENTS })
    }

    @Test
    fun fallbackTimestampOnlyFillsMissingEntityTimes() {
        val manifest = SyncManifest(
            components = listOf(unit("pack:missing")),
            voices = listOf(
                voice("with-time", updatedAt = 111),
                voice("without-time"),
            ),
            models = listOf(model("model-missing")),
        )

        assertTrue(manifest.hasMissingTimestamps())
        val filled = manifest.withFallbackTimestamp(999)
        assertEquals(999L, filled.components.single().updatedAt)
        assertEquals(999L, filled.models.single().updatedAt)
        assertEquals(111L, filled.voices.first { it.id == "with-time" }.updatedAt)
        assertEquals(999L, filled.voices.first { it.id == "without-time" }.updatedAt)
        assertFalse(filled.hasMissingTimestamps())
        assertEquals(manifest, manifest.withFallbackTimestamp(null))
        assertEquals(manifest, manifest.withFallbackTimestamp(0))
    }

    @Test
    fun localOverwriteMirrorsCheckedCategoriesAndKeepsUncheckedCloudContent() {
        val local = SyncManifest(
            components = listOf(
                unit("pack:conflict", marker = "1".repeat(64)),
                unit("pack:local-only", marker = "3".repeat(64)),
            ),
            baseModels = listOf(unit("base:local-only", marker = "b".repeat(64))),
            voices = listOf(
                voice("v-conflict", transcript = "local transcript"),
                voice("v-local-only", transcript = "local only"),
            ),
            models = listOf(model("model-local-only", marker = "c".repeat(64))),
        )
        val remote = SyncManifest(
            components = listOf(
                unit("pack:conflict", marker = "2".repeat(64)),
                unit("pack:remote-only", marker = "4".repeat(64)),
            ),
            baseModels = listOf(unit("base:remote-only", marker = "d".repeat(64))),
            voices = listOf(
                voice("v-conflict", transcript = "remote transcript"),
                voice("v-remote-only", transcript = "remote only"),
            ),
            models = listOf(model("model-remote-only", marker = "e".repeat(64))),
        )
        val selected = setOf(WebDavCategory.COMPONENTS, WebDavCategory.VOICES)

        val plan = SyncMerge.plan(local, remote, WebDavPriority.LOCAL_OVERWRITE, selected)

        assertEquals(setOf("pack:conflict", "pack:local-only"), plan.uploadComponents.map { it.id }.toSet())
        assertTrue(plan.downloadComponents.isEmpty())
        assertTrue(plan.remoteWonComponents.isEmpty())
        assertEquals(setOf("pack:conflict", "pack:local-only"), plan.merged.components.map { it.id }.toSet())
        assertEquals("1".repeat(64), plan.merged.components.first { it.id == "pack:conflict" }.files.first().sha256)
        assertEquals(setOf("v-conflict", "v-local-only"), plan.uploadVoices.map { it.id }.toSet())
        assertTrue(plan.downloadVoices.isEmpty())
        assertEquals(setOf("v-conflict", "v-local-only"), plan.merged.voices.map { it.id }.toSet())
        assertEquals("local transcript", plan.merged.voices.first { it.id == "v-conflict" }.transcript)
        assertTrue(plan.uploadBaseModels.isEmpty())
        assertTrue(plan.uploadModels.isEmpty())
        assertTrue(plan.downloadBaseModels.isEmpty())
        assertTrue(plan.downloadModels.isEmpty())
        assertEquals(remote.baseModels, plan.merged.baseModels)
        assertEquals(remote.models, plan.merged.models)
        assertTrue(plan.removesRemoteEntries)
        assertTrue(plan.needsManifestUpload)
    }

    @Test
    fun localOverwriteRemovesCloudOnlyItemsEvenWithoutLocalContent() {
        val local = SyncManifest(voices = emptyList())
        val remote = SyncManifest(voices = listOf(voice("cloud-voice")))

        val plan = SyncMerge.plan(local, remote, WebDavPriority.LOCAL_OVERWRITE)

        assertTrue(plan.merged.voices.isEmpty())
        assertTrue(plan.uploadVoices.isEmpty())
        assertTrue(plan.downloadVoices.isEmpty())
        assertTrue(plan.removesRemoteEntries)
        assertTrue(plan.needsManifestUpload)
    }

    @Test
    fun localOverwriteWithoutDifferencesNeedsNoManifestUpload() {
        val local = SyncManifest(
            components = listOf(unit("pack:same")),
            voices = listOf(voice("v1")),
        )
        val plan = SyncMerge.plan(local, local, WebDavPriority.LOCAL_OVERWRITE)

        assertTrue(plan.uploadComponents.isEmpty())
        assertTrue(plan.uploadVoices.isEmpty())
        assertTrue(plan.downloadComponents.isEmpty())
        assertTrue(plan.downloadVoices.isEmpty())
        assertFalse(plan.removesRemoteEntries)
        assertFalse(plan.needsManifestUpload)
    }

    @Test
    fun referencedObjectHashesCoverUnitsVoicesAndModels() {
        val manifest = SyncManifest(
            components = listOf(unit("pack:refs", marker = "1".repeat(64))),
            baseModels = listOf(unit("base:refs", marker = "2".repeat(64))),
            voices = listOf(voice("voice-refs", audioSha256 = "3".repeat(64))),
            models = listOf(model("model-refs", marker = "4".repeat(64))),
        )

        assertEquals(
            setOf("1".repeat(64), "2".repeat(64), "3".repeat(64), "4".repeat(64)),
            manifest.referencedObjectShas(),
        )
    }

    @Test
    fun unreferencedObjectNamesKeepReferencesAndSkipUnsafeNames() {
        val referenced = "a".repeat(64)
        val orphan = "b".repeat(64)
        val manifest = SyncManifest(components = listOf(unit("pack:refs", marker = referenced)))

        assertEquals(
            listOf(orphan, "legacy.part"),
            unreferencedObjectNames(
                manifest,
                listOf(referenced, orphan, ".", "..", "bad name", "nested/file", "a".repeat(257), "legacy.part"),
            ),
        )
    }

    @Test
    fun unitRevisionIgnoresNameButNotFilesOrRoots() {
        val first = unit("pack:shared")
        val renamed = first.copy(name = "Another display name")
        val changedFile = first.copy(files = first.files.mapIndexed { index, file ->
            if (index == 0) file.copy(sha256 = "c".repeat(64)) else file
        })
        val changedRoot = first.copy(files = first.files.mapIndexed { index, file ->
            if (index == 0) file.copy(root = SyncFileRoot.FILES) else file
        })

        assertEquals(first.revision, renamed.revision)
        assertEquals(first.revision, first.copy(updatedAt = 999).revision)
        assertNotEquals(first.revision, changedFile.revision)
        assertNotEquals(first.revision, changedRoot.revision)
    }

    @Test
    fun revisionIgnoresDisplayNameButNotFiles() {
        val first = model("custom-voice")
        val renamed = first.copy(displayName = "Another display name")
        val changed = first.copy(files = first.files.mapIndexed { index, file ->
            if (index == 0) file.copy(sha256 = "c".repeat(64)) else file
        })

        assertEquals(first.revision, renamed.revision)
        assertEquals(first.revision, first.copy(updatedAt = 999).revision)
        assertNotEquals(first.revision, changed.revision)
        val sampleVoice = voice("voice-timestamp")
        assertEquals(sampleVoice.revision, sampleVoice.copy(updatedAt = 999).revision)
    }

    @Test
    fun cloudPriorityRevealsCloudBackedDefaultVoicesAfterDeletion() {
        val local = SyncManifest(
            models = listOf(
                model("both"),
                model("local-only", marker = "c".repeat(64)),
            ),
        )
        val remote = SyncManifest(
            models = listOf(
                model("both"),
                model("cloud-only", marker = "d".repeat(64)),
            ),
        )

        val cloud = SyncMerge.plan(local, remote, WebDavPriority.CLOUD)
        assertEquals(
            setOf("both", "cloud-only"),
            cloud.revealedDefaultVoiceModels().map { it.modelId }.toSet(),
        )
        assertEquals(listOf("cloud-only"), cloud.downloadModels.map { it.ref.modelId })
        assertTrue(cloud.revealedDefaultVoiceModels().none { it.modelId == "local-only" })

        val localPriority = SyncMerge.plan(local, remote, WebDavPriority.LOCAL)
        assertEquals(
            setOf("cloud-only"),
            localPriority.revealedDefaultVoiceModels().map { it.modelId }.toSet(),
        )
        val overwrite = SyncMerge.plan(local, remote, WebDavPriority.LOCAL_OVERWRITE)
        assertTrue(overwrite.revealedDefaultVoiceModels().isEmpty())
        val voicesOnly = SyncMerge.plan(
            local, remote, WebDavPriority.CLOUD, setOf(WebDavCategory.VOICES),
        )
        assertTrue(voicesOnly.revealedDefaultVoiceModels().isEmpty())
    }

    @Test
    fun newestPriorityRevealsOnlyCloudModelsThatReplaceLocalContent() {
        val local = SyncManifest(
            models = listOf(
                model("local-newer", marker = "c".repeat(64), updatedAt = 200),
                model("remote-newer", marker = "c".repeat(64), updatedAt = 100),
            ),
        )
        val remote = SyncManifest(
            models = listOf(
                model("local-newer", marker = "d".repeat(64), updatedAt = 100),
                model("remote-newer", marker = "d".repeat(64), updatedAt = 200),
            ),
        )

        val plan = SyncMerge.plan(local, remote, WebDavPriority.NEWEST)
        assertEquals(listOf("remote-newer"), plan.downloadModels.map { it.ref.modelId })
        assertEquals(
            setOf("remote-newer"),
            plan.revealedDefaultVoiceModels().map { it.modelId }.toSet(),
        )
    }
}
