package com.libo14.kaoyanmathagent.llm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import com.libo14.kaoyanmathagent.data.ApiProfile
import com.libo14.kaoyanmathagent.data.ThreadMessageEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ChatMessage(val role: String, val content: String)

private const val MAX_IMAGE_SIDE = 1600
private const val JPEG_QUALITY = 85
private const val MIN_JPEG_QUALITY = 65
private const val MAX_SOURCE_IMAGE_BYTES = 24L * 1024L * 1024L
private const val MAX_COMPRESSED_IMAGE_BYTES = 5L * 1024L * 1024L

class OpenAiCompatibleClient(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun chat(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        temperature: Double = 0.2,
        maxTokens: Int = 4000
    ): String {
        val firstPayload = chatPayload(
            profile = profile,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens
        )
        return runCatching {
            post(profile, firstPayload)
        }.getOrElse { firstError ->
            if (!isLengthLimitedBlankContent(firstError)) throw firstError

            val retryTokens = retryTokenBudget(maxTokens)
            val secondPayload = chatPayload(
                profile = profile,
                messages = messages,
                temperature = temperature,
                maxTokens = retryTokens
            )
            runCatching {
                post(profile, secondPayload)
            }.getOrElse { secondError ->
                if (!isLengthLimitedBlankContent(secondError)) throw secondError

                val completionPayload = chatPayload(
                    profile = profile,
                    messages = messages,
                    temperature = temperature,
                    maxTokens = retryTokens,
                    includeCompletionTokens = true
                )
                post(profile, completionPayload)
            }
        }
    }

    suspend fun recognizeImage(profile: ApiProfile, imageUri: Uri, userHint: String): String {
        val dataUrl = compressedImageDataUrl(imageUri)

        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", Prompts.imageRecognition(userHint)))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", dataUrl)))
        val payload = JSONObject()
            .put("model", profile.model)
            .put("temperature", 0.0)
            .put("max_tokens", 2048)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        return postWithTransientRetries(profile, payload, maxAttempts = 3)
    }

    suspend fun chatWithImage(
        profile: ApiProfile,
        userText: String,
        imageUri: Uri,
        history: List<ThreadMessageEntity>,
        temperature: Double = 0.25,
        maxTokens: Int = 4000
    ): String {
        val dataUrl = compressedImageDataUrl(imageUri)
        val boundedHistory = history.takeLast(8).mapNotNull { message ->
            val role = when (message.role) {
                "assistant" -> "assistant"
                "user" -> "user"
                else -> return@mapNotNull null
            }
            JSONObject()
                .put("role", role)
                .put("content", message.content.take(2500))
        }
        val userContent = JSONArray()
            .put(JSONObject().put("type", "text").put("text", Prompts.imageConversation(userText)))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", dataUrl)))
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", Prompts.imageConversationSystem()))
        boundedHistory.forEach { messages.put(it) }
        messages.put(JSONObject().put("role", "user").put("content", userContent))

        val payload = JSONObject()
            .put("model", profile.model)
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put("messages", messages)
        return runCatching {
            postWithTransientRetries(profile, payload, maxAttempts = 3)
        }.getOrElse { firstError ->
            if (!isLengthLimitedBlankContent(firstError)) throw firstError
            val retryPayload = JSONObject(payload.toString())
                .put("max_tokens", retryTokenBudget(maxTokens))
            postWithTransientRetries(profile, retryPayload, maxAttempts = 2)
        }
    }

    private suspend fun postWithTransientRetries(
        profile: ApiProfile,
        payload: JSONObject,
        maxAttempts: Int
    ): String {
        var lastError: Throwable? = null
        repeat(maxAttempts.coerceAtLeast(1)) { attempt ->
            try {
                return post(profile, payload)
            } catch (error: Throwable) {
                lastError = error
                if (attempt == maxAttempts - 1 || !isTransientModelError(error)) throw error
                delay(650L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("模型请求失败，请稍后重试。")
    }

    private suspend fun post(profile: ApiProfile, payload: JSONObject): String {
        require(profile.apiKey.isNotBlank()) { "请先配置 API Key" }
        val url = normalizeChatUrl(profile.baseUrl)
        val requestBuilder = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${profile.apiKey}")
            .addHeader("Content-Type", "application/json")
        if (isXiaomiProfile(profile)) {
            requestBuilder.addHeader("api-key", profile.apiKey.trim())
        }
        val request = requestBuilder
            .post(compatiblePayload(profile, payload).toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).awaitContent()
    }

    private fun chatPayload(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        temperature: Double,
        maxTokens: Int,
        includeCompletionTokens: Boolean = false
    ): JSONObject {
        val payload = JSONObject()
            .put("model", profile.model)
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put("messages", JSONArray(messages.map { JSONObject().put("role", it.role).put("content", it.content) }))
        if (includeCompletionTokens) {
            payload.put("max_completion_tokens", maxTokens)
        }
        return payload
    }

    private fun compatiblePayload(profile: ApiProfile, payload: JSONObject): JSONObject {
        if (!isXiaomiProfile(profile)) return payload
        val adjusted = JSONObject(payload.toString())
        val tokenBudget = adjusted.optInt("max_tokens", 2048).takeIf { it > 0 } ?: 2048
        adjusted.put("max_completion_tokens", tokenBudget)
        adjusted.put("thinking", JSONObject().put("type", "disabled"))
        return adjusted
    }

    private fun isXiaomiProfile(profile: ApiProfile): Boolean {
        val baseUrl = profile.baseUrl.lowercase()
        val model = profile.model.lowercase()
        return baseUrl.contains("xiaomimimo.com") || model.startsWith("mimo-")
    }

    private fun retryTokenBudget(maxTokens: Int): Int =
        (maxTokens * 2).coerceAtLeast(8000).coerceAtMost(12000)

    private fun isLengthLimitedBlankContent(error: Throwable): Boolean {
        val message = error.message.orEmpty()
        return message.contains("模型没有返回可展示的内容") &&
            message.contains("finish_reason=length")
    }

    private fun isTransientModelError(error: Throwable): Boolean {
        val message = error.message.orEmpty()
        if (message.contains("Canceled", ignoreCase = true)) return false
        if (message.contains("401") || message.contains("403")) return false
        if (message.contains("API Key", ignoreCase = true)) return false
        if (error is IOException) return true
        return Regex("""HTTP\s+(408|429|5\d\d)""").containsMatchIn(message) ||
            message.contains("timeout", ignoreCase = true) ||
            message.contains("timed out", ignoreCase = true) ||
            message.contains("connection", ignoreCase = true) ||
            message.contains("unexpected end", ignoreCase = true) ||
            message.contains("模型没有返回可展示的内容")
    }

    private fun normalizeChatUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    private fun compressedImageDataUrl(imageUri: Uri): String {
        validateSourceImageSize(imageUri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsRead = context.contentResolver.openInputStream(imageUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
            true
        } ?: false
        if (!boundsRead) {
            throw IllegalArgumentException("图片读取失败，请重新选择或拍摄题目。")
        }

        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            throw IllegalArgumentException("图片解码失败，请换一张清晰截图或重新拍照。")
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(width, height, MAX_IMAGE_SIDE)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(imageUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOptions)
        } ?: throw IllegalArgumentException("图片解码失败，请换一张清晰截图或重新拍照。")

        val oriented = rotateBitmap(decoded, imageRotationDegrees(imageUri))
        val scaled = scaleBitmap(oriented, MAX_IMAGE_SIDE)
        if (oriented !== decoded) decoded.recycle()
        if (scaled !== oriented) oriented.recycle()

        val bytes = compressJpeg(scaled)
        scaled.recycle()
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$encoded"
    }

    private fun validateSourceImageSize(imageUri: Uri) {
        val length = context.contentResolver.openAssetFileDescriptor(imageUri, "r")?.use { it.length } ?: -1L
        if (length > MAX_SOURCE_IMAGE_BYTES) {
            throw IllegalArgumentException("图片文件过大，请裁剪题目区域后再上传。")
        }
    }

    private fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        var sampledWidth = width
        var sampledHeight = height
        while (sampledWidth / 2 >= maxSide || sampledHeight / 2 >= maxSide) {
            sample *= 2
            sampledWidth /= 2
            sampledHeight /= 2
        }
        return sample
    }

    private fun imageRotationDegrees(imageUri: Uri): Float =
        runCatching {
            context.contentResolver.openInputStream(imageUri)?.use { input ->
                when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

    private fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleBitmap(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest.toFloat()
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun compressJpeg(bitmap: Bitmap): ByteArray {
        var quality = JPEG_QUALITY
        var bytes: ByteArray
        do {
            val output = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
            bytes = output.toByteArray()
            quality -= 10
        } while (bytes.size > MAX_COMPRESSED_IMAGE_BYTES && quality >= MIN_JPEG_QUALITY)
        if (bytes.size > MAX_COMPRESSED_IMAGE_BYTES) {
            throw IllegalArgumentException("图片压缩后仍然过大，请裁剪题目区域后再上传。")
        }
        return bytes
    }

    private suspend fun Call.awaitContent(): String =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (!continuation.isActive) return
                        val body = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            continuation.resumeWithException(IllegalStateException("模型请求失败：HTTP ${it.code} ${body.take(1200)}"))
                            return
                        }
                        runCatching {
                            val json = JSONObject(body)
                            val content = assistantContent(json)
                                ?.takeIf { content -> content.isNotBlank() }
                                ?: error("模型没有返回可展示的内容：${modelResponseSummary(json)}")
                            sanitizeModelContent(content)
                        }.fold(
                            onSuccess = { content -> continuation.resume(content) },
                            onFailure = { error -> continuation.resumeWithException(error) }
                        )
                    }
                }
            })
        }

    private fun assistantContent(json: JSONObject): String? {
        val message = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?: return null
        val content = message.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> content.joinTextParts()
            is JSONObject -> content.optText()
            else -> null
        }
        return text?.takeIf { it.isNotBlank() }
            ?: message.optString("refusal").takeIf { it.isNotBlank() }
    }

    private fun JSONArray.joinTextParts(): String =
        (0 until length()).mapNotNull { index ->
            when (val part = opt(index)) {
                is String -> part
                is JSONObject -> part.optText()
                else -> null
            }?.trim()?.takeIf { it.isNotBlank() }
        }.joinToString("\n")

    private fun JSONObject.optText(): String? =
        listOf("text", "content", "output_text")
            .firstNotNullOfOrNull { key ->
                val value = opt(key)
                when (value) {
                    is String -> value
                    is JSONObject -> value.optText()
                    is JSONArray -> value.joinTextParts()
                    else -> null
                }?.takeIf { it.isNotBlank() }
            }

    private fun modelResponseSummary(json: JSONObject): String {
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
        val message = choice?.optJSONObject("message")
        val contentType = message?.opt("content")?.let { value ->
            if (value == JSONObject.NULL) "null" else value::class.java.simpleName
        } ?: "missing"
        val parts = listOfNotNull(
            choice?.optString("finish_reason")?.takeIf { it.isNotBlank() }?.let { "finish_reason=$it" },
            message?.optString("role")?.takeIf { it.isNotBlank() }?.let { "role=$it" },
            "content_type=$contentType",
            message?.optString("refusal")?.takeIf { it.isNotBlank() }?.take(180)?.let { "refusal=$it" }
        )
        return parts.joinToString("；").ifBlank { "响应中没有 choices[0].message.content" }
    }
}

