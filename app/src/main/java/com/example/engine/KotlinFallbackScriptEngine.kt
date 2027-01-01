package com.example.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Safe pure-Kotlin implementation of [ScriptEngine] used inside Google AI Studio Build mode.
 *
 * Supports:
 *  - Assignments to node transform channels: `tx`, `ty`, `rotationDeg`, `scaleX`, `scaleY`,
 *    `opacity`, `pivotX`, `pivotY` (also supports `+=`, `-=`, `*=`).
 *  - Read-only globals: `time`, `frame`, `fps`, `width`, `height`, `Math.PI`, `PI`.
 *  - Safe math functions: `sin`, `cos`, `tan`, `abs`, `sqrt`, `pow`, `min`, `max`, `clamp`,
 *    `floor`, `ceil`, `round`, `wiggle(freq, amp)` (with optional `Math.` prefix).
 *  - Deterministic `ScriptResult.Error` and `ScriptResult.Timeout` reporting for testing
 *    the expression editor before swapping in `NativeV8ScriptEngine` (C++ / NDK).
 */
class KotlinFallbackScriptEngine : ScriptEngine {

    override val backendName: String = "Kotlin Fallback · V8 Ready"

    private data class Statement(
        val targetVar: String,
        val operator: String,
        val exprSource: String,
        val lineNumber: Int,
        val tokens: List<Token>
    )

    private data class CompiledLayer(
        val layerId: String,
        val statements: List<Statement>,
        val forcedTimeout: Boolean = false
    )

    private var sceneWidth: Int = 1920
    private var sceneHeight: Int = 1080
    private var fps: Int = 24
    private var nodeCount: Int = 0
    private val compiledScripts = mutableMapOf<Int, CompiledLayer>()

    override fun init(sceneWidth: Int, sceneHeight: Int, fps: Int, nodeCount: Int) {
        this.sceneWidth = sceneWidth
        this.sceneHeight = sceneHeight
        this.fps = fps.coerceAtLeast(1)
        this.nodeCount = nodeCount
        compiledScripts.keys.removeAll { it >= nodeCount }
    }

    override fun compileLayerScript(layerIndex: Int, layerId: String, jsSource: String): ScriptResult {
        val trimmed = jsSource.trim()
        if (trimmed.isEmpty()) {
            compiledScripts.remove(layerIndex)
            return ScriptResult.Ok
        }

        // Guard against loop constructs in fallback mode to mirror V8 watchdog timeout behavior
        val stripped = stripComments(trimmed)
        if (INFINITE_LOOP_REGEX.containsMatchIn(stripped)) {
            compiledScripts[layerIndex] = CompiledLayer(
                layerId = layerId,
                statements = emptyList(),
                forcedTimeout = true
            )
            return ScriptResult.Ok
        }

        val statements = mutableListOf<Statement>()
        val rawLines = trimmed.lines()
        rawLines.forEachIndexed { lineIdx, rawLine ->
            val withoutComment = rawLine.substringBefore("//").trim()
            if (withoutComment.isEmpty()) return@forEachIndexed

            val parts = withoutComment.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            for (part in parts) {
                val match = ASSIGNMENT_REGEX.matchEntire(part)
                    ?: return ScriptResult.Error(
                        layerId = layerId,
                        message = "Syntax error near \"$part\". Expected e.g. tx = Math.sin(time * 4) * 60;",
                        line = lineIdx + 1
                    )
                val target = match.groupValues[1]
                val op = match.groupValues[2]
                val expr = match.groupValues[3].trim()

                if (target !in ALLOWED_CHANNELS) {
                    return ScriptResult.Error(
                        layerId = layerId,
                        message = "Unknown channel '$target'. Use tx, ty, rotationDeg, scaleX, scaleY, opacity, pivotX, or pivotY.",
                        line = lineIdx + 1
                    )
                }

                val tokens = try {
                    tokenize(expr)
                } catch (e: IllegalArgumentException) {
                    return ScriptResult.Error(
                        layerId = layerId,
                        message = e.message ?: "Invalid expression",
                        line = lineIdx + 1
                    )
                }

                // Validate parse once during compile
                val testVars = createDefaultVars(0, 0.0, Transform2D())
                try {
                    val parser = ExprParser(tokens, testVars, Long.MAX_VALUE)
                    parser.parseExpression()
                    if (!parser.isAtEnd()) {
                        return ScriptResult.Error(
                            layerId = layerId,
                            message = "Unexpected token '${parser.peek().raw}' in expression.",
                            line = lineIdx + 1
                        )
                    }
                } catch (e: TimeoutSignal) {
                    return ScriptResult.Timeout(layerId = layerId, timeoutMs = 16L)
                } catch (e: IllegalArgumentException) {
                    return ScriptResult.Error(
                        layerId = layerId,
                        message = e.message ?: "Failed to parse expression",
                        line = lineIdx + 1
                    )
                }

                statements.add(Statement(target, op, expr, lineIdx + 1, tokens))
            }
        }

        compiledScripts[layerIndex] = CompiledLayer(layerId, statements, forcedTimeout = false)
        return ScriptResult.Ok
    }

