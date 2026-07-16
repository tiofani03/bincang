package com.tiooooo.bincang

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform