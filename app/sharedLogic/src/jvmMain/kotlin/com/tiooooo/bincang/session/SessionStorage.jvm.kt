package com.tiooooo.bincang.session

import java.util.Locale

actual fun platformSecureStorage(kind: String): SessionStorage =
    selectJvmSessionStorage(System.getProperty("os.name"), kind = kind)

actual fun clientPlatformCode(): String = "DESKTOP"

private class MacOsKeychainSessionStorage(private val account: String) : SessionStorage {
    override fun read(): String? {
        val process = ProcessBuilder(
            "/usr/bin/security",
            "find-generic-password",
            "-a", account,
            "-s", SERVICE,
            "-w",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trimEnd()
        return if (process.waitFor() == 0) output else null
    }

    override fun write(value: String) {
        val process = ProcessBuilder(
            "/usr/bin/security",
            "add-generic-password",
            "-a", account,
            "-s", SERVICE,
            "-U",
            "-w",
        ).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { writer -> writer.appendLine(value) }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { "macOS Keychain write failed: ${output.trim()}" }
    }

    override fun clear() {
        val process = ProcessBuilder(
            "/usr/bin/security",
            "delete-generic-password",
            "-a", account,
            "-s", SERVICE,
        ).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
    }

    private companion object {
        const val SERVICE = "com.tiooooo.bincang"
    }
}

internal fun selectJvmSessionStorage(
    osName: String,
    linuxSecretToolAvailable: Boolean = commandAvailable("secret-tool"),
    kind: String = "session",
): SessionStorage = when {
    osName.lowercase(Locale.ROOT).contains("mac") -> MacOsKeychainSessionStorage(kind)
    osName.lowercase(Locale.ROOT).contains("win") -> WindowsDpapiSessionStorage(kind)
    osName.lowercase(Locale.ROOT).contains("linux") && linuxSecretToolAvailable -> LinuxSecretServiceSessionStorage(kind)
    else -> InMemorySessionStorage()
}

private class WindowsDpapiSessionStorage(kind: String) : SessionStorage {
    private val path = "Join-Path (Join-Path \$env:APPDATA 'Bincang') '${safeKind(kind)}.bin'"

    override fun read(): String? = runPowerShell("\$p=$path; if (Test-Path \$p) { \$b=[IO.File]::ReadAllBytes(\$p); \$d=[Security.Cryptography.ProtectedData]::Unprotect(\$b,\$null,[Security.Cryptography.DataProtectionScope]::CurrentUser); [Console]::Out.Write([Text.Encoding]::UTF8.GetString(\$d)) }").takeIf(String::isNotEmpty)

    override fun write(value: String) {
        runPowerShell("\$ErrorActionPreference='Stop'; \$p=$path; \$v=[Console]::In.ReadToEnd(); \$b=[Text.Encoding]::UTF8.GetBytes(\$v); \$e=[Security.Cryptography.ProtectedData]::Protect(\$b,\$null,[Security.Cryptography.DataProtectionScope]::CurrentUser); [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName(\$p)) | Out-Null; [IO.File]::WriteAllBytes(\$p,\$e)", value)
    }

    override fun clear() {
        runPowerShell("\$p=$path; if (Test-Path \$p) { Remove-Item -Force \$p }")
    }

    private fun runPowerShell(script: String, input: String? = null): String {
        val process = ProcessBuilder(
            "powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", script,
        ).redirectErrorStream(true).start()
        if (input != null) process.outputStream.bufferedWriter().use { it.write(input) } else process.outputStream.close()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { "Windows credential storage operation failed" }
        return output
    }

}

private class LinuxSecretServiceSessionStorage(private val kind: String) : SessionStorage {
    override fun read(): String? {
        val process = ProcessBuilder("secret-tool", "lookup", "app", APP, "kind", kind)
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trimEnd()
        return if (process.waitFor() == 0) output.takeIf(String::isNotEmpty) else null
    }


    override fun write(value: String) {
        val process = ProcessBuilder(
            "secret-tool", "store", "--label=Bincang $kind", "app", APP, "kind", kind,
        ).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write(value) }
        process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { "Linux Secret Service write failed" }
    }

    override fun clear() {
        val process = ProcessBuilder("secret-tool", "clear", "app", APP, "kind", kind)
            .redirectErrorStream(true).start()
        process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
    }

    private companion object {
        const val APP = "com.tiooooo.bincang"
    }
}

private fun safeKind(kind: String): String = kind.also {
    require(it.isNotBlank() && it.all { character -> character.isLetterOrDigit() || character == '_' }) {
        "Invalid secure storage kind"
    }
}

private fun commandAvailable(command: String): Boolean = runCatching {
    val process = ProcessBuilder("sh", "-c", "command -v $command").redirectErrorStream(true).start()
    process.inputStream.bufferedReader().use { it.readText() }
    process.waitFor() == 0
}.getOrDefault(false)
