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
) {
    val entity = EntityManager.get().create()
    val materialName: String = emitters.first().materialName

    private val capacity = min(emitters.sumOf { CAPACITY_PER_EMITTER * it.verticesPerParticle }, MAX_VERTICES)
    private val buffers = List(BUFFERED_FRAMES) {
        ByteBuffer.allocateDirect(capacity * STRIDE).order(ByteOrder.nativeOrder())
    }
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
    private val scratch = FloatArray(capacity * ParticleEmitter.FLOATS_PER_VERTEX)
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

    fun update(seconds: Float, camera: ParticleCamera) {
        var used = 0
        emitters.forEach { emitter ->
            emitter.advance(seconds)
            used = emitter.write(scratch, used, camera)
        }
        val count = used / ParticleEmitter.FLOATS_PER_VERTEX
        if (count > 0) {
            val buffer = buffers[frame]
            frame = (frame + 1) % BUFFERED_FRAMES
            buffer.clear()
            buffer.asFloatBuffer().put(scratch, 0, used)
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

    private companion object {
        const val STRIDE = 36
        const val BUFFERED_FRAMES = 4
        const val CAPACITY_PER_EMITTER = 200
        const val MAX_VERTICES = 60_000
        const val REACH = 2000f
    }
}
