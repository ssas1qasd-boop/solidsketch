package com.solidsketchapp.app.ai

/** Owner 2026-12-04: the model copies numbers from the drawing and asks this tool for anything it would compute
 *  ({"tool":"calc","expr":"..."}). + - * / ^ ( ), sqrt sin cos tan (degrees), pi; "×" is *. Throws on a bad expression. */
object AiCalc {
    fun result(expr: String): String = "$expr = ${AiCommands.f(Math.round(eval(expr) * 1e6) / 1e6)}"

    fun eval(expr: String): Double {
        val p = P(expr.replace('×', '*').replace('÷', '/').replace("π", "pi").lowercase())
        val v = p.sum(); p.ws()
        if (p.i < p.s.length) error("unexpected \"${p.s.substring(p.i)}\" in the expression")
        if (v.isNaN() || v.isInfinite()) error("the result is not a number")
        return v
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun eat(c: Char): Boolean { ws(); if (i < s.length && s[i] == c) { i++; return true }; return false }
        fun sum(): Double { var v = prod(); while (true) { v = if (eat('+')) v + prod() else if (eat('-')) v - prod() else return v } }
        fun prod(): Double {
            var v = pow()
            while (true) {
                v = if (eat('*')) v * pow() else if (eat('/')) { val d = pow(); if (d == 0.0) error("division by 0"); v / d } else return v
            }
        }
        fun pow(): Double { val b = unary(); return if (eat('^')) Math.pow(b, pow()) else b }
        fun unary(): Double = if (eat('-')) -unary() else if (eat('+')) unary() else atom()
        fun atom(): Double {
            ws()
            if (eat('(')) { val v = sum(); if (!eat(')')) error("a \")\" is missing"); return v }
            val st = i
            if (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                return s.substring(st, i).toDoubleOrNull() ?: error("bad number \"${s.substring(st, i)}\"")
            }
            while (i < s.length && s[i].isLetter()) i++
            val name = s.substring(st, i)
            if (name == "pi") return Math.PI
            if (name.isEmpty()) error(if (i >= s.length) "the expression ends too early" else "unexpected \"${s[i]}\"")
            if (!eat('(')) error("\"$name\" needs ( )")
            val a = sum(); if (!eat(')')) error("a \")\" is missing")
            return when (name) {
                "sqrt" -> { if (a < 0) error("sqrt of a negative number"); Math.sqrt(a) }
                "sin" -> clean(Math.sin(Math.toRadians(a))); "cos" -> clean(Math.cos(Math.toRadians(a)))
                "tan" -> clean(Math.tan(Math.toRadians(a)))
                else -> error("unknown function \"$name\" (sqrt, sin, cos, tan; degrees)")
            }
        }
        /** sin(180) = 0 exactly, tan(45) = 1 exactly. */
        fun clean(v: Double) = Math.round(v * 1e12) / 1e12
    }
}
