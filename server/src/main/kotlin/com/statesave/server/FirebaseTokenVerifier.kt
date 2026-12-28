package com.statesave.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Verifies Firebase Auth ID tokens (RS256) using Google's public x509 certificates.
 * Avoids requiring Firebase Admin SDK or a service-account private key on disk.
 */
class FirebaseTokenVerifier(
    private val projectId: String,
    private val json: Json,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
) {
    private val certsUrl =
        "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com"
    private val issuer = "https://securetoken.google.com/$projectId"
    private val urlDecoder = Base64.getUrlDecoder()

    @Volatile
    private var cachedCerts: Map<String, X509Certificate> = emptyMap()

    @Volatile
    private var expiresAtEpochSec: Long = 0L

    fun verify(idToken: String): String {
        val parts = idToken.split('.')
        if (parts.size != 3) throw TokenVerificationException("Malformed token")

        val header = runCatching {
            json.parseToJsonElement(String(urlDecoder.decode(parts[0]), Charsets.UTF_8)).jsonObject
        }.getOrElse { throw TokenVerificationException("Invalid token header") }

        val alg = header["alg"]?.jsonPrimitive?.contentOrNull
        val kid = header["kid"]?.jsonPrimitive?.contentOrNull
        if (alg != "RS256" || kid.isNullOrBlank()) {
            throw TokenVerificationException("Unsupported token algorithm or missing kid")
        }

        val cert = getCertificate(kid)
            ?: throw TokenVerificationException("Signing key not recognized")

        val signatureBytes = runCatching { urlDecoder.decode(parts[2]) }
            .getOrElse { throw TokenVerificationException("Invalid token signature encoding") }

        val signedContent = "${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII)
        val isValidSig = runCatching {
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(cert.publicKey)
            verifier.update(signedContent)
            verifier.verify(signatureBytes)
        }.getOrDefault(false)
        if (!isValidSig) throw TokenVerificationException("Invalid token signature")

        val payload = runCatching {
            json.parseToJsonElement(String(urlDecoder.decode(parts[1]), Charsets.UTF_8)).jsonObject
        }.getOrElse { throw TokenVerificationException("Invalid token payload") }

        val now = Instant.now().epochSecond
        val exp = payload["exp"]?.jsonPrimitive?.longOrNull
            ?: throw TokenVerificationException("Missing exp claim")
        val iat = payload["iat"]?.jsonPrimitive?.longOrNull
            ?: throw TokenVerificationException("Missing iat claim")
        val iss = payload["iss"]?.jsonPrimitive?.contentOrNull
        val aud = payload["aud"]?.jsonPrimitive?.contentOrNull
        val sub = payload["sub"]?.jsonPrimitive?.contentOrNull

        if (exp <= now - 30) throw TokenVerificationException("Token expired")
        if (iat > now + 300) throw TokenVerificationException("Token issued in the future")
        if (iss != issuer) throw TokenVerificationException("Invalid token issuer")
        if (aud != projectId) throw TokenVerificationException("Invalid token audience")
        if (sub.isNullOrBlank() || sub.length > 128) throw TokenVerificationException("Invalid token subject")

        return sub
    }

    private fun getCertificate(kid: String): X509Certificate? {
        val now = Instant.now().epochSecond
        if (now < expiresAtEpochSec) {
            cachedCerts[kid]?.let { return it }
        }
        synchronized(this) {
            val nowLocked = Instant.now().epochSecond
            if (nowLocked < expiresAtEpochSec) {
                cachedCerts[kid]?.let { return it }
            }
            refreshCertificates()
            return cachedCerts[kid]
        }
    }

    private fun refreshCertificates() {
        val request = Request.Builder().url(certsUrl).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw TokenVerificationException("Unable to fetch Firebase public keys (${response.code})")
            }
            val body = response.body?.string().orEmpty()
            val rawMap = json.parseToJsonElement(body).jsonObject
            val cf = CertificateFactory.getInstance("X.509")
            val parsed = mutableMapOf<String, X509Certificate>()
            for ((key, value) in rawMap) {
                val pem = value.jsonPrimitive.contentOrNull ?: continue
                val cert = cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8)))
                if (cert is X509Certificate) parsed[key] = cert
            }
            val maxAge = response.header("Cache-Control")
                ?.let { Regex("max-age=(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }
                ?: 3600L
            cachedCerts = parsed
            expiresAtEpochSec = Instant.now().epochSecond + maxAge.coerceIn(60L, 86_400L)
        }
    }
}

class TokenVerificationException(message: String) : RuntimeException(message)
