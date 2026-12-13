package com.regentslabs.mobile.viewmodel.stores

import android.net.Uri
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakChatHistoryEntry
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloakPairedDevice
import com.regentslabs.mobile.core.model.CloakStreamEvent
import com.regentslabs.mobile.core.model.CloudWireMessage
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.DownloadNetworkPolicy
import com.regentslabs.mobile.core.model.HybridCascadeInput
import com.regentslabs.mobile.core.model.HybridInferenceCascade
import com.regentslabs.mobile.core.model.HybridRouteTier
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.ModelDescriptor
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.model.QueuedOfflinePrompt
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.RegentsToolKind
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.core.model.ToolCallTrace
import com.regentslabs.mobile.core.network.ChatCompletionChunk
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.OpenAiToolCall
import com.regentslabs.mobile.core.network.OpenAiToolDefinition
import com.regentslabs.mobile.core.qr.LanHostValidator
import com.regentslabs.mobile.core.security.PrivacyShieldPolicy
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.data.hardware.ModelFileException
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine
import com.regentslabs.mobile.data.hardware.OnDeviceInferenceEngine.ModelDownloadState
import com.regentslabs.mobile.data.hardware.WaitingForWifiException
import com.regentslabs.mobile.data.local.ChatThreadEntity
import com.regentslabs.mobile.data.local.LocalMemoryEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import com.regentslabs.mobile.viewmodel.StreamingMessageOverlay
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private data class PendingCloudTurn(
    val prepared: PreparedCloudRequest,
    val rawPrompt: String,
    val attachments: List<ChatAttachment>,
    val redactionCount: Int,
)

/**
 * Owns encrypted private chat threads, attachments, Privacy Shield / Tripwire, Pre-Send Cloud Review,
 * immutable cloud receipts, per-thread local-to-cloud privacy boundary, multi-route streaming
 * (LiteRT-LM On-Device, Cloak Desktop, Venice TEE, Boundless MPP) with live `tok/s` telemetry,
 * local encrypted memory (`USER.md` / `MEMORY.md`), TTS, and local model downloads.
 */
