package com.filevista.app.data.billing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Zero-dependency HTTPS client for FileVista's Cloudflare Workers subscription verifier.
 * - Enforces strict `https://` URLs (never transmits purchase tokens over cleartext HTTP).
 * - Uses a pure-Kotlin JSON encoder/decoder (zero Android `org.json` dependency) so all
 *   request/response logic runs directly in plain JVM unit tests.
 */
class CloudflarePurchaseVerifier(
    private val baseUrl: String,
    private val connectTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_TIMEOUT_MS
) : PurchaseVerifier {

    override suspend fun verifySubscription(
        purchaseToken: String,
        productId: String,
        packageName: String
    ): VerificationResult = withContext(Dispatchers.IO) {
        if (purchaseToken.isBlank() || productId.isBlank() || packageName.isBlank()) {
            return@withContext VerificationResult.Rejected("Missing purchase details.")
        }
        val normalizedBase = validateEndpointUrl(baseUrl)
            ?: return@withContext VerificationResult.Rejected(
                "Invalid verification endpoint. HTTPS is required."
            )

        val requestBody = buildVerifyRequestJson(purchaseToken, productId, packageName)
            .toByteArray(StandardCharsets.UTF_8)
        val endpoint = "$normalizedBase$VERIFY_PATH"

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doInput = true
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { out ->
                out.write(requestBody)
                out.flush()
            }
            val httpStatus = connection.responseCode
            val stream = if (httpStatus in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            parseVerificationResponse(httpStatus, responseText)
        } catch (_: IOException) {
            VerificationResult.BackendUnavailable(
                "Unable to reach verification server. Using last verified offline status."
            )
        } catch (_: RuntimeException) {
            VerificationResult.BackendUnavailable(
                "Verification request failed. Using last verified offline status."
            )
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val VERIFY_PATH = "/v1/billing/verify"
        const val DEFAULT_TIMEOUT_MS = 8_000

        /**
         * Returns the normalized HTTPS base URL (no trailing slash), or `null` for blank,
         * cleartext `http://`, or malformed URLs.
         */
        fun validateEndpointUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            if (uri.userInfo != null) return null
            return trimmed
        }

        fun buildVerifyRequestJson(
            purchaseToken: String,
            productId: String,
            packageName: String
        ): String {
            return buildString {
                append("{\"purchaseToken\":\"")
                append(escapeJson(purchaseToken))
                append("\",\"productId\":\"")
                append(escapeJson(productId))
                append("\",\"packageName\":\"")
                append(escapeJson(packageName))
                append("\"}")
            }
        }

        fun parseVerificationResponse(httpStatus: Int, responseBody: String): VerificationResult {
            when (httpStatus) {
                400, 401, 403, 404 -> {
                    val reason = parseFlatJson(responseBody)?.get("error")
                        ?: parseFlatJson(responseBody)?.get("reason")
                        ?: "Subscription could not be verified."
                    return VerificationResult.Rejected(reason)
                }
                429 -> {
                    return VerificationResult.BackendUnavailable(
                        "Verification server is temporarily busy. Please try again shortly."
                    )
                }
                in 500..599 -> {
                    return VerificationResult.BackendUnavailable(
                        "Verification server is temporarily unavailable."
                    )
                }
                !in 200..299 -> {
                    return VerificationResult.BackendUnavailable(
                        "Unexpected verification response ($httpStatus)."
                    )
                }
            }

            val fields = parseFlatJson(responseBody)
                ?: return VerificationResult.BackendUnavailable(
                    "Verification server returned an unreadable response."
                )

            val status = fields["status"]?.uppercase().orEmpty()
            val tier = SubscriptionTier.entries.firstOrNull { it.name == fields["tier"] }
                ?: SubscriptionTier.FREE
            val billingPeriod = fields["billingPeriod"]?.takeIf { it != "null" }?.let { raw ->
                BillingPeriod.entries.firstOrNull { it.name == raw }
            }
            val lifecycle = SubscriptionLifecycleState.entries.firstOrNull {
                it.name == fields["lifecycleState"]
            } ?: when (status) {
                "ACTIVE" -> SubscriptionLifecycleState.ACTIVE
                "GRACE_PERIOD" -> SubscriptionLifecycleState.GRACE_PERIOD
                "PENDING" -> SubscriptionLifecycleState.PENDING
                "ON_HOLD" -> SubscriptionLifecycleState.ON_HOLD
                "EXPIRED" -> SubscriptionLifecycleState.EXPIRED
                else -> SubscriptionLifecycleState.NONE
            }

            return when (status) {
                "ACTIVE", "GRACE_PERIOD" -> {
                    if (tier == SubscriptionTier.FREE) {
                        VerificationResult.Rejected("Subscription response did not include an active tier.")
                    } else {
                        VerificationResult.Verified(
                            EntitlementState(
                                tier = tier,
                                billingPeriod = billingPeriod,
                                lifecycleState = lifecycle,
                                verifiedByServer = true,
                                expiryEpochMillis = fields["expiryEpochMillis"]?.toLongOrNull() ?: 0L,
                                lastVerifiedEpochMillis = fields["lastVerifiedEpochMillis"]?.toLongOrNull()
                                    ?: System.currentTimeMillis(),
                                autoRenewing = fields["autoRenewing"] == "true",
                                isDebugOverride = false
                            )
                        )
                    }
                }
                "PENDING" -> VerificationResult.Pending
                "EXPIRED", "ON_HOLD", "REJECTED", "REVOKED" -> {
                    val reason = fields["reason"]
                        ?: fields["error"]
                        ?: "Subscription is not active ($status)."
                    VerificationResult.Rejected(reason)
                }
                else -> VerificationResult.BackendUnavailable(
                    "Verification server returned an unrecognized status."
                )
            }
        }

        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) {
                        append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }

        private fun parseFlatJson(raw: String): Map<String, String>? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
            val body = trimmed.substring(1, trimmed.length - 1)
            val result = mutableMapOf<String, String>()
            var i = 0
            while (i < body.length) {
                while (i < body.length && (body[i].isWhitespace() || body[i] == ',')) i++
                if (i >= body.length) break
                if (body[i] != '"') return null
                val (key, afterKey) = readJsonString(body, i) ?: return null
                i = afterKey
                while (i < body.length && body[i].isWhitespace()) i++
                if (i >= body.length || body[i] != ':') return null
                i++
                while (i < body.length && body[i].isWhitespace()) i++
                if (i >= body.length) return null
                if (body[i] == '"') {
                    val (value, afterValue) = readJsonString(body, i) ?: return null
                    result[key] = value
                    i = afterValue
                } else {
                    val start = i
                    while (i < body.length && body[i] != ',' && !body[i].isWhitespace()) i++
                    result[key] = body.substring(start, i)
                }
            }
            return result
        }

        private fun readJsonString(src: String, startQuote: Int): Pair<String, Int>? {
            val sb = StringBuilder()
            var i = startQuote + 1
            while (i < src.length) {
                val ch = src[i++]
                when (ch) {
                    '"' -> return sb.toString() to i
                    '\\' -> {
                        if (i >= src.length) return null
                        when (val next = src[i++]) {
                            '"', '\\', '/' -> sb.append(next)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > src.length) return null
                                val code = src.substring(i, i + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> return null
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return null
        }
    }
}