    override fun evaluateFrame(
        frameIndex: Int,
        timeSec: Double,
        outTransformBuffer: FloatArray,
        timeoutMs: Long
    ): ScriptResult {
        val deadlineNanos = System.nanoTime() + timeoutMs.coerceAtLeast(1L) * 1_000_000L
        val entries = compiledScripts.entries.sortedBy { it.key }

        for ((layerIndex, compiled) in entries) {
            if (layerIndex < 0 || layerIndex >= nodeCount) continue
            if ((layerIndex + 1) * TransformLayout.STRIDE > outTransformBuffer.size) continue

            if (compiled.forcedTimeout || System.nanoTime() > deadlineNanos) {
                return ScriptResult.Timeout(layerId = compiled.layerId, timeoutMs = timeoutMs)
            }

            val current = Transform2D.readFrom(outTransformBuffer, layerIndex)
            val vars = createDefaultVars(frameIndex, timeSec, current)

            for (stmt in compiled.statements) {
                val value = try {
                    val parser = ExprParser(stmt.tokens, vars, deadlineNanos)
                    parser.parseExpression()
                } catch (e: TimeoutSignal) {
                    return ScriptResult.Timeout(layerId = compiled.layerId, timeoutMs = timeoutMs)
                } catch (e: Exception) {
                    return ScriptResult.Error(
                        layerId = compiled.layerId,
                        message = e.message ?: "Runtime expression error",
                        line = stmt.lineNumber
                    )
                }

                if (value.isNaN() || value.isInfinite()) {
                    return ScriptResult.Error(
                        layerId = compiled.layerId,
                        message = "Expression produced non-finite number (NaN/Infinity).",
                        line = stmt.lineNumber
                    )
                }

                val prev = vars[stmt.targetVar] ?: 0.0
                val updated = when (stmt.operator) {
                    "=" -> value
                    "+=" -> prev + value
                    "-=" -> prev - value
                    "*=" -> prev * value
                    else -> value
                }
                vars[stmt.targetVar] = updated
            }

            val updatedTransform = Transform2D(
                tx = (vars["tx"] ?: 0.0).toFloat(),
                ty = (vars["ty"] ?: 0.0).toFloat(),
                rotationDeg = (vars["rotationDeg"] ?: 0.0).toFloat(),
                scaleX = (vars["scaleX"] ?: 1.0).toFloat().coerceIn(0.05f, 10f),
                scaleY = (vars["scaleY"] ?: 1.0).toFloat().coerceIn(0.05f, 10f),
                opacity = (vars["opacity"] ?: 1.0).toFloat().coerceIn(0f, 1f),
                pivotX = (vars["pivotX"] ?: 0.0).toFloat(),
                pivotY = (vars["pivotY"] ?: 0.0).toFloat()
            )
            updatedTransform.writeTo(outTransformBuffer, layerIndex)
        }
        return ScriptResult.Ok
    }

    override fun runMacro(jsSource: String, timeoutMs: Long): ScriptResult {
        val trimmed = jsSource.trim()
        if (trimmed.isEmpty()) return ScriptResult.Ok
        if (INFINITE_LOOP_REGEX.containsMatchIn(stripComments(trimmed))) {
            return ScriptResult.Timeout(layerId = null, timeoutMs = timeoutMs)
        }
        return ScriptResult.Ok
    }

