package com.nexo.tool.core.mediaandroid

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File

data class AppStorageStats(
    val legacyExportBytes: Long = 0L,
    val legacyExportCount: Int = 0,
    val cacheBytes: Long = 0L,
    val cacheFileCount: Int = 0
)

/**
 * Prevents Android "User Data" bloat by never permanently storing exports inside
 * app-private `Android/data/.../files` and by enforcing strict cleanup + size caps on caches.
 */
object AppStorageManager {

    private const val STALE_MEDIA_CACHE_MS = 4L * 60L * 60L * 1000L // 4 hours
    private const val STALE_TEMP_EXPORT_MS = 60L * 60L * 1000L // 1 hour
    private const val MAX_MEDIA_CACHE_BYTES = 64L * 1024L * 1024L // 64 MB ceiling
    private const val TARGET_MEDIA_CACHE_BYTES = 32L * 1024L * 1024L

    fun inspectStorage(context: Context): AppStorageStats {
        var legacyBytes = 0L
        var legacyCount = 0
        collectLegacyExportFiles(context).forEach { file ->
            legacyBytes += file.length()
            legacyCount++
        }

        var cacheBytes = 0L
        var cacheCount = 0
        collectAppCacheFiles(context.cacheDir).forEach { file ->
            cacheBytes += file.length()
            cacheCount++
        }
        return AppStorageStats(
            legacyExportBytes = legacyBytes,
            legacyExportCount = legacyCount,
            cacheBytes = cacheBytes,
            cacheFileCount = cacheCount
        )
    }

