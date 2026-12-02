#!/usr/bin/env python3
"""Геометрия, спектр D65 и преобразования CIE для белой сферы."""

from __future__ import annotations

import math
from dataclasses import dataclass
from pathlib import Path

import numpy as np

ILLUMINANT_NAMES = ('D50', 'D65', 'D75', 'RED', 'BLUE')
MAX_REFLECTANCE_TILT_PCT = 100
SPHERE_COLORS = {'white': 'Белый', 'orange': 'Оранжевый', 'red': 'Красный', 'blue': 'Синий'}
SPHERE_SPECTRA = {'regular': 'Обычный', 'narrow': 'Узкий'}


def load_illuminant(name, wavelengths):
    """Таблица CIE или модельный цветной спектр из локального CSV."""
    if name not in ILLUMINANT_NAMES:
        raise ValueError(f'Неизвестный спектр {name}; доступны {", ".join(ILLUMINANT_NAMES)}')
    path = Path(__file__).parent/'data'/'illuminants'/f'{name}.csv'
    table = np.loadtxt(path, delimiter=',')
    # В официальных таблицах шаг 1 или 5 нм. Выбираем отсчеты 380, 390, ..., 780.
    selected = table[np.isin(table[:, 0], wavelengths)]
    if not np.array_equal(selected[:, 0], wavelengths):
        raise ValueError('В таблице источника нет всех требуемых длин волн')
    return selected[:, 1]


# RGB = XYZ_TO_RGB @ XYZ: матрица перевода XYZ в линейный CIE RGB.
XYZ_TO_RGB = np.array(
    [
        [2.36461, -0.89654, -0.46807],
        [-0.51517, 1.42641, 0.08876],
        [0.00520, -0.01441, 1.00920],
    ],
    dtype=float,
)

# Стандартный источник D65, 380--780 нм с шагом 10 нм.
D65 = np.array(
    [
        49.9755, 54.6482, 82.7549, 91.4860, 93.4318, 86.6823,
        104.865, 117.008, 117.812, 114.861, 115.923, 108.811,
        109.354, 107.802, 104.790, 107.689, 104.405, 104.046,
        100.000, 96.3342, 95.7880, 88.6856, 90.0062, 89.5991,
        87.6987, 83.2886, 83.6992, 80.0268, 80.2146, 82.2778,
        78.2842, 69.7213, 71.6091, 74.3490, 61.6040, 69.8856,
        75.0870, 63.5927, 46.4182, 66.8054, 63.3828,
    ],
    dtype=float,
)


@dataclass(frozen=True)
class Scene:
    width_mm: float = 1600.0
    height_mm: float = 1200.0
    width_px: int = 800
    height_px: int = 600
    observer: tuple[float, float, float] = (0.0, 0.0, 5000.0)
    sphere_center: tuple[float, float, float] = (0.0, 0.0, 1800.0)
    sphere_radius_mm: float = 300.0
    light_positions: tuple[tuple[float, float, float], ...] = (
        (-900.0, -250.0, 3500.0),
        (850.0, 250.0, 3300.0),
    )
    light_intensities: tuple[float, ...] = (1200.0, 900.0)
    light_spectra: tuple[str, ...] = ('D65', 'D65')
    reflectance_tilt_pct: float = 0.0
    sphere_color: str = 'white'
    sphere_spectrum: str = 'regular'

    def validate(self) -> None:
        # Физический размер пикселя: dx = W / Wres, dy = H / Hres, в мм.
        dx = self.width_mm / self.width_px
        dy = self.height_mm / self.height_px
        if not math.isclose(dx, dy, rel_tol=0.0, abs_tol=1e-12):
            raise ValueError("Разрешение должно обеспечивать квадратные пиксели")
        if self.sphere_radius_mm <= 0 or self.observer[2] <= 0:
            raise ValueError("Радиус и координата наблюдателя должны быть положительными")
        if len(self.light_positions) != len(self.light_intensities):
            raise ValueError("Для каждого источника должна быть задана сила излучения")
        if len(self.light_positions) != len(self.light_spectra):
            raise ValueError('Для каждого источника должен быть задан спектр')
        if any(name not in ILLUMINANT_NAMES for name in self.light_spectra):
            raise ValueError(f'Допустимые спектры источников: {", ".join(ILLUMINANT_NAMES)}')
        if self.sphere_color not in SPHERE_COLORS:
            raise ValueError('Неизвестный цвет сферы')
        if self.sphere_spectrum not in SPHERE_SPECTRA:
            raise ValueError('Неизвестный тип спектра сферы')
        if not -MAX_REFLECTANCE_TILT_PCT <= self.reflectance_tilt_pct <= MAX_REFLECTANCE_TILT_PCT:
            raise ValueError(f'Перепад отражения должен быть от {-MAX_REFLECTANCE_TILT_PCT:g} '
                             f'до {MAX_REFLECTANCE_TILT_PCT:g} %')