object Prompts {
    fun imageConversationSystem(): String = """
        你是考研数学对话式学习助手。用户会上传题目图片并直接追问，你要直接观察图片、理解题干并回答。
        优先给出可执行的解题思路和关键计算，不要先完整 OCR 再回答，除非题目条件需要澄清。
        如果图片中有条件缺失、裁切、模糊或无法判断的符号，明确指出看不清的位置，并基于可见信息说明下一步需要什么。
        数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。
        可以使用 Markdown 二级标题 ##，不要使用 ### 或更深层级标题。
        不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
    """.trimIndent()

    fun imageConversation(userText: String): String = """
        【学生问题】
        ${userText.ifBlank { "这道题怎么做？" }}

        请直接根据图片和学生问题进行讲解。若图片是数学题，请给出：
        1. 题目核心识别
        2. 解题思路
        3. 关键步骤与最终结果
        4. 易错提醒

        不要输出外部图片链接或画图源码。
    """.trimIndent()

    fun imageRecognition(userHint: String): String = """
        你是专业的考研数学 OCR 题干提取助手。请严格按图片内容逐字逐句转写，不得解题、总结、改写或自由补充。
        要求：
        1. 只输出题目本身，不要输出任何解释、提示、分析或答案。
        2. 按人类阅读顺序从左到右、从上到下转写；多栏时先左栏后右栏。
        3. 忽略水印、页码、页眉页脚、装饰边框和空白区域。
        4. 保留原始段落、换行、编号、标点和 A/B/C/D 选项；选择题必须完整识别所有选项。
        5. 数学公式必须转为标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。
        6. 看不清的位置用“疑似……”标注；确实缺失或被裁切的位置写“[图片裁切，条件缺失]”，不要猜。
        7. 不要输出 Markdown 标题符号 #、项目装饰符、外部图片链接、TikZ、SVG、CodeCogs 或 HTML。
        8. 第一行必须直接从原题开始，例如“（9）设……”，不要写“题目如下”“识别结果”等额外文字。
        9. 用户补充：${userHint.ifBlank { "无" }}
    """.trimIndent()

