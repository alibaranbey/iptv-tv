package com.kendi.iptvtv.data

import java.io.BufferedReader

/** Basit ve hızlı M3U/M3U8 oynatma listesi ayrıştırıcı. */
object M3uParser {
    data class Entry(
        val name: String,
        val logo: String?,
        val group: String,
        val tvgId: String?,
        val url: String,
    )

    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(reader: BufferedReader): List<Entry> {
        val out = ArrayList<Entry>()
        var pendingName: String? = null
        var attrs: Map<String, String> = emptyMap()
        var extGroup: String? = null

        reader.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    attrs = attrRegex.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingName = extractName(line)
                    extGroup = null
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    extGroup = line.substringAfter(':').trim()
                }
                line.startsWith("#") -> Unit
                else -> {
                    val name = pendingName?.takeIf { it.isNotBlank() }
                        ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                        ?: line.substringAfterLast('/')
                    out += Entry(
                        name = name,
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: extGroup ?: "Diğer",
                        tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                        url = line,
                    )
                    pendingName = null
                    attrs = emptyMap()
                    extGroup = null
                }
            }
        }
        return out
    }

    /** #EXTINF satırında tırnak dışındaki ilk virgülden sonrası kanal adıdır. */
    private fun extractName(line: String): String {
        var inQuote = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ',' && !inQuote) return line.substring(i + 1).trim()
        }
        return ""
    }
}