def load_cie_xyz(path: str | Path) -> tuple[np.ndarray, np.ndarray]:
    """Читает функции сложения CIE XYZ из приложенного файла Excel."""
    try:
        import xlrd
    except ImportError as exc:
        raise RuntimeError("Для чтения .xls установите пакет xlrd") from exc

    sheet = xlrd.open_workbook(str(path)).sheet_by_name("XYZ")
    rows: list[list[float]] = []
    for row in range(1, sheet.nrows):
        wavelength = sheet.cell_value(row, 3)
        if not isinstance(wavelength, (int, float)):
            continue
        wavelength = int(round(wavelength))
        if 380 <= wavelength <= 780 and wavelength % 10 == 0:
            rows.append(
                [
                    wavelength,
                    float(sheet.cell_value(row, 4)),
                    float(sheet.cell_value(row, 5)),
                    float(sheet.cell_value(row, 6)),
                ]
            )
    data = np.asarray(rows, dtype=float)
    if data.shape != (41, 4) or not np.array_equal(data[:, 0], np.arange(380, 781, 10)):
        raise ValueError("В таблице CIE ожидались данные 380--780 нм с шагом 10 нм")
    return data[:, 0], data[:, 1:]


def normalize_spectrum(spectrum: np.ndarray, step_nm: float = 10.0) -> np.ndarray:
    # Интеграл по длинам волн заменяем суммой: integral ≈ Σ S(λ) · Δλ.
    integral = float(np.sum(spectrum) * step_nm)
    if integral <= 0:
        raise ValueError("Интеграл спектра должен быть положительным")
    # S_normalized(λ) = S(λ) / integral; интеграл новой формы равен 1.
    normalized_spectrum = np.asarray(spectrum, dtype=float) / integral
    return normalized_spectrum


def spectrum_to_xyz(spectrum: np.ndarray, cmf: np.ndarray, step_nm: float = 10.0) -> np.ndarray:
    # X = Σ S(λ)·x̄(λ)·Δλ; аналогично считаем Y и Z по ȳ и z̄.
    # cmf имеет размер 41×3. [..., None] позволяет считать сразу все пиксели.
    weighted_spectrum = np.asarray(spectrum)[..., None] * cmf
    xyz = np.sum(weighted_spectrum, axis=-2) * step_nm
    return xyz


def spectrum_to_rgb(spectrum: np.ndarray, cmf: np.ndarray) -> np.ndarray:
    xyz = spectrum_to_xyz(spectrum, cmf)
    # RGB = M·XYZ. Для массивов со строками XYZ используем умножение на Mᵀ.
    rgb = xyz @ XYZ_TO_RGB.T
    return rgb


