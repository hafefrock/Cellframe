package com.example.engine

import android.graphics.Path

/**
 * Lightweight pure-Kotlin SVG path parser supporting M/m, L/l, H/h, V/v, C/c, Q/q, Z/z commands.
 * Converts directly into native Skia [android.graphics.Path] without WebView overhead.
 */
object SvgPathParser {

    fun parse(pathData: String): Path {
        val path = Path()
        if (pathData.isBlank()) return path

        val tokens = tokenize(pathData)
        var i = 0
        var cmd = ' '
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f

        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.length == 1 && tok[0].isLetter()) {
                cmd = tok[0]
                i++
                if (cmd == 'Z' || cmd == 'z') {
                    path.close()
                    curX = startX
                    curY = startY
                    continue
                }
            }

            when (cmd) {
                'M' -> if (i + 1 < tokens.size) {
                    val x = tokens[i++].toFloatOrNull() ?: continue
                    val y = tokens[i++].toFloatOrNull() ?: continue
                    path.moveTo(x, y)
                    curX = x; curY = y; startX = x; startY = y
                    cmd = 'L'
                } else break
                'm' -> if (i + 1 < tokens.size) {
                    val dx = tokens[i++].toFloatOrNull() ?: continue
                    val dy = tokens[i++].toFloatOrNull() ?: continue
                    curX += dx; curY += dy
                    path.moveTo(curX, curY)
                    startX = curX; startY = curY
                    cmd = 'l'
                } else break
                'L' -> if (i + 1 < tokens.size) {
                    val x = tokens[i++].toFloatOrNull() ?: continue
                    val y = tokens[i++].toFloatOrNull() ?: continue
                    path.lineTo(x, y)
                    curX = x; curY = y
                } else break
                'l' -> if (i + 1 < tokens.size) {
                    val dx = tokens[i++].toFloatOrNull() ?: continue
                    val dy = tokens[i++].toFloatOrNull() ?: continue
                    curX += dx; curY += dy
                    path.lineTo(curX, curY)
                } else break
                'H' -> if (i < tokens.size) {
                    curX = tokens[i++].toFloatOrNull() ?: continue
                    path.lineTo(curX, curY)
                } else break
                'h' -> if (i < tokens.size) {
                    curX += tokens[i++].toFloatOrNull() ?: continue
                    path.lineTo(curX, curY)
                } else break
                'V' -> if (i < tokens.size) {
                    curY = tokens[i++].toFloatOrNull() ?: continue
                    path.lineTo(curX, curY)
                } else break
                'v' -> if (i < tokens.size) {
                    curY += tokens[i++].toFloatOrNull() ?: continue
                    path.lineTo(curX, curY)
                } else break
                'C' -> if (i + 5 < tokens.size) {
                    val x1 = tokens[i++].toFloatOrNull() ?: continue
                    val y1 = tokens[i++].toFloatOrNull() ?: continue
                    val x2 = tokens[i++].toFloatOrNull() ?: continue
                    val y2 = tokens[i++].toFloatOrNull() ?: continue
                    val x3 = tokens[i++].toFloatOrNull() ?: continue
                    val y3 = tokens[i++].toFloatOrNull() ?: continue
                    path.cubicTo(x1, y1, x2, y2, x3, y3)
                    curX = x3; curY = y3
                } else break
                'c' -> if (i + 5 < tokens.size) {
                    val x1 = curX + (tokens[i++].toFloatOrNull() ?: continue)
                    val y1 = curY + (tokens[i++].toFloatOrNull() ?: continue)
                    val x2 = curX + (tokens[i++].toFloatOrNull() ?: continue)
                    val y2 = curY + (tokens[i++].toFloatOrNull() ?: continue)
                    val x3 = curX + (tokens[i++].toFloatOrNull() ?: continue)
                    val y3 = curY + (tokens[i++].toFloatOrNull() ?: continue)
                    path.cubicTo(x1, y1, x2, y2, x3, y3)
                    curX = x3; curY = y3
                } else break
                'Q' -> if (i + 3 < tokens.size) {
                    val x1 = tokens[i++].toFloatOrNull() ?: continue
                    val y1 = tokens[i++].toFloatOrNull() ?: continue
                    val x2 = tokens[i++].toFloatOrNull() ?: continue
                    val y2 = tokens[i++].toFloatOrNull() ?: continue
                    path.quadTo(x1, y1, x2, y2)
                    curX = x2; curY = y2
                } else break
                'q' -> if (i + 3 < tokens.size) {
                    val x1 = curX + (tokens[i++].toFloatOrNull() ?: continue)
                    val y1 = curY + (tokens[i++].toFloatOrNull() ?: continue)
                    val x2 = curX + (tokens[i++].toFloatOrNull() ?: continue)
                    val y2 = curY + (tokens[i++].toFloatOrNull() ?: continue)
                    path.quadTo(x1, y1, x2, y2)
                    curX = x2; curY = y2
                } else break
                'Z', 'z' -> {
                    path.close()
                    curX = startX; curY = startY
                }
                else -> i++
            }
        }
        return path
    }

    private fun tokenize(data: String): List<String> {
        val result = mutableListOf<String>()
        val matcher = COMMAND_OR_NUMBER_REGEX.findAll(data)
        for (m in matcher) result.add(m.value)
        return result
    }

    private val COMMAND_OR_NUMBER_REGEX = Regex("""[a-zA-Z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")
}
