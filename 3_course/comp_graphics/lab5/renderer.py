"""Обратная трассировка путей для треугольной сцены в линейном RGB."""

import json
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from embreex.mesh_construction import TriangleMesh
from embreex.rtcore_scene import EmbreeScene


EPS = 1e-6


def dot(a, b):
    return np.sum(a * b, axis=-1)


def unit(v):
    length = np.linalg.norm(v, axis=-1, keepdims=True)
    return v / np.maximum(length, 1e-15)


def triangles(obj):
    """Строит массив с формой [треугольник, вершина, координата]."""
    center = np.asarray(obj["center"], dtype=float)
    kind = obj["type"]
    if kind == "floor":
        x, z = np.asarray(obj["size"]) / 2
        if min(x, z) <= 0:
            raise ValueError("Размеры пола должны быть положительными")
        vertices = [(-x, 0, -z), (-x, 0, z), (x, 0, z), (x, 0, -z)]
        faces = [(0, 1, 2), (0, 2, 3)]
    elif kind == "cube":
        s = obj["size"] / 2
        if s <= 0:
            raise ValueError("Размер куба должен быть положительным")
        vertices = [(-s, -s, -s), (s, -s, -s), (s, s, -s), (-s, s, -s),
                    (-s, -s, s), (s, -s, s), (s, s, s), (-s, s, s)]
        faces = []
        for a, b, c, d in [(0, 3, 2, 1), (4, 5, 6, 7), (0, 4, 7, 3),
                           (1, 2, 6, 5), (0, 1, 5, 4), (3, 7, 6, 2)]:
            faces.extend([(a, b, c), (a, c, d)])
    elif kind == "sphere":
        radius, rings, sides = obj["radius"], 10, 16
        if radius <= 0:
            raise ValueError("Радиус шара должен быть положительным")
        vertices = [(0, radius, 0)]
        for row in range(1, rings):
            theta = np.pi * row / rings
            for col in range(sides):
                phi = 2 * np.pi * col / sides
                vertices.append(tuple(radius * np.array([
                    np.sin(theta) * np.cos(phi), np.cos(theta), np.sin(theta) * np.sin(phi)
                ])))
        south = len(vertices)
        vertices.append((0, -radius, 0))
        faces = []
        for col in range(sides):
            next_col = (col + 1) % sides
            faces.append((0, 1 + next_col, 1 + col))
            for row in range(rings - 2):
                a = 1 + row * sides + col
                b = 1 + row * sides + next_col
                faces.extend([(a, b, a + sides), (b, b + sides, a + sides)])
            start = south - sides
            faces.append((start + col, start + next_col, south))
    else:
        raise ValueError(f"Неизвестный тип объекта: {kind}")
    return np.asarray(vertices, dtype=float)[faces, :] + center


@dataclass
class Mesh:
    vertex: np.ndarray
    normals: np.ndarray
    diffuse: np.ndarray
    gloss: float
    exponent: float
    mirror: float


@dataclass
class Light:
    position: np.ndarray
    axis: np.ndarray
    intensity: np.ndarray


@dataclass
class Scene:
    position: np.ndarray
    forward: np.ndarray
    right: np.ndarray
    up: np.ndarray
    fov: float
    width: int
    height: int
    samples: int
    normalization: float
    meshes: list[Mesh]
    lights: list[Light]
    acceleration: EmbreeScene


def vector(values):
    result = np.asarray(values, dtype=float)
    if result.shape != (3,) or not np.isfinite(result).all():
        raise ValueError("Ожидаются три конечные компоненты")
    return result


def load_scene(path: Path):
    return parse_scene(path.read_text(encoding="utf-8"))


def parse_scene(source):
    return scene_from_data(json.loads(source))


