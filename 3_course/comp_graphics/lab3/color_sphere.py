#!/usr/bin/env python3
"""Лабораторная работа № 3: спектральное и RGB-моделирование сферы."""

from __future__ import annotations

import argparse
import json
import math
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from PIL import Image


# Матрицы CIE RGB 1931 из задания (первичные 700, 546.1 и 435.8 нм).
# Прямая матрица умножена на 1/0.17697, как записано в задании.
# В расчёте цвета она не применяется: спектр переводится матрицей XYZ_TO_RGB.
# Обратная матрица ниже — это обращение прямой без множителя 1/0.17697.
# В отношении Kd,RGB и при нормировке картинки общий множитель сокращается.
RGB_TO_XYZ = (1.0 / 0.17697) * np.array(
    [
        [0.49000, 0.31000, 0.20000],
        [0.17697, 0.81240, 0.01063],
        [0.00000, 0.01000, 0.99000],
    ],
    dtype=float,
)
XYZ_TO_RGB = np.array(
    [
        [2.36461, -0.89654, -0.46807],
        [-0.51517, 1.42641, 0.08876],
        [0.00520, -0.01441, 1.00920],
    ],
    dtype=float,
)
# Веса серого кадра — вторая строка прямой матрицы без множителя 1/0.17697.
# Сумма весов уже равна 1, поэтому результат остаётся в диапазоне 0..255.
# Зелёный входит сильнее всего, потому что так устроена яркость Y в CIE RGB.
GRAY_WEIGHTS = np.array([0.17697, 0.81240, 0.01063], dtype=float)

# Спектр стандартного дневного света D65. Это не Excel: таблица записана здесь.
# 41 число, первое — 380 нм, последнее — 780 нм, шаг 10 нм.
# Перед использованием спектр делится на свой интеграл, абсолютный масштаб таблицы не важен.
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
class SpectrumModel:
    """Параметры, из которых собирается таблица спектров на 380..780 нм.

    Готовой таблицей задан только D65. Kd(λ) и цветные источники здесь не
    хранятся числами по длинам волн: их считает material_reflectance и
    source_spectra. Те же поля можно менять ползунками GUI.
    Отражение — красно-оранжевое: слабый пол, подъём после 585 нм и маленький
    синий пик. У каждого гауссиана один максимум.
    """

    floor: float = 0.045  # отражение на всех длинах волн, до сигмоиды и пика
    limit: float = 0.9  # Kd не поднимается выше этого значения
    red_edge_nm: float = 585.0  # середина перехода к красному, нм
    red_edge_width_nm: float = 18.0  # чем больше, тем плавнее край
    red_edge_height: float = 0.78  # высота красной полки
    blue_peak_nm: float = 445.0  # центр единственного синего пика отражения
    blue_peak_width_nm: float = 28.0
    blue_peak_height: float = 0.12  # пик низкий, поэтому материал остаётся оранжевым
    red_source_nm: float = 625.0  # центр красного источника, попадает в высокое Kd
    red_source_width_nm: float = 28.0
    blue_source_nm: float = 455.0  # центр синего источника, здесь Kd около 0.16
    blue_source_width_nm: float = 24.0


@dataclass(frozen=True)
class Scene:
    """Геометрия в миллиметрах. Экран — плоскость z = 0.

    Наблюдатель стоит в z = 5000 и смотрит в сторону экрана.
    Центр сферы z = 1800 лежит между наблюдателем и экраном.
    Пиксель 1600/800 = 1200/600 = 2 мм, поэтому пиксели квадратные.
    """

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

    def validate(self) -> None:
        # Задание требует квадратные пиксели: шаг по X и по Y должен совпасть.
        dx = self.width_mm / self.width_px
        dy = self.height_mm / self.height_px
        if not math.isclose(dx, dy, rel_tol=0.0, abs_tol=1e-12):
            raise ValueError("Разрешение должно обеспечивать квадратные пиксели")
        if self.sphere_radius_mm <= 0 or self.observer[2] <= 0:
            raise ValueError("Радиус и координата наблюдателя должны быть положительными")
        if len(self.light_positions) != len(self.light_intensities):
            raise ValueError("Для каждого источника должна быть задана сила излучения")


