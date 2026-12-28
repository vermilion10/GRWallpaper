package dev.grwallpaper.render

import android.opengl.Matrix
import dev.grwallpaper.packs.PackEmitter
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

internal class ParticleEmitter(private val source: PackEmitter, seed: Int) {
    private val random = Random(seed)
    private val matrix = source.matrix.toFloatArray()
    private val rigid = FloatArray(9)
    private val scale = FloatArray(3)
    private val shapeMatrix = shapeTransform()
    private val particles = ArrayList<Particle>()
    private val spare = ArrayList<Particle>()
    private val corners = source.mesh?.positions?.toFloatArray() ?: quad(source.render.pivot)
    private val cornerUv = source.mesh?.uv?.toFloatArray() ?: QUAD_UV
    private val cornerColors = source.mesh?.colors?.takeIf { it.size == corners.size / 3 * 4 }?.toFloatArray()
    private val gravityLocal = FloatArray(3)
    private val life = Curve(source.life)
    private val startSpeed = Curve(source.startSpeed)
    private val size = Curve(source.size)
    private val sizeY = source.sizeY?.let(::Curve)
    private val sizeZ = source.sizeZ?.let(::Curve)
    private val rotation = source.rotation.map(::Curve)
    private val color = ColorCurve(source.color)
    private val gravity = Curve(source.gravity)
    private val rate = Curve(source.rate)
    private val sizeOverLife = source.sizeOverLife?.let(::Curve)
    private val sizeYOverLife = source.sizeYOverLife?.let(::Curve)
    private val colorOverLife = source.colorOverLife?.let(::ColorCurve)
    private val spin = source.spin?.map(::Curve)
    private val drift = source.velocity?.map(::Curve)
    private val speedLimit = source.speedLimit?.let(::Curve)
    private val sheetFrame = source.sheet?.let { Curve(it.frame) }
    private val sheetStart = source.sheet?.let { Curve(it.start) }
    private val center = FloatArray(3)
    private val driftStep = FloatArray(3)
    private val radius = cornerRadius()
    private var clock = 0f
    private var pending = 0f
    private var finished = false
    private var keeping = source.keeps != null

    val materialName: String get() = source.material
    val verticesPerParticle: Int get() = corners.size / 3
    val particleLimit: Int get() = source.maxParticles.coerceIn(1, PARTICLE_LIMIT)

    val count: Int get() = particles.size
    val animation: String? get() = source.animation
    val node: String? get() = source.node
    val isLocallyScaled: Boolean get() = source.scaling == SCALE_LOCAL
    val isEmpty: Boolean get() = particles.isEmpty()

    init {
        orient()
        if (source.state == null && source.animation == null) warmUp()
    }

    fun start() {
        spare += particles
        particles.clear()
        clock = -source.delay - START_MARGIN
        pending = 0f
        finished = false
        keeping = source.keeps != null
    }

    fun stop() {
        finished = true
        keeping = false
    }

    fun follow(world: FloatArray, ownScale: FloatArray?) {
        world.copyInto(matrix)
        for (index in MIRRORED) matrix[index] = -matrix[index]
        if (ownScale != null) {
            repeat(3) { axis ->
                val at = axis * 4
                val length = sqrt(matrix[at] * matrix[at] + matrix[at + 1] * matrix[at + 1] + matrix[at + 2] * matrix[at + 2])
                repeat(3) { matrix[at + it] *= ownScale[axis] / max(length, 1e-6f) }
            }
        }
        orient()
    }

    fun play(seconds: Float) = advance(seconds, !finished)

    private fun orient() {
        repeat(3) { axis ->
            val x = matrix[axis * 4]
            val y = matrix[axis * 4 + 1]
            val z = matrix[axis * 4 + 2]
            val length = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
            scale[axis] = length
            rigid[axis * 3] = x / length
            rigid[axis * 3 + 1] = y / length
            rigid[axis * 3 + 2] = z / length
        }
        if (source.worldSpace) {
            gravityLocal[1] = -GRAVITY
        } else {
            repeat(3) { gravityLocal[it] = -GRAVITY * rigid[it * 3 + 1] / scale[it] }
        }
    }

    fun settle(state: Int) {
        if (source.state == null) return
        particles.clear()
        if (source.state == state) warmUp()
    }

    fun advance(seconds: Float, state: Int) {
        advance(seconds, source.state == null || source.state == state)
    }

    private fun warmUp() {
        val warmUp = min(life.longest, MAX_WARM_UP)
        var remaining = warmUp / max(source.speed, 0.01f)
        while (remaining > 0f) {
            advance(WARM_UP_STEP, true)
            remaining -= WARM_UP_STEP
        }
    }

