"""Распределение яркости на сфере: трассировка лучей и модель Блинна–Фонга."""
from __future__ import annotations

import csv
import math
import tkinter as tk
from dataclasses import dataclass, field
from tkinter import filedialog, messagebox, ttk

try:
    from PIL import Image, ImageTk
except ImportError as exc:
    raise SystemExit("Для сохранения PNG установите Pillow: python -m pip install Pillow") from exc


@dataclass
class LightSource:
    x: float
    y: float
    z: float
    intensity: float
    tilt_deg: float = 0.0
    azimuth_deg: float = 0.0


@dataclass
class Settings:
    width_mm: float = 2500
    height_mm: float = 2500
    width_px: int = 320
    height_px: int = 320
    observer_x: float = 0
    observer_y: float = 0
    observer_z: float = 9000
    look_tilt_deg: float = 0.0
    look_azimuth_deg: float = 0.0
    center_x: float = 0
    center_y: float = 0
    center_z: float = 3000
    radius: float = 800
    lights: list[LightSource] = field(default_factory=lambda: [LightSource(0, 0, 6000, 1000, 0, 0)])
    kd: float = 0.8
    ks: float = 0.8
    shininess: float = 48


Vec3 = tuple[float, float, float]


def sub(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def dot(a: Vec3, b: Vec3) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def normalize(a: Vec3) -> Vec3:
    length = math.sqrt(dot(a, a))
    return (a[0] / length, a[1] / length, a[2] / length)


FIELDS = [
    ("Экран", [("Ширина, мм", "width_mm"), ("Высота, мм", "height_mm"), ("Ширина, px", "width_px"), ("Высота, px", "height_px")]),
    ("Наблюдатель и сфера", [
        ("X наблюдателя, мм", "observer_x"),
        ("Y наблюдателя, мм", "observer_y"),
        ("Z наблюдателя, мм", "observer_z"),
        ("Наклон взгляда θ°", "look_tilt_deg"),
        ("Азимут взгляда φ°", "look_azimuth_deg"),
        ("Центр X, мм", "center_x"),
        ("Центр Y, мм", "center_y"),
        ("Центр Z, мм", "center_z"),
        ("Радиус, мм", "radius"),
    ]),
    ("Блинн–Фонг", [("k𝒹", "kd"), ("kₛ", "ks"), ("Показатель kₑ", "shininess")]),
]


def calculate(s: Settings):
    """Сетка яркости в Вт/(ср·м²), точки попадания и шаг пикселя в мм."""
    w, h = s.width_px, s.height_px
    # Шаг пикселя в мм. Для квадратных пикселей dx = dy.
    dx, dy = s.width_mm / w, s.height_mm / h
    if not math.isclose(dx, dy, rel_tol=1e-6, abs_tol=1e-6):
        raise ValueError("Разрешение должно давать квадратные пиксели: ширина/px = высота/px.")
    if w < 200 or h < 200 or w > 800 or h > 800:
        raise ValueError("Разрешение: от 200 до 800 пикселей по каждой стороне.")
    if not (100 <= s.width_mm <= 10000 and 100 <= s.height_mm <= 10000):
        raise ValueError("Размеры экрана должны быть в диапазоне 100–10000 мм.")
    if min(s.width_mm, s.height_mm, s.radius, s.shininess) <= 0:
        raise ValueError("Размеры, радиус и показатель n должны быть больше нуля.")
    if not (0 <= s.kd <= 1 and 0 <= s.ks <= 1):
        raise ValueError("Коэффициенты k𝒹 и kₛ должны быть в диапазоне 0–1.")
    if not (-10000 <= s.center_x <= 10000 and -10000 <= s.center_y <= 10000 and
            100 <= s.center_z <= 10000):
        raise ValueError("Координаты центра сферы выходят за диапазоны задания.")
    if not s.lights:
        raise ValueError("Добавьте хотя бы один источник света.")
    for number, light in enumerate(s.lights, 1):
        if not (-10000 <= light.x <= 10000 and -10000 <= light.y <= 10000 and
                100 <= light.z <= 10000):
            raise ValueError(f"Координаты источника {number} выходят за диапазоны задания.")
        if not (0.01 <= light.intensity <= 10000):
            raise ValueError(f"Сила излучения источника {number} должна быть в диапазоне 0.01–10000 Вт/ср.")

    if not (-10000 <= s.observer_x <= 10000 and -10000 <= s.observer_y <= 10000 and
            100 <= s.observer_z <= 10000):
        raise ValueError("Координаты наблюдателя выходят за диапазоны задания.")

    # Наблюдатель O и направление взгляда F.
    # При θ = 0 взгляд вертикально вниз, F = (0, 0, −1), как у источника.
    # Наклон θ отводит взгляд от вертикали, азимут φ поворачивает его вокруг Z.
    ox, oy, oz = s.observer_x, s.observer_y, s.observer_z
    cx, cy, cz = s.center_x, s.center_y, s.center_z
    look_tilt = math.radians(s.look_tilt_deg)
    look_azimuth = math.radians(s.look_azimuth_deg)
    fx = math.sin(look_tilt) * math.cos(look_azimuth)
    fy = math.sin(look_tilt) * math.sin(look_azimuth)
    fz = -math.cos(look_tilt)

    # Экран перпендикулярен взгляду. Расстояние — половина пути до центра сферы,
    # чтобы при θ = φ = 0 и O = (0, 0, zO) плоскость совпала с прежней z_s.
    to_cx, to_cy, to_cz = cx - ox, cy - oy, cz - oz
    to_center = math.sqrt(to_cx * to_cx + to_cy * to_cy + to_cz * to_cz)
    if to_center < 1e-6:
        raise ValueError("Наблюдатель совпал с центром сферы.")
    screen_dist = to_center / 2

    # Базис экрана: вправо и вверх. При взгляде вдоль −Z это оси +X и +Y.
    # Если взгляд почти вдоль мировой вертикали +Y, берём запасную ось +Z.
    upx, upy, upz = (0.0, 0.0, 1.0) if abs(fy) > 0.99 else (0.0, 1.0, 0.0)
    rx = fy * upz - fz * upy
    ry = fz * upx - fx * upz
    rz = fx * upy - fy * upx
    right_len = math.sqrt(rx * rx + ry * ry + rz * rz)
    rx, ry, rz = rx / right_len, ry / right_len, rz / right_len
    ux = ry * fz - rz * fy
    uy = rz * fx - rx * fz
    uz = rx * fy - ry * fx

    scx = ox + fx * screen_dist
    scy = oy + fy * screen_dist
    scz = oz + fz * screen_dist

    # Ось диаграммы A. При наклоне 0° источник смотрит вертикально вниз, A = (0, 0, −1).
    # Наклон θ отводит ось от вертикали, азимут φ поворачивает её вокруг Z:
    # A = (sin θ · cos φ, sin θ · sin φ, −cos θ).
    sources = []
    for item in s.lights:
        tilt = math.radians(item.tilt_deg)
        azimuth = math.radians(item.azimuth_deg)
        ax = math.sin(tilt) * math.cos(azimuth)
        ay = math.sin(tilt) * math.sin(azimuth)
        az = -math.cos(tilt)
        sources.append((item.x, item.y, item.z, ax, ay, az, item.intensity))

    # O — наблюдатель, C — центр сферы. OC = O − C не зависит от пикселя.
    O = (ox, oy, oz)
    C = (cx, cy, cz)
    OC = sub(O, C)

    grid, hits = [], []
    for row in range(h):
        # Центр пикселя: y = H/2 − (строка + 1/2) · dy. Строка 0 — верх экрана.
        y = s.height_mm / 2 - (row + 0.5) * dy
        vals, row_hits = [], []
        for col in range(w):
            # Центр пикселя: x = −W/2 + (столбец + 1/2) · dx. Столбец 0 — левый край.
            x = -s.width_mm / 2 + (col + 0.5) * dx

            # Точка экрана и единичное направление луча D = normalize(точка экрана − O).
            screen = (scx + x * rx + y * ux, scy + x * ry + y * uy, scz + x * rz + y * uz)
            D = normalize(sub(screen, O))

            # Ищем одно число t — расстояние вдоль луча до сферы.
            # После t мм пути точка луча: P = O + t·D. На сфере |P − C| = R,
            # то есть P − C = OC + t·D и |OC + t·D| = R.
            # Квадрат длины — скалярное произведение вектора на себя:
            # |OC + t·D|² = OC·OC + 2t·(OC·D) + t²·(D·D) = R².
            # D единичный, поэтому D·D = 1. Перенос R² влево даёт
            # t² + b·t + c = 0,
            # где b = 2·(OC·D) — насколько луч направлен к центру,
            # c = |OC|² − R² — зазор при t = 0 (c > 0, наблюдатель снаружи).
            b = 2 * dot(OC, D)
            c = dot(OC, OC) - s.radius * s.radius
            # Перед t² стоит 1, поэтому Δ = b² − 4c.
            # Δ > 0 — вход и выход, Δ = 0 — касание, Δ < 0 — луч мимо сферы.
            delta = b * b - 4 * c
            if delta < 0:
                vals.append(0.0)
                row_hits.append(None)
                continue
            # Корни (−b ± √Δ) / 2. Меньший, со знаком «−», — ближайший вход.
            t = (-b - math.sqrt(delta)) / 2
            # t ≤ 0: пересечение позади наблюдателя, пиксель сферы не видит.
            if t <= 0:
                vals.append(0.0)
                row_hits.append(None)
                continue

            # P = O + tD,  N = normalize(P − C),  V = normalize(O − P).
            P = (O[0] + t * D[0], O[1] + t * D[1], O[2] + t * D[2])
            N = normalize(sub(P, C))
            V = normalize(sub(O, P))
            px, py, pz = P
            nx, ny, nz = N
            vx, vy, vz = V

            # B(P, V) = (1/π) · Σ E_i(P) · f_i
            brightness_sum = 0.0
            for lx, ly, lz, ax, ay, az, intensity in sources:
                # L = normalize(положение источника − P)
                lux, luy, luz = lx - px, ly - py, lz - pz
                light_len = math.sqrt(lux * lux + luy * luy + luz * luz)
                Lx, Ly, Lz = lux / light_len, luy / light_len, luz / light_len
                # r в метрах: координаты сцены заданы в миллиметрах.
                r_squared = max((light_len / 1000) ** 2, 1e-18)

                # I(s) = I0 · max(0, A · (−L)) — ламбертовская диаграмма источника.
                source_cos = max(0.0, ax * (-Lx) + ay * (-Ly) + az * (-Lz))
                emitted = intensity * source_cos

                # E(P) = I(s) · max(0, N · L) / r² — облучённость.
                surface_cos = max(0.0, nx * Lx + ny * Ly + nz * Lz)
                irradiance = emitted * surface_cos / r_squared

                # h = normalize(L + V) — полувектор Блинна.
                hx, hy, hz = Lx + vx, Ly + vy, Lz + vz
                h_len = math.sqrt(hx * hx + hy * hy + hz * hz)
                hx, hy, hz = hx / h_len, hy / h_len, hz / h_len
                # f = kd + ks · max(0, N · h)^ke
                specular = max(0.0, nx * hx + ny * hy + nz * hz) ** s.shininess
                reflection = s.kd + s.ks * specular

                brightness_sum += irradiance * reflection

            brightness = brightness_sum / math.pi
            vals.append(brightness)
            row_hits.append((px, py, pz))
        grid.append(vals)
        hits.append(row_hits)
    return grid, hits, dx


def write_png(grid, path):
    maximum = max((v for row in grid for v in row), default=0.0)
    rows = [[round(255 * v / maximum) if maximum else 0 for v in row] for row in grid]
    image = Image.new("L", (len(rows[0]), len(rows)))
    image.putdata([v for row in rows for v in row])
    image.save(path)


def export_csv(grid, hits, path):
    h, w = len(grid), len(grid[0])
    if not any(hits[y][x] is not None for y in range(h) for x in range(w)):
        with open(path, "w", newline="", encoding="utf-8-sig") as f:
            out = csv.writer(f, delimiter=";")
            out.writerow(["Тип", "Строка", "Столбец", "Яркость, Вт/(ср·м²)"])
            out.writerow(["Видимых пикселей нет"])
            out.writerow([])
            out.writerow(["Абсолютные значения по экрану (строки сверху вниз)"])
            out.writerow(["y\\x"] + list(range(w)))
            for y, row in enumerate(grid):
                out.writerow([y] + [f"{v:.10g}" for v in row])
        return 0.0, 0.0, []

    max_y, max_x = max(((y, x) for y in range(h) for x in range(w) if hits[y][x]), key=lambda q: grid[q[0]][q[1]])
    min_y, min_x = min(((y, x) for y in range(h) for x in range(w) if hits[y][x]), key=lambda q: grid[q[0]][q[1]])
    # Контрольные точки: центр видимой области и ближайшие пиксели слева и сверху.
    coords = [(h // 2, w // 2), (h // 2, 0), (0, w // 2)]
    samples = []
    for label, (ty, tx) in zip(("центр", "слева", "сверху"), coords):
        valid = [(y, x) for y in range(h) for x in range(w) if hits[y][x] is not None]
        yy, xx = min(valid, key=lambda q: (q[0]-ty)**2 + (q[1]-tx)**2)
        samples.append((label, yy, xx, grid[yy][xx]))
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        out = csv.writer(f, delimiter=";")
        out.writerow(["Тип", "Строка", "Столбец", "Яркость, Вт/(ср·м²)"])
        out.writerow(["Максимум", max_y, max_x, f"{grid[max_y][max_x]:.10g}"])
        out.writerow(["Минимум по видимой сфере", min_y, min_x, f"{grid[min_y][min_x]:.10g}"])
        for sample in samples:
            out.writerow([sample[0], sample[1], sample[2], f"{sample[3]:.10g}"])
        out.writerow([])
        out.writerow(["Абсолютные значения по экрану (строки сверху вниз)"])
        out.writerow(["y\\x"] + list(range(w)))
        for y, row in enumerate(grid): out.writerow([y] + [f"{v:.10g}" for v in row])
    return grid[max_y][max_x], grid[min_y][min_x], samples


class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Яркость на сфере — ЛР 2")
        self.geometry("1600x780")
        self.minsize(1500, 720)
        self.entries = {}
        self.source_rows = []
        self.grid_values = self.hit_values = None
        self.preview = None
        self._update_job = None
        self._build()
        self.calculate_and_show()

    def _build(self):
        root = ttk.Frame(self, padding=14); root.pack(fill="both", expand=True)
        left_shell = ttk.Frame(root, width=500)
        left_shell.pack(side="left", fill="y", padx=(0, 16))
        left_shell.pack_propagate(False)
        ttk.Label(left_shell, text="Параметры расчёта", font=("TkDefaultFont", 15, "bold")).pack(anchor="w", pady=(0, 8))
        ttk.Button(left_shell, text="Рассчитать", command=self.calculate_and_show).pack(fill="x", pady=(0, 4))
        action_row = ttk.Frame(left_shell); action_row.pack(fill="x", pady=(0, 7))
        ttk.Button(action_row, text="Сохранить PNG", command=self.save_png).pack(side="left", expand=True, fill="x", padx=(0, 3))
        ttk.Button(action_row, text="Экспорт CSV", command=self.save_csv).pack(side="left", expand=True, fill="x", padx=(3, 0))
        scroll_area = ttk.Frame(left_shell); scroll_area.pack(fill="both", expand=True)
        self.params_canvas = tk.Canvas(scroll_area, highlightthickness=0, width=390,
                                       background=ttk.Style().lookup("TFrame", "background"))
        scrollbar = ttk.Scrollbar(scroll_area, orient="vertical", command=self.params_canvas.yview)
        self.params_canvas.configure(yscrollcommand=scrollbar.set)
        scrollbar.pack(side="right", fill="y")
        self.params_canvas.pack(side="left", fill="both", expand=True)
        left = ttk.Frame(self.params_canvas)
        self._params_window = self.params_canvas.create_window((0, 0), window=left, anchor="nw")
        left.bind("<Configure>", lambda _event: self.params_canvas.configure(
            scrollregion=self.params_canvas.bbox("all")))
        self.params_canvas.bind("<Configure>", lambda event: self.params_canvas.itemconfigure(
            self._params_window, width=event.width))
        self.params_canvas.bind("<MouseWheel>", self._scroll_parameters)
        defaults = Settings()
        for title, fields in FIELDS:
            box = ttk.LabelFrame(left, text=title, padding=(8, 5)); box.pack(fill="x", pady=4)
            for label, key in fields:
                line = ttk.Frame(box); line.pack(fill="x", pady=2)
                ttk.Label(line, text=label, width=19).pack(side="left")
                ent = ttk.Entry(line, width=11); ent.insert(0, str(getattr(defaults, key)))
                ent.pack(side="right"); self.entries[key] = ent
                ent.bind("<KeyRelease>", self.schedule_recalculation)
                ent.bind("<FocusOut>", self.schedule_recalculation)
        source_box = ttk.LabelFrame(left, text="Точечные источники", padding=(8, 5))
        source_box.pack(fill="x", pady=4)
        self.source_rows_frame = ttk.Frame(source_box)
        self.source_rows_frame.pack(fill="x")
        for col, label in enumerate(("X", "Y", "Z", "I₀", "θ°", "φ°", "")):
            ttk.Label(self.source_rows_frame, text=label, width=6, anchor="center").grid(row=0, column=col, padx=1)
        self.add_source_button = ttk.Button(source_box, text="+ Добавить источник", command=self.add_source)
        self.add_source_button.pack(fill="x", pady=(5, 0))
        self.add_source((0, 0, 6000, 1000, 0, 0))
        right = ttk.Frame(root); right.pack(side="left", fill="both", expand=True)
        views = ttk.Frame(right); views.pack(fill="both", expand=True)
        brightness = ttk.Frame(views); brightness.pack(side="left", fill="both", expand=True)
        ttk.Label(brightness, text="Распределение яркости", font=("TkDefaultFont", 15, "bold")).pack(anchor="w")
        self.image_label = ttk.Label(brightness, anchor="center"); self.image_label.pack(fill="both", expand=True, pady=8)
        scheme = ttk.Frame(views); scheme.pack(side="left", fill="y", padx=(8, 0))
        ttk.Label(scheme, text="Вид сбоку, плоскость XZ", font=("TkDefaultFont", 15, "bold")).pack(anchor="w")
        self.scene = tk.Canvas(scheme, width=510, height=510, background="white", highlightthickness=1)
        self.scene.pack(pady=8)
        ttk.Label(scheme, text="Стрелка — ось диаграммы источника.\nВверх по рисунку — ось +Z.", justify="left").pack(anchor="w")
        self.summary = ttk.Label(right, text="Введите параметры и нажмите «Рассчитать»", justify="left", wraplength=720)
        self.summary.pack(fill="x", anchor="w")

    def _scroll_parameters(self, event):
        if event.delta:
            self.params_canvas.yview_scroll(-1 if event.delta > 0 else 1, "units")

    def schedule_recalculation(self, _event=None):
        if self._update_job is not None:
            self.after_cancel(self._update_job)
        self._update_job = self.after(500, lambda: self.calculate_and_show(show_errors=False))

    def add_source(self, values=None):
        if values is None:
            values = (0, 0, 6000, 500, 0, 0)
        row = len(self.source_rows) + 1
        frame = ttk.Frame(self.source_rows_frame)
        entries = []
        for col, value in enumerate(values):
            entry = ttk.Entry(frame, width=6, justify="center")
            entry.insert(0, str(value)); entry.pack(side="left", padx=1)
            entry.bind("<KeyRelease>", self.schedule_recalculation)
            entry.bind("<FocusOut>", self.schedule_recalculation)
            entries.append(entry)
        remove = ttk.Button(frame, text="×", width=2,
                            command=lambda: self.remove_source(row_data))
        remove.pack(side="left", padx=(2, 0))
        row_data = {"frame": frame, "entries": entries, "remove": remove}
        self.source_rows.append(row_data)
        self._layout_sources()
        self.schedule_recalculation()

    def remove_source(self, row_data):
        if len(self.source_rows) <= 1:
            messagebox.showinfo("Источники", "В расчёте должен остаться хотя бы один источник.")
            return
        self.source_rows.remove(row_data)
        row_data["frame"].destroy()
        self._layout_sources()
        self.schedule_recalculation()

    def _layout_sources(self):
        for index, row_data in enumerate(self.source_rows, 1):
            row_data["frame"].grid(row=index, column=0, columnspan=7, sticky="w", pady=1)
            row_data["remove"].configure(command=lambda item=row_data: self.remove_source(item))

    def settings(self):
        vals = {}
        for key, ent in self.entries.items():
            raw = ent.get().strip()
            vals[key] = int(raw) if key.endswith("_px") else float(raw.replace(",", "."))
        lights = []
        for index, row in enumerate(self.source_rows, 1):
            try:
                x, y, z, intensity, tilt, azimuth = (float(entry.get().strip().replace(",", "."))
                                                     for entry in row["entries"])
            except ValueError as exc:
                raise ValueError(f"Проверьте значения источника {index}.") from exc
            lights.append(LightSource(x, y, z, intensity, tilt, azimuth))
        return Settings(**vals, lights=lights)

    def calculate_and_show(self, show_errors=True):
        try:
            s = self.settings(); grid, hits, _ = calculate(s)
            visible = [(y, x) for y in range(s.height_px) for x in range(s.width_px) if hits[y][x] is not None]
            self.grid_values, self.hit_values = grid, hits
            if visible:
                max_pos = max(visible, key=lambda q: grid[q[0]][q[1]])
                min_pos = min(visible, key=lambda q: grid[q[0]][q[1]])
                sample_positions = [(s.height_px//2, s.width_px//2), (s.height_px//2, 0), (0, s.width_px//2)]
                sample_text = []
                for name, (ty, tx) in zip(("центр", "слева", "сверху"), sample_positions):
                    yy, xx = min(visible, key=lambda q: (q[0]-ty)**2 + (q[1]-tx)**2)
                    p = hits[yy][xx]
                    sample_text.append(f"{name}: {grid[yy][xx]:.5g} (точка X={p[0]:.1f}, Y={p[1]:.1f}, Z={p[2]:.1f} мм)")
                summary = (f"Видимых пикселей сферы: {len(visible)}\n"
                    f"Максимум: {grid[max_pos[0]][max_pos[1]]:.6g} Вт/(ср·м²)\n"
                    f"Минимум: {grid[min_pos[0]][min_pos[1]]:.6g} Вт/(ср·м²)\nЯркость в трёх точках:\n" + "\n".join(sample_text))
                maximum = max(grid[y][x] for y, x in visible)
            else:
                summary = "Видимых пикселей сферы: 0"
                maximum = 0
            self.summary.config(text=summary)
            im = Image.new("L", (s.width_px, s.height_px))
            im.putdata([round(255 * v / maximum) if maximum else 0 for row in grid for v in row])
            im = im.resize((510, 510), Image.Resampling.NEAREST)
            self.preview = ImageTk.PhotoImage(im); self.image_label.configure(image=self.preview)
            self._draw_scene(s)
        except (ValueError, TypeError, OverflowError) as e:
            if show_errors:
                messagebox.showerror("Параметры расчёта", str(e))
            else:
                self.summary.config(text="Параметры не завершены или выходят за допустимые диапазоны.")

    def _draw_scene(self, s: Settings):
        """Схема сбоку: X вправо, Z вверх. Стрелка — направление источника."""
        canvas = self.scene
        canvas.delete("all")
        width, height = 510, 510
        margin = 28
        points = [(s.center_x, s.center_z), (s.observer_x, s.observer_z)]
        arrows = []
        for index, light in enumerate(s.lights, 1):
            tilt = math.radians(light.tilt_deg)
            azimuth = math.radians(light.azimuth_deg)
            ax = math.sin(tilt) * math.cos(azimuth)
            az = -math.cos(tilt)
            points.append((light.x, light.z))
            arrows.append((light.x, light.z, ax, az, index))
        look_tilt = math.radians(s.look_tilt_deg)
        look_azimuth = math.radians(s.look_azimuth_deg)
        view_x = math.sin(look_tilt) * math.cos(look_azimuth)
        view_z = -math.cos(look_tilt)
        to_center = math.hypot(s.center_x - s.observer_x, s.center_y - s.observer_y, s.center_z - s.observer_z)
        screen_dist = to_center / 2
        screen_x = s.observer_x + view_x * screen_dist
        screen_z = s.observer_z + view_z * screen_dist
        xs = [p[0] for p in points] + [s.center_x - s.radius, s.center_x + s.radius, screen_x - s.width_mm / 2, screen_x + s.width_mm / 2]
        zs = [p[1] for p in points] + [s.center_z - s.radius, s.center_z + s.radius, screen_z]
        pad = max(s.radius, 400)
        xmin, xmax = min(xs) - pad, max(xs) + pad
        zmin, zmax = min(zs) - pad, max(zs) + pad
        scale = min((width - 2 * margin) / (xmax - xmin), (height - 2 * margin) / (zmax - zmin))

        def to_screen(x, z):
            return margin + (x - xmin) * scale, height - margin - (z - zmin) * scale

        flat_view = math.hypot(view_x, view_z)
        if flat_view < 1e-6:
            edge_x, edge_z = 1.0, 0.0
        else:
            edge_x, edge_z = -view_z / flat_view, view_x / flat_view
        half_w = s.width_mm / 2
        sx0, sz0 = to_screen(screen_x - half_w * edge_x, screen_z - half_w * edge_z)
        sx1, sz1 = to_screen(screen_x + half_w * edge_x, screen_z + half_w * edge_z)
        canvas.create_line(sx0, sz0, sx1, sz1, fill="#888888", dash=(4, 3))
        canvas.create_text(sx1, sz1 - 10, text="экран", anchor="e", fill="#666666")

        cx, cy = to_screen(s.center_x, s.center_z)
        pixel_radius = s.radius * scale
        canvas.create_oval(cx - pixel_radius, cy - pixel_radius, cx + pixel_radius, cy + pixel_radius, outline="#333333", width=2)
        canvas.create_text(cx, cy, text="сфера")

        ox, oy = to_screen(s.observer_x, s.observer_z)
        canvas.create_polygon(ox, oy - 8, ox - 7, oy + 7, ox + 7, oy + 7, fill="#1f6feb", outline="")
        canvas.create_text(ox + 10, oy, text="наблюдатель", anchor="w")
        if flat_view < 1e-6:
            canvas.create_text(ox + 10, oy + 14, text="взгляд вдоль Y", anchor="w", fill="#1f6feb")
        else:
            ex, ey = ox + 55 * view_x / flat_view, oy - 55 * view_z / flat_view
            canvas.create_line(ox, oy, ex, ey, fill="#1f6feb", width=2, arrow="last", arrowshape=(10, 12, 4))

        for x, z, ax, az, index in arrows:
            px, py = to_screen(x, z)
            canvas.create_oval(px - 5, py - 5, px + 5, py + 5, fill="#e8590c", outline="")
            length = 70
            flat = math.hypot(ax, az)
            if flat < 1e-6:
                canvas.create_text(px + 8, py, text=f"{index}: вдоль Y", anchor="w", fill="#e8590c")
                continue
            ex, ey = px + length * ax / flat, py - length * az / flat
            canvas.create_line(px, py, ex, ey, fill="#e8590c", width=2, arrow="last", arrowshape=(12, 14, 5))
            canvas.create_text(ex + 6, ey, text=str(index), anchor="w", fill="#e8590c")

    def save_png(self):
        if self.grid_values is None: return
        path = filedialog.asksaveasfilename(defaultextension=".png", filetypes=[("PNG image", "*.png")], initialfile="brightness.png")
        if path:
            write_png(self.grid_values, path); messagebox.showinfo("Сохранение", f"Изображение сохранено:\n{path}")

    def save_csv(self):
        if self.grid_values is None: return
        path = filedialog.asksaveasfilename(defaultextension=".csv", filetypes=[("CSV", "*.csv")], initialfile="brightness_values.csv")
        if path:
            try:
                export_csv(self.grid_values, self.hit_values, path)
                messagebox.showinfo("Экспорт", f"Яркости, три контрольные точки, минимум и максимум сохранены:\n{path}")
            except ValueError as e: messagebox.showerror("Экспорт", str(e))


if __name__ == "__main__":
    App().mainloop()
