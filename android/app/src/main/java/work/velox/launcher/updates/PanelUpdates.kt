package work.velox.launcher.updates

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import work.velox.launcher.BuildConfig

sealed interface UpdateStatus {
    data object Disabled : UpdateStatus
    data object UpToDate : UpdateStatus
    data object Incompatible : UpdateStatus
    data object Unavailable : UpdateStatus
    data object Rejected : UpdateStatus
    data object StorageLow : UpdateStatus
    data object OfferChanged : UpdateStatus
    data class Available(val offer: UpdateOffer) : UpdateStatus
    data class Downloaded(val offer: UpdateOffer) : UpdateStatus
}

/** Account-independent signed updates. A staged file is never permission to install. */
class PanelUpdates internal constructor(
    private val feed: () -> ReleaseFeed?,
    private val directory: () -> File,
    private val inspect: (File) -> AppIdentity?,
    private val assets: Assets = GitHubAssets
) {
    suspend fun check(): UpdateStatus = run { channel ->
        val result = channel.check(assets)
        if (result !is UpdateStatus.Available) return@run result
        val staged = directory().resolve("velox.apk")
        if (!staged.isFile) return@run result
        val offer = result.offer
        if (staged.length() == offer.apkSizeBytes &&
            staged.verifiedCopy(offer) { _, _ -> ensureActive() } &&
            channel.matches(offer, inspect(staged))) {
            UpdateStatus.Downloaded(offer)
        } else {
            staged.delete()
            result
        }
    }

    // The installer holds its own private copy by the time this final online check starts.
    internal suspend fun latest(): UpdateStatus = run { it.check(assets) }

    /** Progress runs on IO. Cancelling the caller discards the partial file. */
    suspend fun download(
        offer: UpdateOffer,
        beforeTransfer: () -> Unit = {},
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): UpdateStatus = run { channel ->
        val latest = channel.check(assets)
        if (latest !is UpdateStatus.Available) return@run latest
        if (latest.offer != offer) return@run UpdateStatus.OfferChanged
        ensureActive()
        beforeTransfer()
        val folder = directory()
        if (!folder.isDirectory && !folder.mkdirs()) return@run UpdateStatus.StorageLow
        val partial = File(folder, "velox.partial.apk")
        if (partial.exists() && !partial.delete()) return@run UpdateStatus.StorageLow
        if (folder.usableSpace < offer.apkSizeBytes + 16L * 1024 * 1024) return@run UpdateStatus.StorageLow
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        try {
            partial.outputStream().use { output ->
                assets.read(offer.apkUrl) { source ->
                    source.chunks(offer.apkSizeBytes) { bytes, count ->
                        ensureActive()
                        output.write(bytes, 0, count)
                        digest.update(bytes, 0, count)
                        downloaded += count
                        onProgress(downloaded, offer.apkSizeBytes)
                    }
                }
            }
            ensureActive()
            require(downloaded == offer.apkSizeBytes && digest.digest().hex() == offer.apkSha256)
            require(channel.matches(offer, inspect(partial)))
            ensureActive()
            Files.move(
                partial.toPath(), folder.resolve("velox.apk").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
            UpdateStatus.Downloaded(offer)
        } finally {
            partial.delete()
        }
    }

    private suspend fun run(action: suspend CoroutineScope.(ReleaseFeed) -> UpdateStatus) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    feed()?.let { action(it) } ?: UpdateStatus.Disabled
                } catch (_: IOException) {
                    UpdateStatus.Unavailable
                } catch (_: GeneralSecurityException) {
                    UpdateStatus.Rejected
                } catch (_: IllegalArgumentException) {
                    UpdateStatus.Rejected
                } catch (_: SecurityException) {
                    UpdateStatus.Rejected
                }
            }
        }

    companion object {
        // Settings and scheduled checks can share the same private staging directory.
        private val mutex = Mutex()

        @Suppress("DEPRECATION")
        fun create(
            context: Context,
            repository: String = "iWasifAli/VELOX",
            publicKeyB64: String = "",
            signerSha256: String = ""
        ): PanelUpdates {
            val app = context.applicationContext
            if (BuildConfig.PARKED_PREVIEW) return if (BuildConfig.DEBUG) disabled(app) else createPreview(app)
            val packages = app.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            return PanelUpdates(
                feed = {
                    if (publicKeyB64.isBlank() || signerSha256.isBlank()) null else {
                        val current = try {
                            packages.getPackageInfo(app.packageName, flags)
                        } catch (_: PackageManager.NameNotFoundException) {
                            null
                        }
                        StableFeed(
                            repository, publicKey(publicKeyB64), signerSha256.lowercase(),
                            requireNotNull(current?.identity()), Build.VERSION.SDK_INT,
                            "arm64-v8a" in Build.SUPPORTED_ABIS
                        )
                    }
                },
                directory = { app.cacheDir.resolve("updates") },
                inspect = { file ->
                    val apk = packages.getPackageArchiveInfo(file.absolutePath, flags)
                    apk?.identity()?.takeIf { supportsArm64(file) }
                }
            )
        }

        @Suppress("DEPRECATION")
        internal fun createPreview(context: Context): PanelUpdates {
            require(BuildConfig.PARKED_PREVIEW && !BuildConfig.DEBUG)
            val app = context.applicationContext
            val packages = app.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            fun currentPackage(): PackageInfo? = try {
                packages.getPackageInfo(app.packageName, flags)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            return PanelUpdates(
                feed = {
                    val current = requireNotNull(currentPackage())
                    val identity = requireNotNull(current.identity())
                    val key = publicKey(BuildConfig.PREVIEW_PUBLIC_KEY_B64)
                    val abi = detectPreviewAbi(current.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_ABIS)
                    PreviewFeed(key, identity, Build.VERSION.SDK_INT, abi)
                },
                directory = { app.cacheDir.resolve("updates") },
                inspect = { file ->
                    val current = currentPackage()
                    val abi = detectPreviewAbi(current?.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_ABIS)
                    if (abi == null) null
                    else packages.getPackageArchiveInfo(file.absolutePath, flags)
                        ?.identity()
                        ?.takeIf { supportsAbi(file, abi.abi) }
                }
            )
        }

        internal fun disabled(context: Context): PanelUpdates {
            val app = context.applicationContext
            return PanelUpdates({ null }, { app.cacheDir.resolve("updates") }, { null })
        }
    }
}

