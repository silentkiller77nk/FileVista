package com.filevista.app.engine.code

import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * High-contrast Sora Editor color schemes for FileVista Studio 6.
 */
object CodeStudioSchemes {
    // Custom color IDs placed immediately after EditorColorScheme.END_COLOR_ID (64).
    const val COLOR_NUMBER = 65
    const val COLOR_TYPE = 66
    const val COLOR_PROPERTY_KEY = 67
    const val COLOR_PUNCTUATION = 68
    const val COLOR_LOG_ERROR = 69
    const val COLOR_LOG_WARN = 70
    const val COLOR_LOG_INFO = 71

    fun obsidianOneDark(): EditorColorScheme = ObsidianOneDarkScheme()

    fun fileVistaDaylight(): EditorColorScheme = FileVistaDaylightScheme()

    fun colorIdFor(tokenType: CodeTokenType): Int = when (tokenType) {
        CodeTokenType.NORMAL -> EditorColorScheme.TEXT_NORMAL
        CodeTokenType.KEYWORD -> EditorColorScheme.KEYWORD
        CodeTokenType.TYPE -> COLOR_TYPE
        CodeTokenType.STRING -> EditorColorScheme.LITERAL
        CodeTokenType.NUMBER -> COLOR_NUMBER
        CodeTokenType.COMMENT -> EditorColorScheme.COMMENT
        CodeTokenType.FUNCTION -> EditorColorScheme.FUNCTION_NAME
        CodeTokenType.PROPERTY_KEY -> COLOR_PROPERTY_KEY
        CodeTokenType.OPERATOR -> EditorColorScheme.OPERATOR
        CodeTokenType.PUNCTUATION -> COLOR_PUNCTUATION
        CodeTokenType.ANNOTATION -> EditorColorScheme.ANNOTATION
        CodeTokenType.TAG -> EditorColorScheme.HTML_TAG
        CodeTokenType.ATTRIBUTE -> EditorColorScheme.ATTRIBUTE_NAME
        CodeTokenType.LOG_ERROR -> COLOR_LOG_ERROR
        CodeTokenType.LOG_WARN -> COLOR_LOG_WARN
        CodeTokenType.LOG_INFO -> COLOR_LOG_INFO
    }

    private class ObsidianOneDarkScheme : EditorColorScheme(true) {
        override fun applyDefault() {
            super.applyDefault()
            // Surfaces & gutter
            setColor(WHOLE_BACKGROUND, 0xFF0D1117.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFF0B0E14.toInt())
            setColor(LINE_DIVIDER, 0xFF1F2937.toInt())
            setColor(LINE_NUMBER, 0xFF64748B.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFFE2E8F0.toInt())
            setColor(CURRENT_LINE, 0xFF1B2336.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFF264F78.toInt())
            setColor(SELECTION_INSERT, 0xFF61AFEF.toInt())
            setColor(SELECTION_HANDLE, 0xFF61AFEF.toInt())
            setColor(BLOCK_LINE, 0xFF2D3748.toInt())
            setColor(BLOCK_LINE_CURRENT, 0xFF61AFEF.toInt())
            setColor(HIGHLIGHTED_DELIMITERS_FOREGROUND, 0xFFE5C07B.toInt())
            setColor(HIGHLIGHTED_DELIMITERS_BACKGROUND, 0xFF263147.toInt())
            setColor(SCROLL_BAR_THUMB, 0xFF334155.toInt())
            setColor(SCROLL_BAR_THUMB_PRESSED, 0xFF475569.toInt())
            setColor(SCROLL_BAR_TRACK, 0x00000000)

            // Semantic syntax tokens (Obsidian One Dark)
            setColor(TEXT_NORMAL, 0xFFE2E8F0.toInt())
            setColor(KEYWORD, 0xFFC678DD.toInt())
            setColor(LITERAL, 0xFF98C379.toInt())
            setColor(FUNCTION_NAME, 0xFF61AFEF.toInt())
            setColor(COLOR_NUMBER, 0xFFD19A66.toInt())
            setColor(COLOR_TYPE, 0xFFE5C07B.toInt())
            setColor(COMMENT, 0xFF6B7280.toInt())
            setColor(COLOR_PROPERTY_KEY, 0xFF56B6C2.toInt())
            setColor(ANNOTATION, 0xFFE06C75.toInt())
            setColor(HTML_TAG, 0xFFE06C75.toInt())
            setColor(ATTRIBUTE_NAME, 0xFFD19A66.toInt())
            setColor(OPERATOR, 0xFF94A3B8.toInt())
            setColor(COLOR_PUNCTUATION, 0xFFCBD5E1.toInt())
            setColor(COLOR_LOG_ERROR, 0xFFF87171.toInt())
            setColor(COLOR_LOG_WARN, 0xFFFBBF24.toInt())
            setColor(COLOR_LOG_INFO, 0xFF60A5FA.toInt())
        }
    }

    private class FileVistaDaylightScheme : EditorColorScheme(false) {
        override fun applyDefault() {
            super.applyDefault()
            // Surfaces & gutter
            setColor(WHOLE_BACKGROUND, 0xFFFFFFFF.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFFF8FAFC.toInt())
            setColor(LINE_DIVIDER, 0xFFE2E8F0.toInt())
            setColor(LINE_NUMBER, 0xFF94A3B8.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFF0F172A.toInt())
            setColor(CURRENT_LINE, 0xFFEFF6FF.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFFBFDBFE.toInt())
            setColor(SELECTION_INSERT, 0xFF2563EB.toInt())
            setColor(SELECTION_HANDLE, 0xFF2563EB.toInt())
            setColor(BLOCK_LINE, 0xFFE2E8F0.toInt())
            setColor(BLOCK_LINE_CURRENT, 0xFF2563EB.toInt())
            setColor(HIGHLIGHTED_DELIMITERS_FOREGROUND, 0xFF1D4ED8.toInt())
            setColor(HIGHLIGHTED_DELIMITERS_BACKGROUND, 0xFFDBEAFE.toInt())
            setColor(SCROLL_BAR_THUMB, 0xFFCBD5E1.toInt())
            setColor(SCROLL_BAR_THUMB_PRESSED, 0xFF94A3B8.toInt())
            setColor(SCROLL_BAR_TRACK, 0x00000000)

            // Semantic syntax tokens (GitHub Light high-contrast)
            setColor(TEXT_NORMAL, 0xFF1F2328.toInt())
            setColor(KEYWORD, 0xFFCF222E.toInt())
            setColor(LITERAL, 0xFF0A3069.toInt())
            setColor(FUNCTION_NAME, 0xFF8250DF.toInt())
            setColor(COLOR_NUMBER, 0xFF0550AE.toInt())
            setColor(COLOR_TYPE, 0xFF953800.toInt())
            setColor(COMMENT, 0xFF6E7781.toInt())
            setColor(COLOR_PROPERTY_KEY, 0xFF0550AE.toInt())
            setColor(ANNOTATION, 0xFF953800.toInt())
            setColor(HTML_TAG, 0xFF116329.toInt())
            setColor(ATTRIBUTE_NAME, 0xFF0550AE.toInt())
            setColor(OPERATOR, 0xFF24292F.toInt())
            setColor(COLOR_PUNCTUATION, 0xFF57606A.toInt())
            setColor(COLOR_LOG_ERROR, 0xFFDC2626.toInt())
            setColor(COLOR_LOG_WARN, 0xFFB45309.toInt())
            setColor(COLOR_LOG_INFO, 0xFF2563EB.toInt())
        }
    }
}
