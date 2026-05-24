package com.libo14.kaoyanmathagent.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.libo14.kaoyanmathagent.data.AppDatabase
import com.libo14.kaoyanmathagent.data.AppSettings
import com.libo14.kaoyanmathagent.data.ApiProfile
import com.libo14.kaoyanmathagent.data.LearningAssetEntity
import com.libo14.kaoyanmathagent.data.SettingsStore
import com.libo14.kaoyanmathagent.data.ThreadEntity
import com.libo14.kaoyanmathagent.data.ThreadMessageEntity
import com.libo14.kaoyanmathagent.importer.QuestionImporter
import com.libo14.kaoyanmathagent.llm.OpenAiCompatibleClient
import com.libo14.kaoyanmathagent.orchestrator.FollowUpResult
import com.libo14.kaoyanmathagent.orchestrator.SolveResult
import com.libo14.kaoyanmathagent.orchestrator.SolveProgress
import com.libo14.kaoyanmathagent.orchestrator.TutorOrchestrator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class Tab { Study, Hub, Settings }
enum class AppScreen { Study, Processing, Reader, Hub, Settings }
enum class ComposerMode { Solve, FollowUp, Edit }
enum class ReaderSource { Result, FollowUp, Asset }

data class AppUiState(
    val settings: AppSettings = AppSettings(),
    val tab: Tab = Tab.Study,
    val screen: AppScreen = AppScreen.Study,
    val readerSource: ReaderSource? = null,
    val input: String = "",
    val imageUri: Uri? = null,
    val composerExpanded: Boolean = true,
    val composerMode: ComposerMode = ComposerMode.Solve,
    val loading: Boolean = false,
    val status: String = "",
    val showProcessingRoute: Boolean = false,
    val processingPreview: String = "",
    val errorMessage: String? = null,
    val currentResult: SolveResult? = null,
    val currentFollowUp: FollowUpResult? = null,
    val currentThreadBundle: LearningAssetEntity? = null,
    val currentConversationSummary: LearningAssetEntity? = null,
    val activeContextAsset: LearningAssetEntity? = null,
    val currentThreadId: String? = null,
    val chatMessages: List<ThreadMessageEntity> = emptyList(),
    val recentThreads: List<ThreadEntity> = emptyList(),
    val hubFilter: String = "due",
    val hubQuery: String = "",
    val hubItems: List<LearningAssetEntity> = emptyList(),
    val selectedAsset: LearningAssetEntity? = null,
    val hubTotalCount: Int = 0,
    val hubFavoriteCount: Int = 0,
    val hubDueCount: Int = 0,
    val hubNewCount: Int = 0,
    val hubMasteredCount: Int = 0,
    val reviewSessionQueue: List<String> = emptyList(),
    val reviewSessionCurrentId: String? = null,
    val reviewSessionCompleted: Int = 0,
    val reviewSessionTotal: Int = 0,
    val reviewSessionForgottenIds: Set<String> = emptySet(),
    val questionCount: Int = 0
)

