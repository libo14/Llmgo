package com.libo14.kaoyanmathagent.orchestrator

import android.net.Uri
import com.libo14.kaoyanmathagent.data.AppSettings
import com.libo14.kaoyanmathagent.data.ApiProfile
import com.libo14.kaoyanmathagent.data.LearningAssetDao
import com.libo14.kaoyanmathagent.data.LearningAssetEntity
import com.libo14.kaoyanmathagent.data.QuestionDao
import com.libo14.kaoyanmathagent.data.QuestionEntity
import com.libo14.kaoyanmathagent.data.ThreadDao
import com.libo14.kaoyanmathagent.data.ThreadEntity
import com.libo14.kaoyanmathagent.data.ThreadMessageEntity
import com.libo14.kaoyanmathagent.llm.OpenAiCompatibleClient
import com.libo14.kaoyanmathagent.llm.Prompts
import kotlin.math.max
import java.util.UUID

data class LocalQuestionMatch(
    val question: QuestionEntity,
    val kind: String
)

private const val MATCH_EXACT = "exact"
private const val MATCH_WEAK = "weak"
private const val MATCH_TEXT = "text"
private const val ASSET_THREAD_BUNDLE = "thread_bundle"
private const val ASSET_CONVERSATION_SUMMARY = "conversation_summary"
private const val TEN_MINUTES_MS = 10L * 60L * 1000L
private const val DAY_MS = 24L * 60L * 60L * 1000L
private val EBBINGHAUS_INTERVALS = intArrayOf(0, 1, 2, 4, 7, 15, 30, 60, 90)

private data class ReviewSchedule(
    val mastery: Int,
    val reviewDueAt: Long,
    val reviewRepetitions: Int,
    val reviewIntervalDays: Int,
    val reviewEaseFactor: Double,
    val reviewLapses: Int
)

data class SolveResult(
    val threadId: String,
    val questionText: String,
    val answerMarkdown: String,
    val route: String,
    val localMatches: List<LocalQuestionMatch>,
    val localMatchSummary: String = ""
)

data class FollowUpResult(
    val threadId: String,
    val originalQuestion: String,
    val originalAnswer: String,
    val userQuestion: String,
    val followUpAnswer: String
)

data class SolveProgress(
    val stage: String,
    val questionPreview: String? = null
)

data class HubStats(
    val total: Int,
    val newCards: Int,
    val due: Int,
    val mastered: Int,
    val favorites: Int
)