def load_cie_xyz(path: str | Path) -> tuple[np.ndarray, np.ndarray]:
    """Единственное, что берётся из Excel: функции сложения CIE XYZ.

    Лист XYZ файла CIE_XYZ_1931_10nm.xls. Столбец 4 — длина волны,
    столбцы 5–7 — x̄(λ), ȳ(λ), z̄(λ). Оставляем 380..780 нм с шагом 10 нм,
    то есть 41 строку. D65, Kd и матрицы RGB в этом файле не лежат.
    Возвращает длины волн и матрицу функций сложения размера 41×3.
    """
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
    """Делит спектр на интеграл, оцененный суммой с шагом 10 нм.

    Форма кривой сохраняется, площадь под ней становится равна 1.
    Сила источника задаётся отдельно, геометрическим множителем I0.
    """
    integral = float(np.sum(spectrum) * step_nm)
    if integral <= 0:
        raise ValueError("Интеграл спектра должен быть положительным")
    return np.asarray(spectrum, dtype=float) / integral


def spectrum_to_xyz(spectrum: np.ndarray, cmf: np.ndarray, step_nm: float = 10.0) -> np.ndarray:
    """Интегралы CIE: X, Y, Z = сумма спектра * x̄,ȳ,z̄ * 10 нм.

    Работает и для одного спектра формы (41,), и для спектра в каждом пикселе.
    cmf — матрица из Excel, не путать с Kd.
    """
    return np.sum(np.asarray(spectrum)[..., None] * cmf, axis=-2) * step_nm


def spectrum_to_rgb(spectrum: np.ndarray, cmf: np.ndarray) -> np.ndarray:
    """Спектр → XYZ → CIE RGB. Коды RGB заранее не записаны, они получаются здесь."""
    return spectrum_to_xyz(spectrum, cmf) @ XYZ_TO_RGB.T


def _gaussian(wavelengths: np.ndarray, center_nm: float, width_nm: float) -> np.ndarray:
    """Один гауссов пик: максимум ровно один, в точке center_nm."""
    if width_nm <= 0:
        raise ValueError("Ширина гауссиана должна быть положительной")
    return np.exp(-0.5 * ((wavelengths - center_nm) / width_nm) ** 2)


def material_reflectance(
    wavelengths: np.ndarray, model: SpectrumModel | None = None
) -> np.ndarray:
    """Считает Kd(λ). Готовой спектральной таблицы отражения нет.

    Kd = пол + сигмоида красного края + один гауссов пик, затем ограничение 0..0.9.
    На выходе 41 число, по одному на каждую длину волны.
    """
    model = model or SpectrumModel()
    if model.red_edge_width_nm <= 0:
        raise ValueError("Ширина красного края должна быть положительной")
    red = model.red_edge_height / (
        1.0 + np.exp(-(wavelengths - model.red_edge_nm) / model.red_edge_width_nm)
    )
    blue_bump = model.blue_peak_height * _gaussian(
        wavelengths, model.blue_peak_nm, model.blue_peak_width_nm
    )
    return np.clip(model.floor + red + blue_bump, 0.0, model.limit)


def source_spectra(
    wavelengths: np.ndarray, scenario: str, model: SpectrumModel | None = None
) -> tuple[np.ndarray, np.ndarray]:
    """Две спектрограммы источников. Белые — таблица D65, цветные — по одному пику."""
    model = model or SpectrumModel()
    if scenario == "white":
        # Оба источника белые и одинаковые: одна и та же нормированная таблица D65.
        d65 = normalize_spectrum(D65)
        return d65, d65.copy()
    if scenario == "colored":
        # Узкие источники: красный около 625 нм, синий около 455 нм. По одному пику.
        red = _gaussian(wavelengths, model.red_source_nm, model.red_source_width_nm)
        blue = _gaussian(wavelengths, model.blue_source_nm, model.blue_source_width_nm)
        return normalize_spectrum(red), normalize_spectrum(blue)
    raise ValueError(f"Неизвестный сценарий: {scenario}")