    override fun release() {
        compiledScripts.clear()
    }

    private fun createDefaultVars(
        frameIndex: Int,
        timeSec: Double,
        transform: Transform2D
    ): MutableMap<String, Double> = mutableMapOf(
        "time" to timeSec,
        "t" to timeSec,
        "frame" to frameIndex.toDouble(),
        "fps" to fps.toDouble(),
        "width" to sceneWidth.toDouble(),
        "height" to sceneHeight.toDouble(),
        "PI" to PI,
        "tx" to transform.tx.toDouble(),
        "ty" to transform.ty.toDouble(),
        "rotationDeg" to transform.rotationDeg.toDouble(),
        "scaleX" to transform.scaleX.toDouble(),
        "scaleY" to transform.scaleY.toDouble(),
        "opacity" to transform.opacity.toDouble(),
        "pivotX" to transform.pivotX.toDouble(),
        "pivotY" to transform.pivotY.toDouble()
    )

    private fun stripComments(src: String): String =
        src.lines().joinToString("\n") { it.substringBefore("//") }

    private class TimeoutSignal : RuntimeException()

    private enum class TokenType { NUMBER, IDENT, PLUS, MINUS, STAR, SLASH, PERCENT, LPAREN, RPAREN, COMMA }
    private data class Token(val type: TokenType, val raw: String, val numValue: Double = 0.0)

