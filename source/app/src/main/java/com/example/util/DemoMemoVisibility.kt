package com.example.util

private val INTERNAL_DEMO_MEMOS = setOf(
    "[당연 시연용 기록]",
    "[복약률 시연용 기록 2]",
    "[대회 시연용 통합 기록]"
)

fun String?.visibleUserMemo(): String? = this
    ?.trim()
    ?.takeIf { it.isNotEmpty() && it !in INTERNAL_DEMO_MEMOS }
