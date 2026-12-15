package com.regentslabs.mobile.viewmodel.stores

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.regentslabs.mobile.core.model.AgentKind
import com.regentslabs.mobile.core.model.AgentRecord
import com.regentslabs.mobile.core.model.EvmAddress
import com.regentslabs.mobile.core.model.PairingCodeIssued
import com.regentslabs.mobile.core.model.PairingCodeStatus
import com.regentslabs.mobile.core.model.RegentSpendPolicy
import com.regentslabs.mobile.core.model.TechtreeUpliftOrder
import com.regentslabs.mobile.core.model.WritingModelOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

/**
 * Owns paired SIWA agents, pairing code generation/live polling/confirmation/discard,
 * address-only watching, renaming, pause/removal, and Techtree writing model orders
 * (1:1 parity with iOS Build 24 `AgentsStore.swift`).
 */
class AgentsStore(
    private val host: RegentsStoreHost,
    private val onSaveSpendPolicy: (RegentSpendPolicy) -> Unit,
) {
    private var pairingPollJob: Job? = null

    fun generateAgentPairingCode(name: String, kind: AgentKind) {
        pairingPollJob?.cancel()
        host.scope.launch {
            host.beginAction()
            try {
                host.updateState { it.copy(pairingCodeStatus = null) }
                val record = if (host.state.isPreviewSession) {
                    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                    val code = (1..8).map { chars.random() }.joinToString("")
                    PairingCodeIssued(
                        code = "${code.take(4)}-${code.drop(4)}",
                        expiresAt = Instant.now().plusSeconds(600).toString(),
                        name = name.ifBlank { kind.displayName },
                        kind = kind.wire,
                    )
                } else {
                    val issued = runCatching { host.container.apiClient.createPairingCode(name, kind) }.getOrElse {
                        host.postSnackbar("Could not create pairing code: ${it.message}")
                        return@launch
                    }
                    // Live server omits `name` and `kind` from POST /mobile/agents/pairing-codes — preserve user input locally.
                    issued.copy(
                        name = issued.name.ifBlank { name.ifBlank { kind.displayName } },
                        kind = issued.kind.ifBlank { kind.wire },
                    )
                }
                host.updateState {
                    it.copy(
                        generatedPairingCode = record,
                        pairingCodeStatus = PairingCodeStatus(status = "waiting", expiresAt = record.expiresAt),
                    )
                }
                if (!host.state.isPreviewSession) {
                    startPairingStatusPolling(record)
                }
            } finally {
                host.endAction()
            }
        }
    }

    private fun startPairingStatusPolling(issued: PairingCodeIssued) {
        pairingPollJob?.cancel()
        val deadlineMs = runCatching { Instant.parse(issued.expiresAt).toEpochMilli() }.getOrNull()
        pairingPollJob = host.scope.launch {
            while (isActive) {
                if (deadlineMs != null && System.currentTimeMillis() >= deadlineMs) {
                    host.updateState { it.copy(pairingCodeStatus = PairingCodeStatus(status = "expired", expiresAt = issued.expiresAt)) }
                    break
                }
                runCatching { host.container.apiClient.pairingCodeStatus(issued.code) }.onSuccess { status ->
                    host.updateState { it.copy(pairingCodeStatus = status) }
                    if (status.isReadyToConfirm || status.isExpired) {
                        return@launch
                    }
                }
                delay(2_000L)
            }
        }
    }

    fun discardActivePairingCode() {
        pairingPollJob?.cancel()
        pairingPollJob = null
        val code = host.state.generatedPairingCode?.code
        host.updateState { it.copy(generatedPairingCode = null, pairingCodeStatus = null) }
        if (!code.isNullOrBlank() && !host.state.isPreviewSession) {
            host.scope.launch {
                runCatching { host.container.apiClient.discardPairing(code) }
            }
        }
    }

    fun confirmAgentPairingCode(code: String) {
        pairingPollJob?.cancel()
        pairingPollJob = null
        host.scope.launch {
            host.beginAction()
            try {
                val agent = if (host.state.isPreviewSession) {
                    AgentRecord(
                        id = "ag_${System.currentTimeMillis()}",
                        name = host.state.generatedPairingCode?.name?.ifBlank { "Agent $code" } ?: "Agent $code",
                        kind = host.state.generatedPairingCode?.kind ?: "muse",
                        walletAddress = "0x5555555555555555555555555555555555555555",
                        trust = "paired",
                        addedAt = Instant.now().toString(),
                    )
                } else {
                    runCatching { host.container.apiClient.confirmPairing(code) }.getOrElse {
                        host.postSnackbar("Agent pairing failed: ${it.message}")
                        return@launch
                    }
                }
                host.updateState { state ->
                    state.copy(
                        generatedPairingCode = null,
                        pairingCodeStatus = null,
                        activeModal = null,
                        agents = listOf(agent) + state.agents.filterNot { it.id == agent.id },
                    )
                }
                host.postSnackbar("Paired ${agent.name}")
            } finally {
                host.endAction()
            }
        }
    }

    fun addAgentAddress(name: String, kind: AgentKind, walletAddress: EvmAddress) {
        host.scope.launch {
            host.beginAction()
            try {
                val cleanName = name.trim().ifBlank { kind.displayName }
                val added = if (host.state.isPreviewSession) {
                    AgentRecord(
                        id = "ag_watch_${System.currentTimeMillis()}",
                        name = cleanName,
                        kind = kind.wire,
                        walletAddress = walletAddress.value,
                        trust = "address_only",
                        paired = false,
                        addedAt = Instant.now().toString(),
                    )
                } else {
                    runCatching { host.container.apiClient.addAgent(cleanName, kind, walletAddress) }.getOrElse {
                        host.postSnackbar("Could not add address: ${it.message}")
                        return@launch
                    }
                }
                host.updateState { state ->
                    state.copy(
                        activeModal = null,
                        agents = listOf(added) + state.agents.filterNot { it.id == added.id },
                    )
                }
                host.postSnackbar("Added ${added.name}")
            } finally {
                host.endAction()
            }
        }
    }

    fun renameAgent(agent: AgentRecord, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == agent.name) return
        host.scope.launch {
            val updated = if (host.state.isPreviewSession) {
                agent.copy(name = trimmed)
            } else {
                runCatching { host.container.apiClient.renameAgent(agent.id, trimmed) }.getOrElse {
                    host.postSnackbar("Could not rename agent: ${it.message}")
                    return@launch
                }
            }
            host.updateState { state ->
                state.copy(agents = state.agents.map { if (it.id == agent.id) updated else it })
            }
            host.postSnackbar("Renamed to ${updated.name}")
        }
    }

    fun toggleAgentPause(agent: AgentRecord) {
        val current = host.state.agentPolicies[agent.id]
            ?: (host.state.globalSpendPolicy ?: RegentSpendPolicy()).copy(subjectId = agent.id, subjectName = agent.name)
        // T21: Reconcile UI label (`policy.isPaused || agent.status == "paused"`) so "Resume Agent" always resumes.
        val currentlyPaused = current.isPaused || agent.status.equals("paused", ignoreCase = true)
        onSaveSpendPolicy(current.copy(isPaused = !currentlyPaused))
    }

    fun deleteAgent(agent: AgentRecord) {
        host.scope.launch {
            if (!host.state.isSignedIn) {
                host.postSnackbar("Sign in to remove paired agents.")
                return@launch
            }
            if (!host.state.isPreviewSession) {
                // T20: Fail visibly if the server refuses removal instead of pretending it worked.
                runCatching { host.container.apiClient.removeAgent(agent.id) }.onFailure { err ->
                    host.postSnackbar("Could not remove ${agent.name}: ${err.message ?: "Server rejected request"}")
                    return@launch
                }
            }
            host.updateState { state -> state.copy(agents = state.agents.filterNot { it.id == agent.id }) }
            host.postSnackbar("Removed ${agent.name}")
        }
    }

    fun refreshWritingOrders() {
        host.scope.launch {
            if (host.state.isPreviewSession) return@launch
            runCatching { host.container.apiClient.listWritingOrders() }
                .onSuccess { orders -> host.updateState { it.copy(writingOrders = orders) } }
                .onFailure { host.postSnackbar("Could not fetch writing orders: ${it.message}") }
        }
    }

    fun createWritingModelDraft() {
        host.scope.launch {
            host.beginAction()
            try {
                val created = if (host.state.isPreviewSession) {
                    val id = UUID.randomUUID().toString()
                    WritingModelOrder(
                        id = id,
                        handle = "@regent",
                        product = WritingModelOrder.TWEET_WRITER_PRODUCT,
                        stage = "needsExamples",
                        quote = WritingModelOrder.Quote(
                            totalMinor = 1500,
                            currency = "USD",
                            expiresAt = Instant.now().plusSeconds(3600).toString(),
                        ),
                        websiteURL = "https://regents.sh/techtree/account/orders/$id",
                    )
                } else {
                    runCatching { host.container.apiClient.createWritingOrder() }.getOrElse {
                        host.postSnackbar("Order failed: ${it.message}")
                        return@launch
                    }
                }
                host.updateState { state ->
                    state.copy(writingOrders = listOf(created) + state.writingOrders)
                }
                host.postSnackbar("Created Techtree writing model draft")
            } finally {
                host.endAction()
            }
        }
    }

    fun refreshTechtreeUpliftOrders() {
        host.scope.launch {
            if (host.state.isPreviewSession || !host.state.isSignedIn) return@launch
            host.updateState { it.copy(isLoadingTechtreeUpliftOrders = true, techtreeUpliftError = null) }
            runCatching { host.container.apiClient.listTechtreeUpliftOrders() }
                .onSuccess { orders ->
                    host.updateState {
                        it.copy(
                            techtreeUpliftOrders = orders,
                            isLoadingTechtreeUpliftOrders = false,
                            techtreeUpliftError = null,
                        )
                    }
                }
                .onFailure { err ->
                    host.updateState {
                        it.copy(
                            isLoadingTechtreeUpliftOrders = false,
                            techtreeUpliftError = err.message ?: "Could not load Techtree uplift orders.",
                        )
                    }
                }
        }
    }

    fun downloadTechtreeUpliftPackage(order: TechtreeUpliftOrder) {
        host.scope.launch {
            if (host.state.isPreviewSession || !host.state.isSignedIn) {
                host.postSnackbar("Sign in with Privy to download Techtree packages.")
                return@launch
            }
            host.updateState { it.copy(downloadingTechtreeOrderId = order.id, techtreeUpliftError = null) }
            try {
                val downloaded = host.container.apiClient.downloadTechtreeOrderPackage(
                    orderId = order.id,
                    expectedSha256 = order.packageSha256,
                    preferredFilename = order.packageFilename,
                )
                val savedLocation = saveVerifiedPackageToDownloads(downloaded.filename, downloaded.bytes)
                host.updateState { state ->
                    state.copy(
                        downloadingTechtreeOrderId = null,
                        downloadedTechtreeOrderPaths = state.downloadedTechtreeOrderPaths + (order.id to savedLocation),
                        techtreeUpliftError = null,
                    )
                }
                host.postSnackbar("Saved ${downloaded.filename} to Downloads (SHA-256 ${downloaded.sha256.take(12)}…)")
            } catch (err: Throwable) {
                val msg = err.message ?: "Download failed."
                host.updateState { it.copy(downloadingTechtreeOrderId = null, techtreeUpliftError = msg) }
                host.postSnackbar("Download failed: $msg")
            }
        }
    }

    private suspend fun saveVerifiedPackageToDownloads(filename: String, bytes: ByteArray): String =
        withContext(Dispatchers.IO) {
            val context = host.container.application
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create entry in Android Downloads.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IOException("Could not write to Android Downloads.")
                    val publish = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    resolver.update(uri, publish, null, null)
                    "Downloads/$filename"
                } catch (err: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw err
                }
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                dir.mkdirs()
                val target = File(dir, filename)
                val tmp = File(dir, ".$filename.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
                target.absolutePath
            }
        }
}
