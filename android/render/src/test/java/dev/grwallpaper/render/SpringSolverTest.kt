package dev.grwallpaper.render

import dev.grwallpaper.packs.SpringBone
import dev.grwallpaper.packs.SpringCollider
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringSolverTest {
    private val still = FloatArray(3)

    private fun translation(x: Float, y: Float, z: Float) =
        floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, y, z, 1f)

    private fun hanging(stiffness: Float = 0.05f) =
        SpringSolver(List(4) { SpringBone("$it", it - 1, 0.3f, 0.08f, stiffness, 0.01f) }).also { pose(it, 0f) }

    private fun pose(solver: SpringSolver, x: Float) = repeat(4) {
        solver.worlds[it] = translation(x, -0.1f * it, 0f)
        solver.locals[it] = if (it == 0) translation(x, 0f, 0f) else translation(0f, -0.1f, 0f)
    }

    private fun tip(solver: SpringSolver, x: Float): FloatArray {
        solver.solveLocals(translation(0f, 0f, 0f))
        return solver.worlds[3].copyOfRange(12, 15).also { pose(solver, x) }
    }

    @Test
    fun staysAtRestWithoutForces() {
        val solver = hanging()
        repeat(120) { solver.step(emptyList(), still) }
        val tip = tip(solver, 0f)
        assertEquals(0f, tip[0], 1e-4f)
        assertEquals(-0.3f, tip[1], 1e-4f)
    }

    @Test
    fun lagsBehindMovementThenSettles() {
        val solver = hanging()
        solver.step(emptyList(), still)
        pose(solver, 0.1f)
        solver.step(emptyList(), still)
        assertTrue(tip(solver, 0.1f)[0] < 0.08f)
        repeat(600) { solver.step(emptyList(), still) }
        assertEquals(0.1f, tip(solver, 0.1f)[0], 1e-3f)
    }

    @Test
    fun keepsBoneLengthsInWind() {
        val solver = hanging()
        repeat(200) { solver.step(emptyList(), floatArrayOf(0.002f, 0f, 0f)) }
        solver.solveLocals(translation(0f, 0f, 0f))
        assertTrue(solver.worlds[3][12] > 0.02f)
        for (index in 1..3) {
            val offset = FloatArray(3) { solver.worlds[index][12 + it] - solver.worlds[index - 1][12 + it] }
            assertEquals(0.1f, sqrt(offset.map { it * it }.sum()), 1e-4f)
        }
    }

    @Test
    fun stiffBonesMoveLess() {
        val soft = hanging(0.05f)
        val stiff = hanging(0.95f)
        repeat(200) { listOf(soft, stiff).forEach { it.step(emptyList(), floatArrayOf(0.004f, 0f, 0f)) } }
        assertTrue(abs(tip(stiff, 0f)[0]) < abs(tip(soft, 0f)[0]) / 2)
    }

    @Test
    fun staysOutsideColliders() {
        val solver = hanging()
        val body = ColliderShape(SpringCollider("body", radius = 0.08f)).also { it.place(translation(0.04f, -0.3f, 0f)) }
        repeat(300) { solver.step(listOf(body), still) }
        val tip = tip(solver, 0f)
        assertTrue(sqrt((tip[0] - 0.04f) * (tip[0] - 0.04f) + (tip[1] + 0.3f) * (tip[1] + 0.3f)) > 0.07f)
    }
}
