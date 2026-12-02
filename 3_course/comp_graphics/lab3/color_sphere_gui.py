#!/usr/bin/env python3
"""Интерактивная оболочка для лабораторной работы № 3."""

from __future__ import annotations

import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

import numpy as np
from PIL import Image, ImageTk

from color_sphere import (
    Scene,
    SpectrumModel,
    grayscale,
    load_cie_xyz,
    draw_spectrum_axes,
    material_reflectance,
    monitor_images,
    render_routes,
)


ROOT = Path(__file__).resolve().parent
PREVIEW_SIZE = (320, 240)
DISPLAY_SIZE = (720, 540)


DEFAULTS = {
    "sphere_x": 0.0,
    "sphere_y": 0.0,
    "sphere_z": 1800.0,
    "sphere_radius": 300.0,
    "light_1_x": -900.0,
    "light_1_y": -250.0,
    "light_1_z": 3500.0,
    "light_1_intensity": 1200.0,
    "light_2_x": 850.0,
    "light_2_y": 250.0,
    "light_2_z": 3300.0,
    "light_2_intensity": 900.0,
    "red_edge_nm": 585.0,
    "red_edge_width_nm": 18.0,
    "red_edge_height": 0.78,
    "blue_peak_nm": 445.0,
    "blue_peak_width_nm": 28.0,
    "blue_peak_height": 0.12,
    "red_source_nm": 625.0,
    "red_source_width_nm": 28.0,
    "blue_source_nm": 455.0,
    "blue_source_width_nm": 24.0,
    "axis_min_nm": 380.0,
    "axis_max_nm": 780.0,
    "axis_ymax": 1.0,
}


SLIDER_GROUPS = (
    (
        "Сфера",
        (
            ("sphere_x", "X центра, мм", -400, 400),
            ("sphere_y", "Y центра, мм", -300, 300),
            ("sphere_z", "Z центра, мм", 1200, 2300),
            ("sphere_radius", "Радиус, мм", 120, 420),
        ),
    ),
    (
        "Источник 1",
        (
            ("light_1_x", "X, мм", -1600, 1600),
            ("light_1_y", "Y, мм", -1200, 1200),
            ("light_1_z", "Z, мм", 2800, 4800),
            ("light_1_intensity", "Сила, Вт/ср", 0, 2500),
        ),
    ),
    (
        "Источник 2",
        (
            ("light_2_x", "X, мм", -1600, 1600),
            ("light_2_y", "Y, мм", -1200, 1200),
            ("light_2_z", "Z, мм", 2800, 4800),
            ("light_2_intensity", "Сила, Вт/ср", 0, 2500),
        ),
    ),
    (
        "Цвет поверхности",
        (
            ("red_edge_nm", "Краснеет с, нм", 480, 700),
            ("red_edge_width_nm", "Насколько плавно", 4, 80),
            ("red_edge_height", "Насколько красный", 0, 1),
            ("blue_peak_nm", "Синий всплеск, нм", 400, 520),
            ("blue_peak_width_nm", "Ширина всплеска", 4, 80),
            ("blue_peak_height", "Сила всплеска", 0, 0.6),
        ),
    ),
    (
        "Лампы в цветном режиме",
        (
            ("red_source_nm", "Цвет красной, нм", 540, 700),
            ("red_source_width_nm", "Ширина красной", 4, 80),
            ("blue_source_nm", "Цвет синей, нм", 400, 520),
            ("blue_source_width_nm", "Ширина синей", 4, 80),
        ),
    ),
    (
        "Масштаб графика спектров",
        (
            ("axis_min_nm", "Показать от, нм", 380, 700),
            ("axis_max_nm", "Показать до, нм", 460, 780),
            ("axis_ymax", "Верх шкалы Kd", 0.2, 1),
        ),
    ),
)


def parse_numeric_value(text: str, minimum: float, maximum: float) -> float:
    """Разобрать число из поля ввода и ограничить диапазоном ползунка."""
    value = float(text.strip().replace(",", "."))
    if not np.isfinite(value):
        raise ValueError("значение должно быть конечным числом")
    return min(maximum, max(minimum, value))


def create_scene(values: dict[str, float], size: tuple[int, int] = PREVIEW_SIZE) -> Scene:
    width_px, height_px = size
    return Scene(
        width_mm=1600.0,
        height_mm=1200.0,
        width_px=width_px,
        height_px=height_px,
        sphere_center=(values["sphere_x"], values["sphere_y"], values["sphere_z"]),
        sphere_radius_mm=values["sphere_radius"],
        light_positions=(
            (values["light_1_x"], values["light_1_y"], values["light_1_z"]),
            (values["light_2_x"], values["light_2_y"], values["light_2_z"]),
        ),
        light_intensities=(values["light_1_intensity"], values["light_2_intensity"]),
    )


