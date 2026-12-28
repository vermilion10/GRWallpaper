package dev.grwallpaper.render

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

internal class ParticleBatch(
    private val engine: Engine,
    private val emitters: List<ParticleEmitter>,
    material: MaterialInstance,
    private val scratch: ParticleScratch,
) {
    val entity = EntityManager.get().create()
    val materialName: String = emitters.first().materialName

    private val capacity = min(emitters.sumOf { it.particleLimit * it.verticesPerParticle }, MAX_VERTICES)
    private val buffers = arrayOfNulls<ByteBuffer>(BUFFERED_FRAMES)
    private val vertices = VertexBuffer.Builder()
        .bufferCount(1)
        .vertexCount(capacity)
        .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, STRIDE)
        .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, STRIDE)
        .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 20, STRIDE)
        .build(engine)
    private val indices = IndexBuffer.Builder()
        .indexCount(capacity)
        .bufferType(IndexBuffer.Builder.IndexType.USHORT)
        .build(engine)
    private var frame = 0

    init {
        val order = ByteBuffer.allocateDirect(capacity * 2).order(ByteOrder.nativeOrder())
        repeat(capacity) { order.putShort(it.toShort()) }
        order.flip()
        indices.setBuffer(engine, order)
        RenderableManager.Builder(1)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertices, indices, 0, 0)
            .material(0, material)
            .boundingBox(Box(0f, 0f, 0f, REACH, REACH, REACH))
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, entity)
    }

    fun settle(state: Int) = emitters.forEach { it.settle(state) }

    fun update(seconds: Float, state: Int, camera: ParticleCamera) = draw(camera) { it.advance(seconds, state) }

    fun play(seconds: Float, camera: ParticleCamera) = draw(camera) { it.play(seconds) }

    val isEmpty: Boolean get() = emitters.all { it.isEmpty }

    private inline fun draw(camera: ParticleCamera, advance: (ParticleEmitter) -> Unit) {
        val limit = capacity * ParticleEmitter.FLOATS_PER_VERTEX
        val values = scratch.atLeast(limit)
        var used = 0
        emitters.forEach { emitter ->
            advance(emitter)
            used = emitter.write(values, used, limit, camera)
        }
        val count = used / ParticleEmitter.FLOATS_PER_VERTEX
        if (count > 0) {
            val buffer = nextBuffer(count * STRIDE)
            buffer.asFloatBuffer().put(values, 0, used)
            buffer.limit(count * STRIDE)
            vertices.setBufferAt(engine, 0, buffer, 0, count * STRIDE)
        }
        val renderables = engine.renderableManager
        renderables.setGeometryAt(
            renderables.getInstance(entity),
            0,
            RenderableManager.PrimitiveType.TRIANGLES,
            vertices,
            indices,
            0,
            count,
        )
    }

    fun destroy() {
        engine.destroyEntity(entity)
        EntityManager.get().destroy(entity)
        engine.destroyVertexBuffer(vertices)
        engine.destroyIndexBuffer(indices)
    }

    private fun nextBuffer(bytes: Int): ByteBuffer {
        val slot = frame
        frame = (frame + 1) % BUFFERED_FRAMES
        val current = buffers[slot]
        if (current != null && current.capacity() >= bytes) {
            current.clear()
            return current
        }
        val size = minOf(bytes + bytes / 2, capacity * STRIDE)
        return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder()).also { buffers[slot] = it }
    }

    private companion object {
        const val STRIDE = 36
        const val BUFFERED_FRAMES = 4
        const val MAX_VERTICES = 60_000
        const val REACH = 2000f
    }
}

internal class ParticleScratch {
    private var values = FloatArray(0)

    fun atLeast(size: Int): FloatArray {
        if (values.size < size) values = FloatArray(size)
        return values
    }
}
