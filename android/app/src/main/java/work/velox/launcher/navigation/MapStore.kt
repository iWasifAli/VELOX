package work.velox.launcher.navigation

import android.content.Context
import androidx.work.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import work.velox.launcher.BuildConfig

internal class MapStore private constructor(context: Context) {
    companion object {
        private var instance: MapStore? = null
        @Synchronized private fun get(context: Context) =
            instance ?: MapStore(context.applicationContext).also { instance = it }
        suspend fun open(context: Context) = withContext(Dispatchers.IO) { get(context) }
    }

    private val catalog = mapCatalog(
        context.assets.open("navigation/catalog.json").bufferedReader().use { it.readText() },
        BuildConfig.VERSION_CODE
    ) { file -> context.assets.open("navigation/$file").use { it.readBytes() } }
    private val directory = File(context.noBackupFilesDir, "regions-v1")
    val offers = catalog.latest()
    val storage = Regions(directory, catalog.map { it.region.entry }.toSet(), BuildConfig.VERSION_CODE)

    fun installed(id: String) = storage.active(id)?.let { entry -> catalog.firstOrNull { it.region.entry == entry } }
    fun unique(id: String) = "offline-map-$id"

    fun download(work: WorkManager, offer: MapOffer) {
        require(offer in offers)
        val task = OneTimeWorkRequestBuilder<RegionDownload>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true).build())
            .setInputData(workDataOf("digest" to offer.region.entry.digest))
            .build()
        work.enqueueUniqueWork(unique(offer.id), ExistingWorkPolicy.KEEP, task)
    }
}

// Keep partial files in internal storage between attempts. Requests never include a panel credential.
class RegionDownload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val maps = MapStore.open(applicationContext)
            val offer = maps.offers.singleOrNull { it.region.entry.digest == inputData.getString("digest") }
                ?: return@withContext Result.failure()
            val context = currentCoroutineContext()
            val source = RegionSource(offer.base, offer.region) { context.isActive && !isStopped }
            maps.storage.install(offer.region, source) { context.isActive && !isStopped }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
