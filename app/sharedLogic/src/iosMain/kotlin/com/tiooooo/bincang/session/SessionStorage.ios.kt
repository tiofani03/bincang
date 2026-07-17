@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.tiooooo.bincang.session

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

actual fun platformSecureStorage(kind: String): SessionStorage = IosKeychainSessionStorage(kind)

actual fun clientPlatformCode(): String = "IOS"

private class IosKeychainSessionStorage(private val accountName: String) : SessionStorage {
    override fun read(): String? = withQuery { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            result.value = null
            when (val status = SecItemCopyMatching(query, result.ptr)) {
                errSecItemNotFound -> null
                errSecSuccess -> {
                    val retainedResult = result.value ?: return@memScoped null
                    try {
                        val data: CFDataRef = retainedResult.reinterpret()
                        val length = CFDataGetLength(data).toInt()
                        CFDataGetBytePtr(data)?.readBytes(length)?.decodeToString()
                    } finally {
                        CFRelease(retainedResult)
                    }
                }
                else -> error("Keychain read failed with status $status")
            }
        }
    }

    override fun write(value: String) = withQuery { query ->
        val bytes = value.encodeToByteArray()
        val data = bytes.usePinned { pinned ->
            CFDataCreate(null, pinned.addressOf(0).reinterpret(), bytes.size.toLong())
        } ?: error("Could not encode the session")
        try {
            SecItemDelete(query)
            CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            CFDictionarySetValue(query, kSecValueData, data)
            val status = SecItemAdd(query, null)
            check(status == errSecSuccess) { "Keychain write failed with status $status" }
        } finally {
            CFRelease(data)
        }
    }

    override fun clear() = withQuery { query ->
        val status = SecItemDelete(query)
        check(status == errSecSuccess || status == errSecItemNotFound) {
            "Keychain delete failed with status $status"
        }
    }

    private inline fun <T> withQuery(block: (CFMutableDictionaryRef) -> T): T {
        val query = checkNotNull(CFDictionaryCreateMutable(null, 0, null, null))
        val service = checkNotNull(CFStringCreateWithCString(null, SERVICE, kCFStringEncodingUTF8))
        val account = checkNotNull(CFStringCreateWithCString(null, accountName, kCFStringEncodingUTF8))
        return try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            block(query)
        } finally {
            CFRelease(account)
            CFRelease(service)
            CFRelease(query)
        }
    }

    private companion object {
        const val SERVICE = "com.tiooooo.bincang"
    }
}
