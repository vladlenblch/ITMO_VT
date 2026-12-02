"""Две карты разности для предпросмотра и сохранённого расчёта."""

import numpy as np
from matplotlib import colormaps, ticker
from matplotlib.figure import Figure


def make_difference_figure(result, monitor_maximum):
    mask = result['mask']
    figure = Figure(figsize=(12, 5.35), layout='constrained', facecolor='white')
    figure.get_layout_engine().set(rect=(0, .055, 1, .945))
    axes = figure.subplots(1, 2)
    figure.suptitle('Карты разности', fontsize=16, fontweight='bold')
    colors = colormaps['magma'].with_extremes(bad='#dce2e8')
    for axis, key, label in zip(axes, ('rgb_2', 'rgb_A'), ('image_2', 'image_A')):
        # D(P) = 255/K · mean(|RGB_i(P) − RGB_1(P)|), до округления RGB.
        channel_error = np.abs(result[key] - result['rgb_1'])
        pixel_error = channel_error.mean(axis=-1) * (255. / monitor_maximum)
        surface_error = pixel_error[mask]
        peak = float(surface_error.max())
        mean = float(surface_error.mean())
        # Погрешность вещественных операций не растягиваем на всю цветовую шкалу.
        has_difference = peak > 1e-10
        title = f'Разность image_1 и {label}\n'
        if has_difference:
            title += f'Средняя: {mean:.3g}    Максимум: {peak:.3g}'
        else:
            title += 'Разность равна нулю с точностью расчёта'
            pixel_error = np.zeros_like(pixel_error)
        axis.set_title(title, fontsize=11, pad=10)
        image = axis.imshow(np.ma.array(pixel_error, mask=~mask), cmap=colors,
                            vmin=0, vmax=peak if has_difference else 1., interpolation='nearest')
        axis.set_axis_off()
        if has_difference:
            scale = figure.colorbar(image, ax=axis, shrink=.89, pad=.025,
                                   format=ticker.FuncFormatter(lambda value, _: f'{value:.3g}'))
            scale.set_ticks(np.linspace(0, peak, 5))
            scale.set_label('Уровни RGB до округления (0–255)', fontsize=10)
    figure.text(.5, .022, 'Средний модуль ошибки по R, G и B. Шкалы независимы. Серый фон — вне сферы.',
                ha='center', va='center', fontsize=10)
    return figure
