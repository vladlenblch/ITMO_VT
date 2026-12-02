"""Пакетный рендер и окно для изменения параметров сцены."""

import argparse
import json
from pathlib import Path
from queue import Empty, Queue
from threading import Thread

from PIL import Image

from renderer import display_rgb, load_scene, render, scene_from_data


LAB = Path(__file__).resolve().parent


def render_image(scene, preview=False, progress=None):
    width, height, samples = scene.width, scene.height, scene.samples
    if preview:
        scale = 300 / max(width, height)
        width, height = round(width * scale), round(height * scale)
        samples = min(samples, 3)
    absolute = render(scene, width, height, samples, progress)
    return Image.fromarray(display_rgb(absolute, scene.normalization))


def scene_fields(notebook, ttk, data):
    fields = []

    def add_fields(parent, values, rows):
        parent.columnconfigure(1, weight=1)
        for row, (key, label, kind, default) in enumerate(rows):
            ttk.Label(parent, text=label).grid(row=row, column=0, sticky="w", padx=(0, 8), pady=4)
            value = values.get(key, default)
            if isinstance(kind, tuple):
                inputs = ttk.Frame(parent)
                inputs.grid(row=row, column=1, sticky="ew")
                entries = []
                for col, (axis, component) in enumerate(zip(kind, value)):
                    inputs.columnconfigure(col, weight=1)
                    ttk.Label(inputs, text=axis).grid(row=0, column=col, sticky="w", padx=3)
                    entry = ttk.Entry(inputs, width=6)
                    entry.insert(0, str(component))
                    entry.grid(row=1, column=col, sticky="ew", padx=3)
                    entries.append(entry)
            else:
                entry = ttk.Entry(parent, width=10)
                entry.insert(0, str(value))
                entry.grid(row=row, column=1, sticky="ew", padx=3)
                entries = [entry]
            fields.append((values, key, label, kind, entries))

    def tab(label):
        page = ttk.Frame(notebook, padding=8)
        notebook.add(page, text=label)
        return page

    def section(parent, label):
        frame = ttk.LabelFrame(parent, text=label, padding=8)
        frame.pack(fill="x", pady=(0, 8))
        return frame

    def choose_item(page, hint, items):
        if not items:
            ttk.Label(page, text="Список пуст").pack(anchor="w")
            return []
        picker = ttk.Combobox(page, state="readonly", values=items)
        picker.pack(fill="x", pady=(0, 8))
        ttk.Label(page, text=hint).pack(anchor="w", before=picker)
        panels = [ttk.Frame(page) for _ in items]

        def select(_event=None):
            for panel in panels:
                panel.pack_forget()
            panels[picker.current()].pack(fill="x")

        picker.current(0)
        picker.bind("<<ComboboxSelected>>", select)
        select()
        return panels

    xyz = ("X", "Y", "Z")
    rgb = ("R", "G", "B")
    general = tab("Кадр и камера")
    add_fields(section(general, "Изображение"), data, [
        ("width", "Ширина, пикс.", int, None),
        ("height", "Высота, пикс.", int, None),
        ("samples", "Путей на пиксель", int, None),
        ("normalization", "Нормировка", float, None),
    ])
    add_fields(section(general, "Камера"), data["camera"], [
        ("position", "Положение", xyz, None),
        ("target", "Точка наведения", xyz, None),
        ("fov", "Угол обзора, °", float, None),
    ])

    lights = tab("Свет")
    light_names = [f"Источник {i + 1}" for i in range(len(data["lights"]))]
    for panel, lamp in zip(choose_item(lights, "Источник света", light_names), data["lights"]):
        add_fields(section(panel, "Параметры источника"), lamp, [
            ("position", "Положение", xyz, None),
            ("target", "Точка наведения", xyz, None),
            ("color", "Цвет", rgb, None),
            ("intensity", "Сила излучения", float, None),
        ])

    objects = tab("Объекты")
    names = {"floor": "Пол", "cube": "Куб", "sphere": "Шар"}
    object_names = [f"{i + 1}. {names[obj['type']]}" for i, obj in enumerate(data["objects"])]
    for panel, obj in zip(choose_item(objects, "Объект сцены", object_names), data["objects"]):
        dimensions = {
            "floor": ("size", "Размер", ("X", "Z"), None),
            "cube": ("size", "Длина ребра", float, None),
            "sphere": ("radius", "Радиус", float, None),
        }
        add_fields(section(panel, "Геометрия"), obj, [
            ("center", "Центр", xyz, None),
            dimensions[obj["type"]],
        ])
        add_fields(section(panel, "Материал"), obj, [
            ("diffuse", "Диффузный цвет", rgb, None),
            ("gloss", "Вес блика", float, 0),
            ("exponent", "Резкость блика", float, 20),
            ("mirror", "Доля зеркала", float, 0),
        ])
    return fields


def read_fields(fields):
    for values, key, label, kind, entries in fields:
        try:
            numbers = [entry.get().strip().replace(",", ".") for entry in entries]
            values[key] = [float(n) for n in numbers] if isinstance(kind, tuple) else kind(numbers[0])
        except ValueError as exc:
            raise ValueError(f"Поле «{label}» должно содержать число") from exc


