package com.example.data.remote

import android.graphics.Bitmap
import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class BackendReportMetrics(
    val averageFastingGlucose: Double? = null,
    val averagePostMealGlucose: Double? = null,
    val medicationAdherence: Double? = null,
    val averageSleepHours: Double? = null,
    val averageExerciseMinutes: Double? = null,
    val averageWaterCups: Double? = null
)

@Serializable
data class BackendReportRequest(
    val periodDays: Int,
    val healthScore: Int,
    val metrics: BackendReportMetrics
)

@Serializable
data class BackendHealthReport(
    val healthScore: Int,
    val tone: String,
    val title: String,
    val summary: String,
    val advice: List<String>,
    val disclaimer: String
)

@Serializable
private data class BackendReportResponse(
    val requestId: String,
    val report: BackendHealthReport
)

@Serializable
data class BackendMedicationCandidate(
    val name: String,
    val dosageAmount: String,
    val dosageUnit: String,
    val timing: String
)

@Serializable
private data class BackendPrescriptionResponse(
    val requestId: String,
    val medications: List<BackendMedicationCandidate>
)

@Serializable
private data class BackendErrorResponse(
    val code: String? = null,
    val message: String? = null,
    val retryable: Boolean? = null,
    val aiAvailable: Boolean? = null
)

class BackendApiException(
    val statusCode: Int,
    val errorCode: String?,
    val retryable: Boolean,
    val aiAvailable: Boolean,
    override val message: String
) : Exception(message)

object BackendApiClient {
    suspend fun postBilling(path: String, expectedUid: String, body: String): String =
        executeAuthenticated(expectedUid) { token ->
            Request.Builder().url(endpoint(path)).header("Authorization", "Bearer $token")
                .post(body.toRequestBody("application/json".toMediaType())).build()
        }
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(100, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val baseUrl: String
        get() = BuildConfig.BACKEND_BASE_URL.trim().trimEnd('/')

    fun isConfigured(): Boolean {
        val url = baseUrl.toHttpUrlOrNull() ?: return false
        return url.scheme == "https" && url.host != "service_url" &&
            url.username.isEmpty() && url.password.isEmpty() &&
            url.encodedPath == "/" && url.query == null && url.fragment == null
    }

    fun configurationMessage(): String =
        "AI 서버 주소가 설정되지 않았습니다. BACKEND_BASE_URL을 확인해 주세요."

    suspend fun generateReport(request: BackendReportRequest): BackendHealthReport {
        val body = json.encodeToString(request)
            .toRequestBody("application/json".toMediaType())
        val responseBody = executeAuthenticated { token ->
            Request.Builder()
                .url(endpoint("/v1/reports/generate"))
                .header("Authorization", "Bearer $token")
                .header("X-Idempotency-Key", UUID.randomUUID().toString())
                .post(body)
                .build()
        }
        return json.decodeFromString<BackendReportResponse>(responseBody).report
    }

    suspend fun recognizeMedications(
        images: List<ByteArray>
    ): List<BackendMedicationCandidate> {
        require(images.isNotEmpty()) { "처방전 이미지를 한 장 이상 선택해 주세요." }
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .apply {
                images.forEachIndexed { index, bytes ->
                    addFormDataPart(
                        "images",
                        "prescription-${index + 1}.jpg",
                        bytes.toRequestBody("image/jpeg".toMediaType())
                    )
                }
            }
            .build()
        val responseBody = executeAuthenticated { token ->
            Request.Builder()
                .url(endpoint("/v1/prescriptions/recognize"))
                .header("Authorization", "Bearer $token")
                .header("X-Idempotency-Key", UUID.randomUUID().toString())
                .post(multipart)
                .build()
        }
        return json.decodeFromString<BackendPrescriptionResponse>(responseBody).medications
    }

    fun bitmapToJpeg(bitmap: Bitmap): ByteArray {
        val longestEdge = maxOf(bitmap.width, bitmap.height)
        val initialScale = minOf(1f, 1_600f / longestEdge.coerceAtLeast(1))
        var current = if (initialScale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * initialScale).toInt().coerceAtLeast(1),
                (bitmap.height * initialScale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        try {
            repeat(7) { attempt ->
                val output = ByteArrayOutputStream()
                val quality = maxOf(40, 82 - attempt * 7)
                check(current.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                    "이미지를 전송 형식으로 변환하지 못했습니다."
                }
                val bytes = output.toByteArray()
                if (bytes.size <= 1_250_000) return bytes
                if (attempt == 6) {
                    error("이미지 용량을 1.25MB 이하로 줄이지 못했습니다.")
                }

                val smaller = Bitmap.createScaledBitmap(
                    current,
                    (current.width * 0.82f).toInt().coerceAtLeast(1),
                    (current.height * 0.82f).toInt().coerceAtLeast(1),
                    true
                )
                if (current !== bitmap) current.recycle()
                current = smaller
            }
            error("이미지를 전송 형식으로 변환하지 못했습니다.")
        } finally {
            if (current !== bitmap && !current.isRecycled) current.recycle()
        }
    }

    private suspend fun executeAuthenticated(
        expectedUid: String? = null,
        requestFactory: (String) -> Request
    ): String = withContext(Dispatchers.IO) {
        check(isConfigured()) { configurationMessage() }
        val user = FirebaseAuth.getInstance().currentUser
            ?: error("로그인이 필요합니다.")
        check(expectedUid == null || (user.uid == expectedUid && !user.isAnonymous)) { "구매를 시작한 계정으로 로그인해 주세요." }
        val token = user.getIdToken(false).await().token
            ?.takeIf { it.isNotBlank() }
            ?: error("로그인 인증 정보를 가져오지 못했습니다.")
        try {
            client.newCall(requestFactory(token)).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val error = runCatching {
                        json.decodeFromString<BackendErrorResponse>(responseBody)
                    }.getOrNull()
                    throw BackendApiException(
                        statusCode = response.code,
                        errorCode = error?.code,
                        retryable = error?.retryable ?: (response.code >= 500),
                        aiAvailable = error?.aiAvailable ?: true,
                        message = error?.message
                            ?: "AI 서버 요청에 실패했습니다. (${response.code})"
                    )
                }
                responseBody.takeIf { it.isNotBlank() }
                    ?: error("AI 서버 응답이 비어 있습니다.")
            }
        } catch (timeout: java.io.InterruptedIOException) {
            throw BackendApiException(0, "AI_TIMEOUT", true, true,
                "AI 처리 시간이 초과되었습니다. 기존 기록 조회와 수기 입력은 계속 사용할 수 있습니다.")
        } catch (network: java.io.IOException) {
            throw BackendApiException(0, "AI_NETWORK_ERROR", true, true,
                "AI 서버에 연결할 수 없습니다. 기존 기록 조회와 수기 입력은 계속 사용할 수 있습니다.")
        }
    }

    private fun endpoint(path: String): String = "$baseUrl$path"
}
