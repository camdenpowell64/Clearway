package com.clearway.tv

internal object CalNotes {
    private val ws = Regex("[\\s\\u00a0\\u200b\\u200c\\u200d\\u2060\\ufeff]+")
    private val linkWrap = Regex("<\\s*(?:https?|mailto|tel):[^>]*>", RegexOption.IGNORE_CASE)
    private val brTag = Regex("<\\s*(?:br\\s*/?|/p|/div|/li|/tr|/h\\d)\\s*>", RegexOption.IGNORE_CASE)
    private val tag = Regex("</?[a-zA-Z!][^>]*>")
    private val url = Regex("(?:https?://|www\\.)\\S+|\\b[\\w.-]+\\.(?:zoom\\.us|webex\\.com|teams\\.microsoft\\.com|meet\\.google\\.com)\\S*", RegexOption.IGNORE_CASE)
    private val mail = Regex("(?:mailto:)?[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+", RegexOption.IGNORE_CASE)
    private val punctOnly = Regex("^[\\p{Punct}\\s\\u2010-\\u2015\\u2022\\u00b7|]*$")
    private val dialInline = Regex("\\+?\\d[\\d\\s().-]{5,}(?:,{1,2}[\\d\\s]*#?|#)?|\\(\\d{3}\\)\\s*\\d{3}[-\\s]\\d{4}")
    private val countryTail = Regex("^(?:\\(?toll(?:-free)?\\)?\\s*)?(?:united states|usa|us|canada|united kingdom|uk|mexico)\\b.{0,30}$", RegexOption.IGNORE_CASE)
    private val dial = Regex("^[\\s+()\\d.,#*;:x-]*$")
    private val cut = Regex("do not delete or change any of the following text|^-+\\s*$|^_{3,}", RegexOption.IGNORE_CASE)

    private val boiler = Regex(
        "^(?:" + listOf(
            "microsoft teams", "join the meeting now", "join the meeting", "join:", "tenant key", "video id", "video conference", "view event", "join event", "participant passcode", "topic:", "is inviting you to", "pairing code", "join on a video", "join microsoft teams", "join teams", "join on your computer", "join with a video conferencing device",
            "join conference", "join zoom", "join webex", "join with google meet", "join by phone", "join from", "click here to join",
            "click here for", "meeting id", "meeting number", "meeting password", "webinar id", "access code", "passcode", "password:", "pin:", "host key",
            "dial in by phone", "dial-in", "dial in", "dial by your location", "one tap mobile", "phone conference id", "conference id",
            "find a local number", "find your local number", "video conference id", "alternate vtc", "vtc conference", "for organizers", "meeting options", "reset dial-in pin",
            "learn more", "privacy and security", "need help", "or call in", "call in", "toll free", "toll-free", "us toll", "international numbers",
            "view all numbers", "more phone numbers", "this is an online meeting", "this meeting is being recorded", "you can also dial",
            "if you need help", "need to dial in", "invitation from google calendar", "you are receiving this", "to stop receiving", "forwarding this invitation",
            "reply for", "view all guest info", "learn more about meet", "meet.google", "google meet", "zoom meeting", "zoom id", "webex meeting",
            "cisco webex", "join our cloud hosted", "skype", "lync", "sip:", "h.323", "h323", "tel:", "mailto:",
            "to join the meeting", "to join this meeting", "download teams", "download and install", "get the app", "join now", "ctrl+click",
            "dial-in number", "local number", "toll", "additional dial", "global dial", "teams meeting", "microsoft teams meeting", "[teams]", "teams:",
        ).joinToString("|") { Regex.escape(it) } + ")",
        RegexOption.IGNORE_CASE,
    )

