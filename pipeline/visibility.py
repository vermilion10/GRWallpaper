import sys
import numpy as np

WIDTH = 8192
HEIGHT = 4096
WIDEST_ASPECT = 2.4
HORIZONTAL_TILT = 27.0
VERTICAL_TILT = 15.0
WIDEST_ANGLE = 80.0
MARGIN = 1.06
JITTERS = ((0.0, 0.0), (0.5, 0.25), (-0.25, 0.5), (-0.5, -0.5))
SWAYS = (0.0, 0.5, 1.0)
DEPTH_SLACK = 1e-4
CLOSER = 0.997
NEAR_ALLOWANCE = 3.0
FAR_ALLOWANCE = 4.0
VERTEX_SHADER = """
#version 430
in vec3 position;
in float number;
uniform vec4 lens;
uniform vec2 shift;
uniform float slack;
uniform float closer;
flat out int triangle;
out vec3 place;
void main() {
    float depth = -position.z * closer;
    place = position;
    gl_Position = vec4(position.xy * closer / lens.xy + shift * depth, lens.z * depth + lens.w - slack * depth, depth);
    gl_PointSize = 2.0;
    triangle = int(number);
}
"""
DEPTH_SHADER = """
#version 430
uniform vec2 span;
in vec3 place;
void main() { if (-place.z < span.x || length(place) > span.y) discard; }
"""
MARK_SHADER = """
#version 430
layout(early_fragment_tests) in;
layout(std430, binding = 0) buffer Seen { int seen[]; };
flat in int triangle;
void main() { seen[triangle] = 1; }
"""


def turned(axis, angle):
    cosine, sine = np.cos(angle), np.sin(angle)
    first, second = [other for other in range(3) if other != axis]
    turn = np.eye(3)
    turn[[first, second], [first, second]] = cosine
    turn[first, second], turn[second, first] = -sine, sine
    return turn


def reach(camera):
    yaw = np.radians(camera["gyroHorizontal"] * HORIZONTAL_TILT)
    pitch = np.radians(camera["gyroVertical"] * VERTICAL_TILT)
    height = np.tan(np.radians(camera["fov"] / 2))
    corners = np.array([[x * height * WIDEST_ASPECT, y * height, -1.0] for x in (-1, 1) for y in (-1, 1)])
    views = [corners @ (turned(1, yaw * h) @ turned(0, pitch * v)).T for h in (-1, 1) for v in (-1, 1)]
    seen = np.concatenate(views)
    limit = np.tan(np.radians(WIDEST_ANGLE))
    ahead = np.maximum(-seen[:, 2], 1e-3)
    return [MARGIN * min(np.max(np.abs(seen[:, axis]) / ahead), limit) for axis in (0, 1)]


def basis(camera):
    back = -np.array(camera["forward"], dtype=np.float64)
    back /= np.linalg.norm(back)
    right = np.cross(camera["up"], back)
    right /= np.linalg.norm(right)
    return np.stack([right, np.cross(back, right), back])


def reflect(points, plane):
    normal = np.array(plane[:3])
    return points - 2 * (points @ normal + plane[3])[..., None] * normal


class Marker:
    def __init__(self, camera, count):
        import moderngl

        self.gl = moderngl
        self.context = moderngl.create_standalone_context(require=430)
        self.camera = camera
        self.turn = basis(camera)
        self.target = self.context.framebuffer(
            color_attachments=[self.context.renderbuffer((WIDTH, HEIGHT), 1)],
            depth_attachment=self.context.depth_renderbuffer((WIDTH, HEIGHT)),
        )
        self.depth = self.context.program(vertex_shader=VERTEX_SHADER, fragment_shader=DEPTH_SHADER)
        self.mark = self.context.program(vertex_shader=VERTEX_SHADER, fragment_shader=MARK_SHADER)
        self.seen = self.context.buffer(np.zeros(count, dtype="<i4").tobytes())
        self.seen.bind_to_storage_buffer(0)
        near, far = camera["near"] / NEAR_ALLOWANCE, camera["far"] * FAR_ALLOWANCE
        lens = (*reach(camera), (far + near) / (far - near), -2 * far * near / (far - near))
        for program in (self.depth, self.mark):
            program["lens"] = lens
        self.depth["span"] = (camera["near"] * NEAR_ALLOWANCE, camera["far"])
        self.depth["slack"], self.depth["closer"] = 0.0, 1.0
        self.mark["slack"], self.mark["closer"] = DEPTH_SLACK, CLOSER

    def facing(self, triangles, flipped):
        edges = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
        toward = np.einsum("ij,ij->i", edges, triangles[:, 0]) < 0
        return toward ^ flipped

    def show(self, triangles, both_sides, flipped, solid, swaying, sway, numbers):
        local = (triangles - np.array(self.camera["position"])) @ self.turn.T
        drawn = both_sides | self.facing(local, flipped)
        self.target.use()
        self.context.enable(self.gl.DEPTH_TEST | self.gl.PROGRAM_POINT_SIZE)
        self.context.depth_func = "<="
        blocking = self.corners(local, numbers, drawn & solid)
        still = drawn & ~swaying
        marks = [(self.corners(local, numbers, still), self.gl.TRIANGLES), (self.centers(local, numbers, still), self.gl.POINTS)]
        push = sway @ self.turn.T
        for amount in SWAYS if swaying.any() else ():
            moved = local + push * amount
            marks.append((self.corners(moved, numbers, swaying), self.gl.TRIANGLES))
            marks.append((self.centers(moved, numbers, swaying), self.gl.POINTS))
        for x, y in JITTERS:
            self.target.depth_mask = True
            self.target.clear(depth=1.0)
            for program in (self.depth, self.mark):
                program["shift"] = (2 * x / WIDTH, 2 * y / HEIGHT)
            self.draw(self.depth, blocking, self.gl.TRIANGLES)
            self.target.depth_mask = False
            for corners, mode in marks:
                self.draw(self.mark, corners, mode)
        self.context.finish()

    def corners(self, triangles, numbers, chosen):
        return np.concatenate([triangles[chosen].reshape(-1, 3), np.repeat(numbers[chosen], 3)[:, None]], axis=1)

    def centers(self, triangles, numbers, chosen):
        return np.concatenate([triangles[chosen].mean(1), numbers[chosen][:, None]], axis=1)

    def draw(self, program, corners, mode):
        if len(corners) == 0:
            return
        buffer = self.context.buffer(corners.astype("<f4").tobytes())
        layout = "3f 1f" if "number" in program else "3f 4x"
        names = ("position", "number") if "number" in program else ("position",)
        array = self.context.vertex_array(program, [(buffer, layout, *names)])
        array.render(mode)
        array.release()
        buffer.release()

    def result(self):
        return np.frombuffer(self.seen.read(), dtype="<i4") > 0


def visible(camera, triangles, both_sides, flipped, solid, swaying, sway, planes):
    try:
        marker = Marker(camera, len(triangles))
    except Exception as error:
        print(f"Hidden geometry kept, OpenGL 4.3 is not available: {error}", file=sys.stderr)
        return None
    marker.show(triangles, both_sides, flipped, solid, swaying, sway, np.arange(len(triangles)))
    for plane in planes:
        height = triangles @ np.array(plane[:3]) + plane[3]
        chosen = np.nonzero((height > 0).any(1))[0]
        marker.show(
            reflect(triangles[chosen], plane), both_sides[chosen], ~flipped[chosen],
            solid[chosen] & (height[chosen] > 0).all(1), swaying[chosen], sway[chosen], chosen,
        )
    return marker.result()
