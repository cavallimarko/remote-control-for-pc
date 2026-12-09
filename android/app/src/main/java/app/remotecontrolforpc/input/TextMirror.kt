package app.remotecontrolforpc.input

/** What to do on the PC so its text matches the phone's field: delete [backspaces] characters, then type [insert]. */
data class TextEdit(val backspaces: Int, val insert: String)

/**
 * Phone keyboards (Gboard, SwiftKey) change a text field rather than sending key presses: they commit words,
 * replace them on autocorrect and delete. Diffing the field against the previous value turns that into Backspace + text.
 */
object TextMirror {
    fun diff(prev: String, next: String): TextEdit {
        var p = 0
        val limit = minOf(prev.length, next.length)
        while (p < limit && prev[p] == next[p]) p++
        // Never split a surrogate pair (emoji): back up to the start of the pair.
        if (p > 0 && p < prev.length && prev[p - 1].isHighSurrogate() && prev[p].isLowSurrogate()) p--
        else if (p > 0 && p < next.length && next[p - 1].isHighSurrogate() && next[p].isLowSurrogate()) p--
        return TextEdit(prev.codePointCount(p, prev.length), next.substring(p))
    }
}