class TutorOrchestrator(
    private val questionDao: QuestionDao,
    private val assetDao: LearningAssetDao,
    private val threadDao: ThreadDao,
    private val llm: OpenAiCompatibleClient
) {
    suspend fun sendConversationTurn(
        settings: AppSettings,
        currentThreadId: String?,
        text: String,
        imageUri: Uri?,
        contextAsset: LearningAssetEntity? = null,
        onProgress: (SolveProgress) -> Unit = {}
    ): SolveResult {
        require(settings.configured) { "请先配置主 API" }
        val now = System.currentTimeMillis()
        val existingThread = currentThreadId?.let { threadDao.findById(it) }
        val history = currentThreadId?.let { threadDao.messages(it) }.orEmpty().takeLast(12)
        val threadId = existingThread?.id ?: UUID.randomUUID().toString()
        val displayQuestion = text.trim().ifBlank { if (imageUri != null) "这道题" else "" }
        require(displayQuestion.isNotBlank() || imageUri != null) { "请输入问题或选择题目图片" }
        if (existingThread == null) {
            threadDao.upsert(
                ThreadEntity(
                    id = threadId,
                    title = titleFrom(displayQuestion.ifBlank { "图片题目" }, null),
                    questionText = displayQuestion,
                    answerMarkdown = "",
                    sourceQuestionId = null,
                    sourceAssetId = contextAsset?.id,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        threadDao.addMessage(
            ThreadMessageEntity(
                id = UUID.randomUUID().toString(),
                threadId = threadId,
                role = "user",
                content = displayQuestion,
                imageUri = imageUri?.toString(),
                createdAt = now
            )
        )

        val recognizedQuestion = if (imageUri != null) {
            onProgress(SolveProgress("正在识别题干"))
            runCatching {
                recognizeQuestionImage(settings, imageUri, text)
            }.getOrElse { error ->
                throw IllegalStateException("视觉 OCR 失败：${friendlyModelError(error)}")
            }
        } else {
            ""
        }
        val questionText = buildString {
            if (recognizedQuestion.isNotBlank()) append(cleanQuestionText(recognizedQuestion))
            val userText = text.trim()
            if (userText.isNotBlank() && !isPlaceholderQuestion(userText)) {
                if (isNotEmpty()) append("\n\n")
                append(userText)
            }
            if (isBlank() && imageUri != null) append("图片题目")
        }.trim()
        require(questionText.isNotBlank()) { "请输入问题或选择题目图片" }

        val local = if (imageUri == null && contextAsset == null) {
            onProgress(SolveProgress("检索本地题库"))
            retrieve(questionText)
        } else if (imageUri != null && contextAsset == null) {
            onProgress(SolveProgress("检索本地题库", recognizedQuestion.takeIf { it.isNotBlank() }))
            retrieve(questionText)
        } else {
            emptyList()
        }

        onProgress(SolveProgress(if (imageUri == null) "生成对话回答" else "正在生成解答", recognizedQuestion.takeIf { it.isNotBlank() }))
        val answer = runCatching {
            if (contextAsset != null) {
                llm.chat(
                    profile = settings.main,
                    messages = Prompts.assetContextConversation(
                        assetContext = buildString {
                            append(assetContextPrompt(contextAsset))
                            if (recognizedQuestion.isNotBlank()) {
                                append("\n\n【本轮图片题干 OCR】\n")
                                append(recognizedQuestion)
                            }
                        },
                        userQuestion = questionText,
                        history = history
                    ),
                    temperature = 0.25
                )
            } else {
                llm.chat(
                    profile = settings.main,
                    messages = Prompts.conversationWithLocalContext(
                        question = questionText,
                        localContext = localContext(local),
                        history = history
                    ),
                    temperature = 0.25
                )
            }
        }.getOrElse { error ->
            throw IllegalStateException("主模型解题失败：${friendlyModelError(error)}")
        }

        val answeredAt = System.currentTimeMillis()
        val primaryMatch = local.firstOrNull()?.question
        val thread = ThreadEntity(
            id = threadId,
            title = existingThread?.title?.takeIf { it.isNotBlank() && it != "图片题目" } ?: titleFrom(questionText, primaryMatch),
            questionText = if (existingThread?.questionText.isNullOrBlank() || existingThread?.questionText == displayQuestion) {
                questionText
            } else {
                existingThread?.questionText ?: questionText
            },
            answerMarkdown = existingThread?.answerMarkdown?.takeIf { it.isNotBlank() } ?: answer,
            sourceQuestionId = existingThread?.sourceQuestionId ?: primaryMatch?.id,
            sourceAssetId = existingThread?.sourceAssetId ?: contextAsset?.id,
            createdAt = existingThread?.createdAt ?: now,
            updatedAt = answeredAt
        )
        threadDao.upsert(thread)
        threadDao.addMessage(ThreadMessageEntity(UUID.randomUUID().toString(), threadId, "assistant", answer, null, answeredAt))

        return SolveResult(
            threadId = threadId,
            questionText = questionText,
            answerMarkdown = thread.answerMarkdown,
            route = if (contextAsset != null) "asset_context" else if (imageUri != null) "vision_ocr_plus_model" else if (local.isEmpty()) "model" else "local_plus_model",
            localMatches = local,
            localMatchSummary = summarizeLocalMatches(local)
        )
    }

    suspend fun solve(
        settings: AppSettings,
        text: String,
        imageUri: Uri?,
        onProgress: (SolveProgress) -> Unit = {}
    ): SolveResult {
        require(settings.configured) { "请先配置主 API" }
        val recognized = if (imageUri != null) {
            onProgress(SolveProgress("识别题目中"))
            recognizeQuestionImage(settings, imageUri, text)
        } else {
            ""
        }
        val questionText = listOf(recognized, text).filter { it.isNotBlank() }.joinToString("\n\n")
        val recognizedPreview = recognized.takeIf { it.isNotBlank() }
        onProgress(SolveProgress("检索本地题库", recognizedPreview))
        val local = retrieve(questionText)
        onProgress(SolveProgress("组织解题思路", recognizedPreview))
        onProgress(SolveProgress("生成完整解析", recognizedPreview))
        val rawAnswer = runCatching {
            llm.chat(
                profile = settings.main,
                messages = Prompts.solveWithLocalContext(questionText, localContext(local))
            )
        }.getOrElse { error ->
            throw IllegalStateException("主模型解析失败：${friendlyModelError(error)}")
        }
        val primaryMatch = local.firstOrNull()?.question
        val primaryStrongMatch = local.firstOrNull { it.kind != MATCH_WEAK }?.question
        val canonicalQuestion = cleanQuestionText(recognized
            .takeIf { it.isNotBlank() }
            ?: primaryStrongMatch?.problemText?.takeIf { it.isNotBlank() }
            ?: text)
        val answer = normalizeAnswerQuestionSection(rawAnswer, canonicalQuestion)
        val now = System.currentTimeMillis()
        val thread = ThreadEntity(
            id = UUID.randomUUID().toString(),
            title = titleFrom(questionText, primaryMatch),
            questionText = questionText,
            answerMarkdown = answer,
            sourceQuestionId = primaryMatch?.id,
            createdAt = now,
            updatedAt = now
        )
        threadDao.upsert(thread)
        threadDao.addMessage(ThreadMessageEntity(UUID.randomUUID().toString(), thread.id, "user", questionText, null, now))
        threadDao.addMessage(ThreadMessageEntity(UUID.randomUUID().toString(), thread.id, "assistant", answer, null, now + 1))
        return SolveResult(
            thread.id,
            questionText,
            answer,
            if (local.isEmpty()) "model" else "local_plus_model",
            local,
            summarizeLocalMatches(local)
        )
    }

    suspend fun followUp(settings: AppSettings, current: SolveResult?, userQuestion: String): FollowUpResult {
        require(settings.configured) { "请先配置主 API" }
        val base = current ?: error("请先完成一道题的解析，再继续追问")
        val existingThread = threadDao.findById(base.threadId)
        val followUpContext = followUpContext(base)
        val answer = runCatching {
            llm.chat(
                profile = settings.main,
                messages = Prompts.followUp(base.questionText, followUpContext, userQuestion),
                temperature = 0.3
            )
        }.getOrElse { error ->
            throw IllegalStateException("追问失败：${friendlyModelError(error)}")
        }
        val now = System.currentTimeMillis()
        threadDao.addMessage(ThreadMessageEntity(UUID.randomUUID().toString(), base.threadId, "user", userQuestion, null, now))
        threadDao.addMessage(ThreadMessageEntity(UUID.randomUUID().toString(), base.threadId, "assistant", answer, null, now + 1))
        threadDao.upsert(
            ThreadEntity(
                id = base.threadId,
                title = existingThread?.title ?: titleFrom(base.questionText, base.localMatches.firstOrNull()?.question),
                questionText = existingThread?.questionText ?: base.questionText,
                answerMarkdown = existingThread?.answerMarkdown ?: base.answerMarkdown,
                sourceQuestionId = existingThread?.sourceQuestionId ?: base.localMatches.firstOrNull()?.question?.id,
                createdAt = existingThread?.createdAt ?: now,
                updatedAt = now
            )
        )
        refreshThreadBundleIfExists(base.threadId, now)
        return FollowUpResult(
            threadId = base.threadId,
            originalQuestion = base.questionText,
            originalAnswer = base.answerMarkdown,
            userQuestion = userQuestion,
            followUpAnswer = answer
        )
    }

    suspend fun saveAsset(result: SolveResult, type: String, stage: String, favorite: Boolean = true) {
        val now = System.currentTimeMillis()
        assetDao.upsert(
            LearningAssetEntity(
                id = UUID.randomUUID().toString(),
                type = type,
                stage = stage,
                title = titleFrom(result.questionText, result.localMatches.firstOrNull()?.question),
                content = result.answerMarkdown,
                sourceQuestionId = result.localMatches.firstOrNull()?.question?.id,
                sourceThreadId = result.threadId,
                knowledgePoints = result.localMatches.firstOrNull()?.question?.knowledgePoints.orEmpty(),
                mastery = 0,
                favorite = favorite,
                reviewDueAt = now,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun saveThreadBundle(result: SolveResult, stage: String): LearningAssetEntity {
        val now = System.currentTimeMillis()
        val existingThread = threadDao.findById(result.threadId)
        if (existingThread == null) {
            threadDao.upsert(
                ThreadEntity(
                    id = result.threadId,
                    title = titleFrom(result.questionText, result.localMatches.firstOrNull()?.question),
                    questionText = result.questionText,
                    answerMarkdown = result.answerMarkdown,
                    sourceQuestionId = result.localMatches.firstOrNull()?.question?.id,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        val thread = threadDao.findById(result.threadId)
        val existing = assetDao.findThreadBundle(result.threadId)
        val sourceQuestion = thread?.sourceQuestionId ?: result.localMatches.firstOrNull()?.question?.id
        val knowledge = result.localMatches.firstOrNull()?.question?.knowledgePoints.orEmpty()
        val item = existing?.copy(
            stage = existing.stage,
            title = thread?.title ?: existing.title,
            content = threadBundleMarkdown(
                threadId = result.threadId,
                fallbackQuestion = thread?.questionText ?: result.questionText,
                fallbackAnswer = thread?.answerMarkdown ?: result.answerMarkdown
            ),
            sourceQuestionId = sourceQuestion ?: existing.sourceQuestionId,
            sourceThreadId = result.threadId,
            knowledgePoints = knowledge.ifBlank { existing.knowledgePoints },
            favorite = true,
            reviewDueAt = now,
            updatedAt = now
        ) ?: LearningAssetEntity(
            id = UUID.randomUUID().toString(),
            type = ASSET_THREAD_BUNDLE,
            stage = stage,
            title = thread?.title ?: titleFrom(result.questionText, result.localMatches.firstOrNull()?.question),
            content = threadBundleMarkdown(
                threadId = result.threadId,
                fallbackQuestion = thread?.questionText ?: result.questionText,
                fallbackAnswer = thread?.answerMarkdown ?: result.answerMarkdown
            ),
            sourceQuestionId = sourceQuestion,
            sourceThreadId = result.threadId,
            knowledgePoints = knowledge,
            mastery = 0,
            favorite = true,
            reviewDueAt = now,
            createdAt = now,
            updatedAt = now
        )
        assetDao.upsert(item)
        return item
    }

    suspend fun threadBundle(threadId: String): LearningAssetEntity? =
        assetDao.findThreadBundle(threadId)?.takeIf { it.favorite }

    suspend fun conversationSummary(threadId: String): LearningAssetEntity? =
        assetDao.findBySourceThreadAndType(threadId, ASSET_CONVERSATION_SUMMARY)?.takeIf { it.favorite }

    suspend fun saveConversationSummary(settings: AppSettings, threadId: String, stage: String): LearningAssetEntity {
        require(settings.configured) { "请先配置主 API" }
        val thread = threadDao.findById(threadId) ?: error("当前对话不存在，无法收藏总结")
        val messages = threadDao.messages(threadId)
        require(messages.isNotEmpty()) { "当前对话还没有可总结的内容" }
        val now = System.currentTimeMillis()
        val sourceQuestion = conversationSummaryQuestion(settings, thread, messages)
        val rawSummary = runCatching {
            llm.chat(
                profile = settings.main,
                messages = Prompts.conversationSummary(thread.title, sourceQuestion, messages),
                temperature = 0.2,
                maxTokens = 2600
            )
        }.getOrElse { error ->
            throw IllegalStateException("收藏总结失败：${friendlyModelError(error)}")
        }
        val summary = normalizeConversationSummary(rawSummary, sourceQuestion)
        val title = summaryTitle(summary, thread.title).ifBlank { thread.title }
        val knowledgePoints = inferKnowledgePoints(summary)
        val existing = assetDao.findBySourceThreadAndType(threadId, ASSET_CONVERSATION_SUMMARY)
        val item = existing?.copy(
            stage = existing.stage,
            title = title,
            content = summary,
            sourceQuestionId = thread.sourceQuestionId ?: existing.sourceQuestionId,
            sourceThreadId = threadId,
            knowledgePoints = knowledgePoints.ifBlank { existing.knowledgePoints },
            favorite = true,
            reviewDueAt = now,
            updatedAt = now
        ) ?: LearningAssetEntity(
            id = UUID.randomUUID().toString(),
            type = ASSET_CONVERSATION_SUMMARY,
            stage = stage,
            title = title,
            content = summary,
            sourceQuestionId = thread.sourceQuestionId,
            sourceThreadId = threadId,
            knowledgePoints = knowledgePoints,
            mastery = 0,
            favorite = true,
            reviewDueAt = now,
            createdAt = now,
            updatedAt = now
        )
        assetDao.upsert(item)
        return item
    }

    private suspend fun conversationSummaryQuestion(
        settings: AppSettings,
        thread: ThreadEntity,
        messages: List<ThreadMessageEntity>
    ): String {
        val firstUserText = messages.firstOrNull { it.role == "user" }?.content.orEmpty()
        val firstImageMessage = messages.firstOrNull { it.role == "user" && !it.imageUri.isNullOrBlank() }
        if (firstImageMessage?.imageUri != null) {
            val recognized = runCatching {
                recognizeQuestionImage(
                    settings = settings,
                    imageUri = Uri.parse(firstImageMessage.imageUri),
                    userHint = firstImageMessage.content.ifBlank { firstUserText }
                )
            }.getOrElse { error ->
                throw IllegalStateException("题干识别失败，请重试收藏：${friendlyModelError(error)}")
            }
            cleanQuestionText(recognized.orEmpty())
                .takeIf { isConcreteQuestionText(it) }
                ?.let { return it }
            throw IllegalStateException("题干识别失败，请重试收藏：模型没有返回清晰题干。")
        }
        if (looksLikeGeneratedQuestionRequest(firstUserText)) {
            extractQuestionFromAssistantMessages(messages)?.let { return it }
        }
        return listOf(firstUserText, thread.questionText, thread.title)
            .map { cleanQuestionText(it) }
            .firstOrNull { isConcreteQuestionText(it) }
            ?: extractQuestionFromAssistantMessages(messages)
            ?: "本次对话未提取出具体题目"
    }

    suspend fun hub(filter: String, query: String = ""): List<LearningAssetEntity> {
        val now = System.currentTimeMillis()
        if (query.isNotBlank()) {
            val base = assetDao.search(query.trim())
            return filterAssets(base, filter, now)
        }
        return when (filter) {
            "due" -> assetDao.dueAll(now)
            "favorite" -> assetDao.favoritesAll()
            "review_card" -> assetDao.byTypeAll("review_card")
            "question" -> assetDao.byTypeAll("question")
            "thread_bundle" -> assetDao.byTypeAll(ASSET_THREAD_BUNDLE)
            "conversation_summary" -> assetDao.byTypeAll(ASSET_CONVERSATION_SUMMARY)
            else -> assetDao.reviewOrderedAll()
        }
    }

    suspend fun dueReviewQueue(limit: Int): List<LearningAssetEntity> =
        assetDao.dueAll(System.currentTimeMillis()).take(limit.coerceIn(1, 100))

    private fun filterAssets(items: List<LearningAssetEntity>, filter: String, now: Long): List<LearningAssetEntity> =
        when (filter) {
            "due" -> items.filter { it.reviewDueAt <= now }
            "favorite" -> items.filter { it.favorite }
            "review_card" -> items.filter { it.type == "review_card" }
            "question" -> items.filter { it.type == "question" }
            "thread_bundle" -> items.filter { it.type == ASSET_THREAD_BUNDLE }
            "conversation_summary" -> items.filter { it.type == ASSET_CONVERSATION_SUMMARY }
            else -> items
        }

    suspend fun hubStats(): HubStats {
        val now = System.currentTimeMillis()
        return HubStats(
            total = assetDao.countAll(),
            newCards = assetDao.countNewAll(),
            due = assetDao.countDueAll(now),
            mastered = assetDao.countMasteredAll(),
            favorites = assetDao.countFavoritesAll()
        )
    }

    suspend fun updateAssetStage(id: String, stage: String): LearningAssetEntity? {
        assetDao.updateStage(id, stage)
        return assetDao.findById(id)
    }

    suspend fun updateAssetFavorite(id: String, favorite: Boolean): LearningAssetEntity? {
        assetDao.updateFavorite(id, favorite)
        return assetDao.findById(id)
    }

    suspend fun clearFavorites(): Int =
        assetDao.deleteFavorites()

    suspend fun reviewAsset(id: String, quality: Int): LearningAssetEntity? {
        val item = assetDao.findById(id) ?: return null
        val now = System.currentTimeMillis()
        val next = scheduleReview(item, quality, now)
        assetDao.updateReviewState(
            id = id,
            mastery = next.mastery,
            reviewDueAt = next.reviewDueAt,
            reviewRepetitions = next.reviewRepetitions,
            reviewIntervalDays = next.reviewIntervalDays,
            reviewEaseFactor = next.reviewEaseFactor,
            reviewLastAt = now,
            reviewLapses = next.reviewLapses,
            updatedAt = now
        )
        return assetDao.findById(id)
    }

    suspend fun favorites(query: String): List<LearningAssetEntity> =
        if (query.isBlank()) assetDao.all() else assetDao.search(query)

    private suspend fun refreshThreadBundleIfExists(threadId: String, now: Long): LearningAssetEntity? {
        val existing = assetDao.findThreadBundle(threadId) ?: return null
        val thread = threadDao.findById(threadId)
        val content = threadBundleMarkdown(
            threadId = threadId,
            fallbackQuestion = thread?.questionText ?: existing.title,
            fallbackAnswer = thread?.answerMarkdown ?: existing.content
        )
        val item = existing.copy(
            title = thread?.title ?: existing.title,
            content = content,
            sourceQuestionId = thread?.sourceQuestionId ?: existing.sourceQuestionId,
            sourceThreadId = threadId,
            favorite = true,
            reviewDueAt = now,
            updatedAt = now
        )
        assetDao.upsert(item)
        return item
    }

    private suspend fun recognizeQuestionImage(settings: AppSettings, imageUri: Uri, userHint: String): String {
        val attempts = visionAttemptProfiles(settings)
        val errors = mutableListOf<String>()
        attempts.forEach { profile ->
            val result = runCatching {
                llm.recognizeImage(profile, imageUri, userHint)
            }
            result.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
            val error = result.exceptionOrNull() ?: IllegalStateException("模型没有返回可展示的内容")
            val friendly = friendlyModelError(error)
            errors += "${profile.model.ifBlank { "未填写模型" }}：$friendly"
        }
        throw IllegalStateException("视觉识别失败：${errors.joinToString("；")}")
    }

    private fun visionAttemptProfiles(settings: AppSettings): List<ApiProfile> {
        val attempts = if (settings.useSeparateVision) {
            listOf(settings.vision.withFallbackKey(settings.main.apiKey))
        } else {
            listOf(settings.main)
        }
        return attempts.distinctBy { profile ->
            "${profile.baseUrl.trim().trimEnd('/')}|${profile.model.trim()}|${profile.apiKey.takeLast(8)}"
        }
    }

    private fun isVisionRetryable(error: Throwable): Boolean {
        val message = error.message.orEmpty()
        if (message.contains("401") || message.contains("unauthorized", ignoreCase = true)) return false
        if (message.contains("timeout", ignoreCase = true)) return false
        if (message.contains("Unable to resolve host", ignoreCase = true)) return false
        return listOf(
            "模型没有返回可展示的内容",
            "content_type",
            "image",
            "图片",
            "vision",
            "multimodal",
            "modal",
            "unsupported",
            "不支持"
        ).any { marker -> message.contains(marker, ignoreCase = true) }
    }

    private suspend fun followUpContext(base: SolveResult): String {
        val messages = threadDao.messages(base.threadId)
        if (messages.size <= 2) return base.answerMarkdown
        return buildString {
            append(base.answerMarkdown.trim())
            var followUpNo = 1
            messages.drop(2).forEach { message ->
                when (message.role) {
                    "user" -> append("\n\n【历史追问 $followUpNo】\n${message.content.trim()}")
                    "assistant" -> {
                        append("\n\n【历史回答 $followUpNo】\n${message.content.trim()}")
                        followUpNo += 1
                    }
                }
            }
        }.trim()
    }

    private suspend fun threadBundleMarkdown(
        threadId: String,
        fallbackQuestion: String,
        fallbackAnswer: String
    ): String {
        val messages = threadDao.messages(threadId)
        val userMessages = messages.filter { it.role == "user" }
        val assistantMessages = messages.filter { it.role == "assistant" }
        val question = userMessages.firstOrNull()?.content?.trim().orEmpty().ifBlank { fallbackQuestion.trim() }
        val firstAnswer = assistantMessages.firstOrNull()?.content?.trim().orEmpty().ifBlank { fallbackAnswer.trim() }
        return buildString {
            appendSection("原题", question)
            appendSection("第一次解析", firstAnswer)
            userMessages.drop(1).forEachIndexed { index, userMessage ->
                val number = index + 1
                appendSection("追问 $number", userMessage.content)
                appendSection("回答 $number", assistantMessages.drop(1).getOrNull(index)?.content.orEmpty())
            }
        }.trim()
    }

    private fun StringBuilder.appendSection(title: String, body: String) {
        val content = body.trim()
        if (content.isBlank()) return
        if (isNotEmpty()) append("\n\n")
        append("## ").append(title).append("\n\n").append(content)
    }

    private suspend fun retrieve(query: String): List<LocalQuestionMatch> {
        val (year, questionNo) = parseYearAndNo(query)
        val candidates = mutableListOf<LocalQuestionMatch>()
        if (year != null && questionNo != null) {
            val exact = questionDao.findByYearAndNo(year, questionNo)
            if (exact != null) candidates += LocalQuestionMatch(exact, MATCH_EXACT)
        } else if (questionNo != null) {
            candidates += questionDao.findByQuestionNo(questionNo, 3)
                .map { LocalQuestionMatch(it, MATCH_WEAK) }
        }
        val normalized = normalizeQuery(query)
        if (normalized.isNotBlank()) {
            candidates += questionDao.search(normalized.take(80), 5)
                .map { LocalQuestionMatch(it, MATCH_TEXT) }
        }
        return candidates.distinctBy { it.question.id }.take(5)
    }

    private fun parseYearAndNo(query: String): Pair<Int?, Int?> {
        val year = Regex("(20\\d{2}|19\\d{2}|\\b\\d{2}\\b)\\s*年?").find(query)?.value
            ?.filter { it.isDigit() }?.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        val no = Regex("第?\\s*(\\d{1,2}|一|二|三|四|五|六|七|八|九|十)\\s*题").find(query)
            ?.groupValues?.getOrNull(1)?.let { chineseNo(it) }
        return year to no
    }

    private fun chineseNo(value: String): Int? = when (value) {
        "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5
        "六" -> 6; "七" -> 7; "八" -> 8; "九" -> 9; "十" -> 10
        else -> value.toIntOrNull()
    }

    private fun normalizeQuery(value: String): String =
        value.replace("第一题", "第1题")
            .replace("第二题", "第2题")
            .replace("第三题", "第3题")
            .replace("第四题", "第4题")
            .replace("第五题", "第5题")

    private fun isPlaceholderQuestion(value: String): Boolean {
        val normalized = normalizeQuery(value)
            .replace(Regex("""[，。！？、；：,.!?;:\s]+"""), "")
            .trim()
        return normalized in setOf(
            "怎么做",
            "这道题怎么做",
            "这题怎么做",
            "这道题",
            "这题",
            "帮我看看",
            "讲一下",
            "求解",
            "解答"
        )
    }

    private fun localContext(matches: List<LocalQuestionMatch>): String =
        if (matches.isEmpty()) "未命中本地题库。"
        else matches.joinToString("\n\n") { match ->
            val item = match.question
            val matchNote = when (match.kind) {
                MATCH_EXACT -> "匹配类型：强匹配（年份和题号均确认）。"
                MATCH_WEAK -> "匹配类型：弱匹配（只识别到题号，年份未确认）。请谨慎引用，不能把它当成确定原题。"
                else -> "匹配类型：文本相似匹配。"
            }
            "【${item.title}】\n$matchNote\n原题：${item.problemText}\n知识点：${item.knowledgePoints}\n${item.answerMarkdown.take(2500)}"
        }

    private fun assetContextPrompt(asset: LearningAssetEntity): String =
        """
        【复习卡片】
        标题：${asset.title}
        知识点：${asset.knowledgePoints.ifBlank { "待归类" }}
        类型：${asset.type}

        【卡片内容】
        ${asset.content.take(7000)}
        """.trimIndent()

    private fun titleFrom(question: String, match: QuestionEntity?): String =
        match?.title ?: question.lineSequence().firstOrNull()?.take(30)?.ifBlank { "数学题解析" } ?: "数学题解析"

    private fun summaryTitle(markdown: String, fallback: String = ""): String {
        val skipped = setOf("问题", "原题", "题目", "题目识别", "核心问题", "知识点", "涉及知识点", "解题/复盘思路", "复盘思路", "易错提醒", "复习卡", "复习卡片")
        val headingCandidates = markdown.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("## ") || it.startsWith("# ") }
            .map {
                it.replace(Regex("""^#+\s*"""), "")
                    .removePrefix("标题：")
                    .removePrefix("标题:")
                    .trim()
            }
            .filter { heading -> heading.isNotBlank() && heading !in skipped }
            .toList()
        val sectionCandidates = listOf(
            sectionContent(markdown, "问题"),
            sectionContent(markdown, "原题"),
            sectionContent(markdown, "题目识别"),
            sectionContent(markdown, "核心问题")
        )
        return (sectionCandidates + headingCandidates + fallback)
            .map { conciseTitleCandidate(it.orEmpty()) }
            .firstOrNull { it.isNotBlank() && !looksLikeQuestionPlaceholder(it) && !looksLikeGenericTitle(it) }
            .orEmpty()
            .take(36)
    }

    private fun conciseTitleCandidate(value: String): String {
        val text = cleanQuestionText(value)
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.isNotBlank() &&
                    !line.startsWith("!") &&
                    !line.startsWith("http", ignoreCase = true)
            }
            .orEmpty()
            .replace(Regex("""^[-*•\d.、\s]+"""), "")
            .replace(Regex("""[#*_`>{}\[\]]"""), "")
            .replace(Regex("""!\[[^\]]*]\([^)]+\)"""), "")
            .replace(Regex("""https?://\S+"""), "")
            .replace(Regex("""\\[A-Za-z]+"""), "公式")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '：', ':', '，', ',', '。')
        return text.take(48)
    }

    private fun looksLikeGenericTitle(value: String): Boolean {
        val text = value.trim()
        if (text.isBlank()) return true
        val generic = setOf("对话总结", "复习卡", "复习卡片", "图片题目", "数学题解析", "问题来自图片，原题暂未识别成功", "本次收藏的问题未明确记录", "原题未识别成功", "题目未收到", "核心问题")
        return text in generic || (text.length <= 4 && text.contains("题"))
    }

    private fun inferKnowledgePoints(markdown: String): String {
        val hits = mathKnowledgeTags
            .filter { tag -> tag.markers.any { markdown.contains(it) } }
            .map { it.label }
            .distinct()
        return hits.joinToString("，")
    }

    private data class MathKnowledgeTag(val label: String, val markers: List<String>)

    private val mathKnowledgeTags = listOf(
        MathKnowledgeTag("级数", listOf("级数", "收敛", "发散", "幂级数", "p-级数")),
        MathKnowledgeTag("线面积分", listOf("线积分", "面积分", "曲线积分", "曲面积分")),
        MathKnowledgeTag("二重积分", listOf("二重积分", "积分区域")),
        MathKnowledgeTag("三重积分", listOf("三重积分")),
        MathKnowledgeTag("概率", listOf("概率", "随机变量", "分布函数", "期望", "方差")),
        MathKnowledgeTag("向量", listOf("向量", "线性相关", "线性无关", "向量组")),
        MathKnowledgeTag("矩阵", listOf("矩阵", "特征值", "特征向量", "相似对角化", "秩")),
        MathKnowledgeTag("极限", listOf("极限", "\\lim")),
        MathKnowledgeTag("导数", listOf("导数", "可导", "求导")),
        MathKnowledgeTag("微分方程", listOf("微分方程")),
        MathKnowledgeTag("中值定理", listOf("中值定理", "罗尔", "拉格朗日", "柯西")),
        MathKnowledgeTag("泰勒公式", listOf("泰勒", "Taylor"))
    )

    private fun normalizeConversationSummary(markdown: String, sourceQuestion: String): String {
        val source = cleanQuestionText(sourceQuestion)
            .takeIf { isConcreteQuestionText(it) }
        val extracted = extractQuestionFromMarkdown(markdown)
        val sourceIsGeneratedRequest = looksLikeGeneratedQuestionRequest(sourceQuestion)
        val question = when {
            source != null && !sourceIsGeneratedRequest -> source
            extracted != null -> extracted
            source != null -> source
            else -> "本次对话未提取出具体题目"
        }
        val withoutOriginal = removeSectionByTitle(markdown, setOf("问题", "原题", "题目", "题目识别")).trim()
        return buildString {
            append("## 问题\n\n")
            append(question)
            if (withoutOriginal.isNotBlank()) {
                append("\n\n")
                append(withoutOriginal)
            }
        }.trim()
    }

    private fun removeSectionByTitle(markdown: String, titles: Set<String>): String {
        val titlePattern = titles.joinToString("|") { Regex.escape(it) }
        return Regex("(?s)(?:^|\\n)#{1,4}\\s*($titlePattern)\\s*[:：]?\\s*\\n.*?(?=\\n#{1,4}\\s+|\\z)")
            .replace(markdown, "\n")
            .trim()
    }

    private fun looksLikeQuestionPlaceholder(value: String): Boolean {
        val text = value.trim()
        val normalized = text.replace(Regex("""[\s，。！？!?,.：:]+"""), "")
        return normalized in setOf("怎么做", "这道题", "这题", "这个题", "图片题目", "数学题解析", "帮我看看", "求解", "本次对话未提取出具体题目") ||
            (normalized.length <= 6 && (normalized.contains("怎么做") || normalized.contains("如何做"))) ||
            text.length <= 4 && text.contains("题")
    }

    private fun looksLikeGeneratedQuestionRequest(value: String): Boolean {
        val normalized = normalizeQuery(value)
            .replace(Regex("""[\s，。！？!?,.：:]+"""), "")
            .trim()
        if (normalized.isBlank()) return false
        val requestMarkers = listOf("来一道", "出一道", "推荐一道", "给我一道", "练一道", "生成一道", "找一道", "来个", "出个", "给个", "推荐个")
        val problemMarkers = listOf("题", "例题", "大题", "选择题", "证明题", "计算题")
        return requestMarkers.any { normalized.contains(it) } && problemMarkers.any { normalized.contains(it) }
    }

    private fun extractQuestionFromAssistantMessages(messages: List<ThreadMessageEntity>): String? =
        messages.asSequence()
            .filter { it.role == "assistant" }
            .mapNotNull { extractQuestionFromMarkdown(it.content) }
            .firstOrNull()

    private fun extractQuestionFromMarkdown(markdown: String): String? {
        val sectionCandidate = sectionContentByTitles(markdown, setOf("问题", "题目", "题目识别", "原题", "题干", "完整题目"))
            ?.let { cleanQuestionText(it) }
            ?.takeIf { isConcreteQuestionText(it) }
        if (sectionCandidate != null) return sectionCandidate

        val plainCandidate = plainTitleBlock(markdown, setOf("问题", "题目", "原题", "题干"))
            ?.let { cleanQuestionText(it) }
            ?.takeIf { isConcreteQuestionText(it) }
        if (plainCandidate != null) return plainCandidate

        return markdown.lineSequence()
            .map { it.trim() }
            .windowed(size = 5, step = 1, partialWindows = true)
            .map { lines -> cleanQuestionText(lines.joinToString("\n")) }
            .firstOrNull { isConcreteQuestionText(it) }
    }

    private fun sectionContentByTitles(markdown: String, titles: Set<String>): String? {
        val titlePattern = titles.joinToString("|") { Regex.escape(it) }
        val match = Regex("(?s)(?:^|\\n)#{1,4}\\s*($titlePattern)\\s*[:：]?\\s*\\n(.*?)(?=\\n#{1,4}\\s+|\\z)")
            .find(markdown)
            ?: return null
        return match.groupValues.getOrNull(2)?.trim()
    }

    private fun plainTitleBlock(markdown: String, titles: Set<String>): String? {
        val lines = markdown.lines()
        lines.forEachIndexed { index, rawLine ->
            val normalized = rawLine.trim().trim('：', ':')
            if (normalized in titles) {
                return lines.drop(index + 1)
                    .takeWhile { line ->
                        val value = line.trim()
                        value.isBlank() || (value !in titles && !value.startsWith("## "))
                    }
                    .joinToString("\n")
                    .trim()
            }
        }
        return null
    }

    private fun isConcreteQuestionText(value: String): Boolean {
        val text = cleanQuestionText(value)
        if (text.length < 10) return false
        if (looksLikeQuestionPlaceholder(text) || looksLikeGenericTitle(text) || looksLikeGeneratedQuestionRequest(text)) return false
        val markers = listOf(
            "设", "已知", "求", "证明", "计算", "判断", "若", "令", "矩阵", "函数", "积分", "级数",
            "概率", "特征值", "特征向量", "线性", "二次型", "\\(", "\\[", "A =", "lim", "sin", "cos"
        )
        return markers.any { text.contains(it, ignoreCase = true) }
    }

    private fun summarizeLocalMatches(matches: List<LocalQuestionMatch>): String =
        when {
            matches.isEmpty() -> "未命中本地题库"
            matches.any { it.kind == MATCH_EXACT } -> "本地题库强匹配"
            matches.any { it.kind == MATCH_WEAK } -> "本地题库弱匹配 · 年份未确认"
            else -> "本地题库文本相似匹配"
        }

    private fun scheduleReview(item: LearningAssetEntity, qualityInput: Int, now: Long): ReviewSchedule {
        val quality = qualityInput.coerceIn(0, 5)
        if (quality <= 1) {
            val step = max(0, item.reviewRepetitions - 1)
            return ReviewSchedule(
                mastery = 20,
                reviewDueAt = now + TEN_MINUTES_MS,
                reviewRepetitions = step,
                reviewIntervalDays = 0,
                reviewEaseFactor = item.reviewEaseFactor,
                reviewLapses = item.reviewLapses + 1
            )
        }

        val nextStep = if (quality >= 5) {
            (item.reviewRepetitions + 1).coerceAtMost(EBBINGHAUS_INTERVALS.lastIndex)
        } else {
            max(1, item.reviewRepetitions).coerceAtMost(EBBINGHAUS_INTERVALS.lastIndex)
        }
        val intervalDays = EBBINGHAUS_INTERVALS[nextStep].coerceAtLeast(1)
        return ReviewSchedule(
            mastery = if (quality >= 5) (72 + nextStep * 4).coerceAtMost(100) else 55,
            reviewDueAt = now + intervalDays * DAY_MS,
            reviewRepetitions = nextStep,
            reviewIntervalDays = intervalDays,
            reviewEaseFactor = item.reviewEaseFactor,
            reviewLapses = item.reviewLapses
        )
    }

    private fun normalizeAnswerQuestionSection(answer: String, sourceQuestion: String): String {
        val question = cleanQuestionText(sourceQuestion)
        if (question.isBlank()) return answer
        val fixedQuestionSection = "## 题目识别\n\n$question"
        val questionSections = questionSectionRegex().findAll(answer)
            .mapNotNull { it.groupValues.getOrNull(2)?.trim() }
            .toList()
        val answerWithoutQuestion = removeQuestionSections(answer).trim()
        val withQuestion = "$fixedQuestionSection\n\n$answerWithoutQuestion"
        val movedIntro = questionSections
            .firstOrNull { it.isNotBlank() && cleanQuestionText(it) != question && looksLikeQuestionIntro(it) }
            ?: return withQuestion
        val knowledge = sectionContent(withQuestion, "涉及知识点")
        val addition = "本题定位：$movedIntro"
        return if (knowledge == null) {
            withQuestion.replace(fixedQuestionSection, "$fixedQuestionSection\n\n## 涉及知识点\n\n$addition")
        } else {
            replaceSection(withQuestion, "涉及知识点", "$addition\n\n$knowledge")
        }
    }

    private fun sectionContent(markdown: String, title: String): String? {
        val match = sectionRegex(title).find(markdown) ?: return null
        return match.groupValues.getOrNull(1)?.trim()
    }

    private fun replaceSection(markdown: String, title: String, replacement: String): String =
        sectionRegex(title).find(markdown)?.let { match ->
            markdown.replaceRange(match.range, "\n## $title\n\n${replacement.trim()}\n\n")
        } ?: markdown

    private fun sectionRegex(title: String): Regex =
        Regex("(?s)(?:^|\\n)#{1,4}\\s*$title\\s*\\n(.*?)(?=\\n#{1,4}\\s+|\\z)")

    private fun questionSectionRegex(): Regex =
        Regex("(?s)(?:^|\\n)#{1,4}\\s*(题目识别|完整题目|题目|原题|题干)\\s*[:：]?\\s*\\n(.*?)(?=\\n#{1,4}\\s+|\\z)")

    private fun removeQuestionSections(markdown: String): String =
        questionSectionRegex().replace(markdown, "\n").trim()

    private fun looksLikeQuestionIntro(value: String): Boolean {
        val text = value.trim()
        if (text.length < 12) return false
        val markers = listOf("这是一道", "本题", "主要考查", "考查", "题型", "要求判断", "要求证明", "给出了", "关于")
        return markers.any { text.contains(it) }
    }

    private fun cleanQuestionText(value: String): String =
        value.lineSequence()
            .map { it.trim() }
            .filterNot { line ->
                line.isBlank() ||
                    line == "```" ||
                    line.startsWith("```") ||
                    Regex("""^#{1,6}\s*(题目识别|完整题目|题目|原题|题干)\s*[:：]?\s*$""").matches(line) ||
                    Regex("""^(题目识别|完整题目|原题|题干)\s*[:：]\s*$""").matches(line) ||
                    line.startsWith("以下是") ||
                    line.startsWith("图片中的题目")
            }
            .map { line ->
                line
                    .replace(Regex("""^#{1,6}\s*"""), "")
                    .replace(Regex("""^(题目识别|完整题目|原题|题干)\s*[:：]\s*"""), "")
            }
            .joinToString("\n")
            .trim()

    private fun friendlyModelError(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("timeout", ignoreCase = true) -> "网络超时，请检查网络或稍后重试。"
            message.contains("Unable to resolve host", ignoreCase = true) -> "网络不可用或 API 地址无法访问。"
            message.contains("401") || message.contains("unauthorized", ignoreCase = true) -> "API Key 无效或没有权限。"
            message.contains("403") || message.contains("disabled", ignoreCase = true) -> "模型不可用或账号没有调用权限。"
            message.contains("404") -> "API 地址或模型名称可能填写错误。"
            message.contains("429") -> "请求过快或额度不足。"
            message.contains("图片读取失败") ||
                message.contains("图片文件过大") ||
                message.contains("图片解码失败") ||
                message.contains("图片压缩后仍然过大") -> message
            message.contains("image", ignoreCase = true) || message.contains("图片") -> "当前视觉模型可能不支持图片输入。"
            message.isNotBlank() -> message.take(240)
            else -> "未知错误。"
        }
    }
}

private fun com.libo14.kaoyanmathagent.data.ApiProfile.withFallbackKey(mainKey: String) =
    if (apiKey.isBlank()) copy(apiKey = mainKey) else this