def scene_from_data(data):
    width, height, samples = data["width"], data["height"], data["samples"]
    if any(type(n) is not int or not 500 <= n <= 1000 for n in (width, height)):
        raise ValueError("Разрешение по каждой стороне должно быть от 500 до 1000")
    if type(samples) is not int or samples < 1:
        raise ValueError("Число путей на пиксель должно быть положительным целым")
    normalization = float(data["normalization"])
    if not np.isfinite(normalization) or normalization <= 0:
        raise ValueError("Масштаб яркости должен быть положительным")

    camera = data["camera"]
    position = vector(camera["position"])
    forward = unit(vector(camera["target"]) - position)
    right = unit(np.cross(forward, [0, 1, 0]))
    up = np.cross(right, forward)
    fov = float(camera["fov"])
    if np.linalg.norm(up) < 0.99 or not 0 < fov < 180:
        raise ValueError("Укажите угол обзора (0–180°) и ненулевое, невертикальное направление")

    meshes = []
    acceleration = EmbreeScene()
    for obj in data["objects"]:
        center = vector(obj["center"])
        vertices = triangles(obj)
        edge1 = vertices[:, 1] - vertices[:, 0]
        edge2 = vertices[:, 2] - vertices[:, 0]
        radius = np.linalg.norm(vertices - center, axis=-1).max()
        if not np.isfinite(radius):
            raise ValueError("Размер объекта должен быть конечным")
        diffuse = vector(obj["diffuse"])
        gloss = float(obj.get("gloss", 0))
        exponent = float(obj.get("exponent", 20))
        mirror = float(obj.get("mirror", 0))
        if (np.any(diffuse < 0) or np.any(diffuse + gloss + mirror > 1)
                or not 0 <= gloss <= 1 or not 0 <= mirror <= 1
                or not np.isfinite(exponent) or exponent <= 0):
            raise ValueError("Проверьте коэффициенты материала и степень блика")
        # Embree выдаёт последовательные geomID в порядке добавления сеток.
        TriangleMesh(acceleration, vertices)
        meshes.append(Mesh(vertices[:, 0], unit(np.cross(edge1, edge2)),
                           diffuse, gloss, exponent, mirror))

    lights = []
    for lamp in data["lights"]:
        origin = vector(lamp["position"])
        axis = unit(vector(lamp["target"]) - origin)
        color = vector(lamp["color"])
        intensity = float(lamp["intensity"])
        if (np.linalg.norm(axis) < 0.99 or np.any(color < 0) or np.any(color > 1)
                or not np.isfinite(intensity) or intensity < 0):
            raise ValueError("Проверьте направление, цвет и силу источника")
        lights.append(Light(origin, axis, color * intensity))
    return Scene(position, forward, right, up, fov, width, height,
                 samples, normalization, meshes, lights, acceleration)


def intersect(scene, origins, directions, limit=np.inf):
    """Ближайшее пересечение на интервале (EPS, limit), включая теневые лучи."""
    distance = np.broadcast_to(limit, (len(origins),)).astype(float).copy()
    objects = np.full(len(origins), -1)
    normals = np.zeros_like(origins, dtype=float)
    # Обёртка Embree начинает луч при t=0. Сдвигаем начало за нижнюю границу.
    near = np.nextafter(EPS, np.inf)
    shifted = origins + near * directions
    starts = shifted.astype(np.float32)
    directions32 = directions.astype(np.float32)
    # При переводе в float32 округляем по ходу луча, чтобы не вернуть слишком близкую грань.
    ahead = np.copysign(np.float32(np.inf), directions32)
    np.nextafter(starts, ahead, out=starts, where=(shifted - starts) * directions > 0)
    hits = scene.acceleration.run(starts, directions32, output=True)
    geometry = hits["geomID"]
    for index, mesh in enumerate(scene.meshes):
        candidates = np.flatnonzero(geometry == index)
        face = hits["primID"][candidates]
        normal = mesh.normals[face]
        # Уточняем t по плоскости найденной грани в float64 перед проверкой limit.
        numerator = dot(mesh.vertex[face] - origins[candidates], normal)
        denominator = dot(directions[candidates], normal)
        t = np.divide(numerator, denominator, out=np.full_like(numerator, np.inf),
                      where=denominator != 0)
        valid = (t > EPS) & (t < distance[candidates])
        hit = candidates[valid]
        distance[hit] = t[valid]
        objects[hit] = index
        normals[hit] = normal[valid]
    # Сетки двусторонние. Для расчёта берём нормаль к видимой стороне.
    normals[dot(normals, directions) > 0] *= -1
    return distance, objects, normals


def brdf(diffuse, gloss, exponent, normal, light, view):
    half = unit(light + view)
    highlight = np.maximum(dot(normal, half), 0) ** exponent
    # Интеграл степени косинуса по полусфере h равен 2*pi/(n+1).
    # При переходе от h к направлению света якобиан не превышает 4.
    glossy = gloss * (exponent + 1) / (8 * np.pi) * highlight
    return diffuse / np.pi + glossy[:, None]