    fun publishFileToPublicMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isAudio: Boolean
    ): Uri {
        val resolver = context.contentResolver
        val relDir = (if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/NexoCut"
        val collection = if (isAudio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(collection, values)
            ?: error("Cannot create MediaStore entry for '$displayName'")
        try {
            val outStream = resolver.openOutputStream(itemUri)
                ?: error("Cannot open MediaStore output stream for '$displayName'")
            outStream.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out, MediaIoHelpers.STREAM_CHUNK_BYTES)
                }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(itemUri, done, null, null)
            sourceFile.delete()
            return itemUri
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    internal fun saveLooseCoverJpgFile(
        context: Context,
        sourceFile: File,
        displayName: String,
        customOutputTreeUri: String?,
        checkCancelled: () -> Unit = {}
    ): Uri? {
        val directCustomDir = MediaIoHelpers.resolveDirectDirectoryFromTreeUri(customOutputTreeUri)
        if (directCustomDir != null) {
            runCatching {
                val dest = MediaIoHelpers.resolveUniqueOutputFile(directCustomDir, displayName)
                sourceFile.copyTo(dest, overwrite = true)
                MediaIoHelpers.scanExportedMediaFile(context, dest, "image/jpeg")
                return Uri.fromFile(dest)
            }
        }
        if (!customOutputTreeUri.isNullOrBlank()) {
            val safUri = runCatching {
                RealMediaExporter.copyFileToSafTree(
                    context = context,
                    sourceFile = sourceFile,
                    treeUri = Uri.parse(customOutputTreeUri),
                    mimeType = "image/jpeg",
                    displayName = displayName,
                    checkCancelled = checkCancelled
                )
            }.getOrNull()
            if (safUri != null) return safUri
        }
        if (MediaIoHelpers.hasAllFilesAccess()) {
            runCatching {
                val picsDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "NexoCut")
                    .apply { mkdirs() }
                if (picsDir.isDirectory && picsDir.canWrite()) {
                    val dest = MediaIoHelpers.resolveUniqueOutputFile(picsDir, displayName)
                    sourceFile.copyTo(dest, overwrite = true)
                    MediaIoHelpers.scanExportedMediaFile(context, dest, "image/jpeg")
                    return Uri.fromFile(dest)
                }
            }
        }
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NexoCut")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(itemUri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out, MediaIoHelpers.STREAM_CHUNK_BYTES) }
            } ?: error("Cannot open MediaStore image output stream")
            resolver.update(itemUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            itemUri
        } catch (_: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            null
        }
    }

    fun migrateLegacyExportsToPublicMedia(context: Context): Int {
        var moved = 0
        val files = collectLegacyExportFiles(context)
        val hasDirect = MediaIoHelpers.hasAllFilesAccess()
        for (file in files) {
            if (!file.isFile) continue
            if (isTempArtifact(file.name)) {
                file.delete()
                continue
            }
            val lower = file.name.lowercase()
            val isAudio = lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
            val mimeType = inferMimeType(lower)
            val ok = runCatching {
                if (hasDirect) {
                    val type = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
                    val publicDir = File(Environment.getExternalStoragePublicDirectory(type), "NexoCut").apply {
                        mkdirs()
                    }
                    val target = MediaIoHelpers.resolveUniqueOutputFile(publicDir, file.name)
                    if (!file.renameTo(target)) {
                        file.inputStream().use { input ->
                            target.outputStream().use { out -> input.copyTo(out, MediaIoHelpers.STREAM_CHUNK_BYTES) }
                        }
                        file.delete()
                    }
                    MediaScannerConnection.scanFile(
                        context.applicationContext,
                        arrayOf(target.absolutePath),
                        arrayOf(mimeType),
                        null
                    )
                } else {
                    publishFileToPublicMediaStore(context, file, file.name, mimeType, isAudio)
                }
            }.isSuccess
            if (ok) moved++
        }
        pruneEmptyLegacyDirs(context)
        return moved
    }

    fun clearLegacyExports(context: Context): Int {
        var deleted = 0
        collectLegacyExportFiles(context).forEach { file ->
            if (file.delete()) deleted++
        }
        pruneEmptyLegacyDirs(context)
        return deleted
    }

    fun clearAllAppCaches(cacheDir: File): Int {
        var deleted = 0
        collectAppCacheFiles(cacheDir).forEach { file ->
            if (file.delete()) deleted++
        }
        return deleted
    }

    fun cleanupCacheOnStartup(
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        mediaCacheMaxAgeMs: Long = STALE_MEDIA_CACHE_MS,
        tempExportMaxAgeMs: Long = STALE_TEMP_EXPORT_MS,
        maxMediaCacheBytes: Long = MAX_MEDIA_CACHE_BYTES,
        targetMediaCacheBytes: Long = minOf(TARGET_MEDIA_CACHE_BYTES, maxMediaCacheBytes)
    ): Int {
        var deleted = 0
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && isTempArtifact(file.name)) {
                if (file.delete()) deleted++
            }
        }

        val mediaCutoff = nowMs - mediaCacheMaxAgeMs
        listOf("nexocut_thumbs", "nexocut_covers").forEach { name ->
            val dir = File(cacheDir, name)
            if (!dir.isDirectory) return@forEach
            dir.listFiles()?.forEach { file ->
                if (file.isFile && (isTempArtifact(file.name) || file.lastModified() < mediaCutoff)) {
                    if (file.delete()) deleted++
                }
            }
        }

        val safDir = File(cacheDir, "saf_export")
        if (safDir.isDirectory) {
            val safCutoff = nowMs - tempExportMaxAgeMs
            safDir.listFiles()?.forEach { file ->
                if (file.isFile && (isTempArtifact(file.name) || file.lastModified() < safCutoff)) {
                    if (file.delete()) deleted++
                }
            }
        }

        // Enforce hard byte ceiling on thumbnail/cover cache so repeated editing never balloons disk use
        val remainingMediaFiles = listOf("nexocut_thumbs", "nexocut_covers")
            .map { File(cacheDir, it) }
            .filter { it.isDirectory }
            .flatMap { it.listFiles()?.filter { f -> f.isFile }.orEmpty() }
            .sortedBy { it.lastModified() }
        var totalBytes = remainingMediaFiles.sumOf { it.length() }
        if (totalBytes > maxMediaCacheBytes) {
            for (file in remainingMediaFiles) {
                if (totalBytes <= targetMediaCacheBytes) break
                val len = file.length()
                if (file.delete()) {
                    totalBytes -= len
                    deleted++
                }
            }
        }
        return deleted
    }

    internal fun legacyRootCandidates(context: Context): List<File> = buildList {
        context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let(::add)
        context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let(::add)
        add(File(context.filesDir, "Movies"))
        add(File(context.filesDir, "Music"))
    }

    private fun collectLegacyExportFiles(context: Context): List<File> =
        legacyRootCandidates(context)
            .filter { it.exists() }
            .flatMap { root -> root.walkTopDown().filter { it.isFile }.toList() }

    private fun collectAppCacheFiles(cacheDir: File): List<File> {
        val out = mutableListOf<File>()
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && isTempArtifact(file.name)) out.add(file)
        }
        listOf("nexocut_thumbs", "nexocut_covers", "saf_export").forEach { name ->
            val dir = File(cacheDir, name)
            if (dir.isDirectory) {
                dir.listFiles()?.filter { it.isFile }?.let(out::addAll)
            }
        }
        return out
    }

    private fun pruneEmptyLegacyDirs(context: Context) {
        legacyRootCandidates(context).forEach { root ->
            val nexoDir = File(root, "NexoCut")
            if (nexoDir.isDirectory && nexoDir.listFiles().isNullOrEmpty()) {
                nexoDir.delete()
            }
        }
    }

    private fun isTempArtifact(name: String): Boolean =
        name.endsWith(".tmp") || name.endsWith(".pcm.tmp") || name.endsWith(".covrtmp")

    private fun inferMimeType(lowerName: String): String = when {
        lowerName.endsWith(".mp3") -> "audio/mpeg"
        lowerName.endsWith(".m4a") || lowerName.endsWith(".aac") -> "audio/mp4"
        lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") -> "image/jpeg"
        lowerName.endsWith(".png") -> "image/png"
        else -> "video/mp4"
    }

    internal data class ExportTarget(
        val desiredFinal: File,
        val tempFile: File,
        val useSafTree: Boolean,
        val usePublicMediaStore: Boolean,
        val customOutputTreeUri: String?
    )

    internal fun prepareExportTarget(
        context: Context,
        desiredName: String,
        isAudio: Boolean,
        customOutputTreeUri: String?,
        requiredBytesEstimate: Long = 0L
    ): ExportTarget {
        val directCustomDir = MediaIoHelpers.resolveDirectDirectoryFromTreeUri(customOutputTreeUri)
        val useSafTree = directCustomDir == null && !customOutputTreeUri.isNullOrBlank()
        val hasDirectAllFiles = MediaIoHelpers.hasAllFilesAccess()
        val usePublicMediaStore = directCustomDir == null && !useSafTree && !hasDirectAllFiles

        val targetDir = when {
            directCustomDir != null -> directCustomDir
            useSafTree || usePublicMediaStore -> File(context.cacheDir, "saf_export").apply { mkdirs() }
            else -> MediaIoHelpers.resolvePreferredOutputDirectory(context, isAudio = isAudio)
        }
        MediaIoHelpers.checkAvailableSpace(targetDir, requiredBytesEstimate)
        val desiredFinal = if (useSafTree || usePublicMediaStore) {
            File(targetDir, desiredName)
        } else {
            MediaIoHelpers.resolveUniqueOutputFile(targetDir, desiredName)
        }
        val tempFile = MediaIoHelpers.createTempWorkingFile(desiredFinal)
        return ExportTarget(
            desiredFinal = desiredFinal,
            tempFile = tempFile,
            useSafTree = useSafTree,
            usePublicMediaStore = usePublicMediaStore,
            customOutputTreeUri = customOutputTreeUri
        )
    }

    internal fun finalizeExportTempFile(
        context: Context,
        target: ExportTarget,
        mimeType: String,
        isAudio: Boolean,
        checkCancelled: () -> Unit = {}
    ): ExportedMediaFile = when {
        target.useSafTree -> {
            val treeUri = Uri.parse(requireNotNull(target.customOutputTreeUri))
            val docUri = RealMediaExporter.copyFileToSafTree(
                context = context,
                sourceFile = target.tempFile,
                treeUri = treeUri,
                mimeType = mimeType,
                displayName = target.desiredFinal.name,
                checkCancelled = checkCancelled
            )
            target.tempFile.delete()
            ExportedMediaFile(location = docUri.toString(), displayName = target.desiredFinal.name)
        }
        target.usePublicMediaStore -> {
            val mediaUri = publishFileToPublicMediaStore(
                context = context,
                sourceFile = target.tempFile,
                displayName = target.desiredFinal.name,
                mimeType = mimeType,
                isAudio = isAudio
            )
            ExportedMediaFile(location = mediaUri.toString(), displayName = target.desiredFinal.name)
        }
        else -> {
            val committed = MediaIoHelpers.commitTempFile(target.tempFile, target.desiredFinal)
            MediaIoHelpers.scanExportedMediaFile(context, committed, mimeType)
            ExportedMediaFile(location = committed.absolutePath, displayName = committed.name)
        }
    }
}