def spectrum_model(values: dict[str, float]) -> SpectrumModel:
    """Собрать спектрограмму из ползунков. Лишние ключи сцены игнорируются."""
    return SpectrumModel(
        red_edge_nm=values["red_edge_nm"],
        red_edge_width_nm=values["red_edge_width_nm"],
        red_edge_height=values["red_edge_height"],
        blue_peak_nm=values["blue_peak_nm"],
        blue_peak_width_nm=values["blue_peak_width_nm"],
        blue_peak_height=values["blue_peak_height"],
        red_source_nm=values["red_source_nm"],
        red_source_width_nm=values["red_source_width_nm"],
        blue_source_nm=values["blue_source_nm"],
        blue_source_width_nm=values["blue_source_width_nm"],
    )


def calculate_images(
    scene: Scene,
    wavelengths: np.ndarray,
    cmf: np.ndarray,
    scenario: str,
    use_grayscale: bool,
    model: SpectrumModel | None = None,
) -> tuple[dict[str, np.ndarray], dict[str, float]]:
    result = render_routes(scene, wavelengths, cmf, scenario, model)
    spectral, rgb = monitor_images(
        result["rgb_spectral"], result["rgb_direct"], result["mask"]
    )
    if use_grayscale:
        spectral = np.repeat(grayscale(spectral)[..., None], 3, axis=-1)
        rgb = np.repeat(grayscale(rgb)[..., None], 3, axis=-1)

    difference = np.mean(np.abs(spectral.astype(float) - rgb.astype(float)), axis=-1)
    maximum = float(np.max(difference))
    normalized = difference / maximum if maximum > 0 else difference
    heatmap = np.stack(
        (
            255.0 * normalized,
            190.0 * normalized**2,
            230.0 * np.sqrt(normalized),
        ),
        axis=-1,
    ).astype(np.uint8)
    heatmap[~result["mask"]] = 0

    radiance = result["total_radiance"]
    stats = {
        "minimum": float(np.nanmin(radiance)),
        "maximum": float(np.nanmax(radiance)),
        "mean": float(np.nanmean(radiance)),
        "difference": float(np.mean(difference[result["mask"]])),
    }
    return {"spectral": spectral, "rgb": rgb, "difference": heatmap}, stats


class ColorSphereApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title("ЛР №3 — интерактивная цветная сфера")
        self.root.geometry("1280x760")
        self.root.minsize(1080, 680)

        self.wavelengths, self.cmf = load_cie_xyz(ROOT / "CIE_XYZ_1931_10nm.xls")
        self.values = {key: tk.DoubleVar(value=value) for key, value in DEFAULTS.items()}
        self.entry_values: dict[str, tk.StringVar] = {}
        self.slider_limits: dict[str, tuple[float, float]] = {}
        self.scenario = tk.StringVar(value="colored")
        self.use_grayscale = tk.BooleanVar(value=False)
        self.status = tk.StringVar(value="Подготовка предпросмотра…")
        self.after_id: str | None = None
        self.current_images: dict[str, np.ndarray] = {}
        self.photo_images: dict[str, ImageTk.PhotoImage] = {}
        self.image_labels: dict[str, ttk.Label] = {}

        self._build_layout()
        self.schedule_render()

    def _build_layout(self) -> None:
        container = ttk.Frame(self.root, padding=10)
        container.pack(fill="both", expand=True)
        container.columnconfigure(1, weight=1)
        container.rowconfigure(0, weight=1)

        scroll_wrap = ttk.Frame(container)
        scroll_wrap.grid(row=0, column=0, sticky="ns")
        scroll_wrap.rowconfigure(0, weight=1)
        controls_canvas = tk.Canvas(scroll_wrap, width=470, highlightthickness=0)
        controls_scroll = ttk.Scrollbar(scroll_wrap, orient="vertical", command=controls_canvas.yview)
        controls = ttk.Frame(controls_canvas, padding=(0, 0, 12, 0))
        controls.bind(
            "<Configure>",
            lambda _event: controls_canvas.configure(scrollregion=controls_canvas.bbox("all")),
        )
        controls_canvas.create_window((0, 0), window=controls, anchor="nw")
        controls_canvas.configure(yscrollcommand=controls_scroll.set)
        controls_canvas.grid(row=0, column=0, sticky="ns")
        controls_scroll.grid(row=0, column=1, sticky="ns")
        controls_canvas.bind_all(
            "<MouseWheel>",
            lambda event: controls_canvas.yview_scroll(int(-event.delta), "units"),
        )
        viewer = ttk.Frame(container)
        viewer.grid(row=0, column=1, sticky="nsew")
        viewer.rowconfigure(0, weight=1)
        viewer.columnconfigure(0, weight=1)

        mode = ttk.LabelFrame(controls, text="Режим", padding=8)
        mode.pack(fill="x", pady=(0, 8))
        ttk.Radiobutton(
            mode,
            text="Цветные источники",
            value="colored",
            variable=self.scenario,
            command=self.schedule_render,
        ).pack(anchor="w")
        ttk.Radiobutton(
            mode,
            text="Белые источники D65",
            value="white",
            variable=self.scenario,
            command=self.schedule_render,
        ).pack(anchor="w")
        ttk.Checkbutton(
            mode,
            text="Показывать в градациях серого",
            variable=self.use_grayscale,
            command=self.schedule_render,
        ).pack(anchor="w", pady=(4, 0))

        for title, sliders in SLIDER_GROUPS:
            group = ttk.LabelFrame(controls, text=title, padding=6)
            group.pack(fill="x", pady=(0, 7))
            for key, label, minimum, maximum in sliders:
                self._add_slider(group, key, label, minimum, maximum)

        buttons = ttk.Frame(controls)
        buttons.pack(fill="x", pady=(2, 8))
        ttk.Button(buttons, text="Сбросить", command=self.reset).pack(side="left")
        ttk.Button(buttons, text="Сохранить 800×600", command=self.save_active).pack(
            side="right"
        )
        ttk.Label(
            controls,
            textvariable=self.status,
            justify="left",
            wraplength=330,
        ).pack(fill="x")

        self.notebook = ttk.Notebook(viewer)
        self.notebook.grid(row=0, column=0, sticky="nsew")
        for key, title in (
            ("spectral", "Спектральный путь"),
            ("rgb", "RGB-путь"),
            ("difference", "Разность"),
        ):
            tab = ttk.Frame(self.notebook)
            label = ttk.Label(tab, anchor="center")
            label.pack(fill="both", expand=True)
            self.notebook.add(tab, text=title)
            self.image_labels[key] = label

        spectrum_tab = ttk.Frame(self.notebook)
        self.notebook.add(spectrum_tab, text="Спектры")
        self._build_spectrum_plot(spectrum_tab)

        hint = ttk.Label(
            viewer,
            text=(
                "«Цвет поверхности» и «Лампы в цветном режиме» меняют спектр и сферу. "
                "«Масштаб графика спектров» двигает только оси вкладки «Спектры». "
                "Чёрный цвет во вкладке «Разность» означает полное совпадение."
            ),
            anchor="center",
            padding=(0, 8, 0, 0),
        )
        hint.grid(row=1, column=0, sticky="ew")

    def _add_slider(
        self, parent: ttk.LabelFrame, key: str, label: str, minimum: float, maximum: float
    ) -> None:
        row = ttk.Frame(parent)
        row.pack(fill="x", pady=1)
        ttk.Label(row, text=label, width=20).pack(side="left")
        entry_value = tk.StringVar()
        entry = ttk.Entry(row, width=8, justify="right", textvariable=entry_value)
        entry.pack(side="right")
        entry.bind("<Return>", lambda _event, item=key: self._entry_changed(item))
        entry.bind("<FocusOut>", lambda _event, item=key: self._entry_changed(item))
        scale = ttk.Scale(
            row,
            from_=minimum,
            to=maximum,
            variable=self.values[key],
            command=lambda value, item=key: self._slider_changed(item, value),
            length=160,
        )
        scale.pack(side="left", fill="x", expand=True)
        self.entry_values[key] = entry_value
        self.slider_limits[key] = (minimum, maximum)
        self._sync_entry(key)

    def _slider_changed(self, key: str, _value: str) -> None:
        self._sync_entry(key)
        self.schedule_render()

    def _entry_changed(self, key: str) -> None:
        try:
            value = parse_numeric_value(
                self.entry_values[key].get(), *self.slider_limits[key]
            )
        except ValueError:
            self._sync_entry(key)
            self.root.bell()
            return
        self.values[key].set(value)
        self._sync_entry(key)
        self.schedule_render()

    def _sync_entry(self, key: str) -> None:
        text = f"{self.values[key].get():.3f}".rstrip("0").rstrip(".")
        self.entry_values[key].set(text)

    def _numeric_values(self) -> dict[str, float]:
        return {key: variable.get() for key, variable in self.values.items()}

    def schedule_render(self) -> None:
        if self.after_id is not None:
            self.root.after_cancel(self.after_id)
        self.after_id = self.root.after(120, self.render_preview)

    def render_preview(self) -> None:
        self.after_id = None
        started = time.perf_counter()
        try:
            values = self._numeric_values()
            model = spectrum_model(values)
            scene = create_scene(values)
            images, stats = calculate_images(
                scene,
                self.wavelengths,
                self.cmf,
                self.scenario.get(),
                self.use_grayscale.get(),
                model,
            )
            self._draw_spectra(model, values)
        except Exception as error:
            self.status.set(f"Ошибка расчёта: {error}")
            return

        self.current_images = images
        for key, array in images.items():
            image = Image.fromarray(array).resize(DISPLAY_SIZE, Image.Resampling.BILINEAR)
            photo = ImageTk.PhotoImage(image)
            self.photo_images[key] = photo
            self.image_labels[key].configure(image=photo)

        elapsed_ms = 1000.0 * (time.perf_counter() - started)
        self.status.set(
            "Яркость, Вт/(м²·ср):\n"
            f"min {stats['minimum']:.3f}   max {stats['maximum']:.3f}\n"
            f"среднее {stats['mean']:.3f}\n"
            f"средняя разность {stats['difference']:.2f}/255\n"
            f"пересчёт {elapsed_ms:.0f} мс"
        )

    def _build_spectrum_plot(self, parent: ttk.Frame) -> None:
        import matplotlib

        matplotlib.use("TkAgg")
        from matplotlib.backends.backend_tkagg import FigureCanvasTkAgg
        from matplotlib.figure import Figure

        self.spectrum_figure = Figure(figsize=(7.0, 5.0), dpi=100)
        self.spectrum_axes = (
            self.spectrum_figure.add_subplot(2, 1, 1),
            self.spectrum_figure.add_subplot(2, 1, 2),
        )
        self.spectrum_figure.tight_layout()
        self.spectrum_canvas = FigureCanvasTkAgg(self.spectrum_figure, master=parent)
        self.spectrum_canvas.get_tk_widget().pack(fill="both", expand=True)

    def _draw_spectra(self, model: SpectrumModel, values: dict[str, float]) -> None:
        wavelengths = self.wavelengths
        reflectance = material_reflectance(wavelengths, model)
        axis_min = min(values["axis_min_nm"], values["axis_max_nm"] - 10)
        axis_max = max(values["axis_max_nm"], axis_min + 10)
        sources, material = self.spectrum_axes
        draw_spectrum_axes(
            sources,
            material,
            wavelengths,
            reflectance,
            model,
            axis_min,
            axis_max,
            values["axis_ymax"],
        )
        self.spectrum_figure.tight_layout()
        self.spectrum_canvas.draw_idle()

    def reset(self) -> None:
        for key, value in DEFAULTS.items():
            self.values[key].set(value)
            self._sync_entry(key)
        self.scenario.set("colored")
        self.use_grayscale.set(False)
        self.schedule_render()

    def save_active(self) -> None:
        tab_index = self.notebook.index("current")
        image_keys = ("spectral", "rgb", "difference")
        saving_plot = tab_index >= len(image_keys)
        key = "spectra" if saving_plot else image_keys[tab_index]
        filename = filedialog.asksaveasfilename(
            title="Сохранить изображение",
            initialfile=f"{key}_{self.scenario.get()}.png",
            defaultextension=".png",
            filetypes=(("PNG", "*.png"),),
        )
        if not filename:
            return
        self.status.set("Сохранение…")
        self.root.update_idletasks()
        try:
            if saving_plot:
                self.spectrum_figure.savefig(filename, dpi=170)
            else:
                values = self._numeric_values()
                scene = create_scene(values, (800, 600))
                images, _ = calculate_images(
                    scene,
                    self.wavelengths,
                    self.cmf,
                    self.scenario.get(),
                    self.use_grayscale.get(),
                    spectrum_model(values),
                )
                Image.fromarray(images[key]).save(filename)
        except Exception as error:
            messagebox.showerror("Ошибка сохранения", str(error))
            self.schedule_render()
            return
        self.status.set(f"Сохранено: {filename}")


def main() -> None:
    root = tk.Tk()
    ColorSphereApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
