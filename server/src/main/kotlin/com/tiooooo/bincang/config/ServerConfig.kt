package com.tiooooo.bincang.config

data class DatabaseConfig(
    val url: String,
    val user: String,
    val password: String,
    val maximumPoolSize: Int = 10,
)

data class JwtConfig(
    val issuer: String,
    val audience: String,
    val secret: String,
    val accessTokenTtlSeconds: Long = 15 * 60,
    val refreshTokenTtlSeconds: Long = 30 * 24 * 60 * 60,
)

data class TurnConfig(
    val host: String,
    val port: Int,
    val realm: String,
    val sharedSecret: String,
    val credentialTtlSeconds: Long = 60 * 60,
    val tlsPort: Int? = null,
)

data class EmailConfig(
    val smtpHost: String,
    val smtpPort: Int = 1025,
    val smtpUsername: String? = null,
    val smtpPassword: String? = null,
    val startTls: Boolean = false,
    val fromAddress: String = "Bincang <no-reply@bincang.local>",
    val webBaseUrl: String = "http://localhost:8080",
    val pollIntervalMillis: Long = 2_000,
)

data class PushConfig(
    val webhookUrl: String,
    val bearerToken: String? = null,
    val pollIntervalMillis: Long = 2_000,
)

data class CallTimeoutConfig(
    val ringingTimeoutSeconds: Long = 45,
    val connectingTimeoutSeconds: Long = 90,
    val pollIntervalMillis: Long = 1_000,
)

data class ServerConfig(
    val port: Int,
    val database: DatabaseConfig,
    val jwt: JwtConfig,
    val turn: TurnConfig,
    val passwordHashCost: Int,
    val allowedOrigins: Set<String>,
    val redisUrl: String? = null,
    val webCookieSecure: Boolean = false,
    val metricsBearerToken: String? = null,
    val email: EmailConfig? = null,
    val push: PushConfig? = null,
    val callTimeout: CallTimeoutConfig = CallTimeoutConfig(),
) {
    companion object {
        fun fromEnvironment(environment: Map<String, String> = System.getenv()): ServerConfig = ServerConfig(
            port = environment["SERVER_PORT"]?.toIntOrNull() ?: 8081,
            database = DatabaseConfig(
                url = environment["DATABASE_URL"] ?: "jdbc:postgresql://localhost:5433/bincang",
                user = environment["DATABASE_USER"] ?: "bincang",
                password = environment["DATABASE_PASSWORD"] ?: "bincang_dev",
                maximumPoolSize = environment["DATABASE_POOL_SIZE"]?.toIntOrNull() ?: 10,
            ),
            jwt = JwtConfig(
                issuer = environment["JWT_ISSUER"] ?: "bincang-local",
                audience = environment["JWT_AUDIENCE"] ?: "bincang-clients",
                secret = environment["JWT_SECRET"] ?: "bincang-local-development-secret-change-me",
                accessTokenTtlSeconds = environment["ACCESS_TOKEN_TTL_SECONDS"]?.toLongOrNull() ?: 15 * 60,
                refreshTokenTtlSeconds = environment["REFRESH_TOKEN_TTL_SECONDS"]?.toLongOrNull()
                    ?: 30L * 24 * 60 * 60,
            ),
            turn = TurnConfig(
                host = environment["TURN_HOST"] ?: "localhost",
                port = environment["TURN_PORT"]?.toIntOrNull() ?: 3478,
                realm = environment["TURN_REALM"] ?: "bincang.local",
                sharedSecret = environment["TURN_SHARED_SECRET"] ?: "bincang_turn_dev",
                credentialTtlSeconds = environment["TURN_CREDENTIAL_TTL_SECONDS"]?.toLongOrNull() ?: 60 * 60,
                tlsPort = environment["TURN_TLS_PORT"]?.toIntOrNull(),
            ),
            passwordHashCost = environment["BCRYPT_COST"]?.toIntOrNull()?.coerceIn(10, 16) ?: 12,
            allowedOrigins = environment["ALLOWED_ORIGINS"]
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?.toSet()
                ?: setOf("http://localhost:8080", "http://127.0.0.1:8080"),
            redisUrl = environment["REDIS_URL"] ?: "redis://localhost:6379",
            webCookieSecure = environment["WEB_COOKIE_SECURE"]?.toBooleanStrictOrNull() ?: false,
            metricsBearerToken = environment["METRICS_BEARER_TOKEN"]?.takeIf(String::isNotBlank),
            email = if (environment["EMAIL_DELIVERY_ENABLED"]?.toBooleanStrictOrNull() == false) null else {
                EmailConfig(
                    smtpHost = environment["SMTP_HOST"]?.takeIf(String::isNotBlank) ?: "localhost",
                    smtpPort = environment["SMTP_PORT"]?.toIntOrNull() ?: 1025,
                    smtpUsername = environment["SMTP_USERNAME"]?.takeIf(String::isNotBlank),
                    smtpPassword = environment["SMTP_PASSWORD"]?.takeIf(String::isNotBlank),
                    startTls = environment["SMTP_START_TLS"]?.toBooleanStrictOrNull() ?: false,
                    fromAddress = environment["SMTP_FROM"]?.takeIf(String::isNotBlank)
                        ?: "Bincang <no-reply@bincang.local>",
                    webBaseUrl = environment["WEB_APP_URL"]?.trimEnd('/') ?: "http://localhost:8080",
                    pollIntervalMillis = environment["EMAIL_POLL_INTERVAL_MILLIS"]?.toLongOrNull()
                        ?.coerceIn(250, 60_000) ?: 2_000,
                )
            },
            push = environment["PUSH_WEBHOOK_URL"]?.takeIf(String::isNotBlank)?.let { url ->
                PushConfig(
                    webhookUrl = url,
                    bearerToken = environment["PUSH_WEBHOOK_BEARER_TOKEN"]?.takeIf(String::isNotBlank),
                    pollIntervalMillis = environment["PUSH_POLL_INTERVAL_MILLIS"]?.toLongOrNull()
                        ?.coerceIn(250, 60_000) ?: 2_000,
                )
            },
            callTimeout = CallTimeoutConfig(
                ringingTimeoutSeconds = environment["CALL_RINGING_TIMEOUT_SECONDS"]?.toLongOrNull()
                    ?.coerceIn(15, 300) ?: 45,
                connectingTimeoutSeconds = environment["CALL_CONNECTING_TIMEOUT_SECONDS"]?.toLongOrNull()
                    ?.coerceIn(30, 600) ?: 90,
                pollIntervalMillis = environment["CALL_TIMEOUT_POLL_INTERVAL_MILLIS"]?.toLongOrNull()
                    ?.coerceIn(250, 30_000) ?: 1_000,
            ),
        ).also { config ->
            if (environment["APP_ENV"]?.equals("production", ignoreCase = true) == true) {
                config.requireProductionSafe(environment)
            }
        }
    }
}

