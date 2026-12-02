"""RGB → спектр по лекции 4 и спектральный рендеринг сферы."""
from __future__ import annotations
import math
import numpy as np
from scipy.optimize import linprog, minimize
import lab3_core as core

STEP = 10.0  # Δλ — шаг спектральной сетки, нм.
# XYZ = M⁻¹·RGB, где M — фактически используемая матрица XYZ → RGB.
RGB_TO_XYZ = np.linalg.inv(core.XYZ_TO_RGB)


def basis(wavelengths):
    """Гладкие базисные спектры; центры 440, 550, 610 нм, sigma=40 нм."""
    centers_nm = np.array([440., 550., 610.])
    sigma_nm = 40.
    # F_i(λ) = exp(-0.5·((λ-μ_i)/σ)²): три колокола с разными центрами μ_i.
    # Столбец длин волн 41×1 минус три центра дает таблицу расстояний 41×3.
    wavelength_offsets = wavelengths[:, None] - centers_nm
    scaled_offsets = wavelength_offsets / sigma_nm
    exponent = -0.5 * scaled_offsets**2
    return np.exp(exponent)


def reconstruct(rgb, wavelengths, cmf, illuminant=None):
    """Восстанавливает источник S>=0 или отражение 0<=rho<=1.

    На входе только цвет и известный опорный осветитель (для материала).
    Исходный восстанавливаемый спектр функции не передается.
    """
    rgb = np.asarray(rgb, dtype=float)
    if rgb.shape != (3,) or not np.isfinite(rgb).all():
        raise ValueError('Ожидался конечный вектор из трех компонент CIE RGB')
    # 1. Целевой цвет: XYZ_target = M⁻¹·RGB.
    target_xyz = RGB_TO_XYZ @ rgb
    weights = np.ones(len(wavelengths)) if illuminant is None else np.asarray(illuminant)

    # 2. Матрица T размером 3×41: XYZ = T·spectrum.
    # Для источника: T[k,j] = Δλ·cmf[j,k].
    # Для отражения: T[k,j] = Δλ·cmf[j,k]·S_D65[j], т.к. отраженный свет = S_D65·ρ.
    spectrum_to_xyz_matrix = STEP * cmf.T * weights
    basis_spectra = basis(wavelengths)  # F: 41×3, по столбцу на базисную кривую.

    # 3. XYZ трех базисных кривых: C = T·F, размер C — 3×3.
    basis_xyz = spectrum_to_xyz_matrix @ basis_spectra
    # 4. Решаем C·a = XYZ_target и собираем спектр S = F·a = Σ a_i·F_i.
    coefficients = np.linalg.solve(basis_xyz, target_xyz)
    spectrum = basis_spectra @ coefficients
    upper_bound = np.inf if illuminant is None else 1.0
    method = 'three_basis'

    # Идеальный белый отражатель: при ρ=1 цвет отраженного света равен цвету D65.
    white_reflector_xyz = spectrum_to_xyz_matrix @ np.ones(len(weights))
    if illuminant is not None and np.allclose(target_xyz, white_reflector_xyz,rtol=1e-12,atol=1e-12):
        spectrum = np.ones(len(weights))
        method = 'white_reflector'
    elif spectrum.min() < -1e-12 or spectrum.max() > upper_bound+1e-12:
        # произвольный базис может дать отрицательный спектр.
        # Ограниченное дополнение: наиболее гладкий из допустимых метамеров.
        # Масштабирование сохраняет точность при малых абсолютных источниках.
        # Делим обе части T·s = XYZ_target на один масштаб, сохраняя равенство.
        scale = max(float(np.max(np.abs(target_xyz))), 1e-12)
        constraint_matrix = spectrum_to_xyz_matrix / scale
        constraint_target = target_xyz / scale
        bounds = [(0., None if illuminant is None else 1.)]*len(weights)
        # Сначала ищем любой спектр в физических границах с нужным XYZ.
        feasible = linprog(
            np.zeros(len(weights)), A_eq=constraint_matrix, b_eq=constraint_target,
            bounds=bounds, method='highs')
        if not feasible.success:
            raise ValueError('Цвет не допускает физический спектр на сетке 380–780 нм')
        # Вторая разность D·s: s[j] - 2·s[j+1] + s[j+2].
        # Чем меньше сумма квадратов вторых разностей, тем плавнее спектр.
        second_difference = np.diff(np.eye(len(weights)), n=2, axis=0)
        # Q = Dᵀ·D + ε·I; добавка ε удерживает амплитуду решения.
        smoothness_matrix = second_difference.T @ second_difference + 1e-8*np.eye(len(weights))
        initial = feasible.x
        amplitude = max(float(initial.max()),1e-12) if illuminant is None else 1.

        def smoothness_cost(values):
            # J(s) = (sᵀ·Q·s)/(2·amplitude²): штраф за изгибы и амплитуду.
            return .5 * values @ smoothness_matrix @ values / amplitude**2

        def smoothness_gradient(values):
            # Производная J по значениям спектра: ∇J = Q·s/amplitude².
            return smoothness_matrix @ values / amplitude**2

        def color_residual(values):
            # Равенство A·s - b = 0 сохраняет исходный цвет XYZ.
            return constraint_matrix @ values - constraint_target

        solution = minimize(
            smoothness_cost, initial, jac=smoothness_gradient, bounds=bounds,
            constraints={'type':'eq', 'fun':color_residual,
                         'jac':lambda values: constraint_matrix},
            method='SLSQP', options={'ftol':1e-10,'maxiter':2000})
        if not solution.success:
            raise ValueError('Не удалось найти гладкий физический спектр: '+solution.message)
        spectrum = solution.x
        method = 'bounded_smooth'
    # Убираем численные выходы за границы: S≥0, а для материала еще и ρ≤1.
    spectrum = np.clip(spectrum, 0., upper_bound)
    # Проверка: max(|XYZ_recovered - XYZ_target|) не должна превышать допуск.
    recovered_xyz = spectrum_to_xyz_matrix @ spectrum
    error = float(np.max(np.abs(recovered_xyz - target_xyz)))
    color_tolerance = 1e-8 * max(1., float(np.max(np.abs(target_xyz))))
    if error > color_tolerance:
        raise ValueError('Восстановление не сохранило XYZ')
    return spectrum, {'method':method, 'basis_coefficients':coefficients.tolist(),
                      'max_xyz_error':error,'basis_condition_number':float(np.linalg.cond(basis_xyz))}


