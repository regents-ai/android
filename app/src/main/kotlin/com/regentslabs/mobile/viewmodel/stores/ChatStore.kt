package com.regentslabs.mobile.viewmodel.stores

import android.net.Uri
import com.regentslabs.mobile.core.model.ChatAttachment
import com.regentslabs.mobile.core.model.ChatMessage
import com.regentslabs.mobile.core.model.ChatRole
import com.regentslabs.mobile.core.model.ChatThread
import com.regentslabs.mobile.core.model.CloakChatHistoryEntry
import com.regentslabs.mobile.core.model.CloakChatTurnRequest
import com.regentslabs.mobile.core.model.CloudWireMessage
import com.regentslabs.mobile.core.model.DefaultModels
import com.regentslabs.mobile.core.model.InferenceRoute
import com.regentslabs.mobile.core.model.PreparedCloudRequest
import com.regentslabs.mobile.core.model.RegentsToolContextSnapshot
import com.regentslabs.mobile.core.model.RegentsToolExecutor
import com.regentslabs.mobile.core.model.RegentsToolKind
import com.regentslabs.mobile.core.model.SentCloudReceipt
import com.regentslabs.mobile.core.model.SystemPromptPreset
import com.regentslabs.mobile.core.model.ToolCallTrace
import com.regentslabs.mobile.core.network.OpenAiChatMessage
import com.regentslabs.mobile.core.network.OpenAiToolCall
import com.regentslabs.mobile.core.network.OpenAiToolDefinition
import com.regentslabs.mobile.core.security.PrivacyShieldPolicy
import com.regentslabs.mobile.core.security.RedactionMap
import com.regentslabs.mobile.data.local.ChatThreadEntity
import com.regentslabs.mobile.data.local.LocalMemoryEntity
import com.regentslabs.mobile.data.local.RegentsPreferences
import com.regentslabs.mobile.data.security.SecureVaultStore
import com.regentslabs.mobile.viewmodel.ActiveModalSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    private val redactionMap = RedactionMap()
    private var streamingJob: Job? = null
    private var modelDownloadJob: Job? = null
    private var pendingReviewedCloudTurn: PendingCloudTurn? = null

    fun clearPendingCloudReview() {
        pendingReviewedCloudTurn = null
    }

    fun cancelActiveJobs() {
        streamingJob?.cancel()
        streamingJob = null
        modelDownloadJob?.cancel()
        modelDownloadJob = null
        host.updateState { it.copy(isStreamingChat = false, streamingTokensPerSecond = null) }
    }

    fun updateComposerText(text: String) {
        host.updateState { it.copy(composerText = text) }
    }

    fun selectThread(threadId: String) {
        redactionMap.clear()
        host.updateState { it.copy(activeThreadId = threadId, redactionSnapshot = emptyList()) }
    }

    fun createNewThread() {
        host.scope.launch {
            val thread = createDefaultThread(host.state.preferences)
            persistThread(thread)
            redactionMap.clear()
            host.updateState { it.copy(activeThreadId = thread.id, redactionSnapshot = emptyList()) }
        }
    }

    fun deleteThread(threadId: String) {
        host.scope.launch { host.container.database.chatThreadDao().deleteById(threadId) }
    }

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
        host.updateState { it.copy(pendingTripwireHits = null) }
    }

    fun stopChatStreaming() {
        streamingJob?.cancel()
        streamingJob = null
        host.updateState { state ->
            state.copy(
                isStreamingChat = false,
                streamingTokensPerSecond = null,
                threads = state.threads.map { t ->
                    t.copy(messages = t.messages.map { m -> if (m.isStreaming) m.copy(isStreaming = false, wasStopped = true) else m })
                },
            )
        }
    }

    fun sendChatPrompt(allowTripwireOverride: Boolean = false) {
        val state = host.state
        val rawPrompt = state.composerText.trim()
        val attachments = state.pendingAttachments
        if (rawPrompt.isEmpty() && attachments.isEmpty()) return

        val prefs = state.preferences
        val route = prefs.activeRoute
        val connectionsPolicy = prefs.privacyState.allowedConnectionsPolicy
        if (route.isCloud && !connectionsPolicy.allowsRemoteAi) {
            host.postSnackbar(connectionsPolicy.refusalMessage(route.displayName))
            return
        }

        val combinedForScan = buildString {
            append(rawPrompt)
            attachments.forEach {
                append("\n\n[File: ${it.fileName}]\n")
                append(it.extractedText)
            }
        }

        val shieldEnabled = prefs.privacyShieldEnabled || prefs.privacyState.isMasterEnabled
        val decision = PrivacyShieldPolicy.prepareOutbound(
            rawText = combinedForScan,
            redactionMap = redactionMap,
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
        val activeThread = state.activeThread ?: createDefaultThread(prefs)

        // Build exact wire messages for cloud review & transmission:
        // - NEVER sends USER.md or MEMORY.md to cloud!
        // - Per-thread local-to-cloud privacy boundary: excludes prior local-only turns
        val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
        var excludedLocalTurnCount = 0
        val cloudEligibleHistory = if (route.isCloud) {
            val recent = activeThread.messages.takeLast(12)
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
            kept.takeLast(8)
        } else {
            activeThread.messages.takeLast(8)
        }

        val wireMessages = buildList {
            if (route.isCloud) {
                val cloudSystem = presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." }
                add(CloudWireMessage("0-system", "system", cloudSystem))
            }
            cloudEligibleHistory.forEachIndexed { idx, m ->
                val redacted = m.redactedOutboundContent
                val content = if (route.isCloud && redacted != null) redacted else m.content
                add(CloudWireMessage("${idx + 1}-${m.role.name.lowercase()}", if (m.role == ChatRole.USER) "user" else "assistant", content))
            }
            add(CloudWireMessage("final-user", "user", ready.outboundText))
        }

        val preparedCloud = if (route.isCloud) {
            PreparedCloudRequest.build(
                threadId = activeThread.id,
                route = route,
                modelName = prefs.activeModelId,
                wireMessages = wireMessages,
                outgoingText = ready.outboundText,
                redactionEntries = redactionMap.snapshot(),
                priorTurnCount = cloudEligibleHistory.size / 2,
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
                    redactionSnapshot = redactionMap.snapshot(),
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
    ) {
        val state = host.state
        val prefs = state.preferences
        val route = prefs.activeRoute
        val activeThread = state.activeThread ?: createDefaultThread(prefs)

        host.updateState {
            it.copy(
                composerText = "",
                pendingAttachments = emptyList(),
                pendingTripwireHits = null,
                redactionSnapshot = redactionMap.snapshot(),
            )
        }

        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(
            id = "msg_u_$now",
            role = ChatRole.USER,
            content = rawPrompt.ifBlank { "Analyze attached document(s)." },
            redactedOutboundContent = if (redactionCount > 0) outboundText else null,
            redactionCount = redactionCount,
            attachments = attachments,
            createdAtEpochMs = now,
        )

        val toolSnapshot = RegentsToolContextSnapshot(
            smartAccountAddress = state.smartAccountAddress,
            smartAccountUsdc = state.smartAccountUsdc,
            connectedVaults = state.connectedVaults,
            agents = state.agents,
            pendingRequests = state.paymentRequests,
            spendPolicy = state.globalSpendPolicy,
            hideBalances = prefs.privacyState.hideBalances,
        )
        val initialToolTraces = if (!route.isCloud) {
            RegentsToolExecutor.detectRelevantTools(rawPrompt).map { RegentsToolExecutor.execute(it, toolSnapshot) }
        } else {
            emptyList()
        }
        val collectedToolTraces = initialToolTraces.toMutableList()
        val cloudToolDefs = RegentsToolKind.entries.map { OpenAiToolDefinition(it.toolName, it.description) }

        val assistantId = "msg_a_${now + 1}"
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            content = "",
            redactionCount = redactionCount,
            route = route,
            modelId = prefs.activeModelId,
            toolTraces = initialToolTraces,
            createdAtEpochMs = now + 1,
            isStreaming = true,
        )

        val updatedTitle = if (activeThread.messages.isEmpty()) userMsg.content.take(36) else activeThread.title
        val threadWithPending = activeThread.copy(
            title = updatedTitle,
            route = route,
            modelId = prefs.activeModelId,
            messages = activeThread.messages + userMsg + assistantPlaceholder,
            updatedAtEpochMs = now,
        )

        streamingJob?.cancel()
        streamingJob = host.scope.launch {
            host.updateState { it.copy(isStreamingChat = true, streamingTokensPerSecond = null) }
            persistThread(threadWithPending)

            val presetPrompt = SystemPromptPreset.byId(prefs.systemPromptPresetId).prompt
            val openAiMessages = if (route.isCloud && preparedCloud != null) {
                preparedCloud.wireMessages.map { OpenAiChatMessage(it.role, it.content) }
            } else {
                val localSystem = buildString {
                    appendLine(presetPrompt.ifBlank { "You are Regents, a concise private AI assistant." })
                    if (state.userMdContent.isNotBlank()) appendLine("User profile:\n${state.userMdContent.take(1_500)}")
                    if (state.memoryMdContent.isNotBlank()) appendLine("Local notes:\n${state.memoryMdContent.take(1_500)}")
                    if (initialToolTraces.isNotEmpty()) {
                        appendLine("Verified local Regents tool output:")
                        initialToolTraces.forEach { appendLine("- ${it.toolName}: ${it.resultSummary}") }
                    }
                }
                buildList {
                    add(OpenAiChatMessage("system", localSystem))
                    activeThread.messages.takeLast(8).forEach { m ->
                        add(OpenAiChatMessage(if (m.role == ChatRole.USER) "user" else "assistant", m.content))
                    }
                    add(OpenAiChatMessage("user", outboundText))
                }
            }

            val startMs = System.currentTimeMillis()
            var firstTokenMs: Long? = null
            val accumulatedText = StringBuilder()
            val accumulatedReasoning = StringBuilder()
            var promptTokens: Int? = null
            var completionTokens: Int? = null
            var costUsd: Double? = null
            var sentReceipt: SentCloudReceipt? = null
            var errorMsg: String? = null

            fun currentTokensPerSecond(): Double? {
                val t0 = firstTokenMs ?: return null
                val elapsedSec = (System.currentTimeMillis() - t0) / 1000.0
                if (elapsedSec < 0.15) return null
                val estTokens = (accumulatedText.length + accumulatedReasoning.length) / 4.0
                return (estTokens / elapsedSec).takeIf { it.isFinite() && it > 0.1 }
            }

            try {
                when (route) {
                    InferenceRoute.CLOAK_DESKTOP -> {
                        val device = prefs.pairedCloakDevice
                            ?: throw IllegalStateException("Pair Cloak Desktop in the Cloak Deck first.")
                        val token = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_CLOAK_BEARER_TOKEN)
                            ?: throw IllegalStateException("Missing Cloak bearer token; re-pair desktop.")
                        val history = activeThread.messages
                            .filter { !it.wasStopped && it.content.isNotBlank() && it.role != ChatRole.SYSTEM }
                            .takeLast(12)
                            .map { CloakChatHistoryEntry(if (it.role == ChatRole.USER) "user" else "assistant", it.content) }
                        val reply = host.container.cloakClient.sendChatTurn(
                            device = device,
                            bearerToken = token,
                            request = CloakChatTurnRequest(
                                threadID = activeThread.cloakThreadId,
                                prompt = outboundText,
                                history = history,
                                model = prefs.activeModelId.takeUnless { it == DefaultModels.CLOAK_DESKTOP_DEFAULT_ID },
                                maxTokens = prefs.inferenceParameters.maxTokens,
                            ),
                        )
                        accumulatedText.append(reply.answer)
                    }

                    InferenceRoute.VENICE_TEE -> {
                        val auth = host.resolveVeniceAuth()
                            ?: throw IllegalStateException("Add a Venice API key in Settings or sign in with Privy for x402 wallet auth.")
                        val selectedModel = state.availableModels.firstOrNull { it.id == prefs.activeModelId }
                        val advertisedTools = if (selectedModel?.supportsTools == false) emptyList() else cloudToolDefs
                        val conversationMsgs = openAiMessages.toMutableList()

                        for (round in 0..2) {
                            var pendingCalls: List<OpenAiToolCall> = emptyList()
                            host.container.veniceClient.streamChat(
                                auth = auth,
                                modelId = prefs.activeModelId,
                                messages = conversationMsgs,
                                parameters = prefs.inferenceParameters,
                                tools = advertisedTools,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            ).collect { chunk ->
                                if (chunk.reasoningDelta.isNotEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                    accumulatedReasoning.append(chunk.reasoningDelta)
                                }
                                if (chunk.deltaText.isNotEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                    accumulatedText.append(chunk.deltaText)
                                }
                                if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                                    updateStreamingMessage(
                                        threadId = threadWithPending.id,
                                        messageId = assistantId,
                                        content = redactionMap.restore(accumulatedText.toString()),
                                        reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                        toolTraces = collectedToolTraces.toList(),
                                        streaming = true,
                                        tokensPerSec = currentTokensPerSecond(),
                                    )
                                }
                                if (chunk.completedToolCalls.isNotEmpty()) pendingCalls = chunk.completedToolCalls
                                if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                                if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                                if (chunk.costUsd != null) costUsd = chunk.costUsd
                            }
                            if (pendingCalls.isEmpty() || round == 2) break
                            conversationMsgs += OpenAiChatMessage(role = "assistant", content = "", toolCalls = pendingCalls)
                            pendingCalls.forEach { call ->
                                val trace = RegentsToolExecutor.executeByName(call.name, toolSnapshot)
                                collectedToolTraces += trace
                                conversationMsgs += OpenAiChatMessage(
                                    role = "tool",
                                    name = call.name,
                                    toolCallId = call.id,
                                    content = trace.resultSummary,
                                )
                            }
                            updateStreamingMessage(
                                threadId = threadWithPending.id,
                                messageId = assistantId,
                                content = redactionMap.restore(accumulatedText.toString()),
                                reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                toolTraces = collectedToolTraces.toList(),
                                streaming = true,
                                tokensPerSec = currentTokensPerSecond(),
                            )
                        }
                    }

                    InferenceRoute.BOUNDLESS_MPP -> {
                        val apiKey = host.container.secureVaultStore.getSecret(SecureVaultStore.KEY_BOUNDLESS_API_KEY)
                        val conversationMsgs = openAiMessages.toMutableList()
                        for (round in 0..2) {
                            var pendingCalls: List<OpenAiToolCall> = emptyList()
                            host.container.boundlessClient.streamChat(
                                gatewayUrl = prefs.boundlessGatewayUrl,
                                apiKey = apiKey,
                                modelId = prefs.activeModelId,
                                messages = conversationMsgs,
                                parameters = prefs.inferenceParameters,
                                tools = cloudToolDefs,
                                onRequestSent = { if (sentReceipt == null) sentReceipt = preparedCloud?.toSentReceipt() },
                            ).collect { chunk ->
                                if (chunk.reasoningDelta.isNotEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                    accumulatedReasoning.append(chunk.reasoningDelta)
                                }
                                if (chunk.deltaText.isNotEmpty()) {
                                    if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                    accumulatedText.append(chunk.deltaText)
                                }
                                if (chunk.deltaText.isNotEmpty() || chunk.reasoningDelta.isNotEmpty()) {
                                    updateStreamingMessage(
                                        threadId = threadWithPending.id,
                                        messageId = assistantId,
                                        content = redactionMap.restore(accumulatedText.toString()),
                                        reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                        toolTraces = collectedToolTraces.toList(),
                                        streaming = true,
                                        tokensPerSec = currentTokensPerSecond(),
                                    )
                                }
                                if (chunk.completedToolCalls.isNotEmpty()) pendingCalls = chunk.completedToolCalls
                                if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                                if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                                if (chunk.costUsd != null) costUsd = chunk.costUsd
                            }
                            if (pendingCalls.isEmpty() || round == 2) break
                            conversationMsgs += OpenAiChatMessage(role = "assistant", content = "", toolCalls = pendingCalls)
                            pendingCalls.forEach { call ->
                                val trace = RegentsToolExecutor.executeByName(call.name, toolSnapshot)
                                collectedToolTraces += trace
                                conversationMsgs += OpenAiChatMessage(
                                    role = "tool",
                                    name = call.name,
                                    toolCallId = call.id,
                                    content = trace.resultSummary,
                                )
                            }
                            updateStreamingMessage(
                                threadId = threadWithPending.id,
                                messageId = assistantId,
                                content = redactionMap.restore(accumulatedText.toString()),
                                reasoning = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
                                toolTraces = collectedToolTraces.toList(),
                                streaming = true,
                                tokensPerSec = currentTokensPerSecond(),
                            )
                        }
                    }

                    InferenceRoute.ON_DEVICE -> {
                        val model = state.availableModels.firstOrNull { it.id == prefs.activeModelId }
                            ?: DefaultModels.curatedModels.first { it.route == InferenceRoute.ON_DEVICE }
                        host.container.onDeviceInferenceEngine.streamLocalReply(
                            model = model,
                            messages = openAiMessages,
                            toolSummaries = initialToolTraces.map { "${it.toolName}: ${it.resultSummary}" },
                            telemetry = host.container.deviceTelemetry.snapshot(),
                            parameters = prefs.inferenceParameters,
                        ).collect { chunk ->
                            if (chunk.deltaText.isNotEmpty()) {
                                if (firstTokenMs == null) firstTokenMs = System.currentTimeMillis()
                                accumulatedText.append(chunk.deltaText)
                                updateStreamingMessage(
                                    threadId = threadWithPending.id,
                                    messageId = assistantId,
                                    content = accumulatedText.toString(),
                                    reasoning = null,
                                    toolTraces = collectedToolTraces.toList(),
                                    streaming = true,
                                    tokensPerSec = currentTokensPerSecond(),
                                )
                            }
                            if (chunk.promptTokens != null) promptTokens = chunk.promptTokens
                            if (chunk.completionTokens != null) completionTokens = chunk.completionTokens
                        }
                    }
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "Inference failed."
            }

            val rawReply = accumulatedText.toString()
            val restoredCount = redactionMap.snapshot().count { rawReply.contains(it.placeholder) }
            val finalText = redactionMap.restore(rawReply)
            val finalReceipt = sentReceipt?.copy(restoredPlaceholderCount = restoredCount)
            val latency = System.currentTimeMillis() - startMs

            val completedThread = (host.state.threads.firstOrNull { it.id == threadWithPending.id } ?: threadWithPending)
                .let { t ->
                    t.copy(
                        messages = t.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(
                                    content = finalText.ifBlank { if (errorMsg != null) "Unable to complete request." else "" },
                                    reasoningContent = accumulatedReasoning.toString().takeIf { it.isNotBlank() },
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

            persistThread(completedThread)
            host.updateState { it.copy(isStreamingChat = false, streamingTokensPerSecond = null) }
        }
    }

    private fun updateStreamingMessage(
        threadId: String,
        messageId: String,
        content: String,
        reasoning: String?,
        toolTraces: List<ToolCallTrace>,
        streaming: Boolean,
        tokensPerSec: Double?,
    ) {
        host.updateState { state ->
            state.copy(
                streamingTokensPerSecond = tokensPerSec,
                threads = state.threads.map { thread ->
                    if (thread.id != threadId) thread
                    else thread.copy(
                        messages = thread.messages.map { msg ->
                            if (msg.id == messageId) {
                                msg.copy(
                                    content = content,
                                    reasoningContent = reasoning,
                                    toolTraces = toolTraces,
                                    isStreaming = streaming,
                                )
                            } else msg
                        }
                    )
                }
            )
        }
    }

    suspend fun persistThread(thread: ChatThread) {
        val encoded = host.json.encodeToString(thread)
        val encrypted = host.container.secureVaultStore.encryptBlob(encoded, "chat:${thread.id}")
        host.container.database.chatThreadDao().upsert(
            ChatThreadEntity(
                id = thread.id,
                encryptedPayload = encrypted,
                pinned = thread.pinned,
                updatedAtEpochMs = thread.updatedAtEpochMs,
            )
        )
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

    fun downloadLocalModel(modelId: String) {
        val descriptor = DefaultModels.curatedModels.firstOrNull { it.id == modelId } ?: return
        modelDownloadJob?.cancel()
        modelDownloadJob = host.scope.launch {
            try {
                host.container.onDeviceInferenceEngine.downloadModel(descriptor).collect { progressState ->
                    host.updateState { s ->
                        s.copy(
                            localModelStates = s.localModelStates.map { if (it.modelId == modelId) progressState else it }
                        )
                    }
                    host.container.notificationCoordinator.updateModelDownloadProgress(
                        modelId = modelId,
                        progressPercent = (progressState.progress * 100).toInt(),
                        statusText = progressState.statusLabel,
                    )
                }
                host.postSnackbar("Installed $modelId locally")
            } catch (e: Exception) {
                host.container.notificationCoordinator.clearModelDownloadProgress()
                refreshLocalModelStates()
                host.postSnackbar("Download stopped: ${e.message}")
            }
        }
    }

    fun cancelLocalModelDownload() {
        modelDownloadJob?.cancel()
        modelDownloadJob = null
        host.container.notificationCoordinator.clearModelDownloadProgress()
        refreshLocalModelStates()
    }

    fun deleteLocalModel(modelId: String) {
        host.container.onDeviceInferenceEngine.deleteInstalledModel(modelId)
        refreshLocalModelStates()
        host.postSnackbar("Removed local model weights")
    }

    private fun refreshLocalModelStates() {
        host.updateState {
            it.copy(
                localModelStates = DefaultModels.curatedModels
                    .filter { m -> m.route == InferenceRoute.ON_DEVICE }
                    .map { m -> host.container.onDeviceInferenceEngine.inspectState(m) }
            )
        }
    }

    fun clearExitDiagnostics() {
        host.scope.launch { host.container.database.exitDiagnosticDao().clearAll() }
    }
}
