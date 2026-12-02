"""Настройки сцены и быстрый предпросмотр белой сферы в Tkinter."""
from __future__ import annotations

from dataclasses import asdict, replace
import json
import math
from pathlib import Path
import time
import tkinter as tk
from tkinter import messagebox, ttk

import numpy as np
from matplotlib.backends.backend_agg import FigureCanvasAgg
from PIL import Image, ImageTk

import lab4_model as model
from spectrum_plot import make_spectra_figure
from difference_plot import make_difference_figure


CONTROL_GROUPS = (
    ('Сфера', (
        ('sphere_x', 'X центра, мм', -400., 400.),
        ('sphere_y', 'Y центра, мм', -300., 300.),
        ('sphere_z', 'Z центра, мм', 1200., 2300.),
        ('sphere_radius', 'Радиус, мм', 120., 420.),
        ('reflectance_tilt_pct', 'Перепад ρ, %', -model.core.MAX_REFLECTANCE_TILT_PCT,
         model.core.MAX_REFLECTANCE_TILT_PCT),
    )),
    ('Источник 1', (
        ('light_1_x', 'X, мм', -1600., 1600.),
        ('light_1_y', 'Y, мм', -1200., 1200.),
        ('light_1_z', 'Z, мм', 2800., 4800.),
        ('light_1_intensity', 'Сила, Вт/ср', .01, 2500.),
    )),
    ('Источник 2', (
        ('light_2_x', 'X, мм', -1600., 1600.),
        ('light_2_y', 'Y, мм', -1200., 1200.),
        ('light_2_z', 'Z, мм', 2800., 4800.),
        ('light_2_intensity', 'Сила, Вт/ср', .01, 2500.),
    )),
)


def parse_numeric_value(text, minimum, maximum):
    """Принимаем десятичную точку и запятую; неверные значения не подменяем."""
    value = float(text.strip().replace(',', '.'))
    if not math.isfinite(value):
        raise ValueError('Нужно конечное число')
    if not minimum <= value <= maximum:
        raise ValueError(f'Допустимый диапазон: {minimum:g}…{maximum:g}')
    return value


def scene_values(scene):
    """Плоские значения для ползунков; камера и экран остаются в исходной сцене."""
    values = dict(zip(('sphere_x', 'sphere_y', 'sphere_z'), scene.sphere_center))
    values['sphere_radius'] = scene.sphere_radius_mm
    values['reflectance_tilt_pct'] = scene.reflectance_tilt_pct
    for index, (position, intensity) in enumerate(zip(scene.light_positions, scene.light_intensities), 1):
        values.update({f'light_{index}_{axis}': value for axis, value in zip('xyz', position)})
        values[f'light_{index}_intensity'] = intensity
    return values


def scene_from_values(initial, values, light_spectra=None, sphere_color=None, sphere_spectrum=None):
    """Переносим настройки в сцену полного разрешения и проверяем геометрию."""
    scene = replace(
        initial,
        sphere_center=tuple(values[f'sphere_{axis}'] for axis in 'xyz'),
        sphere_radius_mm=values['sphere_radius'],
        reflectance_tilt_pct=values['reflectance_tilt_pct'],
        light_positions=tuple(tuple(values[f'light_{index}_{axis}'] for axis in 'xyz')
                              for index in range(1, len(initial.light_positions)+1)),
        light_intensities=tuple(values[f'light_{index}_intensity']
                                for index in range(1, len(initial.light_positions)+1)),
        light_spectra=initial.light_spectra if light_spectra is None else tuple(light_spectra),
        sphere_color=initial.sphere_color if sphere_color is None else sphere_color,
        sphere_spectrum=initial.sphere_spectrum if sphere_spectrum is None else sphere_spectrum,
    )
    model.validate_scene(scene)
    return scene


