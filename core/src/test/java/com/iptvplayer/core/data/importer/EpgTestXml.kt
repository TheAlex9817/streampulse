package com.iptvplayer.core.data.importer

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal fun xmltvTime(ms: Long): String =
    DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").format(Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC))

internal fun xmltvProgramme(
    channelId: String,
    title: String,
    startUtc: Long,
    endUtc: Long,
): String =
    """<programme start="${xmltvTime(startUtc)}" stop="${xmltvTime(endUtc)}" channel="$channelId">""" +
        "<title>$title</title></programme>"

internal fun xmltvGuide(vararg programmes: String): String =
    "<tv>" + programmes.joinToString("") + "</tv>"