class ChatStore(
    private val host: RegentsStoreHost,
) {
    private val threadRedactionMaps = ConcurrentHashMap<String, RedactionMap>()
    private val deletedThreadIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val threadRevisionCounter = AtomicLong(0L)
    private val latestThreadRevision = ConcurrentHashMap<String, Long>()
    private val lastPersistedByThread = ConcurrentHashMap<String, Pair<Long, String>>()
    private val threadPersistMutex = Mutex()
    private val outboxDrainInFlight = AtomicBoolean(false)
    private val deletingModelIds = mutableSetOf<String>()
    private val modelActionGeneration = mutableMapOf<String, Long>()
    private var streamingJob: Job? = null
    private var modelDownloadJob: Job? = null
    private var wifiOnly = false
    private var pendingReviewedCloudTurn: PendingCloudTurn? = null
    private var pendingTripwireQueuedPrompt: QueuedOfflinePrompt? = null

    fun markThreadMutated(threadId: String): Long {
        val next = threadRevisionCounter.incrementAndGet()
        latestThreadRevision[threadId] = next
        return next
    }

    fun hasLocalMutation(threadId: String): Boolean = latestThreadRevision.containsKey(threadId)

    /**
     * Returns true when a Room entity for [threadId] belongs to an older revision than the latest
     * in-memory mutation in this process (so an async Room load can never overwrite newer UI state).
     */
    fun isStaleRoomEntity(threadId: String, encryptedPayload: String): Boolean {
        val latest = latestThreadRevision[threadId] ?: return false
        val persisted = lastPersistedByThread[threadId] ?: return true
        return persisted.first != latest || persisted.second != encryptedPayload
    }

    private fun redactionMapFor(threadId: String): RedactionMap =
        threadRedactionMaps.computeIfAbsent(threadId) { RedactionMap() }

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _streamingOverlay = MutableStateFlow<StreamingMessageOverlay?>(null)
    val streamingOverlay: StateFlow<StreamingMessageOverlay?> = _streamingOverlay.asStateFlow()

    @Volatile
    var activeStreamingThreadId: String? = null
        private set

    fun clearPendingCloudReview() {
        pendingReviewedCloudTurn = null
    }

    fun cancelActiveJobs() {
        streamingJob?.cancel()
        streamingJob = null
        activeStreamingThreadId = null
        _streamingOverlay.value = null
        pendingModel?.let { cancelLocalModelDownload(it.modelId) }
        host.updateState { it.copy(isStreamingChat = false) }
    }

    fun updateComposerText(text: String) {
        _composerText.value = text
    }

    fun appendSharedText(sharedText: String) {
        _composerText.update { current ->
            if (current.isBlank()) sharedText else "$current\n\n$sharedText"
        }
    }

    suspend fun hydrateOfflineOutbox() {
        val raw = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_OFFLINE_CHAT_OUTBOX) ?: return
        val items = withContext(Dispatchers.Default) {
            runCatching { host.json.decodeFromString<List<QueuedOfflinePrompt>>(raw) }.getOrDefault(emptyList())
        }
        if (items.isNotEmpty()) {
            host.updateState { it.copy(queuedOfflinePrompts = items) }
        }
    }

    private suspend fun persistOfflineOutbox(queue: List<QueuedOfflinePrompt>) {
        if (queue.isEmpty()) {
            host.container.secureVaultStore.removeSecret(SecureVaultStore.KEY_OFFLINE_CHAT_OUTBOX)
            return
        }
        val encoded = withContext(Dispatchers.Default) {
            runCatching { host.json.encodeToString(queue) }.getOrNull()
        } ?: return
        host.container.secureVaultStore.putSecret(SecureVaultStore.KEY_OFFLINE_CHAT_OUTBOX, encoded)
    }

    fun switchToOnDeviceNow() {
        host.scope.launch {
            host.container.preferencesRepository.setActiveRouteAndModel(
                InferenceRoute.ON_DEVICE,
                DefaultModels.ON_DEVICE_DEFAULT_ID,
            )
            host.postSnackbar("Switched to On-Device private AI")
        }
    }

    fun removeQueuedPrompt(promptId: String) {
        host.scope.launch {
            val next = host.state.queuedOfflinePrompts.filterNot { it.id == promptId }
            host.updateState { it.copy(queuedOfflinePrompts = next) }
            persistOfflineOutbox(next)
        }
    }

    fun runQueuedPromptLocally(promptId: String) {
        val item = host.state.queuedOfflinePrompts.firstOrNull { it.id == promptId } ?: return
        host.scope.launch {
            val next = host.state.queuedOfflinePrompts.filterNot { it.id == promptId }
            host.updateState { state ->
                val targetThreadId = if (state.threads.any { it.id == item.threadId }) item.threadId else state.activeThreadId
                state.copy(queuedOfflinePrompts = next, activeThreadId = targetThreadId)
            }
            persistOfflineOutbox(next)
            host.container.preferencesRepository.setActiveRouteAndModel(
                InferenceRoute.ON_DEVICE,
                DefaultModels.ON_DEVICE_DEFAULT_ID,
            )
            executePreparedTurn(
                rawPrompt = item.rawPrompt,
                outboundText = buildCombinedPromptText(item.rawPrompt, item.attachments),
                attachments = item.attachments,
                redactionCount = 0,
                preparedCloud = null,
                routeOverride = InferenceRoute.ON_DEVICE,
                modelIdOverride = DefaultModels.ON_DEVICE_DEFAULT_ID,
            )
        }
    }

    fun drainOfflineOutboxIfOnline() {
        val initialQueue = host.state.queuedOfflinePrompts
        if (initialQueue.isEmpty() || !host.state.networkStatus.isOnline) return
        if (!host.state.preferences.privacyState.allowedConnectionsPolicy.allowsRemoteAi) return
        if (!outboxDrainInFlight.compareAndSet(false, true)) return

        host.scope.launch {
            try {
                val total = host.state.queuedOfflinePrompts.size
                var completed = 0
                while (host.state.networkStatus.isOnline &&
                    host.state.preferences.privacyState.allowedConnectionsPolicy.allowsRemoteAi
                ) {
                    val nextItem = host.state.queuedOfflinePrompts.firstOrNull() ?: break
                    if (host.state.isStreamingChat) {
                        streamingJob?.join()
                    }
                    if (!host.state.networkStatus.isOnline) break
                    // Re-check queue membership after waiting so Run Local / Discard taps are strictly honored (P6).
                    if (host.state.queuedOfflinePrompts.none { it.id == nextItem.id }) continue

                    host.container.notificationCoordinator.updateOfflineOutboxSync(completed, total)
                    val remaining = host.state.queuedOfflinePrompts.filterNot { it.id == nextItem.id }
                    host.updateState { state ->
                        val targetThreadId = if (state.threads.any { it.id == nextItem.threadId }) nextItem.threadId else state.activeThreadId
                        state.copy(queuedOfflinePrompts = remaining, activeThreadId = targetThreadId)
                    }
                    persistOfflineOutbox(remaining)

                    val dispatched = dispatchQueuedCloudPrompt(nextItem)
                    if (!dispatched) {
                        // Blocked by Secret Tripwire or awaiting Pre-Send Cloud Review: stop draining and don't count as synced.
                        break
                    }
                    streamingJob?.join()
                    completed++
                    host.container.notificationCoordinator.updateOfflineOutboxSync(completed, total)
                }
                if (completed > 0) {
                    host.postSnackbar("Synced $completed queued prompt${if (completed == 1) "" else "s"} after reconnect")
                }
            } finally {
                host.container.notificationCoordinator.updateOfflineOutboxSync(0, 0)
                outboxDrainInFlight.set(false)
            }
        }
    }

    private fun buildCombinedPromptText(rawPrompt: String, attachments: List<ChatAttachment>): String = buildString {
        append(rawPrompt)
        attachments.forEach {
            append("\n\n[File: ${it.fileName}]\n")
            append(it.extractedText)
        }
    }

    private fun buildCloudWireHistory(
        thread: ChatThread,
        route: InferenceRoute,
        shieldEnabled: Boolean,
        customEntities: List<String>,
        threadMap: RedactionMap,
        maxTurns: Int,
        presetPrompt: String,
        outboundText: String,
    ): Triple<List<CloudWireMessage>, Int, Int> {
        var excludedLocalTurnCount = 0
        val recent = thread.messages.takeLast(24)
        val kept = mutableListOf<ChatMessage>()
        var idx = 0
        while (idx < recent.size) {
            val msg = recent[idx]
            if (msg.role == ChatRole.USER && idx + 1 < recent.size && recent[idx + 1].role == ChatRole.ASSISTANT) {
                val reply = recent[idx + 1]
                val replyRoute = reply.route
                if (replyRoute != null && !replyRoute.isCloud) {
                    excludedLocalTurnCount++
                    idx += 2
                    continue
                }
                kept += msg
                kept += reply
                idx += 2
            } else {
                val msgRoute = msg.route
                if (msgRoute == null || msgRoute.isCloud) kept += msg
                idx++
            }
        }
        // maxTurns counts user+assistant turns (2 messages per turn).
        val cappedHistory = kept.takeLast(maxTurns * 2)
        val wireMessages = buildList {
            if (route.isCloud) {
                val cloudSystem = presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." }
                add(CloudWireMessage("0-system", "system", cloudSystem))
            }
            cappedHistory.forEachIndexed { i, m ->
                // P1: ALWAYS re-redact EVERY history message (user + assistant, including previously restored replies
                // or turns typed before new custom entities were added) through the thread's RedactionMap before egress.
                val baseText = if (route.isCloud && m.redactedOutboundContent != null) m.redactedOutboundContent!! else m.content
                val safeContent = if (route.isCloud && shieldEnabled) {
                    threadMap.redact(baseText, customEntities).redactedText
                } else {
                    baseText
                }
                add(CloudWireMessage("${i + 1}-${m.role.name.lowercase()}", if (m.role == ChatRole.USER) "user" else "assistant", safeContent))
            }
            add(CloudWireMessage("final-user", "user", outboundText))
        }
        return Triple(wireMessages, cappedHistory.size / 2, excludedLocalTurnCount)
    }

    /** Returns true if the queued prompt was dispatched immediately, false if paused for Tripwire or Cloud Review. */
    private fun dispatchQueuedCloudPrompt(
        item: QueuedOfflinePrompt,
        allowTripwireOverride: Boolean = false,
    ): Boolean {
        val state = host.state
        val prefs = state.preferences
        val activeThread = state.threads.firstOrNull { it.id == item.threadId }
            ?: state.activeThread
            ?: createDefaultThread(prefs)
        val threadMap = redactionMapFor(activeThread.id)
        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyState.isMasterEnabled
        val combined = buildCombinedPromptText(item.rawPrompt, item.attachments)
        val decision = PrivacyShieldPolicy.prepareOutbound(
            rawText = combined,
            redactionMap = threadMap,
            isCloudRoute = item.route.isCloud,
            privacyShieldEnabled = shieldEnabled,
            customEntities = prefs.customPrivateEntities,
            allowTripwireOverride = allowTripwireOverride,
        )
        if (decision is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire) {
            pendingTripwireQueuedPrompt = item
            host.updateState { it.copy(pendingTripwireHits = decision.hits) }
            return false
        }
        pendingTripwireQueuedPrompt = null
        val ready = decision as PrivacyShieldPolicy.OutboundDecision.Ready
        val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
        val (wireMessages, priorTurns, excludedLocalTurns) = buildCloudWireHistory(
            thread = activeThread,
            route = item.route,
            shieldEnabled = shieldEnabled,
            customEntities = prefs.customPrivateEntities,
            threadMap = threadMap,
            maxTurns = state.networkStatus.posture.maxCloudHistoryTurns,
            presetPrompt = presetPrompt,
            outboundText = ready.outboundText,
        )
        val preparedCloud = if (item.route.isCloud) {
            PreparedCloudRequest.build(
                threadId = activeThread.id,
                route = item.route,
                modelName = item.modelId,
                wireMessages = wireMessages,
                outgoingText = ready.outboundText,
                redactionEntries = threadMap.snapshot(),
                priorTurnCount = priorTurns,
                excludedLocalTurnCount = excludedLocalTurns,
            )
        } else null
        // P5: Honor Review Before Cloud Send on reconnect-dispatched queued prompts too.
        if (item.route.isCloud && prefs.reviewBeforeCloudSend && preparedCloud != null) {
            pendingReviewedCloudTurn = PendingCloudTurn(
                prepared = preparedCloud,
                rawPrompt = item.rawPrompt,
                attachments = item.attachments,
                redactionCount = ready.redactionCount,
            )
            host.updateState {
                it.copy(
                    pendingTripwireHits = null,
                    redactionSnapshot = threadMap.snapshot(),
                    activeModal = ActiveModalSheet.PreSendCloudReview(preparedCloud),
                )
            }
            return false
        }
        executePreparedTurn(
            rawPrompt = item.rawPrompt,
            outboundText = ready.outboundText,
            attachments = item.attachments,
            redactionCount = ready.redactionCount,
            preparedCloud = preparedCloud,
            routeOverride = item.route,
            modelIdOverride = item.modelId,
        )
        return true
    }

    fun selectThread(threadId: String) {
        val snapshot = threadRedactionMaps[threadId]?.snapshot().orEmpty()
        host.updateState { it.copy(activeThreadId = threadId, redactionSnapshot = snapshot) }
    }

    fun createNewThread() {
        val thread = createDefaultThread(host.state.preferences)
        val rev = markThreadMutated(thread.id)
        host.updateState { state ->
            state.copy(
                threads = listOf(thread) + state.threads.filterNot { it.id == thread.id },
                activeThreadId = thread.id,
                redactionSnapshot = emptyList(),
            )
        }
        host.scope.launch {
            persistThread(thread, revision = rev)
        }
    }

    fun deleteThread(threadId: String) {
        deletedThreadIds.add(threadId)
        latestThreadRevision.remove(threadId)
        lastPersistedByThread.remove(threadId)
        threadRedactionMaps.remove(threadId)
        if (activeStreamingThreadId == threadId) {
            streamingJob?.cancel()
            streamingJob = null
            activeStreamingThreadId = null
            _streamingOverlay.value = null
            host.updateState { it.copy(isStreamingChat = false) }
        }
        host.updateState { state ->
            val remaining = state.threads.filterNot { it.id == threadId }
            val nextActive = if (state.activeThreadId == threadId) remaining.firstOrNull()?.id else state.activeThreadId
            state.copy(threads = remaining, activeThreadId = nextActive)
        }
        host.scope.launch { host.container.database.chatThreadDao().deleteById(threadId) }
    }

    fun isThreadDeleted(threadId: String): Boolean = threadId in deletedThreadIds

    fun attachDocument(uri: Uri) {
        host.scope.launch {
            val attachment = host.container.documentExtractor.extract(uri)
            if (attachment != null) {
                host.updateState { it.copy(pendingAttachments = it.pendingAttachments + attachment) }
            } else {
                host.postSnackbar("Could not read selected file")
            }
        }
    }

    fun removeAttachment(id: String) {
        host.updateState { it.copy(pendingAttachments = it.pendingAttachments.filterNot { a -> a.id == id }) }
    }

    fun toggleReadAloud(messageId: String, text: String) {
        host.container.speechController.toggleSpeak(messageId, text)
    }

    fun dismissTripwireWarning() {
        pendingTripwireQueuedPrompt = null
        host.updateState { it.copy(pendingTripwireHits = null) }
    }

    private fun finalizeActiveStreamingThreads(markStopped: Boolean): List<Pair<ChatThread, Long>> {
        val snapshot = _streamingOverlay.value
        streamingJob?.cancel()
        streamingJob = null
        activeStreamingThreadId = null
        _streamingOverlay.value = null
        val changed = mutableListOf<Pair<ChatThread, Long>>()
        host.updateState { state ->
            state.copy(
                isStreamingChat = false,
                threads = state.threads.map { t ->
                    if (t.messages.none { it.isStreaming }) {
                        t
                    } else {
                        val updated = t.copy(
                            messages = t.messages.map { m ->
                                if (m.isStreaming) {
                                    val partialText = if (snapshot != null && snapshot.messageId == m.id && snapshot.content.isNotBlank()) {
                                        snapshot.content
                                    } else {
                                        m.content
                                    }
                                    m.copy(
                                        content = partialText,
                                        reasoningContent = snapshot?.takeIf { it.messageId == m.id }?.reasoning ?: m.reasoningContent,
                                        isStreaming = false,
                                        wasStopped = markStopped || m.wasStopped,
                                    )
                                } else {
                                    m
                                }
                            },
                            updatedAtEpochMs = System.currentTimeMillis(),
                        )
                        val rev = markThreadMutated(updated.id)
                        changed += updated to rev
                        updated
                    }
                },
            )
        }
        return changed
    }

    fun stopChatStreaming() {
        val changed = finalizeActiveStreamingThreads(markStopped = true)
        if (changed.isNotEmpty()) {
            host.scope.launch {
                changed.forEach { (thread, rev) ->
                    if (thread.id !in deletedThreadIds) {
                        persistThread(thread, revision = rev)
                    }
                }
            }
        }
    }

    fun sendChatPrompt(allowTripwireOverride: Boolean = false) {
        // P13: If overriding a Tripwire block from a queued prompt, dispatch that queued prompt directly.
        if (allowTripwireOverride && pendingTripwireQueuedPrompt != null) {
            val queuedItem = pendingTripwireQueuedPrompt!!
            pendingTripwireQueuedPrompt = null
            host.updateState { it.copy(pendingTripwireHits = null) }
            dispatchQueuedCloudPrompt(queuedItem, allowTripwireOverride = true)
            return
        }

        val state = host.state
        val rawPrompt = _composerText.value.trim()
        val attachments = state.pendingAttachments
        if (rawPrompt.isEmpty() && attachments.isEmpty()) return

        val prefs = state.preferences
        val route = prefs.activeRoute
        if (route == InferenceRoute.ON_DEVICE &&
            state.localModelStates.any { it.modelId == prefs.activeModelId && it.installedFailure != null }
        ) {
            host.updateState { it.copy(activeModal = ActiveModalSheet.ModelPicker) }
            return
        }
        val connectionsPolicy = prefs.privacyState.allowedConnectionsPolicy
        if (route.isCloud && !connectionsPolicy.allowsRemoteAi) {
            host.postSnackbar(connectionsPolicy.refusalMessage(route.displayName))
            return
        }

        val activeThread = state.activeThread ?: createDefaultThread(prefs)
        val threadMap = redactionMapFor(activeThread.id)
        val combinedForScan = buildCombinedPromptText(rawPrompt, attachments)

        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyState.isMasterEnabled
        val decision = PrivacyShieldPolicy.prepareOutbound(
            rawText = combinedForScan,
            redactionMap = threadMap,
            isCloudRoute = route.isCloud,
            privacyShieldEnabled = shieldEnabled,
            customEntities = prefs.customPrivateEntities,
            allowTripwireOverride = allowTripwireOverride,
        )

        if (decision is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire) {
            host.updateState { it.copy(pendingTripwireHits = decision.hits) }
            return
        }

        val ready = decision as PrivacyShieldPolicy.OutboundDecision.Ready
        val networkPosture = state.networkStatus.posture

        // Offline Resilience: never lose a cloud prompt or its attachments on a plane, elevator, or subway tunnel.
        if (route.isCloud && !networkPosture.isOnline) {
            val queued = QueuedOfflinePrompt(
                id = "q_${System.currentTimeMillis()}",
                threadId = activeThread.id,
                rawPrompt = rawPrompt,
                route = route,
                modelId = prefs.activeModelId,
                queuedAtEpochMs = System.currentTimeMillis(),
                attachments = attachments,
            )
            _composerText.value = ""
            host.scope.launch {
                val updatedQueue = host.state.queuedOfflinePrompts + queued
                host.updateState {
                    it.copy(
                        pendingAttachments = emptyList(),
                        pendingTripwireHits = null,
                        queuedOfflinePrompts = updatedQueue,
                    )
                }
                persistOfflineOutbox(updatedQueue)
                host.postSnackbar("Offline · Queued for reconnect (or tap Run Local)")
            }
            return
        }

        val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
        val preparedCloud = if (route.isCloud) {
            val (wireMessages, priorTurnCount, excludedLocalTurnCount) = buildCloudWireHistory(
                thread = activeThread,
                route = route,
                shieldEnabled = shieldEnabled,
                customEntities = prefs.customPrivateEntities,
                threadMap = threadMap,
                maxTurns = networkPosture.maxCloudHistoryTurns,
                presetPrompt = presetPrompt,
                outboundText = ready.outboundText,
            )
            PreparedCloudRequest.build(
                threadId = activeThread.id,
                route = route,
                modelName = prefs.activeModelId,
                wireMessages = wireMessages,
                outgoingText = ready.outboundText,
                redactionEntries = threadMap.snapshot(),
                priorTurnCount = priorTurnCount,
                excludedLocalTurnCount = excludedLocalTurnCount,
            )
        } else null

        if (route.isCloud && prefs.reviewBeforeCloudSend && preparedCloud != null) {
            pendingReviewedCloudTurn = PendingCloudTurn(
                prepared = preparedCloud,
                rawPrompt = rawPrompt,
                attachments = attachments,
                redactionCount = ready.redactionCount,
            )
            host.updateState {
                it.copy(
                    pendingTripwireHits = null,
                    redactionSnapshot = threadMap.snapshot(),
                    activeModal = ActiveModalSheet.PreSendCloudReview(preparedCloud),
                )
            }
            return
        }

        executePreparedTurn(
            rawPrompt = rawPrompt,
            outboundText = ready.outboundText,
            attachments = attachments,
            redactionCount = ready.redactionCount,
            preparedCloud = preparedCloud,
        )
    }

    fun approveReviewedCloudSend() {
        val pending = pendingReviewedCloudTurn ?: return
        pendingReviewedCloudTurn = null
        host.updateState { it.copy(activeModal = null) }
        executePreparedTurn(
            rawPrompt = pending.rawPrompt,
            outboundText = pending.prepared.outgoingText,
            attachments = pending.attachments,
            redactionCount = pending.redactionCount,
            preparedCloud = pending.prepared,
        )
    }

    private fun executePreparedTurn(
        rawPrompt: String,
        outboundText: String,
        attachments: List<ChatAttachment>,
        redactionCount: Int,
        preparedCloud: PreparedCloudRequest?,
        routeOverride: InferenceRoute? = null,
        modelIdOverride: String? = null,
    ) {
        // P8: Finalize and persist any prior active stream before starting a new answer so no bubble is stranded.
        val finalizedPrior = finalizeActiveStreamingThreads(markStopped = true)
        val freshState = host.state
        val prefs = freshState.preferences
        val route = routeOverride ?: prefs.activeRoute
        val targetModelId = modelIdOverride ?: prefs.activeModelId
        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyState.isMasterEnabled
        val activeThread = freshState.activeThread ?: createDefaultThread(prefs)
        val turnRedactionMap = redactionMapFor(activeThread.id)
        val networkPosture = freshState.networkStatus.posture
        val effectiveCloudParams = prefs.inferenceParameters.copy(
            maxTokens = networkPosture.recommendedMaxOutputTokens(prefs.inferenceParameters.maxTokens),
        )

        _composerText.value = ""
        host.updateState {
            it.copy(
                pendingAttachments = emptyList(),
                pendingTripwireHits = null,
                redactionSnapshot = turnRedactionMap.snapshot(),
            )
        }

        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(
            id = "msg_u_$now",
            role = ChatRole.USER,
            content = rawPrompt.ifBlank { "Analyze attached document(s)." },
            redactedOutboundContent = if (route.isCloud && shieldEnabled) outboundText else null,
            redactionCount = redactionCount,
            attachments = attachments,
            createdAtEpochMs = now,
        )

        val toolSnapshot = RegentsToolContextSnapshot(
            smartAccountAddress = freshState.smartAccountAddress,
            smartAccountUsdc = freshState.smartAccountUsdc,
            connectedVaults = freshState.connectedVaults,
            agents = freshState.agents,
            pendingRequests = freshState.paymentRequests,
            spendPolicy = freshState.globalSpendPolicy ?: com.regentslabs.mobile.core.model.RegentSpendPolicy(),
            hideBalances = prefs.privacyState.hideBalances,
        )
        val initialToolTraces = if (!route.isCloud) {
            RegentsToolExecutor.detectRelevantTools(rawPrompt).map { RegentsToolExecutor.execute(it, toolSnapshot) }
        } else {
            emptyList()
        }
        val collectedToolTraces = initialToolTraces.toMutableList()
        // P4: When Review Before Cloud Send is enabled, do not allow silent follow-up wallet tool rounds.
        val cloudToolDefs = if (prefs.reviewBeforeCloudSend) {
            emptyList()
        } else {
            RegentsToolKind.entries.map { OpenAiToolDefinition(it.toolName, it.description) }
        }

        val assistantId = "msg_a_${now + 1}"
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            content = "",
            redactionCount = redactionCount,
            route = route,
            modelId = targetModelId,
            toolTraces = initialToolTraces,
            createdAtEpochMs = now + 1,
            isStreaming = true,
        )

        val updatedTitle = if (activeThread.messages.isEmpty()) userMsg.content.take(36) else activeThread.title
        val threadWithPending = activeThread.copy(
            title = updatedTitle,
            route = route,
            modelId = targetModelId,
            messages = activeThread.messages + userMsg + assistantPlaceholder,
            updatedAtEpochMs = now,
        )

        val pendingRev = markThreadMutated(threadWithPending.id)
        activeStreamingThreadId = threadWithPending.id
        _streamingOverlay.value = StreamingMessageOverlay(
            threadId = threadWithPending.id,
            messageId = assistantId,
            content = "",
            toolTraces = initialToolTraces,
        )
        host.updateState { current ->
            val exists = current.threads.any { it.id == threadWithPending.id }
            val nextThreads = if (exists) {
                current.threads.map { if (it.id == threadWithPending.id) threadWithPending else it }
            } else {
                listOf(threadWithPending) + current.threads
            }
            current.copy(
                isStreamingChat = true,
                threads = nextThreads,
                activeThreadId = threadWithPending.id,
            )
        }

        streamingJob = host.scope.launch {
            finalizedPrior.filter { (t, _) -> t.id != threadWithPending.id && t.id !in deletedThreadIds }.forEach { (t, rev) ->
                persistThread(t, revision = rev)
            }
            persistThread(threadWithPending, revision = pendingRev)

            val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
            val openAiMessages = if (route.isCloud && preparedCloud != null) {
                preparedCloud.wireMessages.map { OpenAiChatMessage(it.role, it.content) }
            } else {
                val localSystem = buildString {
                    appendLine(presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." })
                    if (freshState.userMdContent.isNotBlank()) appendLine("User profile:\n${freshState.userMdContent.take(1_500)}")
                    if (freshState.memoryMdContent.isNotBlank()) appendLine("Local notes:\n${freshState.memoryMdContent.take(1_500)}")
                    if (initialToolTraces.isNotEmpty()) {
                        appendLine("Verified local Regents tool output:")
                        initialToolTraces.forEach { appendLine("- ${it.toolName}: ${it.resultSummary}") }
                    }
                }
                buildList {
                    add(OpenAiChatMessage("system", localSystem))
                    // Apply the window before filtering so a stopped turn never pulls older context back in.
                    activeThread.messages.takeLast(6).forEach { m ->
                        if (m.wasStopped || m.isStreaming || m.errorMessage != null) return@forEach
                        if (m.role == ChatRole.SYSTEM || m.content.isBlank()) return@forEach
                        add(OpenAiChatMessage(if (m.role == ChatRole.USER) "user" else "assistant", m.content))
                    }
                    add(OpenAiChatMessage("user", outboundText))
                }
            }

            val startMs = System.currentTimeMillis()
            var firstTokenMs: Long? = null
            var lastUiFlushMs = 0L
            val rawAccumulatedText = StringBuilder()
            val streamingRestorer = turnRedactionMap.createStreamingRestorer()
            val accumulatedReasoning = StringBuilder()
            var promptTokens: Int? = null
            var completionTokens: Int? = null
            var costUsd: Double? = null
            var sentReceipt: SentCloudReceipt? = null
            var errorMsg: String? = null
            var actualRoute: InferenceRoute = route
            var actualModelId: String = targetModelId
            var usedCloudRedaction: Boolean = route.isCloud

            fun currentTokensPerSecond(): Double? {
                val t0 = firstTokenMs ?: return null
                val elapsedSec = (System.currentTimeMillis() - t0) / 1000.0
                if (elapsedSec < 0.15) return null
                val estTokens = (rawAccumulatedText.length + accumulatedReasoning.length) / 4.0
                return (estTokens / elapsedSec).takeIf { it.isFinite() && it > 0.1 }
            }

            fun flushOverlay(force: Boolean = false) {
                val nowMs = System.currentTimeMillis()
                if (!force && (nowMs - lastUiFlushMs) < STREAM_UI_FLUSH_INTERVAL_MS) return
                lastUiFlushMs = nowMs
                _streamingOverlay.value = StreamingMessageOverlay(
                    threadId = threadWithPending.id,
                    messageId = assistantId,
                    content = if (usedCloudRedaction) streamingRestorer.currentText() else rawAccumulatedText.toString(),
                    reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                    toolTraces = collectedToolTraces.toList(),
                    tokensPerSecond = currentTokensPerSecond(),
                )
            }

            suspend fun runCloudToolLoop(
                initialMessages: List<OpenAiChatMessage>,
                advertisedTools: List<OpenAiToolDefinition>,
                streamTurn: (List<OpenAiChatMessage>) -> Flow<ChatCompletionChunk>,
            ) {
                val conversationMsgs = initialMessages.toMutableList()
                for (round in 0..2) {
                    var pendingCalls: List<OpenAiToolCall> = emptyList()
                    var roundPromptTokens: Int? = null
                    var roundCompletionTokens: Int? = null
                    var roundCostUsd: Double? = null
                    streamTurn(conversationMsgs).collect { chunk ->
                        if (chunk.reasoningDelta.isNotEmpty()) {
                            if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                            accumulatedReasoning.append(chunk.reasoningDelta)
                        }
                        if (chunk.deltaText.isNotEmpty()) {
                            if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                            rawAccumulatedText.append(chunk.deltaText)
                            streamingRestorer.append(chunk.deltaText)
                        }
                        if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                            flushOverlay(force = false)
                        }
                        if (chunk.completedToolCalls.isNotEmpty()) pendingCalls = chunk.completedToolCalls
                        if (chunk.promptTokens != null) roundPromptTokens = chunk.promptTokens
                        if (chunk.completionTokens != null) roundCompletionTokens = chunk.completionTokens
                        if (chunk.costUsd != null) roundCostUsd = chunk.costUsd
                    }
                    // P17: Accumulate token & cost metrics across all tool-loop rounds instead of overwriting.
                    if (roundPromptTokens != null) promptTokens = (promptTokens ?: 0) + roundPromptTokens!!
                    if (roundCompletionTokens != null) completionTokens = (completionTokens ?: 0) + roundCompletionTokens!!
                    if (roundCostUsd != null) costUsd = (costUsd ?: 0.0) + roundCostUsd!!
                    flushOverlay(force = true)
                    if (pendingCalls.isEmpty() || round == 2) break

                    conversationMsgs += OpenAiChatMessage(role = "assistant", content = "", toolCalls = pendingCalls)
                    pendingCalls.forEach { call ->
                        val trace = RegentsToolExecutor.executeByName(call.name, toolSnapshot)
                        collectedToolTraces += trace
                        // Redact every cloud tool-loop output through PrivacyShieldPolicy before egress!
                        val safeToolContent = redactCloudToolOutput(
                            rawOutput = trace.resultSummary,
                            redactionMap = turnRedactionMap,
                            shieldEnabled = shieldEnabled,
                            customEntities = prefs.customPrivateEntities,
                        )
                        conversationMsgs += OpenAiChatMessage(
                            role = "tool",
                            name = call.name,
                            toolCallId = call.id,
                            content = safeToolContent,
                        )
                    }
                    if (host.state.activeThreadId == threadWithPending.id) {
                        host.updateState { it.copy(redactionSnapshot = turnRedactionMap.snapshot()) }
                    }
                    flushOverlay(force = true)
                }
            }

            suspend fun streamCloakMeshTier(
                device: CloakPairedDevice,
                token: String,
                allowTailscale: Boolean,
                requestedModelId: String?,
            ) {
                val targetDevice = if (allowTailscale) {
                    // When explicitly executing the Tailscale cascade tier, target the Tailscale origin directly.
                    val tsUrl = device.tailscaleUrl?.takeIf { LanHostValidator.isTailscaleHttpsUrl(it) }
                        ?: device.endpointUrl.takeIf { LanHostValidator.isTailscaleHttpsUrl(it) }
                        ?: throw IOException("No Tailscale Cloak Desktop endpoint configured.")
                    device.copy(endpointUrl = tsUrl, tailscaleUrl = null)
                } else {
                    device.copy(tailscaleUrl = null)
                }
                val history = activeThread.messages
                    .filter { !it.wasStopped && it.content.isNotBlank() && it.role != ChatRole.SYSTEM }
                    .takeLast(12)
                    .map { CloakChatHistoryEntry(if (it.role == ChatRole.USER) "user" else "assistant", it.content) }

                actualRoute = InferenceRoute.CLOAK_DESKTOP
                actualModelId = requestedModelId ?: DefaultModels.CLOAK_DESKTOP_DEFAULT_ID

                host.container.cloakClient.streamChatTurn(
                    device = targetDevice,
                    bearerToken = token,
                    request = CloakChatTurnRequest(
                        threadID = activeThread.cloakThreadId,
                        prompt = outboundText,
                        history = history,
                        model = requestedModelId,
                        maxTokens = prefs.inferenceParameters.maxTokens,
                    ),
                    allowTailscale = allowTailscale,
                ).collect { event ->
                    when (event) {
                        is CloakStreamEvent.Meta -> {
                            if (event.model.isNotBlank()) actualModelId = event.model
                        }
                        is CloakStreamEvent.Delta -> {
                            if (event.text.isNotEmpty()) {
                                if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                rawAccumulatedText.append(event.text)
                                flushOverlay(force = false)
                            }
                        }
                        is CloakStreamEvent.Done -> {
                            if (rawAccumulatedText.isEmpty() && event.reply.isNotBlank()) {
                                if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                rawAccumulatedText.append(event.reply)
                            }
                            if (event.model.isNotBlank()) actualModelId = event.model
                            flushOverlay(force = true)
                        }
                        is CloakStreamEvent.Error -> {
                            throw IOException(event.message)
                        }
                    }
                }
                flushOverlay(force = true)
            }

            suspend fun streamOnDeviceTier(model: ModelDescriptor) {
                actualRoute = InferenceRoute.ON_DEVICE
                actualModelId = model.id
                usedCloudRedaction = false
                host.container.onDeviceInferenceEngine.streamLocalReply(
                    model = model,
                    messages = openAiMessages,
                    telemetry = host.container.deviceTelemetry.snapshot(),
                    parameters = prefs.inferenceParameters,
                ).collect { chunk ->
                    if (chunk.reasoningDelta.isNotEmpty()) {
                        if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                        accumulatedReasoning.append(chunk.reasoningDelta)
                    }
                    if (chunk.deltaText.isNotEmpty()) {
                        if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                        rawAccumulatedText.append(chunk.deltaText)
                    }
                    if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                        flushOverlay(force = false)
                    }
                    if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                    if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                }
                if (rawAccumulatedText.isBlank()) {
                    errorMsg = "The on-device model returned no text. Try a shorter prompt or increase Max Tokens."
                }
                flushOverlay(force = true)
            }

            suspend fun escalateToShieldedCloud(cloudRoute: InferenceRoute) {
                val decision = PrivacyShieldPolicy.prepareOutbound(
                    rawText = outboundText,
                    redactionMap = turnRedactionMap,
                    isCloudRoute = true,
                    privacyShieldEnabled = shieldEnabled,
                    customEntities = prefs.customPrivateEntities,
                    allowTripwireOverride = false,
                )
                if (decision is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire) {
                    host.updateState { it.copy(pendingTripwireHits = decision.hits) }
                    throw IOException("Cloud escalation paused by Secret Tripwire — sensitive credentials detected.")
                }
                val ready = decision as PrivacyShieldPolicy.OutboundDecision.Ready
                val cloudSystem = presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." }
                val cloudWire = listOf(
                    CloudWireMessage("0-system", "system", cloudSystem),
                    CloudWireMessage("final-user", "user", ready.outboundText),
                )
                val cloudModelId = if (cloudRoute == InferenceRoute.BOUNDLESS_MPP) {
                    DefaultModels.BOUNDLESS_DEFAULT_ID
                } else {
                    DefaultModels.VENICE_DEFAULT_ID
                }
                val escalatedPrepared = PreparedCloudRequest.build(
                    threadId = activeThread.id,
                    route = cloudRoute,
                    modelName = cloudModelId,
                    wireMessages = cloudWire,
                    outgoingText = ready.outboundText,
                    redactionEntries = turnRedactionMap.snapshot(),
                    priorTurnCount = 0,
                    excludedLocalTurnCount = activeThread.messages.size / 2,
                )
                val cloudMsgs = cloudWire.map { OpenAiChatMessage(it.role, it.content) }
                actualRoute = cloudRoute
                actualModelId = cloudModelId
                usedCloudRedaction = true
                if (host.state.activeThreadId == threadWithPending.id) {
                    host.updateState { it.copy(redactionSnapshot = turnRedactionMap.snapshot()) }
                }

                when (cloudRoute) {
                    InferenceRoute.VENICE_TEE -> {
                        val auth = host.resolveVeniceAuth()
                            ?: throw IllegalStateException("Venice cloud escalation unavailable (add API key or sign in).")
                        runCloudToolLoop(cloudMsgs, cloudToolDefs) { msgs ->
                            host.container.veniceClient.streamChat(
                                auth = auth,
                                modelId = cloudModelId,
                                messages = msgs,
                                parameters = effectiveCloudParams,
                                tools = cloudToolDefs,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = escalatedPrepared.toSentReceipt() },
                            )
                        }
                    }
                    InferenceRoute.BOUNDLESS_MPP -> {
                        val apiKey = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY)
                        runCloudToolLoop(cloudMsgs, cloudToolDefs) { msgs ->
                            host.container.boundlessClient.streamChat(
                                gatewayUrl = prefs.boundlessGatewayUrl,
                                apiKey = apiKey,
                                modelId = cloudModelId,
                                messages = msgs,
                                parameters = effectiveCloudParams,
                                tools = cloudToolDefs,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = escalatedPrepared.toSentReceipt() },
                            )
                        }
                    }
                    else -> throw IllegalStateException("Unsupported cloud escalation route: $cloudRoute")
                }
            }

            try {
                when (route) {
                    InferenceRoute.VENICE_TEE -> {
                        val auth = host.resolveVeniceAuth()
                            ?: throw IllegalStateException("Add a Venice API key in Settings or sign in with Privy for x402 wallet auth.")
                        val selectedModel = freshState.availableModels.firstOrNull { it.id == targetModelId }
                        val advertisedTools = if (selectedModel?.supportsTools == false) emptyList() else cloudToolDefs
                        runCloudToolLoop(openAiMessages, advertisedTools) { msgs ->
                            host.container.veniceClient.streamChat(
                                auth = auth,
                                modelId = targetModelId,
                                messages = msgs,
                                parameters = effectiveCloudParams,
                                tools = advertisedTools,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            )
                        }
                    }

                    InferenceRoute.BOUNDLESS_MPP -> {
                        val apiKey = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY)
                        runCloudToolLoop(openAiMessages, cloudToolDefs) { msgs ->
                            host.container.boundlessClient.streamChat(
                                gatewayUrl = prefs.boundlessGatewayUrl,
                                apiKey = apiKey,
                                modelId = targetModelId,
                                messages = msgs,
                                parameters = effectiveCloudParams,
                                tools = cloudToolDefs,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            )
                        }
                    }

                    InferenceRoute.CLOAK_DESKTOP,
                    InferenceRoute.ON_DEVICE,
                    -> {
                        val device = prefs.pairedCloakDevice
                        val cloakToken = device?.let {
                            host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
                        }
                        val onDeviceModel = freshState.availableModels.firstOrNull {
                            it.route == InferenceRoute.ON_DEVICE && it.id == targetModelId
                        } ?: DefaultModels.curatedModels.first { it.route == InferenceRoute.ON_DEVICE }
                        val local = withContext(Dispatchers.IO) {
                            host.container.onDeviceInferenceEngine.inspectState(onDeviceModel)
                        }
                        // A failed check on the requested model must not redirect the prompt to a desktop.
                        if (route == InferenceRoute.ON_DEVICE) {
                            local.installedFailure?.let { throw ModelFileException(it) }
                        }
                        val telemetry = host.container.deviceTelemetry.snapshot()
                        val onDeviceGateClear = OnDeviceInferenceEngine.checkLoadGate(onDeviceModel, telemetry) == null
                        val selectedCloakModel = targetModelId.takeIf {
                            route == InferenceRoute.CLOAK_DESKTOP && it != DefaultModels.CLOAK_DESKTOP_DEFAULT_ID
                        }

                        // P2: Local routes NEVER silently escalate to Venice/Boundless cloud without explicit user action.
                        val cascadePlan = HybridInferenceCascade.resolve(
                            HybridCascadeInput(
                                preferredRoute = route,
                                policy = prefs.privacyState.allowedConnectionsPolicy,
                                hasPairedCloak = device != null && cloakToken != null,
                                cloakConfirmed = device?.confirmed == true,
                                cloakHasLanEndpoint = device != null &&
                                    LanHostValidator.isAllowedCloakEndpoint(device.endpointUrl) &&
                                    !LanHostValidator.isTailscaleHttpsUrl(device.endpointUrl),
                                cloakHasTailscaleEndpoint = device != null && (
                                    LanHostValidator.isTailscaleHttpsUrl(device.endpointUrl) ||
                                        (device.tailscaleUrl?.let { LanHostValidator.isTailscaleHttpsUrl(it) } == true)
                                    ),
                                onDeviceWeightsInstalled = local.hasUsableFile,
                                onDeviceLoadGateClear = onDeviceGateClear,
                                veniceConfigured = freshState.veniceKeySaved || host.resolveVeniceAuth() != null,
                                boundlessConfigured = freshState.boundlessKeySaved,
                                allowCloudEscalation = false,
                                isInternetOnline = freshState.networkStatus.isOnline,
                                isLocalWiFiAvailable = freshState.networkStatus.isOnWifiOrEthernet,
                            )
                        )

                        var lastCascadeError: Exception? = null
                        var succeeded = false
                        for (tier in cascadePlan.steps) {
                            try {
                                when (tier) {
                                    HybridRouteTier.CLOAK_MESH_LAN -> {
                                        if (device == null || cloakToken == null) continue
                                        streamCloakMeshTier(
                                            device = device,
                                            token = cloakToken,
                                            allowTailscale = false,
                                            requestedModelId = selectedCloakModel,
                                        )
                                    }
                                    HybridRouteTier.CLOAK_MESH_TAILSCALE -> {
                                        if (device == null || cloakToken == null) continue
                                        streamCloakMeshTier(
                                            device = device,
                                            token = cloakToken,
                                            allowTailscale = true,
                                            requestedModelId = selectedCloakModel,
                                        )
                                    }
                                    HybridRouteTier.ON_DEVICE_LITERT -> {
                                        streamOnDeviceTier(onDeviceModel)
                                    }
                                    HybridRouteTier.CLOUD_SHIELDED -> {
                                        val cloudRoute = cascadePlan.cloudEscalationRoute ?: continue
                                        escalateToShieldedCloud(cloudRoute)
                                    }
                                }
                                succeeded = true
                                break
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                lastCascadeError = e
                                // Only cascade to the next tier if no tokens have streamed yet.
                                if (e is ModelFileException || rawAccumulatedText.isNotEmpty()) throw e
                            }
                        }
                        if (!succeeded && lastCascadeError != null) {
                            throw lastCascadeError
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                errorMsg = e.message?.takeIf { it.isNotBlank() } ?: "Inference failed."
            }

            // Stop already finalized this turn if a provider returned after cancellation.
            ensureActive()
            val rawReply = rawAccumulatedText.toString()
            val restoredCount = turnRedactionMap.snapshot().count { rawReply.contains(it.placeholder) }
            // P12: Preserve any streamed local/cloud text even if a secondary step failed.
            val finalText = if (usedCloudRedaction) {
                streamingRestorer.finish().ifBlank { rawReply }
            } else {
                rawReply
            }
            val finalReceipt = sentReceipt?.copy(restoredPlaceholderCount = restoredCount)
            val latency = System.currentTimeMillis() - startMs

            // P15: If user deleted this thread mid-stream, do NOT resurrect it in memory or Room.
            if (threadWithPending.id in deletedThreadIds) {
                activeStreamingThreadId = null
                _streamingOverlay.value = null
                host.updateState { it.copy(isStreamingChat = false) }
                return@launch
            }

            val completedThread = (host.state.threads.firstOrNull { it.id == threadWithPending.id } ?: threadWithPending)
                .let { t ->
                    t.copy(
                        messages = t.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(
                                    content = finalText.ifBlank { "" },
                                    redactedOutboundContent = if (usedCloudRedaction) rawReply.takeIf { it.isNotBlank() } else null,
                                    reasoningContent = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                    route = actualRoute,
                                    modelId = actualModelId,
                                    sentCloudReceipt = finalReceipt,
                                    toolTraces = collectedToolTraces.toList(),
                                    promptTokens = promptTokens,
                                    completionTokens = completionTokens,
                                    costUsd = costUsd,
                                    latencyMs = latency,
                                    isStreaming = false,
                                    errorMessage = errorMsg,
                                )
                            } else m
                        },
                        updatedAtEpochMs = System.currentTimeMillis(),
                    )
                }

            val completedRev = markThreadMutated(completedThread.id)
            activeStreamingThreadId = null
            _streamingOverlay.value = null
            host.updateState { current ->
                current.copy(
                    isStreamingChat = false,
                    threads = current.threads.map { if (it.id == completedThread.id) completedThread else it },
                )
            }
            if (completedThread.id !in deletedThreadIds) {
                persistThread(completedThread, revision = completedRev)
            }
        }
    }

    suspend fun persistThread(thread: ChatThread, revision: Long? = null) {
        val targetRev = revision ?: markThreadMutated(thread.id)
        threadPersistMutex.withLock {
            if (thread.id in deletedThreadIds) return
            val currentLatest = latestThreadRevision[thread.id]
            if (currentLatest != null && targetRev < currentLatest) return
            val encoded = withContext(Dispatchers.Default) { host.json.encodeToString(thread) }
            val encrypted = host.container.secureVaultStore.encryptBlob(encoded, "chat:${thread.id}")
            if (thread.id in deletedThreadIds) return
            val postEncryptLatest = latestThreadRevision[thread.id]
            if (postEncryptLatest != null && targetRev < postEncryptLatest) return
            lastPersistedByThread[thread.id] = targetRev to encrypted
            host.container.database.chatThreadDao().upsert(
                ChatThreadEntity(
                    id = thread.id,
                    encryptedPayload = encrypted,
                    pinned = thread.pinned,
                    updatedAtEpochMs = thread.updatedAtEpochMs,
                )
            )
        }
    }

    fun createDefaultThread(prefs: RegentsPreferences): ChatThread {
        val now = System.currentTimeMillis()
        return ChatThread(
            id = "thread_$now",
            title = "New Private Chat",
            route = prefs.activeRoute,
            modelId = prefs.activeModelId,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
    }

    // --- Local Encrypted Memory & On-Device Model Manager ---

    fun saveLocalMemoryDoc(key: String, content: String) {
        host.scope.launch {
            val encrypted = host.container.secureVaultStore.encryptBlob(content, "mem:$key")
            host.container.database.localMemoryDao().upsert(
                LocalMemoryEntity(key = key, encryptedContent = encrypted, updatedAtEpochMs = System.currentTimeMillis())
            )
            host.updateState {
                if (key == "USER.md") it.copy(userMdContent = content) else it.copy(memoryMdContent = content)
            }
            host.postSnackbar("Saved encrypted $key")
        }
    }

    private val pendingModel: ModelDownloadState?
        get() = host.state.localModelStates.firstOrNull { it.downloading || it.waitingForWifi }

    private fun showModel(next: ModelDownloadState) {
        host.updateState { state ->
            state.copy(localModelStates = state.localModelStates.map { if (it.modelId == next.modelId) next else it })
        }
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
                // A cancelled HTTP call may surface as an IOException.
                val cancelled = !isActive || e is CancellationException
                val next = if (promoted != null) {
                    // File swap & SHA-256 verification already succeeded on disk; never resurrect stale state.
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
                            // Keep mismatch failure in memory even when disk marker write fails so
                            // sendChatPrompt keeps drafts local instead of running a corrupted file.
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

    fun clearExitDiagnostics() {
        host.scope.launch { host.container.database.exitDiagnosticDao().clearAll() }
    }

    companion object {
        private const val STREAM_UI_FLUSH_INTERVAL_MS = 50L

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

        internal fun redactCloudToolOutput(
            rawOutput: String,
            redactionMap: RedactionMap,
            shieldEnabled: Boolean,
            customEntities: List<String>,
        ): String {
            return when (
                val decision = PrivacyShieldPolicy.prepareOutbound(
                    rawText = rawOutput,
                    redactionMap = redactionMap,
                    isCloudRoute = true,
                    privacyShieldEnabled = shieldEnabled,
                    customEntities = customEntities,
                    allowTripwireOverride = false,
                )
            ) {
                is PrivacyShieldPolicy.OutboundDecision.BlockedByTripwire ->
                    "[Tool output withheld by Regents Secret Tripwire — sensitive credential detected]"
                is PrivacyShieldPolicy.OutboundDecision.Ready -> decision.outboundText
            }
        }
    }
}