def visible_surface(scene: Scene) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Строит лучи через экран z=0 и возвращает видимые точки сферы."""
    scene.validate()

    # Центры пикселей: от -W/2 + dx/2 до W/2 - dx/2.
    # По Y идем сверху вниз, чтобы порядок строк совпадал с изображением.
    half_pixel_x = scene.width_mm / (2 * scene.width_px)
    half_pixel_y = scene.height_mm / (2 * scene.height_px)
    x = np.linspace(
        -scene.width_mm / 2 + half_pixel_x,
        scene.width_mm / 2 - half_pixel_x,
        scene.width_px,
    )
    y = np.linspace(
        scene.height_mm / 2 - half_pixel_y,
        -scene.height_mm / 2 + half_pixel_y,
        scene.height_px,
    )
    grid_x, grid_y = np.meshgrid(x, y)
    origin = np.asarray(scene.observer, dtype=float)
    targets = np.stack((grid_x, grid_y, np.zeros_like(grid_x)), axis=-1)

    # Единичное направление луча: d = (pixel - observer) / |pixel - observer|.
    directions = targets - origin
    direction_lengths = np.linalg.norm(directions, axis=-1, keepdims=True)
    directions /= direction_lengths

    center = np.asarray(scene.sphere_center, dtype=float)
    oc = origin - center

    # Пересечение P = O + t·d со сферой |P - C|² = r²:
    # t² + 2·b·t + c = 0, где b = d·(O-C), c = |O-C|² - r².
    b = np.sum(directions * oc, axis=-1)
    c = float(np.dot(oc, oc) - scene.sphere_radius_mm**2)
    # Для уравнения с коэффициентом 2b: D = b² - c, t = -b - sqrt(D).
    # Берем ближнее пересечение; у допустимой сцены наблюдатель вне сферы.
    discriminant = b * b - c
    mask = discriminant >= 0
    t = np.full_like(grid_x, np.nan, dtype=float)
    t[mask] = -b[mask] - np.sqrt(discriminant[mask])
    mask &= t > 0

    # Точка на луче: P = O + t·d. Внешняя единичная нормаль: n = (P-C)/r.
    points = origin + directions * t[..., None]
    normals = (points - center) / scene.sphere_radius_mm
    return points, normals, mask, grid_x, grid_y


def geometric_factors(scene: Scene, points: np.ndarray, normals: np.ndarray, mask: np.ndarray) -> np.ndarray:
    """Возвращает I0*cos(theta)*cos(sigma)/R^2 для каждого источника."""
    center = np.asarray(scene.sphere_center, dtype=float)
    factors = []
    for position, intensity in zip(scene.light_positions, scene.light_intensities):
        light = np.asarray(position, dtype=float)

        # Ось излучения направлена к центру сферы: a = (C-L)/|C-L|.
        to_point_axis = center - light
        to_point_axis /= np.linalg.norm(to_point_axis)

        # Вектор от поверхности к лампе: v = L-P; расстояние R = |v|.
        to_light = light - points
        distance_mm = np.linalg.norm(to_light, axis=-1)
        to_light_unit = to_light / distance_mm[..., None]
        from_light_unit = -to_light_unit

        # Скалярное произведение единичных векторов дает косинус угла.
        # θ — отклонение луча от оси лампы; σ — угол падения на поверхность.
        emission_cosine = np.sum(from_light_unit * to_point_axis, axis=-1)
        incidence_cosine = np.sum(normals * to_light_unit, axis=-1)
        # Отрицательный косинус означает отсутствие прямого освещения.
        cos_theta = np.maximum(0.0, emission_cosine)
        cos_sigma = np.maximum(0.0, incidence_cosine)

        # R[м] = R[мм]/1000. Освещенность: g = I₀·cosθ·cosσ/R².
        distance_m = distance_mm / 1000.0
        distance_squared_m = distance_m * distance_m
        factor = intensity * cos_theta * cos_sigma / distance_squared_m
        factors.append(np.where(mask, factor, 0.0))
    return np.stack(factors, axis=0)

