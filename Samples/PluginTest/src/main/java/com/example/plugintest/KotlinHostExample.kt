package com.example.plugintest

import com.example.pluginmain.HostGreeting
import com.example.pluginmain.format

object KotlinHostExample {
    @JvmStatic
    fun greeting(): String = HostGreeting(listOf("Kotlin plugin").first()).format()
}