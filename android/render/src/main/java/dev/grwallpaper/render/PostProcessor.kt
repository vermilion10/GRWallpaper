package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderTarget
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import dev.grwallpaper.packs.PackPostProcess
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

internal class PostProcessor(
    private val engine: Engine,
    highlightsMaterial: Material,
    glowMaterial: Material,
    compositeMaterial: Material,
) {
    private val highlights = FullscreenPass(engine, highlightsMaterial)
    private val glow = FullscreenPass(engine, glowMaterial)
    private val composite = FullscreenPass(engine, compositeMaterial)
    private val neutralLut = solidTexture(engine, 255, 255, 255)
    private val black = solidTexture(engine, 0, 0, 0)
    private val linear = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    )
    private val trilinear = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    )
    private var frame: FrameBuffers? = null
    private var settings = PackPostProcess()

    val target: RenderTarget? get() = frame?.sceneTarget

    init {
        configure(PackPostProcess(), null)
    }

    fun configure(settings: PackPostProcess, lut: Texture?) {
        this.settings = settings
        highlights.instance.setParameter("threshold", settings.bloomThreshold, settings.bloomScale)
        val (first, second, third, fourth) = settings.bloomWeights
        glow.instance.setParameter("bloomWeights", first, second, third, fourth)
        composite.instance.setParameter("factors", settings.sceneFactor, settings.bloomFactor)
        composite.instance.setParameter("curve", settings.exposure, settings.contrast)
        composite.instance.setParameter("lutMap", lut ?: neutralLut, linear)
        setLutRate(if (lut == null) 0f else 1f)
    }

    fun setLutRate(rate: Float) =
        composite.instance.setParameter("lutStrength", if (settings.lut == null) 0f else rate * settings.lutContribution)

    fun resize(width: Int, height: Int, outputWidth: Int, outputHeight: Int, smoothEdges: Boolean) {
        release()
        val buffers = FrameBuffers(engine, width, height, if (smoothEdges) SMOOTH_SAMPLES else 1)
        highlights.view.resize(buffers.bloomWidth, buffers.bloomHeight, buffers.bloomTarget)
        glow.view.resize(buffers.bloomWidth, buffers.bloomHeight, buffers.glowTarget)
        composite.view.resize(outputWidth, outputHeight, null)
        highlights.instance.setParameter("colorMap", buffers.color, linear)
        highlights.instance.setParameter("texelSize", 0.5f / buffers.bloomWidth, 0.5f / buffers.bloomHeight)
        glow.instance.setParameter("bloomMap", buffers.bloom, trilinear)
        listOf(glow, composite).forEach {
            it.instance.setParameter("bloomTexelSize", 1f / buffers.bloomWidth, 1f / buffers.bloomHeight)
        }
        bind(buffers.color, buffers.glow)
        frame = buffers
    }

    fun render(renderer: Renderer) {
        val buffers = frame ?: return
        if (settings.bloomFactor > 0f) {
            renderer.render(highlights.view.view)
            buffers.bloom.generateMipmaps(engine)
            renderer.render(glow.view.view)
        }
        compose(renderer, buffers.color, buffers.glow)
    }

    fun renderBlack(renderer: Renderer) = compose(renderer, black, black)

    private fun compose(renderer: Renderer, color: Texture, glow: Texture) {
        bind(color, glow)
        renderer.render(composite.view.view)
    }

    private fun bind(color: Texture, glow: Texture) {
        composite.instance.setParameter("colorMap", color, linear)
        composite.instance.setParameter("glowMap", glow, linear)
    }

    fun release() {
        frame?.destroy(engine)
        frame = null
    }

    fun destroy() {
        highlights.destroy()
        glow.destroy()
        composite.destroy()
        release()
        engine.destroyTexture(neutralLut)
        engine.destroyTexture(black)
    }

    private companion object {
        const val SMOOTH_SAMPLES = 4
    }
}