    private fun advance(seconds: Float, emitting: Boolean) {
        val step = seconds * source.speed
        if (emitting) emit(step)
        var index = 0
        while (index < particles.size) {
            val particle = particles[index]
            particle.age += step
            if (keeping && keep(particle)) {
                index++
            } else if (particle.age >= particle.life) {
                spare += particle
                particles[index] = particles.last()
                particles.removeAt(particles.lastIndex)
            } else {
                move(particle, step)
                index++
            }
        }
    }

    private fun keep(particle: Particle): Boolean {
        val (from, to) = source.keeps ?: return false
        val end = particle.life * min(to, LAST_MOMENT)
        if (particle.age < end) return false
        val span = particle.life * (to - from)
        if (span <= 0f) {
            particle.age = end
            return true
        }
        particle.age = particle.life * from + (particle.age - end) % span
        return false
    }

    fun write(target: FloatArray, start: Int, limit: Int, camera: ParticleCamera): Int {
        var cursor = start
        for (index in particles.indices) {
            if (cursor + corners.size / 3 * FLOATS_PER_VERTEX > limit) break
            cursor = write(particles[index], target, cursor, camera)
        }
        return cursor
    }

    private fun emitOnce(step: Float) {
        val previous = clock
        clock += step
        if (clock < 0f) return
        val active = min(clock, source.duration) - max(previous, 0f)
        if (active > 0f) pending += rate.at(clock / source.duration, random.nextFloat()) * active
        val fired = previous..clock
        source.bursts.forEach { burst ->
            val again = burst.time + source.duration
            if (burst.time != previous && burst.time in fired) pending += burst.count
            if (source.loops && again != previous && again in fired) pending += burst.count
        }
        release()
        if (clock < source.duration) return
        if (source.loops) clock -= source.duration else finished = true
    }

    private fun emit(step: Float) {
        if (source.animation != null) return emitOnce(step)
        val previous = clock
        clock += step
        pending += rate.at(random.nextFloat(), random.nextFloat()) * step
        source.bursts.forEach { burst ->
            val fires = (previous == 0f && burst.time == 0f) ||
                (previous < burst.time && clock >= burst.time) ||
                (clock >= source.duration && burst.time <= clock - source.duration)
            if (fires) pending += burst.count
        }
        if (clock >= source.duration) clock -= source.duration
        release()
    }

    private fun release() {
        while (pending >= 1f) {
            pending -= 1f
            if (particles.size >= particleLimit) {
                if (!keeping) continue
                spare += particles.removeAt(0)
            }
            particles += spawn()
        }
    }

    private fun spawn(): Particle {
        val particle = spare.removeLastOrNull() ?: Particle()
        val time = if (source.animation == null) random.nextFloat() else (clock / source.duration).coerceIn(0f, 1f)
        particle.seed = random.nextFloat()
        particle.age = 0f
        particle.life = life.at(time, random.nextFloat()).coerceAtLeast(0.02f)
        particle.size = size.at(time, random.nextFloat())
        particle.sizeY = sizeY?.at(time, random.nextFloat()) ?: particle.size
        particle.sizeZ = sizeZ?.at(time, random.nextFloat()) ?: particle.size
        particle.gravity = gravity.at(time, random.nextFloat())
        repeat(3) { particle.rotation[it] = rotation[it].at(time, random.nextFloat()) }
        val mix = random.nextFloat()
        repeat(4) { particle.color[it] = color.at(time, mix, it) }
        placeOnShape(particle, startSpeed.at(time, random.nextFloat()))
        return particle
    }