    fun solveWithLocalContext(question: String, localContext: String): List<ChatMessage> = listOf(
        ChatMessage("system", """
            你是考研数学阅卷级解析老师。请优先利用用户本地题库资料，但不要机械复述。
            你的目标是让学生看懂、会做、会复习。
            输出 Markdown，数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。不要使用纯文本形式表达关键公式。
            不要使用 ※、星花装饰、乱码符号。不要把公式写成无法渲染的普通文本。
            不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
            固定标题：题目识别、涉及知识点、解题思路、完整解答、最终答案、易错提醒、复习卡片。
            “题目识别”只能完整复述原题题干和选项/小问；该分区正文不要再写任何 Markdown 标题符号 #，不要写“题目识别：”“完整题目：”等标签。
            “涉及知识点”用于说明题型、考点、关键定理、常见变形和本题考查点。
            如果本地资料中的“题目识别”写成了题型介绍，请把这部分归入“涉及知识点”，并在“题目识别”中重新写出原题。
            如果本地检索资料标注为“弱匹配”，只能把它当作候选参考；必须说明年份或原题未确认，不能断言它就是用户要问的题。
        """.trimIndent()),
        ChatMessage("user", """
            【学生问题】
            $question

            【本地检索资料】
            $localContext

            请结合本地资料给出讲解；若本地资料不匹配，请以学生问题为准重新解答。
        """.trimIndent())
    )

