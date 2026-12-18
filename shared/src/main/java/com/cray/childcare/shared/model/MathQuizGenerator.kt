package com.cray.childcare.shared.model

import kotlin.random.Random

/**
 * Generates age-appropriate math quiz questions with exact non-negative integer answers.
 * Used by CRayChild's Time's Up reward overlay (3 questions per daily reward).
 */
object MathQuizGenerator {

    fun generatePuzzles(
        difficulty: MathDifficulty,
        count: Int = 3,
        seed: Long = System.currentTimeMillis()
    ): List<Pair<String, Int>> {
        val rng = Random(seed)
        val result = mutableListOf<Pair<String, Int>>()
        val seen = mutableSetOf<String>()
        var attempts = 0
        while (result.size < count && attempts < 60) {
            attempts++
            val q = generateSinglePuzzle(difficulty, rng, result.size)
            if (seen.add(q.first)) {
                result.add(q)
            }
        }
        return result
    }

    private fun generateSinglePuzzle(
        difficulty: MathDifficulty,
        rng: Random,
        slotIndex: Int
    ): Pair<String, Int> {
        return when (difficulty) {
            MathDifficulty.EASY -> {
                // Age 5–7: friendly addition & simple subtraction within 20
                when ((slotIndex + rng.nextInt(3)) % 3) {
                    0 -> {
                        val a = rng.nextInt(2, 10)
                        val b = rng.nextInt(1, 10)
                        "$a + $b" to (a + b)
                    }
                    1 -> {
                        val a = rng.nextInt(6, 19)
                        val b = rng.nextInt(1, a)
                        "$a - $b" to (a - b)
                    }
                    else -> {
                        val a = listOf(10, 20).random(rng)
                        val b = rng.nextInt(1, 10)
                        "$a + $b" to (a + b)
                    }
                }
            }
            MathDifficulty.MEDIUM -> {
                // Age 8–10: 2-digit add/sub, times tables (2-9), exact division
                when ((slotIndex + rng.nextInt(4)) % 4) {
                    0 -> {
                        val a = rng.nextInt(12, 50)
                        val b = rng.nextInt(8, 45)
                        "$a + $b" to (a + b)
                    }
                    1 -> {
                        val a = rng.nextInt(25, 75)
                        val b = rng.nextInt(8, a - 5)
                        "$a - $b" to (a - b)
                    }
                    2 -> {
                        val a = rng.nextInt(2, 10)
                        val b = rng.nextInt(2, 10)
                        "$a × $b" to (a * b)
                    }
                    else -> {
                        val b = rng.nextInt(2, 10)
                        val ans = rng.nextInt(2, 10)
                        "${b * ans} ÷ $b" to ans
                    }
                }
            }
            MathDifficulty.HARD -> {
                // Age 11–13: larger add/sub, 2-digit × 1-digit, exact division, order of operations
                when ((slotIndex + rng.nextInt(4)) % 4) {
                    0 -> {
                        val a = rng.nextInt(45, 150)
                        val b = rng.nextInt(35, 120)
                        "$a + $b" to (a + b)
                    }
                    1 -> {
                        val a = rng.nextInt(6, 16)
                        val b = rng.nextInt(4, 13)
                        "$a × $b" to (a * b)
                    }
                    2 -> {
                        val b = rng.nextInt(4, 13)
                        val ans = rng.nextInt(6, 16)
                        "${b * ans} ÷ $b" to ans
                    }
                    else -> {
                        val a = rng.nextInt(3, 10)
                        val b = rng.nextInt(3, 10)
                        val c = rng.nextInt(5, 25)
                        "$a × $b + $c" to (a * b + c)
                    }
                }
            }
            MathDifficulty.EXPERT -> {
                // Age 14+: multi-step order of operations, squares, 2-digit × 2-digit, division + add/sub
                when ((slotIndex + rng.nextInt(4)) % 4) {
                    0 -> {
                        val a = rng.nextInt(11, 21)
                        val b = rng.nextInt(11, 20)
                        "$a × $b" to (a * b)
                    }
                    1 -> {
                        val a = rng.nextInt(6, 16)
                        val sq = a * a
                        val c = rng.nextInt(10, sq.coerceAtMost(45))
                        if (rng.nextBoolean()) {
                            "${a}² + $c" to (sq + c)
                        } else {
                            "${a}² - $c" to (sq - c)
                        }
                    }
                    2 -> {
                        val a = rng.nextInt(8, 16)
                        val b = rng.nextInt(4, 10)
                        val prod = a * b
                        val c = rng.nextInt(12, prod.coerceAtMost(40))
                        "$a × $b - $c" to (prod - c)
                    }
                    else -> {
                        val b = rng.nextInt(6, 15)
                        val q = rng.nextInt(8, 18)
                        val c = rng.nextInt(10, 35)
                        "${b * q} ÷ $b + $c" to (q + c)
                    }
                }
            }
        }
    }
}