    private fun placeOnShape(particle: Particle, speed: Float) {
        val position = particle.position
        val velocity = particle.velocity
        position.fill(0f)
        velocity.fill(0f)
        velocity[2] = 1f
        val shape = source.shape
        when (shape?.type) {
            null -> Unit
            SHAPE_SPHERE, SHAPE_HEMISPHERE -> {
                val z = if (shape.type == SHAPE_HEMISPHERE) random.nextFloat() else random.nextFloat() * 2f - 1f
                val angle = random.nextFloat() * FULL_TURN
                val ring = sqrt(1f - z * z)
                velocity[0] = ring * cos(angle)
                velocity[1] = ring * sin(angle)
                velocity[2] = z
                val radius = shape.radius * spread(shape.thickness, 1f / 3f)
                repeat(3) { position[it] = velocity[it] * radius }
            }
            SHAPE_CONE, SHAPE_CONE_VOLUME -> {
                val angle = random.nextFloat() * FULL_TURN
                val reach = spread(shape.thickness, 0.5f)
                val tilt = Math.toRadians(shape.angle.toDouble()).toFloat() * reach
                velocity[0] = cos(angle) * sin(tilt)
                velocity[1] = sin(angle) * sin(tilt)
                velocity[2] = cos(tilt)
                position[0] = cos(angle) * shape.radius * reach
                position[1] = sin(angle) * shape.radius * reach
                if (shape.type == SHAPE_CONE_VOLUME) {
                    val along = random.nextFloat() * shape.length
                    repeat(3) { position[it] += velocity[it] * along }
                }
            }
            SHAPE_CIRCLE -> {
                val angle = random.nextFloat() * FULL_TURN
                val radius = shape.radius * spread(shape.thickness, 0.5f)
                velocity[0] = cos(angle)
                velocity[1] = sin(angle)
                velocity[2] = 0f
                position[0] = velocity[0] * radius
                position[1] = velocity[1] * radius
            }
            else -> repeat(3) { position[it] = random.nextFloat() - 0.5f }
        }
        if (shape != null) {
            transform(shapeMatrix, position, 1f)
            transform(shapeMatrix, velocity, 0f)
        }
        val length = sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1] + velocity[2] * velocity[2])
        repeat(3) { velocity[it] *= speed / max(length, 1e-6f) }
        if (source.worldSpace) {
            transform(matrix, position, 1f)
            val (x, y, z) = velocity
            repeat(3) { velocity[it] = rigid[it] * x + rigid[3 + it] * y + rigid[6 + it] * z }
        }
    }

    private fun spread(thickness: Float, power: Float): Float {
        val inner = (1f - thickness).pow(1f / power)
        return (inner + (1f - inner) * random.nextFloat()).pow(power)
    }

    private fun move(particle: Particle, step: Float) {
        val progress = particle.age / particle.life
        val velocity = particle.velocity
        repeat(3) { velocity[it] += gravityLocal[it] * particle.gravity * step }
        speedLimit?.let { limit ->
            val speed = sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1] + velocity[2] * velocity[2])
            val allowed = limit.at(progress, particle.seed)
            if (speed > allowed) {
                val kept = (1f - source.dampen).pow(step * DAMPEN_RATE)
                val next = allowed + (speed - allowed) * kept
                repeat(3) { velocity[it] *= next / speed }
            }
        }
        repeat(3) { particle.position[it] += velocity[it] * step }
        drift?.let { extra ->
            repeat(3) { driftStep[it] = extra[it].at(progress, (particle.seed * SEED_STEPS[it]) % 1f) * step }
            when {
                source.worldSpace && !source.velocityInWorld -> repeat(3) {
                    particle.position[it] += rigid[it] * driftStep[0] + rigid[3 + it] * driftStep[1] + rigid[6 + it] * driftStep[2]
                }
                else -> repeat(3) { particle.position[it] += driftStep[it] }
            }
        }
        spin?.let { spin ->
            repeat(3) { particle.rotation[it] += spin[it].at(progress, (particle.seed * SEED_STEPS[it]) % 1f) * step }
        }
    }

    private fun write(particle: Particle, target: FloatArray, start: Int, camera: ParticleCamera): Int {
        val progress = particle.age / particle.life
        val grow = sizeOverLife?.at(progress, particle.seed) ?: 1f
        val growY = sizeYOverLife?.at(progress, particle.seed) ?: grow
        val width = particle.size * grow
        val height = particle.sizeY * growY
        val depth = particle.sizeZ * grow
        particle.position.copyInto(center)
        if (!source.worldSpace) transform(matrix, center, 1f)
        val sizeScale = if (source.scaling == SCALE_SHAPE_ONLY) UNIT_SCALE else scale
        val bounds = radius * max(abs(width), max(abs(height), abs(depth))) * max(sizeScale[0], max(sizeScale[1], sizeScale[2])) * stretch(particle)
        if (!camera.sees(center[0], center[1], center[2], bounds)) return start
        val axes = orientation(particle, camera)
        val red = tinted(particle, progress, 0)
        val green = tinted(particle, progress, 1)
        val blue = tinted(particle, progress, 2)
        val alpha = tinted(particle, progress, 3)
        val frame = source.sheet?.let { sheet ->
            val first = sheetStart?.at(0f, particle.seed) ?: 0f
            val frames = sheet.columns * sheet.rows
            val moment = (first + (sheetFrame?.at((progress * sheet.cycles) % 1f, particle.seed) ?: 0f)) * frames
            moment.toInt().mod(frames)
        } ?: 0
        val columns = source.sheet?.columns ?: 1
        val rows = source.sheet?.rows ?: 1
        val column = frame % columns
        val row = frame / columns
        val scaleX = width * sizeScale[0]
        val scaleY = height * sizeScale[1]
        val scaleZ = depth * sizeScale[2]
        var cursor = start
        var corner = 0
        var vertex = 0
        while (corner < corners.size) {
            val x = corners[corner] * scaleX
            val y = corners[corner + 1] * scaleY
            val z = corners[corner + 2] * scaleZ
            target[cursor] = -(center[0] + axes[0] * x + axes[3] * y + axes[6] * z)
            target[cursor + 1] = center[1] + axes[1] * x + axes[4] * y + axes[7] * z
            target[cursor + 2] = center[2] + axes[2] * x + axes[5] * y + axes[8] * z
            target[cursor + 3] = (column + cornerUv[vertex]) / columns
            target[cursor + 4] = (row + 1f - cornerUv[vertex + 1]) / rows
            target[cursor + 5] = red
            target[cursor + 6] = green
            target[cursor + 7] = blue
            target[cursor + 8] = alpha
            cornerColors?.let { shades ->
                repeat(4) { target[cursor + 5 + it] *= shades[vertex * 2 + it] }
            }
            cursor += FLOATS_PER_VERTEX
            corner += 3
            vertex += 2
        }
        return cursor
    }

    private fun stretch(particle: Particle): Float {
        if (source.render.mode != MODE_STRETCHED) return 1f
        val (x, y, z) = particle.velocity
        val speed = sqrt(x * x + y * y + z * z) * max(scale[0], max(scale[1], scale[2]))
        return max(abs(source.render.lengthScale) + abs(source.render.velocityScale) * speed, 1f)
    }

    private fun cornerRadius(): Float {
        var longest = 0f
        for (index in corners.indices step 3) {
            val x = corners[index]
            val y = corners[index + 1]
            val z = corners[index + 2]
            longest = max(longest, x * x + y * y + z * z)
        }
        return sqrt(longest)
    }

    private fun tinted(particle: Particle, progress: Float, channel: Int): Float {
        val fade = colorOverLife?.at(progress, particle.seed, channel) ?: 1f
        return particle.color[channel] * fade
    }

    private fun orientation(particle: Particle, camera: ParticleCamera): FloatArray {
        if (source.render.mode == MODE_STRETCHED) return stretched(particle, camera)
        val base = when {
            source.render.alignment == ALIGN_LOCAL -> rigid
            source.render.alignment == ALIGN_WORLD -> WORLD_AXES
            else -> camera.axes
        }
        val (rotationX, rotationY, rotationZ) = particle.rotation
        if (source.mesh == null) return turn(base, 0f, 0f, -rotationZ)
        return turn(base, rotationX, rotationY, rotationZ)
    }

    private fun stretched(particle: Particle, camera: ParticleCamera): FloatArray {
        val velocity = particle.velocity.copyOf()
        if (!source.worldSpace) {
            val (x, y, z) = velocity
            repeat(3) { velocity[it] = rigid[it] * x + rigid[3 + it] * y + rigid[6 + it] * z }
        }
        val speed = sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1] + velocity[2] * velocity[2])
        if (speed < 1e-4f) return camera.axes
        val along = FloatArray(3) { velocity[it] / speed }
        val side = normalize(cross(along, floatArrayOf(camera.axes[6], camera.axes[7], camera.axes[8])))
        val length = abs(source.render.lengthScale) + abs(source.render.velocityScale) * speed
        val front = cross(side, along)
        return floatArrayOf(
            along[0] * length, along[1] * length, along[2] * length,
            side[0], side[1], side[2],
            front[0], front[1], front[2],
        )
    }

    private fun turn(base: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val cx = cos(x)
        val sx = sin(x)
        val cy = cos(y)
        val sy = sin(y)
        val cz = cos(z)
        val sz = sin(z)
        val local = floatArrayOf(
            cy * cz + sy * sx * sz, cx * sz, -sy * cz + cy * sx * sz,
            -cy * sz + sy * sx * cz, cx * cz, sy * sz + cy * sx * cz,
            sy * cx, -sx, cy * cx,
        )
        return FloatArray(9) { index ->
            val column = index / 3 * 3
            val row = index % 3
            base[row] * local[column] + base[3 + row] * local[column + 1] + base[6 + row] * local[column + 2]
        }
    }

    private fun shapeTransform(): FloatArray {
        val result = FloatArray(16)
        val shape = source.shape ?: return result
        Matrix.setIdentityM(result, 0)
        Matrix.translateM(result, 0, shape.position[0], shape.position[1], shape.position[2])
        Matrix.rotateM(result, 0, shape.rotation[1], 0f, 1f, 0f)
        Matrix.rotateM(result, 0, shape.rotation[0], 1f, 0f, 0f)
        Matrix.rotateM(result, 0, shape.rotation[2], 0f, 0f, 1f)
        Matrix.scaleM(result, 0, shape.scale[0], shape.scale[1], shape.scale[2])
        return result
    }

    private fun transform(m: FloatArray, vector: FloatArray, w: Float) {
        val (x, y, z) = vector
        repeat(3) { vector[it] = m[it] * x + m[4 + it] * y + m[8 + it] * z + m[12 + it] * w }
    }

    private class Particle {
        val position = FloatArray(3)
        val velocity = FloatArray(3)
        val rotation = FloatArray(3)
        val color = FloatArray(4)
        var seed = 0f
        var age = 0f
        var life = 1f
        var size = 1f
        var sizeY = 1f
        var sizeZ = 1f
        var gravity = 0f
    }

    companion object {
        const val FLOATS_PER_VERTEX = 9

        private const val GRAVITY = 9.81f
        private const val START_MARGIN = 1e-4f
        private const val LAST_MOMENT = 0.9999f
        private const val FULL_TURN = 6.2831855f
        private const val DAMPEN_RATE = 30f
        private const val PARTICLE_LIMIT = 200
        private const val MAX_WARM_UP = 8f
        private const val WARM_UP_STEP = 0.1f
        private const val SHAPE_SPHERE = 0
        private const val SHAPE_HEMISPHERE = 2
        private const val SHAPE_CONE = 4
        private const val SHAPE_CONE_VOLUME = 8
        private const val SHAPE_CIRCLE = 10
        private const val MODE_STRETCHED = 1
        private const val ALIGN_WORLD = 1
        private const val ALIGN_LOCAL = 2
        private const val SCALE_LOCAL = 1
        private const val SCALE_SHAPE_ONLY = 2
        private val MIRRORED = intArrayOf(1, 2, 4, 8, 12)
        private val SEED_STEPS = floatArrayOf(7.31f, 13.7f, 29.3f)
        private val UNIT_SCALE = floatArrayOf(1f, 1f, 1f)
        private val WORLD_AXES = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        private val QUAD = floatArrayOf(
            -0.5f, -0.5f, 0f, 0.5f, -0.5f, 0f, 0.5f, 0.5f, 0f,
            -0.5f, -0.5f, 0f, 0.5f, 0.5f, 0f, -0.5f, 0.5f, 0f,
        )
        private fun quad(pivot: List<Float>) =
            if (pivot.isEmpty()) QUAD else FloatArray(QUAD.size) { QUAD[it] + pivot[it % 3] }

        private val QUAD_UV = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 0f, 1f, 1f, 0f, 1f)
    }
}