def direct_light(scene, points, normals, view, diffuse, gloss, exponent):
    result = np.zeros_like(points)
    for light in scene.lights:
        if not np.any(light.intensity):
            continue
        to_light = light.position - points
        distance2 = dot(to_light, to_light)
        direction = unit(to_light)
        cosine = dot(normals, direction)
        emission = -dot(direction, light.axis)
        lit = np.flatnonzero((cosine > 0) & (emission > 0) & (distance2 > EPS**2))
        if not lit.size:
            continue
        shadow_origins = points[lit] + EPS * normals[lit]
        shadow_delta = light.position - shadow_origins
        _, blockers, _ = intersect(scene, shadow_origins, unit(shadow_delta),
                                   np.linalg.norm(shadow_delta, axis=1))
        visible = lit[blockers == -1]
        factor = cosine[visible] * emission[visible] / distance2[visible]
        reflection = brdf(diffuse[visible], gloss[visible], exponent[visible],
                          normals[visible], direction[visible], view[visible])
        result[visible] += factor[:, None] * light.intensity * reflection
    return result


def trace(scene, origins, directions, rng):
    color = np.zeros_like(origins)
    weight = np.ones_like(origins)
    paths = np.arange(len(origins))
    for bounce in range(2):  # Первое пересечение и один вторичный отскок.
        distance, objects, normals = intersect(scene, origins, directions)
        hit = objects >= 0
        if not hit.any():
            break
        paths, weight = paths[hit], weight[hit]
        normals, directions, objects = normals[hit], directions[hit], objects[hit]
        points = origins[hit] + distance[hit, None] * directions
        diffuse = np.array([mesh.diffuse for mesh in scene.meshes])[objects]
        gloss = np.array([mesh.gloss for mesh in scene.meshes])[objects]
        exponent = np.array([mesh.exponent for mesh in scene.meshes])[objects]
        mirror = np.array([mesh.mirror for mesh in scene.meshes])[objects]
        color[paths] += weight * direct_light(scene, points, normals, -directions,
                                              diffuse, gloss, exponent)
        if bounce == 1:
            break

        # Зеркальное и непрерывное отражение: выбираем одно и делим на его вероятность.
        has_local = np.any(diffuse > 0, axis=1) | (gloss > 0)
        p_mirror = np.where(mirror > 0, np.where(has_local, 0.5, 1), 0)
        specular = rng.random(len(paths)) < p_mirror
        reflected = directions - 2 * dot(directions, normals)[:, None] * normals
        weight[specular] *= (mirror[specular] / p_mirror[specular])[:, None]

        # Для остальных путей выбираем полусферу с плотностью cos(theta)/pi.
        local = ~specular
        n = normals[local]
        r = np.sqrt(rng.random(len(n)))
        phi = 2 * np.pi * rng.random(len(n))
        axis = np.where((np.abs(n[:, 1]) < 0.9)[:, None], [0, 1, 0], [1, 0, 0])
        tangent = unit(np.cross(axis, n))
        outgoing = (r * np.cos(phi))[:, None] * tangent
        outgoing += (r * np.sin(phi))[:, None] * np.cross(n, tangent)
        outgoing += np.sqrt(1 - r**2)[:, None] * n
        reflected[local] = outgoing
        reflection = brdf(diffuse[local], gloss[local], exponent[local],
                          n, outgoing, -directions[local])
        weight[local] *= reflection * (np.pi / (1 - p_mirror[local]))[:, None]
        active = np.any(weight > 0, axis=1)
        origins = (points + EPS * normals)[active]
        directions, weight, paths = reflected[active], weight[active], paths[active]
    return color


def render(scene, width, height, samples, progress=None):
    """Возвращает абсолютные значения RGB без нормировки и гаммы."""
    rng = np.random.default_rng(5)
    image = np.zeros((width * height, 3))
    scale = np.tan(np.radians(scene.fov / 2))
    for start in range(0, len(image), 1024):
        stop = min(start + 1024, len(image))
        pixel = np.arange(start, stop)
        origins = np.broadcast_to(scene.position, (len(pixel), 3))
        for _ in range(samples):
            jitter = rng.random((2, len(pixel))) if samples > 1 else (0.5, 0.5)
            x = (2 * (pixel % width + jitter[0]) / width - 1) * scale * width / height
            y = (1 - 2 * (pixel // width + jitter[1]) / height) * scale
            directions = unit(scene.forward + x[:, None] * scene.right + y[:, None] * scene.up)
            image[start:stop] += trace(scene, origins, directions, rng)
        if progress:
            progress(stop / len(image))
    return image.reshape(height, width, 3) / samples


def display_rgb(absolute, normalization):
    relative = np.clip(absolute / normalization, 0, 1)
    return np.rint(255 * relative ** (1 / 2.2)).astype(np.uint8)
