package com.tiooooo.bincang.database

import com.tiooooo.bincang.config.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import javax.sql.DataSource

class DatabaseFactory(config: DatabaseConfig) : AutoCloseable {
    private val dataSource: HikariDataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.url
            username = config.user
            password = config.password
            maximumPoolSize = config.maximumPoolSize
            minimumIdle = 1
            connectionTimeout = 5_000
            validationTimeout = 2_000
            poolName = "bincang-database"
            isAutoCommit = true
        },
    )

    init {
        MigrationRunner(dataSource).migrate()
    }

    fun <T> query(block: (Connection) -> T): T = dataSource.connection.use(block)

    fun isReady(): Boolean = runCatching {
        query { connection ->
            connection.prepareStatement("SELECT 1").use { statement ->
                statement.executeQuery().use { result -> result.next() && result.getInt(1) == 1 }
            }
        }
    }.getOrDefault(false)

    override fun close() {
        dataSource.close()
    }
}

internal class MigrationRunner(private val dataSource: DataSource) {
    private val migrations = listOf(
        Migration(1, "baseline", "/db/migration/V1__baseline.sql"),
        Migration(2, "direct conversation key", "/db/migration/V2__direct_conversation_key.sql"),
        Migration(3, "notification outbox", "/db/migration/V3__notification_outbox.sql"),
        Migration(4, "account recovery", "/db/migration/V4__account_recovery.sql"),
    )

    fun migrate() {
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                acquirePostgresMigrationLock(connection)
                createHistoryTable(connection)
                val applied = appliedVersions(connection)
                migrations.filterNot { it.version in applied }.forEach { migration ->
                    loadStatements(migration.resource).forEach { statement ->
                        connection.createStatement().use { it.execute(statement) }
                    }
                    connection.prepareStatement(
                        "INSERT INTO schema_migrations(version, description) VALUES (?, ?)",
                    ).use { statement ->
                        statement.setInt(1, migration.version)
                        statement.setString(2, migration.description)
                        statement.executeUpdate()
                    }
                }
                connection.commit()
            } catch (error: Throwable) {
                connection.rollback()
                throw error
            } finally {
                connection.autoCommit = true
            }
        }
    }

    private fun acquirePostgresMigrationLock(connection: Connection) {
        if (!connection.metaData.databaseProductName.equals("PostgreSQL", ignoreCase = true)) return
        connection.createStatement().use { statement ->
            statement.execute("SELECT pg_advisory_xact_lock(4242421607)")
        }
    }

    private fun createHistoryTable(connection: Connection) {
        connection.createStatement().use {
            it.execute(
                """
                CREATE TABLE IF NOT EXISTS schema_migrations (
                    version INTEGER PRIMARY KEY,
                    description VARCHAR(255) NOT NULL,
                    applied_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """.trimIndent(),
            )
        }
    }

    private fun appliedVersions(connection: Connection): Set<Int> =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT version FROM schema_migrations").use { result ->
                buildSet {
                    while (result.next()) add(result.getInt("version"))
                }
            }
        }

    private fun loadStatements(resource: String): List<String> {
        val sql = checkNotNull(javaClass.getResource(resource)) { "Missing migration resource: $resource" }.readText()
        return sql.lineSequence()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")
            .split(';')
            .map(String::trim)
            .filter(String::isNotEmpty)
    }
}

private data class Migration(
    val version: Int,
    val description: String,
    val resource: String,
)