internal class ParticleCamera {
    val axes = FloatArray(9)

    private val eye = FloatArray(3)
    private var reach = 0f

    fun update(position: FloatArray, forward: FloatArray, up: FloatArray) {
        eye[0] = -position[0]
        eye[1] = position[1]
        eye[2] = position[2]
        val front = normalize(floatArrayOf(-forward[0], forward[1], forward[2]))
        val side = normalize(cross(floatArrayOf(-up[0], up[1], up[2]), front))
        val top = cross(front, side)
        repeat(3) {
            axes[it] = side[it]
            axes[3 + it] = top[it]
            axes[6 + it] = front[it]
        }
    }

    fun project(verticalFov: Float, aspect: Float) {
        reach = tan(Math.toRadians(verticalFov / 2.0)).toFloat() * sqrt(1f + aspect * aspect)
    }

    fun seeEverything() {
        reach = UNLIMITED_REACH
    }

    fun sees(x: Float, y: Float, z: Float, radius: Float): Boolean {
        val dx = x - eye[0]
        val dy = y - eye[1]
        val dz = z - eye[2]
        val depth = dx * axes[6] + dy * axes[7] + dz * axes[8]
        if (depth < -radius) return false
        val lateral = sqrt(max(dx * dx + dy * dy + dz * dz - depth * depth, 0f))
        return lateral <= max(depth, 0f) * reach + radius * sqrt(1f + reach * reach)
    }

    private companion object {
        const val UNLIMITED_REACH = 1000f
    }
}
