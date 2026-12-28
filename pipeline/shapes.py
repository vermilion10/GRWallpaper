import numpy as np

SPHERE = 10207
PLANE = 10209
QUAD = 10210
SPHERE_COLUMNS = 14
SPHERE_ROWS = 6


def plane():
    positions = np.array([[5, 0, 5], [-5, 0, 5], [5, 0, -5], [-5, 0, -5]], dtype=np.float64)
    normals = np.tile([0.0, 1.0, 0.0], (4, 1))
    uv = np.array([[0, 0], [1, 0], [0, 1], [1, 1]], dtype=np.float64)
    return positions, normals, uv, np.array([[0, 2, 1], [1, 2, 3]])


def quad():
    positions = np.array([[-0.5, -0.5, 0], [0.5, -0.5, 0], [-0.5, 0.5, 0], [0.5, 0.5, 0]], dtype=np.float64)
    normals = np.tile([0.0, 0.0, -1.0], (4, 1))
    return positions, normals, positions[:, :2] + 0.5, np.array([[0, 3, 1], [3, 0, 2]])


def sphere():
    u, v = np.meshgrid(np.linspace(0, 1, SPHERE_COLUMNS + 1), np.linspace(0, 1, SPHERE_ROWS + 1))
    uv = np.stack([u.ravel(), v.ravel()], axis=1)
    around, up = uv[:, 0] * 2 * np.pi, (uv[:, 1] - 0.5) * np.pi
    normals = np.stack([np.cos(up) * np.cos(around), np.sin(up), np.cos(up) * np.sin(around)], axis=1)
    corner = (np.arange(SPHERE_ROWS)[:, None] * (SPHERE_COLUMNS + 1) + np.arange(SPHERE_COLUMNS)).ravel()
    above = corner + SPHERE_COLUMNS + 1
    triangles = np.concatenate([np.stack([corner, above, corner + 1], axis=1), np.stack([corner + 1, above, above + 1], axis=1)])
    sides = normals[triangles]
    area = np.linalg.norm(np.cross(sides[:, 1] - sides[:, 0], sides[:, 2] - sides[:, 0]), axis=1)
    return normals * 0.5, normals, uv, triangles[area > 1e-9]


BUILDERS = {SPHERE: sphere, PLANE: plane, QUAD: quad}


def built_in(pointer):
    if pointer.m_PathID not in BUILDERS or not pointer.m_FileID:
        return None
    source = pointer.assetsfile.externals[pointer.m_FileID - 1].path
    return BUILDERS[pointer.m_PathID]() if source.lower().endswith("unity default resources") else None