private fun ServerConfig.requireProductionSafe(environment: Map<String, String>) {
    require((environment["JWT_SECRET"]?.length ?: 0) >= 32) { "Production requires JWT_SECRET with at least 32 characters" }
    require((environment["TURN_SHARED_SECRET"]?.length ?: 0) >= 32) { "Production requires TURN_SHARED_SECRET with at least 32 characters" }
    require(environment["DATABASE_PASSWORD"]?.takeIf(String::isNotBlank) != null && database.password != "bincang_dev") {
        "Production requires a non-default DATABASE_PASSWORD"
    }
    require(webCookieSecure) { "Production requires WEB_COOKIE_SECURE=true" }
    require(allowedOrigins.isNotEmpty() && allowedOrigins.all { it.startsWith("https://") }) {
        "Production ALLOWED_ORIGINS must contain HTTPS origins only"
    }
    require((metricsBearerToken?.length ?: 0) >= 32) { "Production requires METRICS_BEARER_TOKEN with at least 32 characters" }
    require(turn.host !in setOf("localhost", "127.0.0.1", "::1") && turn.tlsPort != null) {
        "Production requires public TURN_HOST and TURN_TLS_PORT"
    }
    require(email != null && email.startTls && email.smtpHost !in setOf("localhost", "127.0.0.1", "::1") && email.webBaseUrl.startsWith("https://")) {
        "Production requires external STARTTLS SMTP and HTTPS WEB_APP_URL"
    }
    require(push?.webhookUrl?.startsWith("https://") == true && (push.bearerToken?.length ?: 0) >= 24) {
        "Production requires HTTPS PUSH_WEBHOOK_URL and a strong PUSH_WEBHOOK_BEARER_TOKEN"
    }
}