def show_window(scene_path, output_path):
    import tkinter as tk
    from tkinter import filedialog, ttk

    from PIL import ImageTk

    data = json.loads(scene_path.read_text(encoding="utf-8"))
    scene_from_data(data)
    root = tk.Tk()
    root.title("АКГ · Лабораторная работа 5")
    root.geometry("1120x720")
    root.minsize(800, 480)

    toolbar = ttk.Frame(root, padding=12)
    toolbar.pack(fill="x")
    status = tk.StringVar()
    ttk.Label(toolbar, textvariable=status).pack(side="right")
    progress = ttk.Progressbar(root, maximum=1)
    progress.pack(fill="x", padx=12, pady=(0, 8))

    panes = ttk.Panedwindow(root, orient="horizontal")
    panes.pack(fill="both", expand=True, padx=12, pady=(0, 12))
    settings = ttk.Frame(panes)
    panes.add(settings, weight=0)
    notebook = ttk.Notebook(settings)
    notebook.pack(fill="both", expand=True)
    fields = scene_fields(notebook, ttk, data)

    canvas = tk.Canvas(panes, background="#202127", highlightthickness=0)
    panes.add(canvas, weight=1)
    frame = None
    photo = None
    events = Queue()

    def show_image(_event=None):
        nonlocal photo
        if frame is None:
            return
        width, height = max(1, canvas.winfo_width()), max(1, canvas.winfo_height())
        scale = min(width / frame.width, height / frame.height, 2)
        scaled = frame.resize((max(1, round(frame.width * scale)),
                               max(1, round(frame.height * scale))), Image.Resampling.BILINEAR)
        photo = ImageTk.PhotoImage(scaled)
        canvas.delete("all")
        canvas.create_image(width // 2, height // 2, image=photo)

    canvas.bind("<Configure>", show_image)

    def calculate(scene, preview):
        try:
            image = render_image(scene, preview, lambda fraction: events.put(("progress", fraction)))
            if not preview:
                output_path.parent.mkdir(parents=True, exist_ok=True)
                image.save(output_path)
            events.put(("image", (image, preview)))
        except Exception as exc:
            events.put(("error", str(exc)))

    def check_results():
        nonlocal frame
        try:
            while True:
                kind, value = events.get_nowait()
                if kind == "progress":
                    progress["value"] = value
                    continue
                if kind == "image":
                    frame, preview = value
                    show_image()
                    status.set("Предпросмотр готов" if preview else f"Сохранено: {output_path.name}")
                else:
                    status.set(value)
                for button in buttons:
                    button.state(["!disabled"])
                return
        except Empty:
            root.after(75, check_results)

    def start(preview):
        try:
            read_fields(fields)
            scene = scene_from_data(data)
        except (KeyError, ValueError, TypeError, OverflowError) as exc:
            status.set(f"Ошибка в параметрах: {exc}")
            return
        for button in buttons:
            button.state(["disabled"])
        progress["value"] = 0
        status.set("Выполняется расчёт…")
        Thread(target=calculate, args=(scene, preview), daemon=True).start()
        root.after(75, check_results)

    def save_settings():
        try:
            read_fields(fields)
            scene_from_data(data)
            path = filedialog.asksaveasfilename(
                parent=root, title="Сохранить параметры сцены", defaultextension=".json",
                initialfile="scene.json", filetypes=[("Параметры сцены", "*.json")],
            )
            if path:
                Path(path).write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n",
                                      encoding="utf-8")
                status.set(f"Параметры сохранены: {Path(path).name}")
        except (ValueError, OSError) as exc:
            status.set(str(exc))

    save_button = ttk.Button(settings, text="Сохранить настройки…", command=save_settings)
    save_button.pack(anchor="w", pady=(8, 0))
    buttons = [
        ttk.Button(toolbar, text="Предпросмотр", command=lambda: start(True)),
        ttk.Button(toolbar, text="Рассчитать и сохранить PNG", command=lambda: start(False)),
    ]
    for button in buttons:
        button.pack(side="left", padx=(0, 8))
    buttons.append(save_button)
    root.after_idle(lambda: start(True))
    root.mainloop()


def main():
    parser = argparse.ArgumentParser(description="ЛР 5 · обратная трассировка путей")
    parser.add_argument("--scene", type=Path, default=LAB / "scene.json")
    parser.add_argument("--output", type=Path, help="Путь к итоговому PNG")
    parser.add_argument("--render", action="store_true", help="Рассчитать PNG без окна")
    args = parser.parse_args()
    if args.render:
        output = args.output or LAB / "output" / "scene.png"
        scene = load_scene(args.scene)
        image = render_image(scene)
        output.parent.mkdir(parents=True, exist_ok=True)
        image.save(output)
        print(f"{image.width}×{image.height} → {output}")
    else:
        output = args.output or LAB / "output" / "render.png"
        show_window(args.scene, output)


if __name__ == "__main__":
    main()