    private fun tokenize(input: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < input.length && (input[i].isDigit() || input[i] == '.')) i++
                    val raw = input.substring(start, i)
                    val parsed = raw.toDoubleOrNull()
                        ?: throw IllegalArgumentException("Invalid number '$raw'")
                    tokens.add(Token(TokenType.NUMBER, raw, parsed))
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_' || input[i] == '.')) i++
                    tokens.add(Token(TokenType.IDENT, input.substring(start, i)))
                }
                c == '+' -> { tokens.add(Token(TokenType.PLUS, "+")); i++ }
                c == '-' -> { tokens.add(Token(TokenType.MINUS, "-")); i++ }
                c == '*' -> { tokens.add(Token(TokenType.STAR, "*")); i++ }
                c == '/' -> { tokens.add(Token(TokenType.SLASH, "/")); i++ }
                c == '%' -> { tokens.add(Token(TokenType.PERCENT, "%")); i++ }
                c == '(' -> { tokens.add(Token(TokenType.LPAREN, "(")); i++ }
                c == ')' -> { tokens.add(Token(TokenType.RPAREN, ")")); i++ }
                c == ',' -> { tokens.add(Token(TokenType.COMMA, ",")); i++ }
                else -> throw IllegalArgumentException("Unexpected character '$c'")
            }
        }
        return tokens
    }

    private class ExprParser(
        private val tokens: List<Token>,
        private val vars: Map<String, Double>,
        private val deadlineNanos: Long
    ) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= tokens.size
        fun peek(): Token = tokens[pos]
        private fun consume(): Token = tokens[pos++]
        private fun checkDeadline() {
            if (System.nanoTime() > deadlineNanos) throw TimeoutSignal()
        }

        fun parseExpression(): Double {
            checkDeadline()
            var left = parseTerm()
            while (!isAtEnd() && (peek().type == TokenType.PLUS || peek().type == TokenType.MINUS)) {
                val op = consume().type
                val right = parseTerm()
                left = if (op == TokenType.PLUS) left + right else left - right
            }
            return left
        }

        private fun parseTerm(): Double {
            checkDeadline()
            var left = parseUnary()
            while (!isAtEnd() && (peek().type == TokenType.STAR || peek().type == TokenType.SLASH || peek().type == TokenType.PERCENT)) {
                val op = consume().type
                val right = parseUnary()
                left = when (op) {
                    TokenType.STAR -> left * right
                    TokenType.SLASH -> if (right == 0.0) throw IllegalArgumentException("Division by zero") else left / right
                    else -> if (right == 0.0) throw IllegalArgumentException("Modulo by zero") else left % right
                }
            }
            return left
        }

        private fun parseUnary(): Double {
            if (isAtEnd()) throw IllegalArgumentException("Unexpected end of expression")
            return when (peek().type) {
                TokenType.MINUS -> { consume(); -parseUnary() }
                TokenType.PLUS -> { consume(); parseUnary() }
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): Double {
            checkDeadline()
            if (isAtEnd()) throw IllegalArgumentException("Expected value in expression")
            val token = consume()
            return when (token.type) {
                TokenType.NUMBER -> token.numValue
                TokenType.LPAREN -> {
                    val value = parseExpression()
                    if (isAtEnd() || consume().type != TokenType.RPAREN) {
                        throw IllegalArgumentException("Missing closing parenthesis ')'")
                    }
                    value
                }
                TokenType.IDENT -> {
                    if (!isAtEnd() && peek().type == TokenType.LPAREN) {
                        consume() // '('
                        val args = mutableListOf<Double>()
                        if (!isAtEnd() && peek().type != TokenType.RPAREN) {
                            args.add(parseExpression())
                            while (!isAtEnd() && peek().type == TokenType.COMMA) {
                                consume()
                                args.add(parseExpression())
                            }
                        }
                        if (isAtEnd() || consume().type != TokenType.RPAREN) {
                            throw IllegalArgumentException("Missing ')' after arguments to '${token.raw}'")
                        }
                        invokeFunction(token.raw, args)
                    } else {
                        val key = token.raw.removePrefix("Math.")
                        vars[key] ?: throw IllegalArgumentException("Unknown identifier '${token.raw}'")
                    }
                }
                else -> throw IllegalArgumentException("Unexpected token '${token.raw}'")
            }
        }

        private fun invokeFunction(rawName: String, args: List<Double>): Double {
            val name = rawName.removePrefix("Math.")
            val t = vars["time"] ?: 0.0
            return when (name) {
                "sin" -> sin(requireArgs(rawName, args, 1)[0])
                "cos" -> cos(requireArgs(rawName, args, 1)[0])
                "tan" -> tan(requireArgs(rawName, args, 1)[0])
                "abs" -> abs(requireArgs(rawName, args, 1)[0])
                "sqrt" -> {
                    val v = requireArgs(rawName, args, 1)[0]
                    if (v < 0.0) throw IllegalArgumentException("sqrt() input must be >= 0") else sqrt(v)
                }
                "floor" -> floor(requireArgs(rawName, args, 1)[0])
                "ceil" -> ceil(requireArgs(rawName, args, 1)[0])
                "round" -> requireArgs(rawName, args, 1)[0].roundToInt().toDouble()
                "pow" -> {
                    val a = requireArgs(rawName, args, 2)
                    a[0].pow(a[1])
                }
                "min" -> {
                    val a = requireArgs(rawName, args, 2)
                    min(a[0], a[1])
                }
                "max" -> {
                    val a = requireArgs(rawName, args, 2)
                    max(a[0], a[1])
                }
                "clamp" -> {
                    val a = requireArgs(rawName, args, 3)
                    a[0].coerceIn(a[1], a[2])
                }
                "wiggle" -> {
                    // Deterministic smooth pseudo-organic wiggle compatible with film playback
                    val a = requireArgs(rawName, args, 2)
                    val freq = a[0]
                    val amp = a[1]
                    val w = sin(t * freq * 2.0 * PI) * 0.55 +
                        sin(t * freq * 4.73 + 1.3) * 0.30 +
                        cos(t * freq * 8.11 + 2.6) * 0.15
                    w * amp
                }
                else -> throw IllegalArgumentException("Unsupported function '$rawName()'")
            }
        }

        private fun requireArgs(name: String, args: List<Double>, count: Int): List<Double> {
            if (args.size != count) {
                throw IllegalArgumentException("$name() expects $count argument(s), got ${args.size}")
            }
            return args
        }
    }

    companion object {
        private val ALLOWED_CHANNELS = setOf(
            "tx", "ty", "rotationDeg", "scaleX", "scaleY", "opacity", "pivotX", "pivotY"
        )
        private val ASSIGNMENT_REGEX = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*(\+=|-=|\*=|=)\s*(.+)$""")
        private val INFINITE_LOOP_REGEX = Regex("""\b(while\s*\(\s*true\s*\)|for\s*\(\s*;\s*;\s*\))""")
    }
}