private class FrameBuffers(engine: Engine, width: Int, height: Int, samples: Int) {
    val bloomHeight = BLOOM_HEIGHT
    val bloomWidth = max(BLOOM_HEIGHT * width / height, 1)
    val color = attachment(engine, width, height, 1, Texture.InternalFormat.RGBA16F, Texture.Usage.COLOR_ATTACHMENT)
    val bloom = attachment(
        engine,
        bloomWidth,
        bloomHeight,
        BLOOM_LEVELS,
        Texture.InternalFormat.RGBA16F,
        Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.GEN_MIPMAPPABLE or Texture.Usage.BLIT_SRC or Texture.Usage.BLIT_DST,
    )
    val glow = attachment(
        engine,
        bloomWidth,
        bloomHeight,
        1,
        Texture.InternalFormat.R11F_G11F_B10F,
        Texture.Usage.COLOR_ATTACHMENT,
    )
    val glowTarget: RenderTarget = RenderTarget.Builder().texture(RenderTarget.AttachmentPoint.COLOR, glow).build(engine)
    val sceneTarget: RenderTarget
    val bloomTarget: RenderTarget = RenderTarget.Builder().texture(RenderTarget.AttachmentPoint.COLOR, bloom).build(engine)

    private val depth = Texture.Builder()
        .width(width)
        .height(height)
        .levels(1)
        .sampler(Texture.Sampler.SAMPLER_2D)
        .format(Texture.InternalFormat.DEPTH24)
        .usage(Texture.Usage.DEPTH_ATTACHMENT)
        .build(engine)

    init {
        sceneTarget = RenderTarget.Builder()
            .texture(RenderTarget.AttachmentPoint.COLOR, color)
            .texture(RenderTarget.AttachmentPoint.DEPTH, depth)
            .samples(samples)
            .build(engine)
    }

    fun destroy(engine: Engine) {
        engine.destroyRenderTarget(sceneTarget)
        engine.destroyRenderTarget(bloomTarget)
        engine.destroyRenderTarget(glowTarget)
        listOf(color, depth, bloom, glow).forEach(engine::destroyTexture)
    }

    private fun attachment(
        engine: Engine,
        width: Int,
        height: Int,
        levels: Int,
        format: Texture.InternalFormat,
        usage: Int,
    ): Texture = Texture.Builder()
        .width(width)
        .height(height)
        .levels(levels)
        .sampler(Texture.Sampler.SAMPLER_2D)
        .format(format)
        .usage(usage or Texture.Usage.SAMPLEABLE)
        .build(engine)

    private companion object {
        const val BLOOM_HEIGHT = 256
        const val BLOOM_LEVELS = 6
    }
}

private class FullscreenPass(private val engine: Engine, material: Material) {
    val view = RenderLayer(engine)
    val instance: MaterialInstance = material.createInstance()

    private val quad = EntityManager.get().create()
    private val vertices: VertexBuffer = VertexBuffer.Builder()
        .bufferCount(1)
        .vertexCount(3)
        .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT4, 0, 24)
        .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 16, 24)
        .build(engine)
    private val indices: IndexBuffer = IndexBuffer.Builder()
        .indexCount(3)
        .bufferType(IndexBuffer.Builder.IndexType.USHORT)
        .build(engine)

    init {
        val corners = floatArrayOf(
            -1f, -1f, 0f, 1f, 0f, 0f,
            3f, -1f, 0f, 1f, 2f, 0f,
            -1f, 3f, 0f, 1f, 0f, 2f,
        )
        val vertexData = ByteBuffer.allocateDirect(corners.size * 4).order(ByteOrder.nativeOrder())
        corners.forEach(vertexData::putFloat)
        vertexData.flip()
        vertices.setBufferAt(engine, 0, vertexData)
        val indexData = ByteBuffer.allocateDirect(6).order(ByteOrder.nativeOrder())
        shortArrayOf(0, 1, 2).forEach(indexData::putShort)
        indexData.flip()
        indices.setBuffer(engine, indexData)
        RenderableManager.Builder(1)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertices, indices)
            .material(0, instance)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, quad)
        view.scene.addEntity(quad)
    }

    fun destroy() {
        view.scene.removeEntities(intArrayOf(quad))
        engine.destroyEntity(quad)
        EntityManager.get().destroy(quad)
        engine.destroyVertexBuffer(vertices)
        engine.destroyIndexBuffer(indices)
        engine.destroyMaterialInstance(instance)
        view.destroy()
    }
}