def validate_scene(scene):
    scene.validate()
    if not (100 <= scene.width_mm <= 10000 and 100 <= scene.height_mm <= 10000):
        raise ValueError('Размеры экрана должны быть в пределах 100–10000 мм')
    if not all(.01 <= i <= 10000 for i in scene.light_intensities):
        raise ValueError('Сила излучения вне диапазона .01–10000 Вт/ср')
    if any(not (-10000<=x<=10000 and -10000<=y<=10000 and -10000<=z<=10000)
           for x,y,z in scene.light_positions):
        raise ValueError('Координаты источников вне допустимого диапазона')
    cx,cy,cz = scene.sphere_center
    if not(-10000<=cx<=10000 and -10000<=cy<=10000 and 0<=cz<=10000):
        raise ValueError('Координаты центра сферы вне допустимого диапазона')
    # Сфера должна лежать перед наблюдателем и внутри четырех плоскостей
    # пирамиды видимости. Знак расстояния до каждой плоскости известен.
    observer = np.array(scene.observer)
    radius = scene.sphere_radius_mm
    center = np.array(scene.sphere_center)
    # Ближняя к наблюдателю точка сферы: z = cz + r; она должна быть перед O.
    observer_to_center_z = observer[2] - cz
    if tuple(scene.observer[:2]) != (0.,0.) or observer_to_center_z <= radius:
        raise ValueError('Наблюдатель должен быть перед сферой на оси Z')
    for extent,coord in [(scene.width_mm/2,cx),(scene.height_mm/2,cy)]:
        for sign in [-1,1]:
            # Расстояние центра до боковой плоскости пирамиды видимости:
            # d = (extent·(Oz-Cz) ± Oz·coord)/sqrt(Oz² + extent²).
            # Для всей сферы внутри кадра расстояние до каждой плоскости ≥ r.
            plane_numerator = extent * observer_to_center_z + sign * observer[2] * coord
            plane_normal_length = math.hypot(observer[2], extent)
            distance = plane_numerator / plane_normal_length
            if distance < radius:
                raise ValueError('Сфера не полностью помещается в кадре')
    # Источник вне сферы: |L-C| > r.
    if any(np.linalg.norm(np.array(p)-center)<=radius for p in scene.light_positions):
        raise ValueError('Источник должен находиться вне сферы')


