package com.regentslabs.mobile.viewmodel.stores

import android.net.Uri
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.data.hardware.ModelFileException
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine.ModelDownloadState
import com.regentslabs.mobile.data.hardware.WaitingForWifiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Isolated coordinator owning on-device LiteRT-LM model download, SHA-256 verification,
 * local file import, cancellation, and deletion with per-model generation tokens.
 */
internal class LocalModelDownloadCoordinator(
    private val host: RegentsStoreHost,
) {
    private val deletingModelIds = mutableSetOf<String>()
    private val modelActionGeneration = mutableMapOf<String, Long>()
    private var modelDownloadJob: Job? = null
    private var wifiOnly = false

    val pendingModel: ModelDownloadState?
        get() = host.state.localModelStates.firstOrNull { it.downloading || it.waitingForWifi }

    private fun showModel(next: ModelDownloadState) {
        host.updateState { state ->
            state.copy(localModelStates = state.localModelStates.map { if (it.modelId == next.modelId) next else it })
        }
    }

    fun cancelPendingForShutdown() {
        pendingModel?.let { cancelLocalModelDownload(it.modelId) }
    }

    fun modelConnectionChanged() {
        val model = pendingModel ?: return
        if (model.verifying || model.fromFile) return
        val ready = host.state.networkStatus.readyForModelDownload
        when {
            host.state.preferences.privacyState.cloakLocalOnly -> cancelLocalModelDownload(model.modelId)
            model.downloading && wifiOnly && !ready && modelDownloadJob?.isActive == true -> {
                showModel(model.copy(waitingForWifi = true, statusLabel = "Pausing…"))
                stopModelTransfer()
            }
            model.waitingForWifi && ready && modelDownloadJob == null -> downloadLocalModel(model.modelId)
        }
    }

    private fun nextModelActionGeneration(modelId: String): Long {
        val next = (modelActionGeneration[modelId] ?: 0L) + 1L
        modelActionGeneration[modelId] = next
        return next
    }

    private enum class LocalModelTransferMode {
        DOWNLOAD,
        CHECK,
        IMPORT,
    }

    fun waitForWifiModelDownload(modelId: String) {
        if (modelDownloadJob != null || pendingModel != null || modelId in deletingModelIds ||
            host.state.preferences.privacyState.cloakLocalOnly
        ) return
        val model = host.state.localModelStates.firstOrNull { it.modelId == modelId && !it.hasUsableFile } ?: return
        nextModelActionGeneration(modelId)
        showModel(model.copy(waitingForWifi = true, fromFile = false, transferFailure = null, statusLabel = "Waiting for Wi-Fi"))
        modelConnectionChanged()
    }

    fun downloadLocalModel(
        modelId: String,
        networkPolicy: DownloadNetworkPolicy = DownloadNetworkPolicy.WIFI_ONLY,
    ) {
        if (modelId in deletingModelIds) return
        val model = host.state.localModelStates.firstOrNull { it.modelId == modelId } ?: return
        if (model.hasUsableFile || host.state.preferences.privacyState.cloakLocalOnly) return
        runModelTransfer(model, LocalModelTransferMode.DOWNLOAD, networkPolicy)
    }

    fun checkLocalModel(modelId: String) {
        if (modelId in deletingModelIds) return
        val model = host.state.localModelStates.firstOrNull { it.modelId == modelId && it.installed } ?: return
        runModelTransfer(model, LocalModelTransferMode.CHECK, DownloadNetworkPolicy.WIFI_ONLY)
    }

    fun importLocalModel(modelId: String, uri: Uri) {
        val model = host.state.localModelStates.firstOrNull { it.modelId == modelId }
        if (model == null || pendingModel != null || modelId in deletingModelIds) {
            host.postSnackbar("Reopen Models and choose the file again.")
            return
        }
        runModelTransfer(model, LocalModelTransferMode.IMPORT, DownloadNetworkPolicy.WIFI_ONLY, uri)
    }

    private fun runModelTransfer(
        model: ModelDownloadState,
        mode: LocalModelTransferMode,
        policy: DownloadNetworkPolicy,
        uri: Uri? = null,
    ) {
        val modelId = model.modelId
        if (modelDownloadJob != null || pendingModel?.let { it.modelId != modelId } == true || modelId in deletingModelIds) return
        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId } ?: return
        val engine = host.container.onDeviceInferenceEngine
        wifiOnly = policy == DownloadNetworkPolicy.WIFI_ONLY
        if (mode == LocalModelTransferMode.DOWNLOAD && wifiOnly && !host.state.networkStatus.readyForModelDownload) {
            waitForWifiModelDownload(modelId)
            return
        }
        val replacingCorrupted = mode == LocalModelTransferMode.DOWNLOAD && model.installed && model.installedFailure != null
        nextModelActionGeneration(modelId)
        showModel(model.copy(
            installed = if (replacingCorrupted) false else model.installed,
            installedFailure = if (replacingCorrupted) null else model.installedFailure,
            installedBytes = if (replacingCorrupted) 0L else model.installedBytes,
            downloading = true,
            waitingForWifi = false,
            transferFailure = null,
            fromFile = mode == LocalModelTransferMode.IMPORT,
            verifying = mode == LocalModelTransferMode.CHECK,
            progress = if (mode == LocalModelTransferMode.IMPORT || replacingCorrupted) 0f else model.progress,
            statusLabel = when {
                mode == LocalModelTransferMode.IMPORT -> "Opening file…"
                mode == LocalModelTransferMode.CHECK -> "Verifying SHA-256…"
                replacingCorrupted -> "Clearing corrupted weights…"
                else -> "Connecting…"
            },
        ))
        // Keep ownership through cancellation so a late callback cannot reset another transfer.
        val job = host.scope.launch(start = CoroutineStart.LAZY) {
            val promotedModel = AtomicReference<ModelDownloadState?>(null)
            try {
                when (mode) {
                    LocalModelTransferMode.CHECK -> {
                        showModel(engine.checkInstalledModel(descriptor))
                    }
                    LocalModelTransferMode.IMPORT -> {
                        val importUri = requireNotNull(uri)
                        val installed = engine.importModel(
                            descriptor = descriptor,
                            uri = importUri,
                            onProgress = { progress ->
                                ensureActive()
                                showModel(progress)
                                host.container.notificationCoordinator.updateModelDownloadProgress(
                                    title = "Importing ${descriptor.displayName}",
                                    progressPercent = (progress.progress * 100).toInt(),
                                    statusText = progress.statusLabel,
                                )
                            },
                            onPromoted = promotedModel::set,
                        )
                        showModel(installed)
                    }
                    LocalModelTransferMode.DOWNLOAD -> {
                        if (replacingCorrupted) {
                            val preDelete = withContext(Dispatchers.IO) {
                                engine.deleteInstalledModel(modelId)
                            }
                            if (!preDelete.primaryWeightsRemoved) {
                                throw ModelFileException(
                                    preDelete.failureMessage ?: "Could not remove corrupted model before re-downloading."
                                )
                            }
                            ensureActive()
                        }
                        engine.downloadModel(
                            descriptor = descriptor,
                            networkPolicy = policy,
                            onPromoted = promotedModel::set,
                        ).collect { progress ->
                            ensureActive()
                            showModel(progress)
                            host.container.notificationCoordinator.updateModelDownloadProgress(
                                title = "Downloading ${descriptor.displayName}",
                                progressPercent = (progress.progress * 100).toInt(),
                                statusText = progress.statusLabel,
                            )
                        }
                    }
                }
                host.postSnackbar("Verified ${descriptor.displayName}")
            } catch (e: Exception) {
                val promoted = promotedModel.get()
                val cancelled = !isActive || e is CancellationException
                val next = if (promoted != null) {
                    promoted
                } else {
                    val saved = withContext(NonCancellable + Dispatchers.IO) { engine.inspectState(descriptor) }
                    val wait = if (cancelled) pendingModel?.waitingForWifi == true else e is WaitingForWifiException
                    when {
                        wait && !saved.hasUsableFile -> saved.copy(waitingForWifi = true, statusLabel = "Waiting for Wi-Fi")
                        cancelled && mode == LocalModelTransferMode.IMPORT -> model
                        cancelled -> saved
                        mode == LocalModelTransferMode.IMPORT -> {
                            val reason = (e as? ModelFileException)?.message ?: "Could not read or save the file. Check access and storage."
                            val previous = saved.failure ?: "Existing model kept."
                            saved.copy(fromFile = true, transferFailure = if (saved.installed) "$reason $previous" else reason)
                        }
                        saved.installedFailure != null -> saved.copy(
                            transferFailure = combineModelFailure(e.message, saved.installedFailure),
                        )
                        saved.failure != null -> saved
                        mode == LocalModelTransferMode.CHECK &&
                            e.message?.startsWith(OnDeviceInferenceEngine.CHECKSUM_MISMATCH) == true -> {
                            saved.copy(
                                installedFailure = OnDeviceInferenceEngine.CHECKSUM_MISMATCH,
                                transferFailure = e.message,
                            )
                        }
                        else -> saved.copy(transferFailure = e.message ?: "Model operation failed.")
                    }
                }
                showModel(next)
                if (promoted != null) {
                    host.postSnackbar("Verified ${descriptor.displayName}")
                }
                if (e is CancellationException) throw e
            } finally {
                host.container.notificationCoordinator.clearModelDownloadProgress()
                modelDownloadJob = null
                if (!isActive) modelConnectionChanged()
            }
        }
        modelDownloadJob = job
        job.start()
    }

    private fun stopModelTransfer() {
        modelDownloadJob?.cancel()
        host.container.onDeviceInferenceEngine.cancelActiveDownload()
    }

    fun cancelLocalModelDownload(modelId: String) {
        val current = pendingModel?.takeIf { it.modelId == modelId } ?: return
        if (current.downloading) {
            showModel(current.copy(waitingForWifi = false, statusLabel = "Stopping…"))
            stopModelTransfer()
        } else {
            val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId } ?: return
            val gen = nextModelActionGeneration(modelId)
            showModel(current.copy(waitingForWifi = false, statusLabel = "Cancelling…"))
            host.scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    host.container.onDeviceInferenceEngine.inspectState(descriptor)
                }
                if (modelActionGeneration[modelId] == gen && pendingModel?.modelId != modelId) {
                    showModel(saved)
                }
            }
        }
    }

    fun deleteLocalModel(modelId: String) {
        if (pendingModel?.modelId == modelId || modelId in deletingModelIds) return
        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId } ?: return
        val current = host.state.localModelStates.firstOrNull { it.modelId == modelId } ?: return
        val gen = nextModelActionGeneration(modelId)
        deletingModelIds += modelId
        showModel(current.copy(downloading = false, waitingForWifi = false, transferFailure = null, statusLabel = "Removing…"))
        host.scope.launch {
            var deleteResult: OnDeviceInferenceEngine.DeleteModelResult? = null
            var inspectedState: OnDeviceInferenceEngine.ModelDownloadState? = null
            var failure: Throwable? = null
            try {
                val (result, inspected) = withContext(Dispatchers.IO) {
                    val engine = host.container.onDeviceInferenceEngine
                    val del = engine.deleteInstalledModel(modelId)
                    del to engine.inspectState(descriptor)
                }
                deleteResult = result
                inspectedState = inspected
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                failure = e
                inspectedState = withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { host.container.onDeviceInferenceEngine.inspectState(descriptor) }.getOrNull()
                }
            } finally {
                deletingModelIds -= modelId
            }
            if (modelActionGeneration[modelId] == gen) {
                val (next, snackbar) = resolveDeleteModelOutcome(
                    descriptorName = descriptor.displayName,
                    current = current,
                    result = deleteResult,
                    inspected = inspectedState,
                    error = failure,
                )
                showModel(next)
                host.postSnackbar(snackbar)
            }
        }
    }

    companion object {
        internal fun combineModelFailure(reason: String?, installedFailure: String?): String {
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() } ?: "Model operation failed."
            val cleanInstalled = installedFailure?.trim()?.takeIf { it.isNotEmpty() } ?: return cleanReason
            return if (cleanReason == cleanInstalled || cleanReason.contains(cleanInstalled)) {
                cleanReason
            } else {
                "$cleanReason ($cleanInstalled)"
            }
        }

        internal fun resolveDeleteModelOutcome(
            descriptorName: String,
            current: OnDeviceInferenceEngine.ModelDownloadState,
            result: OnDeviceInferenceEngine.DeleteModelResult?,
            inspected: OnDeviceInferenceEngine.ModelDownloadState?,
            error: Throwable?,
        ): Pair<OnDeviceInferenceEngine.ModelDownloadState, String> {
            val base = inspected ?: current.copy(
                downloading = false,
                waitingForWifi = false,
                statusLabel = if (current.installed) "Installed" else "Not installed",
            )
            if (error != null) {
                val reason = error.message?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Could not remove $descriptorName. Check storage and try again."
                val combined = combineModelFailure(reason, base.installedFailure)
                return base.copy(downloading = false, waitingForWifi = false, transferFailure = combined) to
                    "Could not remove $descriptorName: $reason"
            }
            val del = result
            val filesStillPresent = (del != null && !del.deleted) || base.installed || base.hasResidualFiles
            if (filesStillPresent) {
                val reason = del?.failureMessage?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (base.installed) {
                        "Local model file is still on disk. Close any active reply and try again."
                    } else {
                        "Partial download file is still on disk. Tap 'Clear partial download' to retry."
                    }
                val combined = combineModelFailure(reason, base.installedFailure)
                return base.copy(downloading = false, waitingForWifi = false, transferFailure = combined) to reason
            }
            val snackbar = if (del?.deferredEngineClose == true) {
                "Removed $descriptorName; active reply will release memory when finished."
            } else {
                "Removed $descriptorName"
            }
            return base.copy(downloading = false, waitingForWifi = false, transferFailure = null) to snackbar
        }
    }
}
