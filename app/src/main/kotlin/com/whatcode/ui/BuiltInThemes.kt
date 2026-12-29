package com.whatcode.ui

import com.whatcode.editor.SyntaxRole

/** The full themes that come with the app: screen colours and code colours, listed next to the accents. */
object BuiltInThemes {

    val CRIMSON_OBSIDIAN: AccentChoice = PluginAccent.of(
        "crimson_obsidian", "Crimson Obsidian", 0xFFD92D4B.toInt(), 0xFFFF5A79.toInt(),
        lightColors = mapOf(
            ThemeColor.BACKGROUND to 0xFFF5F5F7.toInt(),
            ThemeColor.EDITOR to 0xFFFFFFFF.toInt(),
            ThemeColor.RAIL to 0xFFEBEBEF.toInt(),
            ThemeColor.SURFACE to 0xFFF0F0F4.toInt(),
            ThemeColor.CODE to 0xFFEAEAEF.toInt(),
            ThemeColor.RAISED to 0xFFFFFFFF.toInt(),
            ThemeColor.KEY to 0xFFE4E4EA.toInt(),
            ThemeColor.KEY_PRESSED to 0xFFD4D4DE.toInt(),
            ThemeColor.OUTLINE to 0xFFD2D2DC.toInt(),
            ThemeColor.TEXT to 0xFF18181B.toInt(),
            ThemeColor.MUTED to 0xFF6E6E7A.toInt(),
            ThemeColor.STATUS to 0xFFB81D3A.toInt(),
        ),
        darkColors = mapOf(
            ThemeColor.BACKGROUND to 0xFF000000.toInt(),
            ThemeColor.EDITOR to 0xFF000000.toInt(),
            ThemeColor.RAIL to 0xFF08080A.toInt(),
            ThemeColor.SURFACE to 0xFF0E0E12.toInt(),
            ThemeColor.CODE to 0xFF131318.toInt(),
            ThemeColor.RAISED to 0xFF181820.toInt(),
            ThemeColor.KEY to 0xFF1D1D26.toInt(),
            ThemeColor.KEY_PRESSED to 0xFF282834.toInt(),
            ThemeColor.OUTLINE to 0xFF262632.toInt(),
            ThemeColor.TEXT to 0xFFF4F4F6.toInt(),
            ThemeColor.MUTED to 0xFF71717A.toInt(),
            ThemeColor.STATUS to 0xFF9E1932.toInt(),
        ),
    )

    val all: List<AccentChoice> = listOf(CRIMSON_OBSIDIAN)

    private val syntax: Map<String, ThemeSyntax> = mapOf(
        CRIMSON_OBSIDIAN.key to ThemeSyntax(
        light = mapOf(
            SyntaxRole.KEYWORD to 0xFFD92D4B.toInt(),
            SyntaxRole.CONTROL to 0xFF9333EA.toInt(),
            SyntaxRole.TYPE to 0xFF0284C7.toInt(),
            SyntaxRole.FUNCTION to 0xFF2563EB.toInt(),
            SyntaxRole.CONSTANT to 0xFFD97706.toInt(),
            SyntaxRole.PROPERTY to 0xFF374151.toInt(),
            SyntaxRole.STRING to 0xFF059669.toInt(),
            SyntaxRole.NUMBER to 0xFFEA580C.toInt(),
            SyntaxRole.COMMENT to 0xFF8E8E9A.toInt(),
            SyntaxRole.REGEX to 0xFFDB2777.toInt(),
            SyntaxRole.SELECTOR to 0xFFB91C1C.toInt(),
        ),
        dark = mapOf(
            SyntaxRole.KEYWORD to 0xFFFF5A79.toInt(),
            SyntaxRole.CONTROL to 0xFFC084FC.toInt(),
            SyntaxRole.TYPE to 0xFF60A5FA.toInt(),
            SyntaxRole.FUNCTION to 0xFF93C5FD.toInt(),
            SyntaxRole.CONSTANT to 0xFFFBBF24.toInt(),
            SyntaxRole.PROPERTY to 0xFFD4D4D8.toInt(),
            SyntaxRole.STRING to 0xFFFDBA74.toInt(),
            SyntaxRole.NUMBER to 0xFFF87171.toInt(),
            SyntaxRole.COMMENT to 0xFF63636E.toInt(),
            SyntaxRole.REGEX to 0xFFF472B6.toInt(),
            SyntaxRole.SELECTOR to 0xFFFB7185.toInt(),
        ),
        ),
    )

    fun syntaxOf(key: String): ThemeSyntax? = syntax[key]
}
