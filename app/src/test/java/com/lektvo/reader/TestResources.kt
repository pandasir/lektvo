package com.lektvo.reader

import java.io.FileNotFoundException

object TestResources {
    fun bytes(name: String): ByteArray =
        TestResources::class.java.getResourceAsStream("/samples/$name")?.use { it.readBytes() }
            ?: throw FileNotFoundException("samples/$name")
}