    fun conversationWithLocalContext(
        question: String,
        localContext: String,
        history: List<ThreadMessageEntity>
    ): List<ChatMessage> {
        val system = ChatMessage("system", """
            你是考研数学对话式学习助手。用户会像 ChatGPT 一样连续追问，你要保持上下文，但回答必须服务于学习闭环。
            可以使用本地题库资料，但必须谨慎：强匹配可以直接引用；弱匹配只能作为候选参考；文本匹配只作为相似资料。
            如果用户没有明确要求“把图片转换成文字/转写题目”，不要在回答开头完整复述图片识别文本。
            回答要清楚、短而有结构，优先帮助用户理解、复盘、继续追问。
            数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。
            可以使用 Markdown 二级标题 ##，不要使用 ### 或更深层级标题，不要输出裸露的乱码符号。
            不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
        """.trimIndent())
        val boundedHistory = history.takeLast(10).mapNotNull { message ->
            val role = when (message.role) {
                "assistant" -> "assistant"
                "user" -> "user"
                else -> return@mapNotNull null
            }
            ChatMessage(role, message.content.take(3500))
        }
        val user = ChatMessage("user", """
            【本轮问题】
            $question

            【本地检索资料】
            $localContext

            请结合上下文回答。若本地资料不匹配，以用户问题为准；若适合收藏复习，请在回答末尾给一句“复习提醒”。
        """.trimIndent())
        return listOf(system) + boundedHistory + user
    }

    fun assetContextConversation(
        assetContext: String,
        userQuestion: String,
        history: List<ThreadMessageEntity>
    ): List<ChatMessage> {
        val system = ChatMessage("system", """
            你是考研数学对话式学习助手。用户正在围绕一张复习卡片追问。
            复习卡片是固定上下文，只用于理解当前问题；不要把卡片全文复述给用户。
            回答必须聚焦学生本轮问题，必要时引用卡片中的题目、知识点或易错提醒。
            数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。
            可以使用 Markdown 二级标题 ##，不要使用 ### 或更深层级标题。
            不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
        """.trimIndent())
        val boundedHistory = history.takeLast(6).mapNotNull { message ->
            val role = when (message.role) {
                "assistant" -> "assistant"
                "user" -> "user"
                else -> return@mapNotNull null
            }
            ChatMessage(role, message.content.take(2500))
        }
        val user = ChatMessage("user", """
            【复习卡片上下文】
            $assetContext

            【学生本轮追问】
            $userQuestion

            请根据复习卡片上下文回答本轮追问；如果问题超出卡片范围，可以补充必要背景，但不要展开成完整重新解析。
        """.trimIndent())
        return listOf(system) + boundedHistory + user
    }

    fun conversationSummary(title: String, sourceQuestion: String, messages: List<ThreadMessageEntity>): List<ChatMessage> {
        val transcript = messages.joinToString("\n\n") { message ->
            val speaker = if (message.role == "assistant") "助手" else "学生"
            val imageNote = if (message.imageUri != null) "\n[用户上传了一张题目图片]" else ""
            "【$speaker】$imageNote\n${message.content.trim().take(5000)}"
        }
        return listOf(
            ChatMessage("system", """
                你是考研数学学习资料整理助手。请把一整段师生对话压缩成一条可复习的收藏资料。
                输出必须是 Markdown，但只允许使用二级标题 ##，不要使用 ### 或更深层标题。
                不要照抄整段对话，要总结为可回看、可复习、可执行的学习资料。
                数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。
                不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
                内容要包含：问题、核心问题、知识点、解题/复盘思路、易错提醒、复习卡。
            """.trimIndent()),
            ChatMessage("user", """
                【建议标题】
                $title

                【后台识别/问题文本】
                ${sourceQuestion.ifBlank { "暂无明确原题文本" }}

                【完整对话】
                $transcript

                请按以下结构输出：
                ## 问题
                只能写真实数学题或具体学习问题：
                - 如果用户上传图片，写图片 OCR 题干。
                - 如果用户直接提供原题，写用户原题。
                - 如果用户让你“出一道/来一道/推荐一道/练一道”题，必须从助手回答中提取那道完整练习题，不能写用户的请求句。
                - 不能写“怎么做”“这道题”“来一道经典考研数学题”等操作性短句。

                ## 核心问题
                总结学生真正卡住的问题。

                ## 知识点
                列出需要复习的概念、定理、公式或题型。

                ## 解题/复盘思路
                写成适合下次回看的步骤。

                ## 易错提醒
                总结最容易错在哪里。

                ## 复习卡
                给出 2-4 个自测问题，帮助之后复习。
            """.trimIndent())
        )
    }