def visible_surface(scene: Scene) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Строит лучи через экран z=0 и возвращает видимые точки сферы."""
    scene.validate()
    # Координата пикселя — его центр, а не угол. Иначе крайние пиксели вылезут за экран.
    x = np.linspace(
        -scene.width_mm / 2 + scene.width_mm / (2 * scene.width_px),
        scene.width_mm / 2 - scene.width_mm / (2 * scene.width_px),
        scene.width_px,
    )
    # Первая строка изображения — верх экрана, поэтому Y идёт сверху вниз.
    y = np.linspace(
        scene.height_mm / 2 - scene.height_mm / (2 * scene.height_px),
        -scene.height_mm / 2 + scene.height_mm / (2 * scene.height_px),
        scene.height_px,
    )
    grid_x, grid_y = np.meshgrid(x, y)
    origin = np.asarray(scene.observer, dtype=float)
    # Точка на экране, через которую проходит луч этого пикселя.
    targets = np.stack((grid_x, grid_y, np.zeros_like(grid_x)), axis=-1)
    directions = targets - origin
    directions /= np.linalg.norm(directions, axis=-1, keepdims=True)

    # Квадратное уравнение луча origin + t * direction со сферой.
    # Направление единичное, поэтому коэффициент при t² равен 1 и в формуле не виден.
    center = np.asarray(scene.sphere_center, dtype=float)
    oc = origin - center
    b = np.sum(directions * oc, axis=-1)
    c = float(np.dot(oc, oc) - scene.sphere_radius_mm**2)
    discriminant = b * b - c
    mask = discriminant >= 0  # отрицательный дискриминант — луч прошёл мимо
    t = np.full_like(grid_x, np.nan, dtype=float)
    # Меньший положительный корень — ближняя точка входа в сферу.
    t[mask] = -b[mask] - np.sqrt(discriminant[mask])
    mask &= t > 0

    points = origin + directions * t[..., None]
    normals = (points - center) / scene.sphere_radius_mm  # внешняя единичная нормаль
    return points, normals, mask, grid_x, grid_y


def geometric_factors(scene: Scene, points: np.ndarray, normals: np.ndarray, mask: np.ndarray) -> np.ndarray:
    """Геометрия ламбертовского источника: I0·cosθ·cosσ / R² для каждой лампы.

    cosθ — угол между осью лампы (она смотрит в центр сферы) и направлением на точку.
    cosσ — угол между нормалью и направлением на лампу. Отрицательный косинус
    обнуляется: лампа не светит назад, обратная сторона поверхности не освещена.
    R переводится в метры, потому что I0 задана в Вт/ср, а яркость нужна в Вт/(м²·ср).
    """
    center = np.asarray(scene.sphere_center, dtype=float)
    factors = []
    for position, intensity in zip(scene.light_positions, scene.light_intensities):
        light = np.asarray(position, dtype=float)
        to_point_axis = center - light
        to_point_axis /= np.linalg.norm(to_point_axis)
        to_light = light - points
        distance_mm = np.linalg.norm(to_light, axis=-1)
        to_light_unit = to_light / distance_mm[..., None]
        from_light_unit = -to_light_unit
        cos_theta = np.maximum(0.0, np.sum(from_light_unit * to_point_axis, axis=-1))
        cos_sigma = np.maximum(0.0, np.sum(normals * to_light_unit, axis=-1))
        distance_m = distance_mm / 1000.0
        # Закон обратных квадратов. Спектр сюда ещё не входит, только геометрия.
        factor = intensity * cos_theta * cos_sigma / (distance_m * distance_m)
        factors.append(np.where(mask, factor, 0.0))
    return np.stack(factors, axis=0)


def render_routes(
    scene: Scene,
    wavelengths: np.ndarray,
    cmf: np.ndarray,
    scenario: str,
    model: SpectrumModel | None = None,
) -> dict[str, np.ndarray]:
    """Два пути одной и той же сферы.

    Спектральный путь перемножает спектры по длинам волн и только потом берёт
    интегралы CIE. RGB-путь сначала сжимает каждую кривую в три числа и
    перемножает уже каналы. Для D65 пути совпадают, для узких источников — нет:
    Kd,RGB посчитан именно при D65 и не хранит Kd(λ).
    """
    points, normals, mask, grid_x, grid_y = visible_surface(scene)
    factors = geometric_factors(scene, points, normals, mask)
    reflectance = material_reflectance(wavelengths, model)  # Kd(λ), 41 число
    spectra = source_spectra(wavelengths, scenario, model)  # по спектру на лампу

    # Путь 1, image_1. Сначала спектр яркости L(λ) = Kd(λ)·E(λ) / π.
    incident = sum(factors[index, ..., None] * spectrum for index, spectrum in enumerate(spectra))
    spectral_radiance = incident * reflectance / math.pi
    rgb_spectral = spectrum_to_rgb(spectral_radiance, cmf)

    # Путь 2, image_2. Коды RGB не заданы константами.
    # Kd,RGB = RGB(D65·Kd) / RGB(D65), покомпонентно. Источник переводится так же.
    d65 = normalize_spectrum(D65)
    white_rgb = spectrum_to_rgb(d65, cmf)
    reflected_white_rgb = spectrum_to_rgb(d65 * reflectance, cmf)
    kd_rgb = reflected_white_rgb / white_rgb
    source_rgb = np.stack([spectrum_to_rgb(spectrum, cmf) for spectrum in spectra])
    rgb_direct = np.sum(factors[..., None] * source_rgb[:, None, None, :], axis=0)
    rgb_direct *= kd_rgb / math.pi

    # Фон вне сферы чёрный. В статистику яркости он не входит: там стоит nan.
    rgb_spectral[~mask] = 0.0
    rgb_direct[~mask] = 0.0
    # Интеграл по λ снова заменён суммой с шагом 10 нм. Единицы: Вт/(м²·ср).
    total_radiance = np.sum(spectral_radiance, axis=-1) * 10.0
    total_radiance[~mask] = np.nan
    return {
        "points": points,
        "mask": mask,
        "grid_x": grid_x,
        "grid_y": grid_y,
        "reflectance": reflectance,
        "spectra": np.stack(spectra),
        "rgb_spectral": rgb_spectral,
        "rgb_direct": rgb_direct,
        "total_radiance": total_radiance,
        "kd_rgb": kd_rgb,
        "source_rgb": source_rgb,
        "white_rgb": white_rgb,
    }


def monitor_images(rgb_a: np.ndarray, rgb_b: np.ndarray, mask: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Перевод абсолютного RGB в байты 0..255.

    Оба кадра делятся на один и тот же максимум, иначе различие путей
    потеряется за разной яркостью. Отрицательные каналы (узкий спектр
    не всегда помещается в CIE RGB) обрезаются нулём.
    """
    positive_max = max(float(np.max(np.maximum(rgb_a[mask], 0.0))), float(np.max(np.maximum(rgb_b[mask], 0.0))))
    if positive_max <= 0:
        raise ValueError("После преобразования RGB не осталось положительных компонент")

    def convert(rgb: np.ndarray) -> np.ndarray:
        linear = np.clip(rgb / positive_max, 0.0, 1.0)
        linear[~mask] = 0.0
        return np.rint(255.0 * linear).astype(np.uint8)

    return convert(rgb_a), convert(rgb_b)


