package com.example.pluginmain

class HostGreeting(val name: String)

fun HostGreeting.format(prefix: String = "Hello"): String = listOf(prefix, name).joinToString(" ")