package com.tiooooo.bincang.database

import com.tiooooo.bincang.config.DatabaseConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DatabaseFactoryTest {
    @Test
    fun baselineMigrationCreatesDurableMvpTablesAndIsIdempotent() {
        val config = DatabaseConfig(
            url = "jdbc:h2:mem:migration-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            user = "sa",
            password = "",
            maximumPoolSize = 2,
        )

        DatabaseFactory(config).use { first ->
            assertTrue(first.isReady())
            val tables = first.query { connection ->
                connection.metaData.getTables(null, null, "%", arrayOf("TABLE")).use { result ->
                    buildSet {
                        while (result.next()) add(result.getString("TABLE_NAME").lowercase())
                    }
                }
            }
            assertTrue("users" in tables)
            assertTrue("messages" in tables)
            assertTrue("calls" in tables)
            assertTrue("refresh_tokens" in tables)
            assertTrue("notification_outbox" in tables)
            assertTrue("account_tokens" in tables)
            assertTrue("email_outbox" in tables)
        }

        DatabaseFactory(config).use { second ->
            val migrationCount = second.query { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT COUNT(*) FROM schema_migrations").use { result ->
                        result.next()
                        result.getInt(1)
                    }
                }
            }
            assertEquals(4, migrationCount)
        }
    }
}