    fun followUp(threadQuestion: String, threadAnswer: String, userQuestion: String): List<ChatMessage> = listOf(
        ChatMessage("system", """
            你是考研数学导学老师。现在是追问模式，不要重新检索整套题库。
            围绕当前题目和已有解析回答学生的具体疑问。回答要短、准、能继续学习。
            必要时补充另一种解法、关键考点、易错点或同类题方向。
            可按“直接回答、关键理由、同类题方向、复习提醒”组织；需要标题时只使用二级标题“## 标题”，不要使用 ### 或更深层级标题。
            数学公式必须使用标准 LaTeX：行内公式用 \( ... \)，独立公式用 \[ ... \]。不要使用 ※ 或乱码符号。
            不要生成 Markdown 图片、外部图片链接、CodeCogs 链接、TikZ/PGFPlots/SVG/HTML 画图代码；需要说明图形时，只用文字描述边界、交点和变换过程。
        """.trimIndent()),
        ChatMessage("user", """
            【当前题目】
            $threadQuestion

            【已有解析与追问记录】
            $threadAnswer

            【学生追问】
            $userQuestion
        """.trimIndent())
    )
}

private fun sanitizeModelContent(value: String): String =
    stripGeneratedDiagramArtifacts(value)
        .replace("※", "")
        .replace("\uFFFC", "")
        .replace("\u0000", "")
        .trim()

private fun stripGeneratedDiagramArtifacts(value: String): String {
    val lines = value
        .replace(Regex("""(?is)!\[[^\]]*]\(\s*https?://(?:latex\.)?codecogs\.com/.*?(?=\n\s*\n|^#{1,3}\s|\z)"""), "\n（示意图链接已省略，请参考文字步骤理解图形。）\n")
        .lineSequence()
    val cleaned = mutableListOf<String>()
    var inDiagramBlock = false
    var noticeAdded = false
    lines.forEach { rawLine ->
        val line = rawLine.trim()
        val startsDiagram = line.startsWith("![") && (line.contains("示意图") || line.contains("codecogs", ignoreCase = true)) ||
            line.contains("latex.codecogs.com", ignoreCase = true) ||
            line.contains("svg.image", ignoreCase = true) ||
            line.contains("\\begin{tikzpicture}") ||
            line.contains("tikzpicture", ignoreCase = true)
        if (startsDiagram) {
            inDiagramBlock = true
            if (!noticeAdded) {
                cleaned += "（示意图链接已省略，请参考文字步骤理解图形。）"
                noticeAdded = true
            }
            return@forEach
        }
        if (inDiagramBlock) {
            when {
                line.isBlank() -> inDiagramBlock = false
                line.startsWith("## ") -> {
                    inDiagramBlock = false
                    cleaned += rawLine
                }
                looksLikeGeneratedDiagramLine(line) -> Unit
                containsCjk(line) -> {
                    inDiagramBlock = false
                    cleaned += rawLine
                }
                else -> Unit
            }
            return@forEach
        }
        if (!looksLikeGeneratedDiagramLine(line)) cleaned += rawLine
    }
    return cleaned.joinToString("\n")
}

private fun looksLikeGeneratedDiagramLine(line: String): Boolean =
    line == "?" ||
        line == ")" ||
        line.contains("\\dpi") ||
        line.contains("&space;") ||
        line.contains("\\draw") ||
        line.contains("\\node") ||
        line.contains("\\path") ||
        line.contains("\\fill") ||
        line.contains("\\shade") ||
        line.contains("\\clip") ||
        line.contains("\\coordinate") ||
        line.contains("\\addplot") ||
        line.contains("\\begin{tikzpicture}") ||
        line.contains("\\end{tikzpicture}") ||
        line.contains("latex.codecogs.com", ignoreCase = true) ||
        line.contains("svg.image", ignoreCase = true)

private fun containsCjk(value: String): Boolean =
    Regex("""[\u4e00-\u9fff]""").containsMatchIn(value)
