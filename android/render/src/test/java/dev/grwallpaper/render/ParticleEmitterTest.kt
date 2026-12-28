package dev.grwallpaper.render

import dev.grwallpaper.packs.PackBurst
import dev.grwallpaper.packs.PackEmitter
import dev.grwallpaper.packs.PackParticleMesh
import dev.grwallpaper.packs.PackParticleRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class ParticleEmitterTest {
    private val one = listOf(listOf(1f), listOf(1f))
    private val zero = listOf(listOf(0f), listOf(0f))
    private val white = listOf(listOf(listOf(1f, 1f, 1f, 1f)), listOf(listOf(1f, 1f, 1f, 1f)))

    private fun emitter(
        loops: Boolean = false,
        delay: Float = 0f,
        keeps: List<Float>? = null,
        limit: Int = 50,
        sizeZ: List<List<Float>>? = null,
        mesh: PackParticleMesh? = null,
        spin: List<List<List<Float>>>? = null,
    ) = ParticleEmitter(
        PackEmitter(
            material = "spark",
            matrix = List(16) { if (it % 5 == 0) 1f else 0f },
            duration = 1f,
            animation = "Wave",
            loops = loops,
            delay = delay,
            keeps = keeps,
            maxParticles = limit,
            life = one,
            startSpeed = zero,
            size = one,
            sizeZ = sizeZ,
            mesh = mesh,
            rotation = listOf(zero, zero, zero),
            spin = spin,
            color = white,
            gravity = zero,
            rate = zero,
            bursts = listOf(PackBurst(0f, 5f), PackBurst(0.5f, 3f)),
            render = if (mesh == null) PackParticleRender() else PackParticleRender(mode = 4, alignment = 2),
        ),
        1,
    )

    private fun ParticleEmitter.run(seconds: Float) = repeat((seconds / STEP).toInt()) { play(STEP) }

    @Test
    fun meshesKeepTheirOwnDepth() {
        val mesh = PackParticleMesh(listOf(0f, 0f, 1f, 1f, 0f, 1f, 0f, 1f, 1f), List(6) { 0f })
        val emitter = emitter(sizeZ = listOf(listOf(0.25f), listOf(0.25f)), mesh = mesh)
        emitter.start()
        emitter.run(0.1f)
        val written = FloatArray(27 * 5)
        val end = emitter.write(written, 0, written.size, ParticleCamera())
        assertEquals(written.size, end)
        assertEquals(0.25f, written[2], 1e-5f)
        assertEquals(1f, written[19], 1e-5f)
    }

    @Test
    fun keptParticlesStayUntilStopped() {
        listOf(listOf(1f, 1f), listOf(0f, 1f), listOf(0.5f, 1f)).forEach { keeps ->
            val emitter = emitter(keeps = keeps)
            emitter.start()
            emitter.run(20f)
            assertEquals(8, emitter.count)
            emitter.stop()
            emitter.run(1.5f)
            assertTrue(emitter.isEmpty)
        }
    }

    @Test
    fun keptParticlesKeepTurning() {
        val mesh = PackParticleMesh(listOf(1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f), List(6) { 0f })
        val emitter = emitter(keeps = listOf(1f, 1f), mesh = mesh, spin = listOf(zero, zero, one))
        fun corner() = FloatArray(27 * 8).also { emitter.write(it, 0, it.size, ParticleCamera()) }.take(2)
        emitter.start()
        emitter.run(5f)
        val before = corner()
        emitter.run(1f)
        val after = corner()
        assertEquals(cos(1f), before[0] * after[0] + before[1] * after[1], 0.05f)
    }

    @Test
    fun newParticlesReplaceKeptOnes() {
        val emitter = emitter(loops = true, keeps = listOf(1f, 1f), limit = 6)
        emitter.start()
        emitter.run(10f)
        assertEquals(6, emitter.count)
    }

    @Test
    fun startsEmpty() = assertTrue(emitter().isEmpty)

    @Test
    fun waitsForItsDelay() {
        val emitter = emitter(delay = 2f)
        emitter.start()
        emitter.run(1.75f)
        assertEquals(0, emitter.count)
        emitter.run(0.5f)
        assertEquals(5, emitter.count)
    }

    @Test
    fun firesEachBurstOnceAndEnds() {
        val emitter = emitter()
        emitter.start()
        emitter.run(0.75f)
        assertEquals(8, emitter.count)
        emitter.run(3f)
        assertEquals(0, emitter.count)
    }

    @Test
    fun repeatsWhenLoopingUntilStopped() {
        val emitter = emitter(loops = true)
        emitter.start()
        emitter.run(5.75f)
        assertTrue(emitter.count > 0)
        emitter.stop()
        emitter.run(2f)
        assertEquals(0, emitter.count)
    }

    @Test
    fun startsAgainFromTheBeginning() {
        val emitter = emitter()
        emitter.start()
        emitter.run(4f)
        emitter.start()
        emitter.run(0.25f)
        assertEquals(5, emitter.count)
    }

    private companion object {
        const val STEP = 0.0625f
    }
}
