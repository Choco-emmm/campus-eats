package com.campuseats.parser

/**
 * 私人备注外发防护网（ADR-0012）：商家私人备注（[NoteKind.MERCHANT_PRIVATE]）无论脱敏开关
 * 开或关，都不得出现在外发载荷与审计记录里。
 *
 * 各上下文装配层本就不应带入私人备注；本防护网在唯一外发出口再兜底一次：
 * 把已知私人备注原文从待外发文本与审计摘要中剔除。
 */
object PrivateNoteGuard {

    /** 从 [text] 中剔除全部已知私人备注原文；其余业务文本原样保留。 */
    fun strip(text: String, privateNotes: List<String>): String {
        if (text.isBlank()) return text
        val snippets = privateNotes.map { it.trim() }.filter { it.isNotEmpty() }
        if (snippets.isEmpty()) return text

        var current = text
        for (snippet in snippets) {
            current = current.replace(snippet, "")
        }
        return current
    }
}
