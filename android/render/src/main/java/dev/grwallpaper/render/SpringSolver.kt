package dev.grwallpaper.render

import dev.grwallpaper.packs.SpringBone
import dev.grwallpaper.packs.SpringCollider
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

internal class ColliderShape(private val source: SpringCollider) {
    private val start = FloatArray(3)
    private val end = FloatArray(3)
    private var radius = 0f

    fun place(world: FloatArray) {
        radius = source.radius * scaleOf(world)
        val half = max(source.height / 2f - source.radius, 0f)
        val offset = FloatArray(3) { source.center[it] }
        offset[source.axis] -= half
        transformPoint(world, offset, start)
        offset[source.axis] += 2f * half
        transformPoint(world, offset, end)
    }

    fun resolve(point: FloatArray, at: Int, margin: Float) {
        var along = 0f
        var span = 0f
        repeat(3) {
            val direction = end[it] - start[it]
            along += (point[at + it] - start[it]) * direction
            span += direction * direction
        }
        val place = if (span > 0f) (along / span).coerceIn(0f, 1f) else 0f
        var squared = 0f
        repeat(3) {
            val offset = point[at + it] - lerp(start[it], end[it], place)
            squared += offset * offset
        }
        val limit = if (source.inside) radius - margin else radius + margin
        val distance = sqrt(squared)
        if (distance == 0f || limit <= 0f || (distance > limit) != source.inside) return
        repeat(3) {
            val center = lerp(start[it], end[it], place)
            point[at + it] = center + (point[at + it] - center) * (limit / distance)
        }
    }
}

internal class SpringSolver(private val bones: List<SpringBone>) {
    val worlds = Array(bones.size) { FloatArray(16) }
    val locals = Array(bones.size) { FloatArray(16) }

    private val points = FloatArray(bones.size * 3)
    private val previous = FloatArray(bones.size * 3)
    private val solved = FloatArray(16)
    private val single = BooleanArray(bones.size) { parent -> bones.count { it.parent == parent } == 1 }
    private var settled = false

    fun reset() {
        settled = false
    }

    fun step(colliders: List<ColliderShape>, force: FloatArray) {
        if (!settled) settle()
        repeat(3) {
            points[it] = worlds[0][12 + it]
            previous[it] = points[it]
        }
        for (index in 1 until bones.size) {
            val keep = 1f - bones[index].damping
            repeat(3) {
                val at = index * 3 + it
                val velocity = points[at] - previous[at]
                previous[at] = points[at]
                points[at] += velocity * keep + force[it]
            }
        }
        for (index in 1 until bones.size) constrain(index, colliders)
    }

    fun solveLocals(root: FloatArray) {
        if (!settled) return
        val parents = Array(bones.size) { root }
        for (index in bones.indices) {
            val bone = bones[index]
            if (bone.parent >= 0) parents[index] = worlds[bone.parent]
            val child = if (single[index]) bones.indexOfFirst { it.parent == index } else -1
            if (child >= 0) aim(index, child, parents[index])
            multiplyMatrix(parents[index], locals[index], solved)
            solved.copyInto(worlds[index])
        }
    }

    private fun settle() {
        settled = true
        for (index in bones.indices) repeat(3) {
            points[index * 3 + it] = worlds[index][12 + it]
            previous[index * 3 + it] = points[index * 3 + it]
        }
    }

    private fun constrain(index: Int, colliders: List<ColliderShape>) {
        val bone = bones[index]
        val at = index * 3
        val parentAt = bone.parent * 3
        val parent = worlds[bone.parent]
        val world = worlds[index]
        val length = distance(world[12] - parent[12], world[13] - parent[13], world[14] - parent[14])
        var gap = 0f
        repeat(3) {
            val rest = points[parentAt + it] + world[12 + it] - parent[12 + it]
            points[at + it] += (rest - points[at + it]) * bone.elasticity
            gap += (rest - points[at + it]) * (rest - points[at + it])
        }
        gap = sqrt(gap)
        val reach = length * (1f - bone.stiffness) * 2f
        if (bone.stiffness > 0f && gap > reach) repeat(3) {
            val rest = points[parentAt + it] + world[12 + it] - parent[12 + it]
            points[at + it] += (rest - points[at + it]) * ((gap - reach) / gap)
        }
        val margin = bone.radius * scaleOf(world)
        colliders.forEach { it.resolve(points, at, margin) }
        val current = distance(
            points[at] - points[parentAt],
            points[at + 1] - points[parentAt + 1],
            points[at + 2] - points[parentAt + 2],
        )
        if (current > 0f) repeat(3) {
            points[at + it] = points[parentAt + it] + (points[at + it] - points[parentAt + it]) * (length / current)
        }
    }

    private fun aim(index: Int, child: Int, parent: FloatArray) {
        val local = locals[index]
        val offset = locals[child]
        val from = FloatArray(3) { local[it] * offset[12] + local[4 + it] * offset[13] + local[8 + it] * offset[14] }
        val wanted = FloatArray(3) { points[child * 3 + it] - points[index * 3 + it] }
        val to = FloatArray(3) { parent[it * 4] * wanted[0] + parent[it * 4 + 1] * wanted[1] + parent[it * 4 + 2] * wanted[2] }
        val start = normalize(from)
        val end = normalize(to)
        val axis = cross(start, end)
        val cosine = start[0] * end[0] + start[1] * end[1] + start[2] * end[2]
        if (cosine < -0.9999f) return
        val factor = 1f / (1f + cosine)
        for (column in 0..2) {
            val at = column * 4
            val vector = floatArrayOf(local[at], local[at + 1], local[at + 2])
            val turned = cross(axis, vector)
            val along = (axis[0] * vector[0] + axis[1] * vector[1] + axis[2] * vector[2]) * factor
            repeat(3) { local[at + it] = vector[it] * cosine + turned[it] + axis[it] * along }
        }
    }
}

private fun distance(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)

private fun scaleOf(matrix: FloatArray) = abs(distance(matrix[0], matrix[1], matrix[2]))

private fun transformPoint(matrix: FloatArray, point: FloatArray, target: FloatArray) = repeat(3) {
    target[it] = matrix[it] * point[0] + matrix[4 + it] * point[1] + matrix[8 + it] * point[2] + matrix[12 + it]
}

private fun multiplyMatrix(a: FloatArray, b: FloatArray, target: FloatArray) {
    for (column in 0..3) for (row in 0..3) {
        var sum = 0f
        repeat(4) { sum += a[it * 4 + row] * b[column * 4 + it] }
        target[column * 4 + row] = sum
    }
}