def render(scene, wavelengths, cmf):
    """Исходные спектры → RGB сцены → восстановленные спектры → три изображения."""
    validate_scene(scene)
    points, normals, mask, gx, gy = core.visible_surface(scene)
    factors = core.geometric_factors(scene, points, normals, mask)

    # 1. Для каждой лампы отдельно выбираем и нормируем спектр CIE.
    # sources[i, j] = S_i(λ_j); каждый исходный интеграл Σ S_i·Δλ равен 1.
    sources = np.stack([core.normalize_spectrum(core.load_illuminant(name, wavelengths))
                        for name in scene.light_spectra])
    # При +10 % отражение падает от 1 до 0,9, при −10 % растет от 0,9 до 1.
    # Максимум остается равным 1 при любом направлении перепада.
    # Это свойство поверхности, одинаковое для всех ламп.
    wavelength_fraction = (wavelengths - 380.) / 400.
    reflectance_drop = scene.reflectance_tilt_pct / 100.
    rho = 1. - abs(reflectance_drop) * (
        wavelength_fraction if reflectance_drop >= 0 else 1. - wavelength_fraction)
    # Цвет материала задается спектральным отражением, затем применяется перепад.
    if scene.sphere_spectrum == 'narrow':
        if scene.sphere_color == 'white':
            # Три узких полосы дают нейтральный цвет под опорным D65.
            bands = np.exp(-.5 * ((wavelengths[:, None] - np.array([440., 540., 610.])) / 12.)**2)
            reference = core.normalize_spectrum(core.D65)
            target_xyz = core.spectrum_to_xyz(reference, cmf)
            band_xyz = (STEP * cmf.T * reference) @ bands
            reflection = bands @ np.linalg.solve(band_xyz, target_xyz)
            rho *= .95 * reflection / reflection.max()
        else:
            center_nm = {'orange': 600., 'red': 650., 'blue': 460.}[scene.sphere_color]
            rho *= .02 + .93 * np.exp(-.5 * ((wavelengths - center_nm) / 12.)**2)
    elif scene.sphere_color in ('orange', 'red'):
        edge_nm = 565. if scene.sphere_color == 'orange' else 600.
        rho *= .05 + .9 / (1. + np.exp(-(wavelengths - edge_nm) / 18.))
    elif scene.sphere_color == 'blue':
        rho *= .05 + .9 * np.exp(-.5 * ((wavelengths - 460.) / 40.)**2)

    # 2. Цвет каждой лампы: спектр S_i → XYZ_i → RGB_i. Форма массива: lights×3.
    source_rgbs = core.spectrum_to_rgb(sources, cmf)
    # Материал характеризуется под фиксированным опорным D65, независимо от ламп сцены.
    reference_source = core.normalize_spectrum(core.D65)
    white_rgb = core.spectrum_to_rgb(reference_source, cmf)
    reflected_reference_rgb = core.spectrum_to_rgb(reference_source * rho, cmf)
    kd_rgb = reflected_reference_rgb / white_rgb

    # 3. Восстанавливаем каждый S_A,i только по RGB_i; одинаковый цвет считаем один раз.
    reconstruction_cache = {}
    recovered_sources, source_infos = [], []
    for name, rgb in zip(scene.light_spectra, source_rgbs):
        if name not in reconstruction_cache:
            reconstruction_cache[name] = reconstruct(rgb, wavelengths, cmf)
        recovered, info = reconstruction_cache[name]
        recovered_sources.append(recovered)
        source_infos.append(info)
    sources_A = np.stack(recovered_sources)
    material_target_rgb = kd_rgb * white_rgb
    rho_A, material_info = reconstruct(material_target_rgb, wavelengths, cmf,
                                       illuminant=reference_source)
    # Интегралы восстановленных источников повторно не нормируем: это изменило бы RGB.

    # 4. Геометрический множитель каждой лампы: g_i(P) = f_i(P)/π.
    # Общий geometry полезен для измерений; спектры можно вынести за сумму лишь если они одинаковы.
    geometry = np.sum(factors, axis=0) / math.pi
    products_1 = sources * rho
    products_A = sources_A * rho_A

    if len(set(scene.light_spectra)) == 1:
        # Одинаковые спектры: Lλ = (Σ f_i/π)·S·ρ. Сохраняем прежний порядок вычислений D65.
        spectral_A = geometry[..., None] * products_A[0]
        original_reflected_rgb = core.spectrum_to_rgb(products_1[0], cmf)
        rgb_1 = geometry[..., None] * original_reflected_rgb
        rgb_2 = geometry[..., None] * source_rgbs[0] * kd_rgb
        original_spectral_integral = float(np.sum(products_1[0]) * STEP)
        radiance_1 = geometry * original_spectral_integral
        original_reflected_y = core.spectrum_to_xyz(products_1[0], cmf)[1]
        luminance_1 = 683. * geometry * original_reflected_y
    else:
        # Разные спектры: Lλ,A(P,λ) = Σ_i g_i(P)·S_A,i(λ)·ρ_A(λ).
        # У каждой лампы собственный спектр; один общий спектр здесь использовать нельзя.
        spectral_A = np.zeros((*mask.shape, len(wavelengths)))
        rgb_1 = np.zeros((*mask.shape, 3))
        rgb_2 = np.zeros_like(rgb_1)
        radiance_1 = np.zeros(mask.shape)
        luminance_1 = np.zeros(mask.shape)
        for index, factor in enumerate(factors):
            light_geometry = factor / math.pi
            spectral_A += light_geometry[..., None] * products_A[index]
            # Линейность: RGB(Σ_i g_i·S_i·ρ) = Σ_i g_i·RGB(S_i·ρ).
            rgb_1 += light_geometry[..., None] * core.spectrum_to_rgb(products_1[index], cmf)
            # Прямой RGB-маршрут: Σ_i g_i·RGB_i·kRGB, поканально.
            rgb_2 += light_geometry[..., None] * source_rgbs[index] * kd_rgb
            # L = Σ_i g_i·Σ_λ(S_i·ρ)·Δλ; Lv = Σ_i 683·g_i·Y(S_i·ρ).
            radiance_1 += light_geometry * float(np.sum(products_1[index]) * STEP)
            luminance_1 += 683. * light_geometry * core.spectrum_to_xyz(products_1[index], cmf)[1]

    # 5. Спектр каждого пикселя → XYZ → RGB; размер результата H×W×3.
    rgb_A = core.spectrum_to_rgb(spectral_A, cmf)
    # 6. Энергетическая яркость L_A = Σ_λ Lλ,A·Δλ, Вт/(м²·ср).
    radiance_A = np.sum(spectral_A, axis=-1) * STEP
    # Фотометрическая яркость Lv,A = 683·Y_A, кд/м².
    recovered_image_y = core.spectrum_to_xyz(spectral_A, cmf)[..., 1]
    luminance_A = 683. * recovered_image_y

    # Первые значения сохраняют прежние имена для совместимости с отчетом D65.
    source, recovered = sources[0], sources_A[0]
    source_rgb, source_info = source_rgbs[0], source_infos[0]
    return dict(points=points,mask=mask,grid_x=gx,grid_y=gy,geometry=geometry,
                spectral_A=spectral_A,rgb_A=rgb_A,rgb_1=rgb_1,rgb_2=rgb_2,
                radiance_A=radiance_A,radiance_1=radiance_1,
                luminance_A=luminance_A,luminance_1=luminance_1,
                source=source,source_A=recovered,rho=rho,rho_A=rho_A,
                source_rgb=source_rgb,kd_rgb=kd_rgb,
                source_info=source_info,material_info=material_info,
                sources=sources,sources_A=sources_A,source_rgbs=source_rgbs,
                source_infos=source_infos,light_spectra=scene.light_spectra)


