package com.wispflow.app.overlay

/**
 * Pure helper that distinguishes real user-typed text from empty-field placeholder/hint text
 * exposed as `node.text` by custom EditText implementations (Telegram, WhatsApp, Discord, etc.).
 */
object PlaceholderDetector {

    private val exactPlaceholdersLower = setOf(
        "message",
        "message...",
        "message…",
        "write a message",
        "write a message...",
        "write a message…",
        "type a message",
        "type a message...",
        "type a message…",
        "send a message",
        "add a comment",
        "add a comment...",
        "add a comment…",
        "leave a comment",
        "leave a comment...",
        "add a caption",
        "add a caption...",
        "add a caption…",
        "caption",
        "broadcast",
        "broadcast...",
        "broadcast…",
        "silent broadcast",
        "channel message",
        "comment",
        "comment...",
        "reply",
        "reply...",
        "search",
        "search...",
        "note",
        "nachricht",
        "nachricht...",
        "nachricht…",
        "nachricht schreiben",
        "nachricht schreiben...",
        "nachricht schreiben…",
        "nachricht eingeben",
        "nachricht eingeben...",
        "nachricht eingeben…",
        "text eingeben",
        "text eingeben...",
        "text eingeben…",
        "kommentar",
        "kommentar...",
        "kommentar hinzufügen",
        "kommentar hinzufügen...",
        "kommentar hinzufügen…",
        "kommentar schreiben",
        "kommentar schreiben...",
        "beschriftung",
        "beschriftung hinzufügen",
        "antworten",
        "antworten...",
        "antworten…",
        "suchen",
        "suchen...",
        "suchen…",
        "notiz",
        "kanalnachricht",
        "übertragung",
        "stille übertragung",
        "сообщение",
        "сообщение...",
        "сообщение…",
        "написать сообщение",
        "написать сообщение...",
        "написать сообщение…",
        "написать в канал",
        "введите сообщение",
        "введите сообщение...",
        "введите текст",
        "комментарий",
        "комментарий...",
        "добавить комментарий",
        "оставить комментарий",
        "оставить комментарий...",
        "добавить подпись",
        "подпись",
        "ответить",
        "ответить...",
        "поиск",
        "поиск...",
        "заметка",
        "трансляция"
    )

    // Strict-case UI labels that custom EditTexts (e.g. Telegram EditTextCaption) may expose
    // in `node.text` even while reporting a non-zero cursor/selection index.
    private val exactCasePlaceholders = setOf(
        "Message",
        "Message...",
        "Message…",
        "Write a message",
        "Write a message...",
        "Write a message…",
        "Type a message",
        "Type a message...",
        "Type a message…",
        "Send a message",
        "Add a comment",
        "Add a comment...",
        "Add a comment…",
        "Leave a comment",
        "Leave a comment...",
        "Add a caption",
        "Add a caption...",
        "Add a caption…",
        "Broadcast",
        "Broadcast...",
        "Broadcast…",
        "Silent broadcast",
        "Channel message",
        "Comment",
        "Comment...",
        "Reply",
        "Reply...",
        "Nachricht",
        "Nachricht...",
        "Nachricht…",
        "Nachricht schreiben",
        "Nachricht schreiben...",
        "Nachricht schreiben…",
        "Nachricht eingeben",
        "Nachricht eingeben...",
        "Nachricht eingeben…",
        "Text eingeben",
        "Text eingeben...",
        "Text eingeben…",
        "Kommentar",
        "Kommentar...",
        "Kommentar hinzufügen",
        "Kommentar hinzufügen...",
        "Kommentar hinzufügen…",
        "Kommentar schreiben",
        "Kommentar schreiben...",
        "Beschriftung hinzufügen",
        "Antworten",
        "Antworten...",
        "Antworten…",
        "Kanalnachricht",
        "Übertragung",
        "Stille Übertragung",
        "Сообщение",
        "Сообщение...",
        "Сообщение…",
        "Написать сообщение",
        "Написать сообщение...",
        "Написать сообщение…",
        "Написать в канал",
        "Введите сообщение",
        "Введите сообщение...",
        "Введите текст",
        "Комментарий",
        "Комментарий...",
        "Добавить комментарий",
        "Оставить комментарий",
        "Оставить комментарий...",
        "Добавить подпись",
        "Ответить",
        "Трансляция"
    )

    private val prefixPlaceholdersLower = listOf(
        "message #",
        "message @",
        "message in ",
        "write a message to ",
        "reply to ",
        "nachricht an ",
        "nachricht #",
        "nachricht @",
        "nachricht in ",
        "antworten auf ",
        "antwort an ",
        "написать в ",
        "сообщение для ",
        "ответить "
    )

    private val exactCasePrefixPlaceholders = listOf(
        "Message #",
        "Message @",
        "Message in ",
        "Write a message to ",
        "Reply to ",
        "Nachricht an ",
        "Nachricht #",
        "Nachricht @",
        "Nachricht in ",
        "Antworten auf ",
        "Antwort an ",
        "Написать в ",
        "Сообщение для ",
        "Ответить "
    )

    fun extractRealText(
        rawText: String?,
        hintText: String?,
        contentDescription: String?,
        isShowingHintText: Boolean,
        selectionStart: Int,
        selectionEnd: Int
    ): String {
        if (rawText.isNullOrEmpty()) return ""
        if (isShowingHintText) return ""

        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return ""

        val hint = hintText?.trim().orEmpty()
        if (hint.isNotEmpty() && trimmed.equals(hint, ignoreCase = true)) {
            return ""
        }

        val desc = contentDescription?.trim().orEmpty()
        if (desc.isNotEmpty() && trimmed.length <= 40 && trimmed.equals(desc, ignoreCase = true)) {
            return ""
        }

        if (trimmed in exactCasePlaceholders) {
            return ""
        }
        if (exactCasePrefixPlaceholders.any { trimmed.startsWith(it) } && trimmed.length <= 48) {
            return ""
        }

        val cursorNotMoved = selectionStart <= 0 && selectionEnd <= 0
        if (cursorNotMoved) {
            val lower = trimmed.lowercase()
            if (lower in exactPlaceholdersLower) {
                return ""
            }
            if (prefixPlaceholdersLower.any { lower.startsWith(it) } && trimmed.length <= 48) {
                return ""
            }
        }

        return rawText
    }
}