    private val extBanner = Regex("(?:\\[?external\\]?:?\\s*)?(?:this (?:e-?mail|message) (?:originated|came|is from) (?:from )?outside[^.!]*[.!]?|(?:use caution|be careful|exercise caution|do not click)[^.!]*(?:links|attachments)[^.!]*[.!]?|report (?:questionable|suspicious|phishing|spam)[^.!]*(?:[.!]|$))", RegexOption.IGNORE_CASE)
    private val recNotice = Regex("(?:this (?:meeting|call|session|event|webinar) (?:may be|is being|will be|is) (?:being )?recorded|by (?:joining|attending|participating)[^.!]*(?:record|consent)[^.!]*|[^.!]*consent(?:ing)? to (?:the )?record[^.!]*)[.!]?", RegexOption.IGNORE_CASE)
    private val origMarker = Regex("-{2,}\\s*original (?:appointment|message|meeting)\\s*-{2,}", RegexOption.IGNORE_CASE)
    private val hdrBlock = Regex("\\bfrom:.*?\\bsubject:.*$", RegexOption.IGNORE_CASE)
    private val hdrLine = Regex("^(?:from|sent|to|cc|bcc|subject|date|importance|when|where):", RegexOption.IGNORE_CASE)

    private fun unescape(s: String): String {
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n', 'N' -> b.append('\n')
                    ',', ';', '\\' -> b.append(n)
                    else -> b.append(c).append(n)
                }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }

    private fun decode(s: String) = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace(Regex("&#\\d+;|&[a-zA-Z]+;"), " ")

    fun clean(raw: String, maxChars: Int): String? {
        var t = unescape(raw).replace("\r", "")
        t = t.replace(brTag, "\n").replace(linkWrap, " ").replace(tag, " ")
        t = decode(t)
        val out = ArrayList<String>()
        for (rawLine in t.split('\n')) {
            val whole = rawLine.replace(ws, " ").trim()
            if (cut.containsMatchIn(whole)) {
                if (whole.contains("do not delete", true)) break   // Outlook block: everything after is machine text
                continue
            }
            var l = whole.replace(url, " ").replace(mail, " ").replace(ws, " ").trim()
            l = l.trim { it == '<' || it == '>' || it == '|' || it == '-' || it == '_' || it.isWhitespace() }
            l = l.replace(origMarker, " ").replace(hdrBlock, " ").replace(extBanner, " ").replace(recNotice, " ").replace(ws, " ").trim()
            if (hdrLine.containsMatchIn(l)) continue
            if (dialInline.containsMatchIn(l) && (l.contains('#') || l.contains(",,") || l.startsWith("+") || l.startsWith("join", true) || l.length < 40)) {
                l = l.replace(dialInline, " ").replace(ws, " ").trim { !it.isLetterOrDigit() }
                if (l.equals("join", true) || l.equals("tel", true) || l.equals("phone", true) || countryTail.matches(l)) continue
            }
            if (l.isEmpty() || punctOnly.matches(l) || dial.matches(l)) continue
            if (boiler.containsMatchIn(l) || l.contains("inviting you to a scheduled", true) || l.contains("join by sip", true)) continue
            if (l.length < 2 || l.endsWith(":")) continue
            out.add(l)
        }
        if (out.isEmpty()) return null
        if (out.joinToString(" ").count { it.isLetterOrDigit() } < CAL_NOTES_MIN_LETTERS) return null
        val sb = StringBuilder()
        for (l in out) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(l)
            if (sb.length >= maxChars) break
        }
        val s = sb.toString()
        if (s.length <= maxChars) return s
        val cutAt = s.lastIndexOf(' ', maxChars - 1).takeIf { it > maxChars / 2 } ?: (maxChars - 1)
        return s.substring(0, cutAt).trimEnd(' ', ',', ';', ':', '-', '.') + "…"
    }
}

internal fun friendlyLocation(raw: String): String? {
    val u = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    val m = u.find(raw) ?: return raw.takeIf { it.isNotBlank() }
    val text = raw.replace(u, " ").replace(Regex("\\s+"), " ").trim { !it.isLetterOrDigit() }
    if (text.any { it.isLetter() }) return text
    val host = m.value.replace(Regex("^(?i)https?://"), "").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")
    return when {
        host.endsWith("zoom.us") || host.endsWith("zoom.com") -> "Zoom meeting"
        host.endsWith("teams.microsoft.com") || host.endsWith("teams.live.com") -> "Microsoft Teams Meeting"
        host == "meet.google.com" -> "Google Meet"
        host.endsWith("webex.com") -> "Webex"
        else -> host.ifEmpty { null }
    }
}