private data class ConversationDraft(
    val currentThreadId: String?,
    val text: String,
    val imageUri: Uri?,
    val contextAsset: LearningAssetEntity?,
    val pendingMessageId: String
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.get(application)
    private val settingsStore = SettingsStore(application)
    private val importer = QuestionImporter(application)
    private val orchestrator = TutorOrchestrator(
        db.questionDao(),
        db.learningAssetDao(),
        db.threadDao(),
        OpenAiCompatibleClient(application)
    )
    private val _state = MutableStateFlow(AppUiState(settings = settingsStore.load()))
    val state: StateFlow<AppUiState> = _state
    private var workJob: Job? = null
    private var workToken: Int = 0
    private var lastConversationDraft: ConversationDraft? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            seedIfNeeded()
            refresh()
        }
    }

    fun setTab(tab: Tab) {
        _state.update {
            it.copy(
                tab = tab,
                screen = when (tab) {
                    Tab.Study -> AppScreen.Study
                    Tab.Hub -> AppScreen.Hub
                    Tab.Settings -> AppScreen.Settings
                },
                selectedAsset = if (tab == Tab.Hub) it.selectedAsset else null,
                readerSource = null,
                activeContextAsset = if (tab == Tab.Study) it.activeContextAsset else null,
                showProcessingRoute = false
            )
        }
        refresh()
    }

    fun updateInput(value: String) = _state.update { it.copy(input = value) }
    fun clearError() = _state.update { it.copy(errorMessage = null, status = "") }
    fun setImage(uri: Uri?) = _state.update {
        it.copy(
            imageUri = uri,
            composerExpanded = true,
            composerMode = ComposerMode.Solve,
            status = if (uri == null) "" else "待识别 · 已选择图片",
            showProcessingRoute = false,
            processingPreview = "",
            errorMessage = null
        )
    }
    fun setHubFilter(filter: String) {
        _state.update { it.copy(hubFilter = filter, selectedAsset = null) }
        refresh()
    }
    fun updateHubQuery(query: String) {
        _state.update { it.copy(hubQuery = query.take(80), selectedAsset = null) }
        refresh()
    }
    fun openAsset(item: LearningAssetEntity) = _state.update {
        it.copy(
            selectedAsset = item,
            screen = AppScreen.Reader,
            readerSource = ReaderSource.Asset,
            reviewSessionQueue = emptyList(),
            reviewSessionCurrentId = null,
            reviewSessionCompleted = 0,
            reviewSessionTotal = 0,
            reviewSessionForgottenIds = emptySet(),
            showProcessingRoute = false,
            errorMessage = null
        )
    }

    fun startReviewSession() {
        viewModelScope.launch(Dispatchers.IO) {
            val limit = state.value.settings.dailyReviewLimit.coerceIn(1, 100)
            val queue = orchestrator.dueReviewQueue(limit)
            if (queue.isEmpty()) {
                _state.update {
                    it.copy(
                        tab = Tab.Hub,
                        screen = AppScreen.Hub,
                        selectedAsset = null,
                        readerSource = null,
                        reviewSessionQueue = emptyList(),
                        reviewSessionCurrentId = null,
                        reviewSessionCompleted = 0,
                        reviewSessionTotal = 0,
                        reviewSessionForgottenIds = emptySet(),
                        status = "今日复习已完成",
                        errorMessage = null
                    )
                }
                refresh()
                return@launch
            }
            val first = queue.first()
            _state.update {
                it.copy(
                    tab = Tab.Hub,
                    screen = AppScreen.Reader,
                    selectedAsset = first,
                    readerSource = ReaderSource.Asset,
                    reviewSessionQueue = queue.drop(1).map { item -> item.id },
                    reviewSessionCurrentId = first.id,
                    reviewSessionCompleted = 0,
                    reviewSessionTotal = queue.size,
                    reviewSessionForgottenIds = emptySet(),
                    status = "复习 1/${queue.size}",
                    showProcessingRoute = false,
                    errorMessage = null
                )
            }
        }
    }

    fun closeReader() {
        val snapshot = state.value
        val wasReviewSession = snapshot.readerSource == ReaderSource.Asset && snapshot.reviewSessionTotal > 0
        _state.update {
            when (snapshot.readerSource) {
                ReaderSource.Asset -> it.copy(
                    screen = AppScreen.Hub,
                    tab = Tab.Hub,
                    selectedAsset = null,
                    readerSource = null,
                    reviewSessionQueue = emptyList(),
                    reviewSessionCurrentId = null,
                    reviewSessionCompleted = 0,
                    reviewSessionTotal = 0,
                    reviewSessionForgottenIds = emptySet(),
                    status = if (wasReviewSession) "已退出本次复习" else it.status,
                    showProcessingRoute = false
                )
                ReaderSource.FollowUp -> it.copy(
                    screen = AppScreen.Reader,
                    tab = Tab.Study,
                    readerSource = ReaderSource.Result,
                    currentFollowUp = null,
                    showProcessingRoute = false
                )
                else -> it.copy(
                    screen = AppScreen.Study,
                    tab = Tab.Study,
                    selectedAsset = null,
                    readerSource = null,
                    currentFollowUp = null,
                    composerExpanded = false,
                    showProcessingRoute = false
                )
            }
        }
    }

    fun closeAsset() = closeReader()

    fun cancelActiveWork() {
        workToken += 1
        workJob?.cancel()
        _state.update {
            it.copy(
                loading = false,
                showProcessingRoute = false,
                screen = AppScreen.Study,
                tab = Tab.Study,
                composerExpanded = true,
                status = "已返回，可继续编辑题目",
                errorMessage = null
            )
        }
    }

    fun saveSettings(settings: AppSettings) {
        settingsStore.save(settings)
        _state.update { it.copy(settings = settings, status = "配置已保存") }
    }

    fun continueFollowUp() {
        _state.update {
            it.copy(
                composerExpanded = true,
                composerMode = ComposerMode.FollowUp,
                screen = AppScreen.Study,
                tab = Tab.Study,
                readerSource = null,
                input = "",
                imageUri = null,
                status = "继续追问",
                showProcessingRoute = false,
                errorMessage = null
            )
        }
    }

    fun editCurrentQuestion() {
        val current = state.value.currentResult ?: return
        _state.update {
            it.copy(
                composerExpanded = true,
                composerMode = ComposerMode.Edit,
                screen = AppScreen.Study,
                tab = Tab.Study,
                readerSource = null,
                input = current.questionText,
                imageUri = null,
                status = "可修改题目后重新解析",
                showProcessingRoute = false,
                errorMessage = null
            )
        }
    }

    fun collapseComposer() {
        if (state.value.currentResult != null) {
            _state.update {
                it.copy(
                    composerExpanded = false,
                    input = "",
                    imageUri = null,
                    screen = AppScreen.Reader,
                    tab = Tab.Study,
                    readerSource = ReaderSource.Result,
                    showProcessingRoute = false,
                    errorMessage = null
                )
            }
        }
    }

    fun startNewQuestion() {
        lastConversationDraft = null
        _state.update {
            it.copy(
                input = "",
                imageUri = null,
                composerExpanded = true,
                composerMode = ComposerMode.Solve,
                currentResult = null,
            currentThreadBundle = null,
            currentConversationSummary = null,
            activeContextAsset = null,
            currentThreadId = null,
                chatMessages = emptyList(),
                selectedAsset = null,
                screen = AppScreen.Study,
                tab = Tab.Study,
                readerSource = null,
                currentFollowUp = null,
                status = "",
                showProcessingRoute = false,
                processingPreview = "",
                errorMessage = null
            )
        }
    }

    fun openThread(thread: ThreadEntity) {
        lastConversationDraft = null
        viewModelScope.launch(Dispatchers.IO) {
            val messages = db.threadDao().messages(thread.id)
            val summary = orchestrator.conversationSummary(thread.id)
            val contextAsset = thread.sourceAssetId?.let { assetId -> db.learningAssetDao().findById(assetId) }
            _state.update {
                it.copy(
                    tab = Tab.Study,
                    screen = AppScreen.Study,
                    readerSource = null,
                    currentThreadId = thread.id,
                    chatMessages = messages,
                    currentConversationSummary = summary,
                    currentThreadBundle = summary,
                    activeContextAsset = contextAsset,
                    currentResult = SolveResult(
                        threadId = thread.id,
                        questionText = thread.questionText,
                        answerMarkdown = thread.answerMarkdown,
                        route = "conversation",
                        localMatches = emptyList()
                    ),
                    currentFollowUp = null,
                    input = "",
                    imageUri = null,
                    composerExpanded = true,
                    composerMode = ComposerMode.FollowUp,
                    status = "已打开历史对话",
                    showProcessingRoute = false,
                    errorMessage = null
                )
            }
        }
    }

    fun sendConversationMessage() {
        val s = state.value
        if (s.input.isBlank() && s.imageUri == null) return
        val draft = ConversationDraft(
            currentThreadId = s.currentThreadId,
            text = s.input,
            imageUri = s.imageUri,
            contextAsset = s.activeContextAsset,
            pendingMessageId = "pending-${UUID.randomUUID()}"
        )
        lastConversationDraft = draft
        submitConversationMessage(draft, appendPending = true)
    }

    fun retryLastConversationMessage() {
        val draft = lastConversationDraft ?: return
        val shouldAppendPending = state.value.chatMessages.none { it.id == draft.pendingMessageId }
        submitConversationMessage(draft, appendPending = shouldAppendPending)
    }

    private fun submitConversationMessage(draft: ConversationDraft, appendPending: Boolean) {
        val displayQuestion = draft.text.trim().ifBlank { if (draft.imageUri != null) "这道题" else "" }
        val pendingMessage = ThreadMessageEntity(
            id = draft.pendingMessageId,
            threadId = draft.currentThreadId ?: "pending-thread",
            role = "user",
            content = displayQuestion,
            imageUri = draft.imageUri?.toString(),
            createdAt = System.currentTimeMillis()
        )
        _state.update {
            it.copy(
                chatMessages = if (appendPending) it.chatMessages + pendingMessage else it.chatMessages,
                input = "",
                imageUri = null,
                currentConversationSummary = null,
                currentThreadBundle = null,
                status = if (draft.imageUri == null) "正在思考" else "正在识别题干",
                errorMessage = null
            )
        }
        launchWork(
            message = if (draft.imageUri == null) "正在思考" else "正在识别题干",
            showProcessingRoute = false,
            initialPreview = ""
        ) { isCurrent ->
            val result = orchestrator.sendConversationTurn(
                settings = state.value.settings,
                currentThreadId = draft.currentThreadId,
                text = draft.text,
                imageUri = draft.imageUri,
                contextAsset = draft.contextAsset
            ) { progress ->
                if (isCurrent()) {
                    _state.update {
                        it.copy(
                            status = progress.stage,
                            processingPreview = progress.questionPreview ?: it.processingPreview
                        )
                    }
                }
            }
            if (!isCurrent()) return@launchWork
            lastConversationDraft = null
            val messages = db.threadDao().messages(result.threadId)
            val summary = orchestrator.conversationSummary(result.threadId)
            val contextAsset = draft.contextAsset ?: db.threadDao().findById(result.threadId)
                ?.sourceAssetId
                ?.let { assetId -> db.learningAssetDao().findById(assetId) }
            _state.update {
                it.copy(
                    currentThreadId = result.threadId,
                    currentResult = result,
                    currentConversationSummary = summary,
                    currentThreadBundle = summary,
                    activeContextAsset = contextAsset,
                    chatMessages = messages,
                    input = "",
                    imageUri = null,
                    composerExpanded = true,
                    composerMode = ComposerMode.FollowUp,
                    screen = AppScreen.Study,
                    tab = Tab.Study,
                    readerSource = null,
                    status = if (summary != null) "回答完成 · 已有收藏总结" else "回答完成",
                    showProcessingRoute = false,
                    processingPreview = "",
                    errorMessage = null
                )
            }
            refresh()
        }
    }

    fun saveCurrentConversationSummary(stage: String = "foundation") {
        val s = state.value
        val threadId = s.currentThreadId ?: s.currentResult?.threadId ?: return
        launchWork("正在生成收藏总结...") { isCurrent ->
            val item = orchestrator.saveConversationSummary(s.settings, threadId, stage)
            if (!isCurrent()) return@launchWork
            _state.update {
                it.copy(
                    currentConversationSummary = item,
                    currentThreadBundle = item,
                    status = "已收藏为对话总结 · 已加入复习队列"
                )
            }
            refresh()
        }
    }

    fun solve() {
        val s = state.value
        if (s.input.isBlank() && s.imageUri == null) return
        launchWork(
            message = if (s.imageUri == null) "检索本地题库" else "识别题目中",
            showProcessingRoute = true,
            initialPreview = ""
        ) { isCurrent ->
            val result = orchestrator.solve(s.settings, s.input, s.imageUri) { progress: SolveProgress ->
                if (isCurrent()) {
                    _state.update {
                        it.copy(
                            status = progress.stage,
                            processingPreview = progress.questionPreview ?: it.processingPreview
                        )
                    }
                }
            }
            if (!isCurrent()) return@launchWork
            _state.update { it.copy(status = "渲染公式") }
            val finalStatus = if (result.route == "local_plus_model") "解析完成 · 本地 + 模型" else "解析完成 · 模型"
            val messages = db.threadDao().messages(result.threadId)
            val summary = orchestrator.conversationSummary(result.threadId)
            _state.update {
                it.copy(
                    currentResult = result,
                    currentThreadId = result.threadId,
                    chatMessages = messages,
                    currentConversationSummary = summary,
                    currentThreadBundle = null,
                    input = "",
                    imageUri = null,
                    composerExpanded = false,
                    composerMode = ComposerMode.FollowUp,
                    screen = AppScreen.Reader,
                    tab = Tab.Study,
                    readerSource = ReaderSource.Result,
                    status = finalStatus,
                    showProcessingRoute = false,
                    processingPreview = "",
                    errorMessage = null
                )
            }
        }
    }

    fun followUp() {
        val s = state.value
        if (s.input.isBlank()) return
        launchWork(
            message = "组织追问思路",
            showProcessingRoute = true,
            initialPreview = s.currentResult?.questionText.orEmpty()
        ) { isCurrent ->
            val result = orchestrator.followUp(s.settings, s.currentResult, s.input)
            val bundle = orchestrator.threadBundle(result.threadId)
            val summary = orchestrator.conversationSummary(result.threadId)
            val messages = db.threadDao().messages(result.threadId)
            if (!isCurrent()) return@launchWork
            _state.update {
                it.copy(
                    currentFollowUp = result,
                    currentThreadBundle = bundle,
                    currentConversationSummary = summary,
                    currentThreadId = result.threadId,
                    chatMessages = messages,
                    input = "",
                    imageUri = null,
                    composerExpanded = false,
                    composerMode = ComposerMode.FollowUp,
                    screen = AppScreen.Reader,
                    tab = Tab.Study,
                    readerSource = ReaderSource.FollowUp,
                    status = if (bundle != null) "追问完成 · 已追加到收藏" else "追问完成",
                    showProcessingRoute = false,
                    errorMessage = null
                )
            }
            if (bundle != null) refresh()
        }
    }

    fun saveCurrentThreadBundle(stage: String = "foundation") {
        val result = state.value.currentResult ?: return
        launchWork("正在收藏整段追问...") { isCurrent ->
            val bundle = orchestrator.saveThreadBundle(result, stage)
            if (!isCurrent()) return@launchWork
            _state.update {
                it.copy(
                    currentThreadBundle = bundle,
                    status = "已收藏整段 · 后续追问自动追加"
                )
            }
            refresh()
        }
    }

    fun saveCurrent(stage: String, type: String) {
        val result = state.value.currentResult ?: return
        launchWork("正在保存...") { isCurrent ->
            val savedType = if (type == "favorite") "question" else type
            val favorite = type == "favorite"
            orchestrator.saveAsset(result, type = savedType, stage = stage, favorite = favorite)
            if (!isCurrent()) return@launchWork
            refresh()
            _state.update {
                it.copy(
                    status = if (favorite) "已收藏" else "已保存到收藏夹"
                )
            }
        }
    }

    fun updateSelectedAssetStage(stage: String) {
        val item = state.value.selectedAsset ?: return
        launchWork("正在更新阶段...") { isCurrent ->
            val updated = orchestrator.updateAssetStage(item.id, stage)
            if (!isCurrent()) return@launchWork
            refresh()
            _state.update {
                it.copy(
                    selectedAsset = updated,
                    status = "已更新收藏状态"
                )
            }
        }
    }

    fun toggleSelectedAssetFavorite() {
        val item = state.value.selectedAsset ?: return
        launchWork(if (item.favorite) "正在取消收藏..." else "正在收藏...") { isCurrent ->
            val updated = orchestrator.updateAssetFavorite(item.id, !item.favorite)
            if (!isCurrent()) return@launchWork
            refresh()
            _state.update {
                val removedFromReview = updated?.favorite == false
                it.copy(
                    selectedAsset = updated,
                    reviewSessionQueue = if (removedFromReview) {
                        it.reviewSessionQueue.filterNot { queuedId -> queuedId == item.id }
                    } else {
                        it.reviewSessionQueue
                    },
                    status = if (updated?.favorite == true) "已收藏" else "已取消收藏"
                )
            }
        }
    }

    fun clearFavorites() {
        launchWork("正在清空收藏夹...") { isCurrent ->
            val deleted = orchestrator.clearFavorites()
            if (!isCurrent()) return@launchWork
            _state.update {
                it.copy(
                    tab = Tab.Hub,
                    screen = AppScreen.Hub,
                    selectedAsset = null,
                    readerSource = null,
                    reviewSessionQueue = emptyList(),
                    reviewSessionCurrentId = null,
                    reviewSessionCompleted = 0,
                    reviewSessionTotal = 0,
                    reviewSessionForgottenIds = emptySet(),
                    currentThreadBundle = null,
                    currentConversationSummary = null,
                    activeContextAsset = null,
                    hubFilter = "all",
                    hubQuery = "",
                    status = "已清空收藏夹（$deleted 条）",
                    showProcessingRoute = false,
                    errorMessage = null
                )
            }
            refresh()
        }
    }

    fun reviewAsset(id: String, quality: Int) {
        launchWork("正在更新复习队列...") { isCurrent ->
            val session = state.value
            val inReviewSession = session.reviewSessionTotal > 0 && session.reviewSessionCurrentId == id
            val updated = orchestrator.reviewAsset(id, quality)
            if (!isCurrent()) return@launchWork
            if (inReviewSession) {
                val alreadyForgotten = session.reviewSessionForgottenIds.contains(id)
                val retryLaterInSession = quality <= 1 && !alreadyForgotten
                val nextForgottenIds = if (quality <= 1) {
                    session.reviewSessionForgottenIds + id
                } else {
                    session.reviewSessionForgottenIds
                }
                val nextCompleted = if (retryLaterInSession) {
                    session.reviewSessionCompleted
                } else {
                    (session.reviewSessionCompleted + 1).coerceAtMost(session.reviewSessionTotal)
                }
                val nextQueueIds = if (retryLaterInSession) {
                    session.reviewSessionQueue + id
                } else {
                    session.reviewSessionQueue
                }
                val (nextAsset, remainingQueue) = nextReviewAsset(nextQueueIds)
                if (nextAsset == null) {
                    _state.update {
                        it.copy(
                            tab = Tab.Hub,
                            screen = AppScreen.Hub,
                            selectedAsset = null,
                            readerSource = null,
                            reviewSessionQueue = emptyList(),
                            reviewSessionCurrentId = null,
                            reviewSessionCompleted = 0,
                            reviewSessionTotal = 0,
                            reviewSessionForgottenIds = emptySet(),
                            status = "本次复习完成",
                            showProcessingRoute = false,
                            errorMessage = null
                        )
                    }
                } else {
                    val progress = (nextCompleted + 1).coerceAtMost(session.reviewSessionTotal)
                    _state.update {
                        it.copy(
                            selectedAsset = nextAsset,
                            screen = AppScreen.Reader,
                            tab = Tab.Hub,
                            readerSource = ReaderSource.Asset,
                            reviewSessionQueue = remainingQueue,
                            reviewSessionCurrentId = nextAsset.id,
                            reviewSessionCompleted = nextCompleted,
                            reviewSessionTotal = session.reviewSessionTotal,
                            reviewSessionForgottenIds = nextForgottenIds,
                            status = "复习 $progress/${session.reviewSessionTotal}",
                            showProcessingRoute = false,
                            errorMessage = null
                        )
                    }
                }
                refresh()
            } else {
                _state.update {
                    it.copy(
                        selectedAsset = if (it.selectedAsset?.id == id) updated else it.selectedAsset,
                        status = when (quality) {
                            1 -> "已安排稍后再复习"
                            3 -> "已安排明日巩固"
                            else -> "已延后下次复习"
                        }
                    )
                }
                refresh()
            }
        }
    }

    private suspend fun nextReviewAsset(ids: List<String>): Pair<LearningAssetEntity?, List<String>> {
        var remaining = ids
        while (remaining.isNotEmpty()) {
            val nextId = remaining.first()
            remaining = remaining.drop(1)
            val item = db.learningAssetDao().findById(nextId)
            if (item != null && item.favorite) return item to remaining
        }
        return null to emptyList()
    }

    fun continueWithSelectedAsset() {
        val item = state.value.selectedAsset ?: return
        lastConversationDraft = null
        val result = SolveResult(
            threadId = "asset-${item.id}",
            questionText = listOf(item.title, item.knowledgePoints).filter { it.isNotBlank() }.joinToString("\n\n"),
            answerMarkdown = item.content,
            route = "asset",
            localMatches = emptyList()
        )
        _state.update {
            it.copy(
                tab = Tab.Study,
                screen = AppScreen.Study,
                readerSource = null,
                currentResult = result,
                currentThreadBundle = item.takeIf { it.type == "thread_bundle" || it.type == "conversation_summary" },
                currentConversationSummary = item.takeIf { it.type == "conversation_summary" },
                activeContextAsset = item,
                currentThreadId = null,
                chatMessages = emptyList(),
                composerExpanded = true,
                composerMode = ComposerMode.FollowUp,
                input = "",
                imageUri = null,
                selectedAsset = null,
                status = "围绕资料继续追问",
                showProcessingRoute = false,
                errorMessage = null
            )
        }
    }

    fun importFile(uri: Uri) {
        launchWork("正在导入题库...") { isCurrent ->
            val items = importer.importFromUri(uri)
            db.questionDao().upsertAll(items)
            if (!isCurrent()) return@launchWork
            refresh()
            _state.update { it.copy(status = "已导入 ${items.size} 条资料") }
        }
    }

    private fun launchWork(
        message: String,
        showProcessingRoute: Boolean = false,
        initialPreview: String = "",
        block: suspend (isCurrent: () -> Boolean) -> Unit
    ) {
        workJob?.cancel()
        val token = ++workToken
        val isCurrent = { token == workToken }
        _state.update {
            it.copy(
                loading = true,
                status = message,
                showProcessingRoute = showProcessingRoute,
                screen = if (showProcessingRoute) AppScreen.Processing else it.screen,
                processingPreview = initialPreview,
                errorMessage = null
            )
        }
        workJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                block(isCurrent)
            } catch (_: CancellationException) {
            } catch (error: Throwable) {
                if (isCurrent()) {
                    _state.update {
                        if (showProcessingRoute) {
                            it.copy(
                                status = "${it.status.ifBlank { message }}失败",
                                showProcessingRoute = true,
                                screen = AppScreen.Processing,
                                errorMessage = error.message ?: "操作失败，请稍后重试。"
                            )
                        } else {
                            it.copy(
                                status = "操作失败",
                                showProcessingRoute = false,
                                screen = AppScreen.Study,
                                tab = Tab.Study,
                                composerExpanded = true,
                                errorMessage = error.message ?: "操作失败，请稍后重试。"
                            )
                        }
                    }
                }
            } finally {
                if (isCurrent()) {
                    _state.update { it.copy(loading = false) }
                }
            }
        }
    }

    private suspend fun seedIfNeeded() {
        if (db.questionDao().count() == 0) {
            db.questionDao().upsertAll(importer.loadBundledQuestions())
        }
    }

    private fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = state.value
            val count = db.questionDao().count()
            val hub = orchestrator.hub(snapshot.hubFilter, snapshot.hubQuery)
            val stats = orchestrator.hubStats()
            val selected = snapshot.selectedAsset?.let { selected ->
                hub.firstOrNull { it.id == selected.id } ?: selected
            }
            val recentThreads = db.threadDao().recent(30)
            val currentThread = snapshot.currentThreadId?.let { db.threadDao().findById(it) }
            val chatMessages = snapshot.currentThreadId?.let { db.threadDao().messages(it) } ?: snapshot.chatMessages
            val conversationSummary = snapshot.currentThreadId?.let { orchestrator.conversationSummary(it) }
                ?: snapshot.currentConversationSummary
            val currentBundle = snapshot.currentThreadBundle?.let { bundle ->
                db.learningAssetDao().findById(bundle.id) ?: bundle
            }
            val activeContextAsset = currentThread?.sourceAssetId?.let { assetId ->
                db.learningAssetDao().findById(assetId)
            } ?: snapshot.activeContextAsset
            _state.update {
                it.copy(
                    questionCount = count,
                    hubItems = hub,
                    hubTotalCount = stats.total,
                    hubFavoriteCount = stats.favorites,
                    hubDueCount = stats.due,
                    hubNewCount = stats.newCards,
                    hubMasteredCount = stats.mastered,
                    selectedAsset = selected,
                    currentThreadBundle = currentBundle,
                    currentConversationSummary = conversationSummary,
                    activeContextAsset = activeContextAsset,
                    chatMessages = chatMessages,
                    recentThreads = recentThreads
                )
            }
        }
    }
}

fun settingsWithMain(settings: AppSettings, apiKey: String, baseUrl: String, model: String): AppSettings =
    settings.copy(main = ApiProfile(apiKey = apiKey, baseUrl = baseUrl, model = model))