internal fun File.verifiedCopy(offer: UpdateOffer, write: (ByteArray, Int) -> Unit): Boolean {
    val digest = MessageDigest.getInstance("SHA-256")
    var size = 0L
    inputStream().use { source ->
        source.chunks(offer.apkSizeBytes) { bytes, count ->
            write(bytes, count)
            digest.update(bytes, 0, count)
            size += count
        }
    }
    return size == offer.apkSizeBytes && digest.digest().hex() == offer.apkSha256
}

private fun PackageInfo.identity(): AppIdentity? {
    val info = applicationInfo ?: return null
    if (info.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 || !splitNames.isNullOrEmpty()) return null
    val certBytes = signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray() ?: return null
    val signer = MessageDigest.getInstance("SHA-256").digest(certBytes).hex()
    return AppIdentity(packageName, versionName ?: return null, longVersionCode, signer, info.minSdkVersion)
}

internal fun supportsAbi(file: File, abi: String): Boolean = ZipFile(file).use { archive ->
    var hasNative = false
    val prefix = "lib/$abi/"
    for (entry in archive.entries()) {
        if (entry.name.startsWith("lib/") && entry.name.endsWith(".so")) {
            if (entry.name.startsWith(prefix)) return@use true
            hasNative = true
        }
    }
    !hasNative
}

internal fun supportsArm64(file: File): Boolean = supportsAbi(file, "arm64-v8a")