def grayscale(rgb: np.ndarray) -> np.ndarray:
    """Серый кадр по яркостной строке CIE RGB: 0.17697 R + 0.81240 G + 0.01063 B."""
    return np.rint(np.sum(rgb.astype(float) * GRAY_WEIGHTS, axis=-1)).astype(np.uint8)


def _pyplot():
    """Графики пакетного расчёта пишутся в файл, без окна."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    return plt


def save_png(path: Path, array: np.ndarray) -> None:
    Image.fromarray(array).save(path)


def point_measurements(result: dict[str, np.ndarray]) -> list[dict[str, float]]:
    """Три точки для отчёта: центр экрана, максимум яркости и точка около x = −350 мм.

    Координаты снимаются с поверхности сферы, яркость — абсолютная, в Вт/(м²·ср).
    """
    mask = result["mask"]
    radiance = result["total_radiance"]
    grid_x = result["grid_x"]
    grid_y = result["grid_y"]
    visible = np.argwhere(mask)
    center = visible[np.argmin(grid_x[mask] ** 2 + grid_y[mask] ** 2)]
    maximum = np.unravel_index(np.nanargmax(radiance), radiance.shape)
    left_candidates = visible[grid_x[mask] < 0]
    left = left_candidates[np.argmin((grid_x[tuple(left_candidates.T)] + 350.0) ** 2 + grid_y[tuple(left_candidates.T)] ** 2)]
    labels_indices = [("центр изображения", tuple(center)), ("максимум", maximum), ("левая точка", tuple(left))]
    measurements = []
    for label, index in labels_indices:
        point = result["points"][index]
        measurements.append(
            {
                "label": label,
                "x_mm": float(point[0]),
                "y_mm": float(point[1]),
                "z_mm": float(point[2]),
                "radiance_w_m2_sr": float(radiance[index]),
            }
        )
    return measurements


def save_comparison(output_dir: Path, scenario: str, images: tuple[np.ndarray, np.ndarray], grays: tuple[np.ndarray, np.ndarray]) -> None:
    plt = _pyplot()
    rgb_a, rgb_b = images
    gray_a, gray_b = grays
    difference = np.mean(np.abs(rgb_a.astype(float) - rgb_b.astype(float)), axis=-1)
    fig, axes = plt.subplots(2, 3, figsize=(12, 7), constrained_layout=True)
    panels = [
        (rgb_a, "Спектральная сцена → RGB", None),
        (rgb_b, "RGB-сцена", None),
        (difference, "Средняя разность каналов", "magma"),
        (gray_a, "Спектральный путь, серое", "gray"),
        (gray_b, "RGB-путь, серое", "gray"),
        (np.abs(gray_a.astype(float) - gray_b.astype(float)), "Разность серых изображений", "magma"),
    ]
    for axis, (image, title, cmap) in zip(axes.flat, panels):
        axis.imshow(image, cmap=cmap, vmin=0)
        axis.set_title(title)
        axis.axis("off")
    fig.suptitle("Белые источники" if scenario == "white" else "Цветные источники", fontsize=15)
    fig.savefig(output_dir / f"comparison_{scenario}.png", dpi=170)
    plt.close(fig)


def wavelength_rgb(wavelengths: np.ndarray) -> np.ndarray:
    """Приблизительный цвет узкой линии. Только подсказка на графике, не расчёт CIE."""
    wl = np.asarray(wavelengths, dtype=float)
    red = np.zeros_like(wl)
    green = np.zeros_like(wl)
    blue = np.zeros_like(wl)

    band = (wl >= 380) & (wl < 440)
    red[band] = (440 - wl[band]) / 60
    blue[band] = 1
    band = (wl >= 440) & (wl < 490)
    green[band] = (wl[band] - 440) / 50
    blue[band] = 1
    band = (wl >= 490) & (wl < 510)
    green[band] = 1
    blue[band] = (510 - wl[band]) / 20
    band = (wl >= 510) & (wl < 580)
    red[band] = (wl[band] - 510) / 70
    green[band] = 1
    band = (wl >= 580) & (wl < 645)
    red[band] = 1
    green[band] = (645 - wl[band]) / 65
    band = (wl >= 645) & (wl <= 780)
    red[band] = 1

    factor = np.ones_like(wl)
    edge = (wl >= 380) & (wl < 420)
    factor[edge] = 0.3 + 0.7 * (wl[edge] - 380) / 40
    edge = (wl > 700) & (wl <= 780)
    factor[edge] = 0.3 + 0.7 * (780 - wl[edge]) / 80
    rgb = np.stack((red, green, blue), axis=-1) * factor[..., None]
    return np.clip(rgb, 0, 1) ** 0.8


def paint_wavelength_background(axis, x_min: float, x_max: float, y_min: float, y_max: float) -> None:
    """Слабая полоса видимого спектра под кривой: слева фиолетовый, справа красный."""
    samples = np.linspace(x_min, x_max, 320)
    axis.imshow(
        wavelength_rgb(samples)[None, :, :],
        aspect="auto",
        extent=(x_min, x_max, y_min, y_max),
        origin="lower",
        alpha=0.28,
        zorder=0,
        interpolation="bilinear",
    )
    axis.set_xlim(x_min, x_max)
    axis.set_ylim(y_min, y_max)


def draw_spectrum_axes(
    sources,
    material,
    wavelengths: np.ndarray,
    reflectance: np.ndarray,
    model: SpectrumModel | None = None,
    x_min: float | None = None,
    x_max: float | None = None,
    reflectance_max: float = 1.0,
) -> None:
    """Верх — форма ламп своим цветом, низ — отражение материала."""
    white, _ = source_spectra(wavelengths, "white", model)
    red, blue = source_spectra(wavelengths, "colored", model)
    left = float(wavelengths[0] if x_min is None else x_min)
    right = float(wavelengths[-1] if x_max is None else x_max)
    sources.clear()
    material.clear()
    paint_wavelength_background(sources, left, right, 0, 1.05)
    paint_wavelength_background(material, left, right, 0, reflectance_max)
    sources.plot(wavelengths, white / white.max(), color="#5c564e", linewidth=2.2, label="D65, дневной свет", zorder=3)
    sources.plot(wavelengths, red / red.max(), color="#d21f1f", linewidth=2.2, label="красная лампа", zorder=3)
    sources.plot(wavelengths, blue / blue.max(), color="#1d4ed8", linewidth=2.2, label="синяя лампа", zorder=3)
    sources.set_ylabel("Относительная мощность")
    sources.legend(loc="best")
    sources.grid(alpha=0.25, zorder=1)
    material.plot(wavelengths, reflectance, color="#c2410c", linewidth=2.2, label="отражение сферы", zorder=3)
    material.legend(loc="best")
    material.set_xlabel("Длина волны, нм")
    material.set_ylabel("Коэффициент отражения")
    material.grid(alpha=0.25, zorder=1)


def save_spectra(
    output_dir: Path,
    wavelengths: np.ndarray,
    reflectance: np.ndarray,
    model: SpectrumModel | None = None,
) -> None:
    plt = _pyplot()
    fig, axes = plt.subplots(2, 1, figsize=(9, 6), constrained_layout=True)
    draw_spectrum_axes(axes[0], axes[1], wavelengths, reflectance, model)
    fig.savefig(output_dir / "spectra.png", dpi=170)
    plt.close(fig)


def save_spectrogram_table(
    path: Path, wavelengths: np.ndarray, model: SpectrumModel | None = None
) -> None:
    """Исходная таблица спектрограмм: шаг 10 нм, как требует задание."""
    reflectance = material_reflectance(wavelengths, model)
    white, _ = source_spectra(wavelengths, "white", model)
    red, blue = source_spectra(wavelengths, "colored", model)
    lines = [
        "wavelength_nm,reflectance,d65_tabulated,d65_normalized,red_source,blue_source"
    ]
    for index, wavelength in enumerate(wavelengths):
        lines.append(
            f"{wavelength:.0f},{reflectance[index]:.8f},{D65[index]:.4f},"
            f"{white[index]:.8f},{red[index]:.8f},{blue[index]:.8f}"
        )
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def _spectrum_summary(model: SpectrumModel, result: dict[str, np.ndarray]) -> dict[str, object]:
    return {
        "grid_nm": [380, 780, 10],
        "reflectance": {
            "floor": model.floor,
            "limit": model.limit,
            "red_edge_nm": model.red_edge_nm,
            "red_edge_width_nm": model.red_edge_width_nm,
            "red_edge_height": model.red_edge_height,
            "blue_peak_nm": model.blue_peak_nm,
            "blue_peak_width_nm": model.blue_peak_width_nm,
            "blue_peak_height": model.blue_peak_height,
            "gaussian_peaks": 1,
        },
        "d65": "таблица D65 в color_sphere.py, 41 отсчёт",
        "colored_sources": {
            "red_peak_nm": model.red_source_nm,
            "red_width_nm": model.red_source_width_nm,
            "blue_peak_nm": model.blue_source_nm,
            "blue_width_nm": model.blue_source_width_nm,
            "gaussian_peaks_each": 1,
        },
        "kd_rgb": [float(channel) for channel in result["kd_rgb"]],
        "d65_rgb": [float(channel) for channel in result["white_rgb"]],
    }


def run(cie_path: Path, output_dir: Path) -> dict[str, object]:
    """Считает оба сценария и записывает картинки, график спектров и results.json.

    image_1 — спектральный путь, image_2 — RGB-путь. Для каждого ещё серая версия.
    """
    scene = Scene()
    model = SpectrumModel()
    wavelengths, cmf = load_cie_xyz(cie_path)
    output_dir.mkdir(parents=True, exist_ok=True)
    summary: dict[str, object] = {
        "scene": {
            "screen_mm": [scene.width_mm, scene.height_mm],
            "resolution_px": [scene.width_px, scene.height_px],
            "pixel_mm": scene.width_mm / scene.width_px,
            "observer_mm": scene.observer,
            "sphere_center_mm": scene.sphere_center,
            "sphere_radius_mm": scene.sphere_radius_mm,
            "light_positions_mm": scene.light_positions,
            "light_intensities_w_sr": scene.light_intensities,
        }
    }
    first_result = None
    for scenario in ("white", "colored"):
        # white: обе лампы — D65. colored: красный и синий гауссианы.
        result = render_routes(scene, wavelengths, cmf, scenario, model)
        if first_result is None:
            first_result = result
        image_1, image_2 = monitor_images(result["rgb_spectral"], result["rgb_direct"], result["mask"])
        gray_1, gray_2 = grayscale(image_1), grayscale(image_2)
        for name, image in (
            (f"image_1_{scenario}.png", image_1),
            (f"image_2_{scenario}.png", image_2),
            (f"image_1_{scenario}_gray.png", gray_1),
            (f"image_2_{scenario}_gray.png", gray_2),
        ):
            save_png(output_dir / name, image)
        save_comparison(output_dir, scenario, (image_1, image_2), (gray_1, gray_2))

        difference = image_1.astype(float) - image_2.astype(float)
        summary[scenario] = {
            "minimum_radiance_w_m2_sr": float(np.nanmin(result["total_radiance"])),
            "maximum_radiance_w_m2_sr": float(np.nanmax(result["total_radiance"])),
            "mean_radiance_w_m2_sr": float(np.nanmean(result["total_radiance"])),
            "three_points": point_measurements(result),
            "rgb_mae_0_255": float(np.mean(np.abs(difference[result["mask"]]))),
            "rgb_rmse_0_255": float(np.sqrt(np.mean(difference[result["mask"]] ** 2))),
            "rgb_max_abs_difference_0_255": int(np.max(np.abs(difference[result["mask"]]))),
            "source_rgb": [[float(channel) for channel in row] for row in result["source_rgb"]],
        }
    assert first_result is not None
    summary["spectrum"] = _spectrum_summary(model, first_result)
    save_spectra(output_dir, wavelengths, first_result["reflectance"], model)
    save_spectrogram_table(output_dir / "spectrograms.csv", wavelengths, model)
    (output_dir / "results.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    return summary


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cie", type=Path, default=Path("CIE_XYZ_1931_10nm.xls"))
    parser.add_argument("--output-dir", type=Path, default=Path("output"))
    args = parser.parse_args()
    summary = run(args.cie, args.output_dir)
    for scenario in ("white", "colored"):
        data = summary[scenario]
        print(
            f"{scenario}: min={data['minimum_radiance_w_m2_sr']:.6f}, "
            f"max={data['maximum_radiance_w_m2_sr']:.6f}, "
            f"mean={data['mean_radiance_w_m2_sr']:.6f} Вт/(м²·ср), "
            f"RGB MAE={data['rgb_mae_0_255']:.6f}"
        )


if __name__ == "__main__":
    main()