def monitor_images(result):
    """Общий максимум трех путей, без гаммы, как в ЛР3."""
    # K = max(RGB_1, RGB_2, RGB_A): один масштаб для честного сравнения яркости.
    maximum=max(float(np.max(result[k])) for k in ('rgb_1','rgb_2','rgb_A'))
    if maximum<=0:
        raise ValueError('Видимая сфера не освещена')
    images = {}
    for key in ('rgb_1', 'rgb_2', 'rgb_A'):
        # u = round(255·clip(RGB/K, 0, 1)): абсолютный RGB → уровни монитора 0–255.
        normalized_rgb = result[key] / maximum
        clipped_rgb = np.clip(normalized_rgb, 0, 1)
        images[key] = np.rint(255 * clipped_rgb).astype(np.uint8)
    return images, maximum


def measurements(result):
    mask=result['mask']; indices=np.argwhere(mask)
    gx=result['grid_x']; gy=result['grid_y']
    targets=[(0.,0.),(-350.,0.),(200.,200.)]
    records=[]
    for label,(x,y) in zip(('P1','P2','P3'),targets):
        # Ближайший видимый пиксель: min((pixel_x-x)² + (pixel_y-y)²).
        # Квадрат расстояния позволяет обойтись без sqrt при поиске минимума.
        squared_screen_distance = (gx[mask] - x)**2 + (gy[mask] - y)**2
        p = indices[np.argmin(squared_screen_distance)]
        index=tuple(p)
        records.append(dict(label=label,pixel_row_col=p.tolist(),
                            point_mm=result['points'][index].tolist(),
                            radiance_1_w_m2_sr=float(result['radiance_1'][index]),
                            radiance_A_w_m2_sr=float(result['radiance_A'][index]),
                            luminance_1_cd_m2=float(result['luminance_1'][index]),
                            luminance_A_cd_m2=float(result['luminance_A'][index])))
    return records