def preview_scene(scene):
    # Уменьшаем разрешение с сохранением точного отношения сторон и квадратных пикселей.
    divisor = math.gcd(scene.width_px, scene.height_px)
    unit_width, unit_height = scene.width_px//divisor, scene.height_px//divisor
    multiplier = max(1, 320//max(unit_width, unit_height))
    return replace(scene, width_px=unit_width*multiplier, height_px=unit_height*multiplier)


def calculate_preview(scene, wavelengths, cmf, include_spectra=False):
    """Тот же физический расчет, что и при сохранении, но на небольшой сетке."""
    result = model.render(preview_scene(scene), wavelengths, cmf)
    images, monitor_maximum = model.monitor_images(result)
    mask = result['mask']
    # Разность RGB по каналам в уровнях 0–255; фон исключен из средней ошибки.
    difference = np.abs(images['rgb_A'].astype(float)-images['rgb_1'].astype(float))
    stats = {
        'minimum': float(result['radiance_A'][mask].min()),
        'maximum': float(result['radiance_A'][mask].max()),
        'mae': float(difference[mask].mean()),
    }
    figures = {'difference': make_difference_figure(result, monitor_maximum)}
    if include_spectra:
        # График строится из текущего расчета, поэтому выбор спектра не оставляет старую кривую.
        figures['spectra'] = make_spectra_figure(wavelengths, result)
    for key, figure in figures.items():
        canvas = FigureCanvasAgg(figure)
        canvas.draw()
        images[key] = np.asarray(canvas.buffer_rgba())[..., :3].copy()
    return images, stats


class Lab4App:
    def __init__(self, root, initial_scene, output, save_calculation):
        self.root = root
        self.initial_scene = initial_scene
        self.output = Path(output)
        self.save_calculation = save_calculation
        self.wavelengths, self.cmf = model.core.load_cie_xyz(
            Path(__file__).parent/'CIE_XYZ_1931_10nm.xls')
        self.values = {key: tk.DoubleVar(value=value)
                       for key, value in scene_values(initial_scene).items()}
        self.spectrum_choices = [tk.StringVar(value=name) for name in initial_scene.light_spectra]
        self.sphere_color_choice = tk.StringVar(value=model.core.SPHERE_COLORS[initial_scene.sphere_color])
        self.sphere_spectrum_choice = tk.StringVar(value=model.core.SPHERE_SPECTRA[initial_scene.sphere_spectrum])
        self.spectra_settings = None
        self.scene_title = tk.StringVar()
        self.entries = {}
        self.limits = {}
        self.labels = {}
        self.photos = {}
        self.current_images = {}
        self.pending_render = None
        self.pending_resize = None
        self.status = tk.StringVar(value='Подготовка предпросмотра…')
        self.root.title('ЛР4 · Восстановление спектра по RGB')
        self.root.geometry('1280x800')
        self.root.minsize(1080, 740)
        self._build_layout()
        self.schedule_render()

    def _build_layout(self):
        container = ttk.Frame(self.root, padding=10)
        container.pack(fill='both', expand=True)
        container.columnconfigure(1, weight=1)
        container.rowconfigure(0, weight=1)
        controls = ttk.Frame(container, padding=(0, 0, 12, 0))
        controls.grid(row=0, column=0, sticky='ns')
        viewer = ttk.Frame(container)
        viewer.grid(row=0, column=1, sticky='nsew')
        viewer.columnconfigure(0, weight=1)
        viewer.rowconfigure(1, weight=1)
        ttk.Label(viewer, textvariable=self.scene_title,
                  font=('TkDefaultFont', 14, 'bold'), padding=(0, 0, 0, 10)).grid(sticky='w')

        for index, (title, fields) in enumerate(CONTROL_GROUPS):
            group = ttk.LabelFrame(controls, text=title, padding=7)
            group.pack(fill='x', pady=(0, 8))
            if index == 0:
                for label, choices, variable in (
                    ('Цвет', model.core.SPHERE_COLORS, self.sphere_color_choice),
                    ('Спектр ρ', model.core.SPHERE_SPECTRA, self.sphere_spectrum_choice),
                ):
                    row = ttk.Frame(group)
                    row.pack(fill='x', pady=(0, 5))
                    ttk.Label(row, text=label, width=13).pack(side='left')
                    choice = ttk.Combobox(row, values=tuple(choices.values()), state='readonly',
                                          textvariable=variable, width=12)
                    choice.pack(side='right')
                    choice.bind('<<ComboboxSelected>>', lambda event: self.schedule_render())
            if index > 0:
                row = ttk.Frame(group)
                row.pack(fill='x', pady=(0, 5))
                ttk.Label(row, text='Спектр', width=13).pack(side='left')
                choice = ttk.Combobox(row, values=model.core.ILLUMINANT_NAMES, state='readonly',
                                      textvariable=self.spectrum_choices[index-1], width=12)
                choice.pack(side='right')
                choice.bind('<<ComboboxSelected>>', lambda event: self.schedule_render())
            for key, label, minimum, maximum in fields:
                self._add_control(group, key, label, minimum, maximum)

        buttons = ttk.Frame(controls)
        buttons.pack(fill='x', pady=(4, 8))
        ttk.Button(buttons, text='Сбросить', command=self.reset).pack(side='left')
        size = f'{self.initial_scene.width_px}×{self.initial_scene.height_px}'
        self.save_button = ttk.Button(buttons, text=f'Сохранить {size}', command=self.save)
        self.save_button.pack(side='right')
        ttk.Label(controls, textvariable=self.status, wraplength=340,
                  justify='left').pack(fill='x', pady=(4, 0))

        self.tabs = ttk.Notebook(viewer)
        self.tabs.grid(row=1, column=0, sticky='nsew')
        comparison = ttk.Frame(self.tabs, padding=6)
        comparison.rowconfigure(0, weight=1)
        self.tabs.add(comparison, text='Изображения')
        for column, (key, title) in enumerate((('rgb_1', 'image_1 · исходные спектры'),
                                              ('rgb_2', 'image_2 · расчёт в RGB'),
                                              ('rgb_A', 'image_A · восстановление'))):
            comparison.columnconfigure(column, weight=1, uniform='image')
            panel = ttk.LabelFrame(comparison, text=title, padding=4)
            panel.grid(row=0, column=column, sticky='nsew', padx=2)
            label = ttk.Label(panel, anchor='center')
            label.pack(fill='both', expand=True)
            self.labels[key] = label
        for key, title in (('spectra', 'Спектры'), ('difference', 'Разность')):
            tab = ttk.Frame(self.tabs, padding=6)
            self.tabs.add(tab, text=title)
            label = ttk.Label(tab, anchor='center')
            label.pack(fill='both', expand=True)
            self.labels[key] = label
        ttk.Label(viewer, text='Перепад ρ: плюс — спад к красному краю, минус — рост. '
                  'Кнопка «Сохранить» записывает полный расчёт в папку результатов.',
                  wraplength=700, padding=(0, 8)).grid(row=2, column=0, sticky='w')
        self.tabs.bind('<Configure>', self._schedule_resize)
        self._load_spectra()

    def _add_control(self, parent, key, title, minimum, maximum):
        row = ttk.Frame(parent)
        row.pack(fill='x', pady=3)
        ttk.Label(row, text=title, width=13).pack(side='left')
        # Если scene.json содержит значение за обычным диапазоном ползунка, сохраняем его.
        minimum = min(minimum, self.values[key].get())
        maximum = max(maximum, self.values[key].get())
        self.limits[key] = (minimum, maximum)
        self.entries[key] = tk.StringVar()
        entry = ttk.Entry(row, textvariable=self.entries[key], width=9, justify='right')
        entry.pack(side='right', padx=(5, 0))
        scale = ttk.Scale(row, from_=minimum, to=maximum, variable=self.values[key],
                          command=lambda value, item=key: self._slider_changed(item), length=130)
        scale.pack(side='left', fill='x', expand=True)
        entry.bind('<Return>', lambda event, item=key: self._entry_changed(item))
        entry.bind('<FocusOut>', lambda event, item=key: self._entry_changed(item))
        self._sync_entry(key)

    def _sync_entry(self, key):
        self.entries[key].set(f'{self.values[key].get():.3f}'.rstrip('0').rstrip('.'))

    def _slider_changed(self, key):
        self._sync_entry(key)
        self.schedule_render()

    def _entry_changed(self, key):
        try:
            value = parse_numeric_value(self.entries[key].get(), *self.limits[key])
        except ValueError as error:
            self.status.set(f'Ошибка ввода: {error}')
            self._sync_entry(key)
            return
        self.values[key].set(value)
        self._sync_entry(key)
        self.schedule_render()

    def _scene(self):
        values = {key: variable.get() for key, variable in self.values.items()}
        for key, entry in self.entries.items():
            values[key] = parse_numeric_value(entry.get(), *self.limits[key])
        return scene_from_values(self.initial_scene, values,
                                 tuple(choice.get() for choice in self.spectrum_choices),
                                 next(key for key, label in model.core.SPHERE_COLORS.items()
                                      if label == self.sphere_color_choice.get()),
                                 next(key for key, label in model.core.SPHERE_SPECTRA.items()
                                      if label == self.sphere_spectrum_choice.get()))

    def schedule_render(self):
        if self.pending_render is not None:
            self.root.after_cancel(self.pending_render)
        self.pending_render = self.root.after(180, self.render_preview)

    def render_preview(self):
        self.pending_render = None
        started = time.perf_counter()
        try:
            scene = self._scene()
            spectra_settings = (scene.light_spectra, scene.reflectance_tilt_pct,
                                scene.sphere_color, scene.sphere_spectrum)
            images, stats = calculate_preview(scene, self.wavelengths, self.cmf,
                                             include_spectra=spectra_settings != self.spectra_settings)
        except ValueError as error:
            self.status.set(f'Ошибка параметров: {error}\nПоказан последний успешный расчёт.')
            return
        self.spectra_settings = spectra_settings
        self.scene_title.set(f'{model.core.SPHERE_COLORS[scene.sphere_color]} · '
                             f'{model.core.SPHERE_SPECTRA[scene.sphere_spectrum]} спектр · '
                             f'перепад ρ {scene.reflectance_tilt_pct:g} % · '
                             + ' + '.join(scene.light_spectra))
        self.current_images.update({key: Image.fromarray(array) for key, array in images.items()})
        self._draw_images()
        # Время в миллисекундах: t_ms = (t_end - t_start)·1000.
        elapsed_ms = (time.perf_counter()-started)*1000
        self.status.set('Предпросмотр · яркость L_A, Вт/(м²·ср):\n'
                        f"min {stats['minimum']:.3f} · max {stats['maximum']:.3f}\n"
                        f"MAE PNG (A,1): {stats['mae']:.6f} / 255\n"
                        f'Пересчёт: {elapsed_ms:.0f} мс')

    def _load_spectra(self):
        path = self.output/'spectra_white.png'
        if path.exists():
            with Image.open(path) as image:
                self.current_images['spectra'] = image.copy()
        else:
            self.labels['spectra'].configure(text='График появится после сохранения расчёта.')

    def _schedule_resize(self, event):
        if self.pending_resize is not None:
            self.root.after_cancel(self.pending_resize)
        self.pending_resize = self.root.after(60, self._draw_images)

    def _draw_images(self):
        self.pending_resize = None
        width = max(300, self.tabs.winfo_width()-35)
        height = max(200, self.tabs.winfo_height()-55)
        for key, source in self.current_images.items():
            image = source.copy()
            # Три изображения располагаются рядом, остальные занимают всю вкладку.
            image.thumbnail((max(80, (width-40)//3), height) if key.startswith('rgb_')
                            else (width, height), Image.Resampling.LANCZOS)
            self.photos[key] = ImageTk.PhotoImage(image)
            self.labels[key].configure(image=self.photos[key], text='')

    def reset(self):
        self.sphere_color_choice.set(model.core.SPHERE_COLORS[self.initial_scene.sphere_color])
        self.sphere_spectrum_choice.set(model.core.SPHERE_SPECTRA[self.initial_scene.sphere_spectrum])
        for choice, name in zip(self.spectrum_choices, self.initial_scene.light_spectra):
            choice.set(name)
        for key, value in scene_values(self.initial_scene).items():
            self.values[key].set(value)
            if key in self.entries:
                self._sync_entry(key)
        self.schedule_render()

    def save(self):
        try:
            scene = self._scene()
        except ValueError as error:
            messagebox.showerror('Ошибка параметров', str(error), parent=self.root)
            return
        if self.pending_render is not None:
            self.root.after_cancel(self.pending_render)
            self.pending_render = None
        self.save_button.state(['disabled'])
        self.status.set('Сохраняем изображения, спектры и абсолютные данные…')
        self.root.update_idletasks()
        try:
            self.save_calculation(scene, self.output)
            (self.output/'scene.json').write_text(
                json.dumps(asdict(scene), ensure_ascii=False, indent=2), encoding='utf-8')
        except Exception as error:
            messagebox.showerror('Ошибка сохранения', str(error), parent=self.root)
            self.status.set(f'Ошибка сохранения: {error}')
        else:
            self._load_spectra()
            self.render_preview()
            self.status.set(f'Полный расчёт {scene.width_px}×{scene.height_px} сохранён:\n{self.output}')
        finally:
            self.save_button.state(['!disabled'])
