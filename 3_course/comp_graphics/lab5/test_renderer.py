import json
import unittest
from pathlib import Path

import numpy as np
from embreex.rtcore_scene import EmbreeScene

from renderer import EPS, direct_light, display_rgb, intersect, load_scene, render, scene_from_data


class RendererTests(unittest.TestCase):
    def setUp(self):
        self.scene = load_scene(Path(__file__).with_name("scene.json"))

    def test_triangle_counts_and_ray_limit(self):
        self.assertEqual([len(m.vertex) for m in self.scene.meshes], [2, 12, 12, 288])
        origins = np.array([[3., 2., 0.], [3., 2., 0.]])
        directions = np.array([[0., -1., 0.], [0., -1., 0.]])
        distance, objects, normals = intersect(self.scene, origins, directions, [3., 1.])
        np.testing.assert_allclose(distance, [2., 1.])
        np.testing.assert_equal(objects, [0, -1])
        np.testing.assert_equal(normals[0], [0, 1, 0])

    def test_embree_uses_nearest_mesh_and_open_ray_interval(self):
        origins = np.array([[3., 2., 0.], [3., -2., 0.], [3., EPS, 0.],
                            [-1.25, 3., 0.25]])
        directions = np.array([[0., -1., 0.], [0., 1., 0.], [0., -1., 0.],
                               [0., -1., 0.]])
        distance, objects, normals = intersect(self.scene, origins, directions,
                                               [2., np.inf, np.inf, np.inf])
        np.testing.assert_equal(distance[:3], [2., 2., np.inf])
        np.testing.assert_allclose(distance[3], 1.64)
        np.testing.assert_equal(objects, [-1, 0, -1, 1])
        np.testing.assert_equal(normals[1], [0, -1, 0])
        self.assertIsInstance(getattr(self.scene, "acceleration", None), EmbreeScene)

    def test_face_before_ray_interval_does_not_hide_farther_face(self):
        data = json.loads(Path(__file__).with_name("scene.json").read_text())
        cube = data["objects"][1]
        cube.update(center=[8, 2, 0], size=2)
        data["objects"] = [cube]
        scene = scene_from_data(data)
        offsets = np.array([0.8, 1.2]) * EPS
        origins = np.column_stack((7 - offsets, [2., 2.], [0., 0.]))
        distance, objects, _ = intersect(scene, origins, np.array([[1., 0., 0.]] * 2))
        np.testing.assert_equal(objects, [0, 0])
        np.testing.assert_allclose(distance, [2 + offsets[0], offsets[1]])

    def test_shadow_and_analytic_lambert_value(self):
        points = np.array([[0., 0., 0.], [2.5, 0., 2.]])
        normals = np.array([[0., 1., 0.], [0., 1., 0.]])
        diffuse = np.full((2, 3), 0.55)
        warm, cold = self.scene.lights

        for lamp, shadow in [(warm, True), (cold, False)]:
            self.scene.lights = [lamp]
            measured = direct_light(self.scene, points, normals, normals,
                                    diffuse, np.zeros(2), np.ones(2))
            expected = []
            for point in points:
                delta = lamp.position - point
                distance = np.linalg.norm(delta)
                expected.append(lamp.intensity * 0.55 / np.pi
                                * delta[1] * np.dot(-delta, lamp.axis) / distance**4)
            if shadow:
                expected[0] = np.zeros(3)
            np.testing.assert_allclose(measured, expected, atol=1e-12)

    def test_linear_light_scaling_through_paths(self):
        first = render(self.scene, 48, 40, 3)
        for light in self.scene.lights:
            light.intensity *= 2
        second = render(self.scene, 48, 40, 3)
        self.assertTrue(np.isfinite(first).all())
        self.assertGreater(first.max(), 0)
        np.testing.assert_allclose(second, 2 * first, atol=1e-12)

    def test_clip_and_gamma(self):
        rgb = display_rgb(np.array([[[0., 0.25, 2.]]]), 1.)
        np.testing.assert_equal(rgb, [[[0, 136, 255]]])


if __name__ == "__main__":
    unittest.main()
