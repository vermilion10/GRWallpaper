package dev.grwallpaper.render

import com.google.android.filament.TransformManager
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackSprings
import dev.grwallpaper.packs.SpringChain
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal class SpringBones(springs: PackSprings, asset: FilamentAsset, private val transforms: TransformManager) {
    var breeze = false

    private val colliderEntities = springs.colliders.map { asset.getFirstEntityByName(it.node) }.toIntArray()
    private val colliders = springs.colliders.map(::ColliderShape)
    private val chains = springs.chains.map { Chain(it, asset) }.filter { it.isComplete }
    private val matrix = FloatArray(16)
    private val force = FloatArray(3)
    private var pending = 0f
    private var clock = 0f

    fun reset() = chains.forEach { it.solver.reset() }

    fun restore() = inTransaction { chains.forEach { it.restore() } }

    fun simulate(seconds: Float) {
        pending = min(pending + seconds, MAX_STEPS * STEP_SECONDS)
        colliders.forEachIndexed { index, shape ->
            if (colliderEntities[index] != 0) {
                transforms.getWorldTransform(transforms.getInstance(colliderEntities[index]), matrix)
                shape.place(matrix)
            }
        }
        chains.forEach { it.read() }
        while (pending >= STEP_SECONDS) {
            pending -= STEP_SECONDS
            clock += STEP_SECONDS
            chains.forEach {
                blow(it.phase)
                it.solver.step(it.colliders, force)
            }
        }
        inTransaction { chains.forEach { it.write() } }
    }

    private fun blow(phase: Float) {
        if (!breeze) return force.fill(0f)
        val time = clock + phase
        val gust = max(0.55f + 0.3f * sin(time * 0.7f) + 0.25f * sin(time * 1.9f + 1f) + 0.1f * sin(time * 4.3f), 0f)
        force[0] = -BREEZE_FORCE * gust
        force[1] = 0f
        force[2] = BREEZE_FORCE * 0.4f * sin(time * 1.1f)
    }

    private inline fun inTransaction(block: () -> Unit) {
        transforms.openLocalTransformTransaction()
        block()
        transforms.commitLocalTransformTransaction()
    }

    private inner class Chain(source: SpringChain, asset: FilamentAsset) {
        val solver = SpringSolver(source.bones)
        val colliders = source.colliders.filter { colliderEntities[it] != 0 }.map(this@SpringBones.colliders::get)

        private val entities = source.bones.map { asset.getFirstEntityByName(it.node) }.toIntArray()
        private val rest = Array(entities.size) { FloatArray(16) }
        private val root = FloatArray(16)

        val isComplete = entities.isNotEmpty() && entities.all { it != 0 }
        val phase = source.bones.firstOrNull()?.node.hashCode().mod(PHASES) * PHASE_SECONDS

        init {
            if (isComplete) entities.forEachIndexed { index, entity ->
                transforms.getTransform(transforms.getInstance(entity), rest[index])
            }
        }

        fun restore() = entities.forEachIndexed { index, entity ->
            transforms.setTransform(transforms.getInstance(entity), rest[index])
        }

        fun read() {
            entities.forEachIndexed { index, entity ->
                val instance = transforms.getInstance(entity)
                transforms.getTransform(instance, solver.locals[index])
                transforms.getWorldTransform(instance, solver.worlds[index])
            }
            val parent = transforms.getParent(transforms.getInstance(entities[0]))
            transforms.getWorldTransform(transforms.getInstance(parent), root)
        }

        fun write() {
            solver.solveLocals(root)
            entities.forEachIndexed { index, entity ->
                transforms.setTransform(transforms.getInstance(entity), solver.locals[index])
            }
        }
    }

    private companion object {
        const val STEP_SECONDS = 1f / 60f
        const val MAX_STEPS = 6
        const val BREEZE_FORCE = 0.0012f
        const val PHASES = 8
        const val PHASE_SECONDS = 0.15f
    }
}
