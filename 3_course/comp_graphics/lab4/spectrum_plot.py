"""Общий график спектров для файла результатов и интерактивного предпросмотра."""
from matplotlib.figure import Figure


def make_spectra_figure(wavelengths, result):
    figure = Figure(figsize=(11, 3.8), layout='constrained')
    axes = figure.subplots(1, 2)
    # Одинаковые таблицы двух ламп показываем одной парой кривых, разные — отдельно.
    for name in dict.fromkeys(result['light_spectra']):
        indices = [i for i, kind in enumerate(result['light_spectra']) if kind == name]
        label = f"{name} · ист. {', '.join(str(i+1) for i in indices)}"
        index = indices[0]
        color = {'RED': 'tab:red', 'BLUE': 'tab:blue'}.get(name)
        original = axes[0].plot(wavelengths, result['sources'][index], label=label,
                                color=color)[0]
        axes[0].plot(wavelengths, result['sources_A'][index], '--', color=original.get_color(),
                     label=f'{name} · восстановленный')
    axes[0].set(title='Спектральные формы источников', ylabel='S(λ), 1/нм')
    axes[1].plot(wavelengths, result['rho'], label='Исходный материал')
    axes[1].plot(wavelengths, result['rho_A'], '--', label='Восстановленный по RGB')
    axes[1].set(title='Коэффициент отражения', ylabel='ρ(λ)', ylim=(-.03, 1.05))
    for axis in axes:
        axis.set_xlabel('Длина волны, нм')
        axis.grid(alpha=.25)
        axis.legend(fontsize=8)
    return figure
