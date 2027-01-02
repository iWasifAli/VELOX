package work.velox.launcher.updates

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.MessageDigest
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
    data object PackageConflict : UpdateStatus
    data object Unavailable : UpdateStatus
    data class Interrupted(val offer: UpdateOffer) : UpdateStatus
    data object Rejected : UpdateStatus
    data class StorageLow(val offer: UpdateOffer) : UpdateStatus
    data object OfferChanged : UpdateStatus
    data class Available(val offer: UpdateOffer) : UpdateStatus
    data class Downloaded(val offer: UpdateOffer) : UpdateStatus
}

// PackageInstaller needs its own copy while the verified APK is still cached.
internal fun UpdateOffer.hasInstallSpace(free: Long) = free >= apkSizeBytes + 16L * 1024 * 1024

internal fun IOException.outOfSpace() = (cause as? ErrnoException)?.errno == OsConstants.ENOSPC

private fun UpdateOffer.stagedStatus(folder: File) =
    if (hasInstallSpace(folder.usableSpace)) UpdateStatus.Downloaded(this) else UpdateStatus.StorageLow(this)

/** Account-independent signed updates. A staged file is never permission to install. */
class PanelUpdates internal constructor(
    private val feed: () -> ReleaseFeed?,
    private val directory: () -> File,
    private val inspect: (File) -> AppIdentity?,
    private val assets: Assets = GitHubAssets
) {
    // The transfer mutex excludes any live writer. Interrupted partial files never resume.
    private fun stagingFolder() = directory().also { folder ->
        folder.resolve("velox.partial.apk").takeIf { it.isFile }?.delete()
    }

    suspend fun check(): UpdateStatus = run { channel ->
        val result = channel.check(assets) { current ->
            // A rolled-back feed can report the running version while a newer download waits.
            // Only remove the exact signed bytes for this channel and APK.
            ensureActive()
            val staged = stagingFolder().resolve("velox.apk")
            try {
                if (staged.isFile && staged.length() == current.apkSizeBytes &&
                    staged.verifiedCopy(current) { _, _ -> ensureActive() }) staged.delete()
            } catch (_: IOException) {
                // Android can evict cache files during the read.
            }
        }
        if (result !is UpdateStatus.Available) return@run result
        ensureActive()
        val folder = stagingFolder()
        val staged = folder.resolve("velox.apk")
        if (!staged.isFile) return@run result
        val offer = result.offer
        val size = staged.length()
        val matches = size == offer.apkSizeBytes && staged.verifiedCopy(offer) { _, _ -> ensureActive() }
        val identity = if (size in 1..MAX_APK_BYTES) inspect(staged) else null
        ensureActive()
        if (matches && channel.matches(offer, identity)) {
            offer.stagedStatus(folder)
        } else {
            // Keep a different pending build through failed transfers in either direction.
            // A bad copy of this exact version can never satisfy the current offer.
            if (identity == null || identity.versionCode == offer.versionCode || !channel.canRetain(identity)) {
                staged.delete()
            }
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
        if (!folder.isDirectory && !folder.mkdirs()) return@run UpdateStatus.StorageLow(offer)
        val partial = File(folder, "velox.partial.apk")
        if (partial.exists() && !partial.delete()) return@run UpdateStatus.StorageLow(offer)
        if (!offer.hasInstallSpace(folder.usableSpace - offer.apkSizeBytes)) return@run UpdateStatus.StorageLow(offer)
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
            // A connection may close with a clean EOF before the promised byte count.
            if (downloaded < offer.apkSizeBytes) return@run UpdateStatus.Interrupted(offer)
            require(downloaded == offer.apkSizeBytes && digest.digest().hex() == offer.apkSha256)
            require(channel.matches(offer, inspect(partial)))
            ensureActive()
            Files.move(
                partial.toPath(), folder.resolve("velox.apk").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
            offer.stagedStatus(folder)
        } catch (failure: IOException) {
            if (failure.outOfSpace()) UpdateStatus.StorageLow(offer)
            else UpdateStatus.Interrupted(offer)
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
            val target by app.installedTarget()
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
                            target != null
                        )
                    }
                },
                directory = { app.cacheDir.resolve("updates") },
                inspect = { file ->
                    val apk = packages.getPackageArchiveInfo(file.absolutePath, flags)
                    apk?.candidate(file, target)
                }
            )
        }

        @Suppress("DEPRECATION")
        internal fun createPreview(context: Context): PanelUpdates {
            require(BuildConfig.PARKED_PREVIEW && !BuildConfig.DEBUG)
            val app = context.applicationContext
            val target by app.installedTarget()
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
                    PreviewFeed(key, identity, Build.VERSION.SDK_INT, target)
                },
                directory = { app.cacheDir.resolve("updates") },
                inspect = { file ->
                    packages.getPackageArchiveInfo(file.absolutePath, flags)?.candidate(file, target)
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

private fun PackageInfo.candidate(file: File, target: UpdateApk?): AppIdentity? {
    val info = applicationInfo ?: return null
    val extract = info.flags and ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS != 0
    return identity()?.takeIf { target?.accepts(file, extract) == true }
}

// First use is in the updater's IO context. Package replacement restarts the process.
private fun Context.installedTarget(): Lazy<UpdateApk?> = lazy {
    val info = applicationInfo
    installedUpdateApk(File(info.sourceDir), info.nativeLibraryDir, Build.SUPPORTED_ABIS,
        Process.is64Bit(), BuildConfig.PARKED_PREVIEW)
}
