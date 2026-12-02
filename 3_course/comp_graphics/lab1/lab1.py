from pathlib import Path

import numpy as np
import matplotlib.pyplot as plt
from matplotlib.widgets import Button, TextBox
from PIL import Image


def illuminance(x, y, p):
    dx = (np.asarray(x) - p["xL"]) / 1000
    dy = (np.asarray(y) - p["yL"]) / 1000
    z = p["zL"] / 1000
    return p["I0"] * z**2 / (dx**2 + dy**2 + z**2)**2


def calculate(p):
    step = p["W"] / p["Wres"]
    x = (np.arange(p["Wres"]) + 0.5) * step - p["W"] / 2
    y = (np.arange(p["Hres"]) + 0.5) * step - p["H"] / 2
    x, y = np.meshgrid(x, y)
    mask = (x - p["cx"])**2 + (y - p["cy"])**2 <= p["R"]**2
    e = illuminance(x, y, p)
    gray = np.zeros(mask.shape, dtype=np.uint8)
    if mask.any():
        gray[mask] = np.rint(255 * e[mask] / e[mask].max()).astype(np.uint8)
    return x, y, mask, e, gray


def result_text(p, values):
    cx, cy, r = p["cx"], p["cy"], p["R"]
    points = [("Центр", (cx, cy))]
    for axis, offset in (("X", cy), ("Y", cx)):
        for sign in (-1, 1):
            point = None
            if abs(offset) <= r:
                d = sign * np.sqrt(r**2 - offset**2)
                point = (cx + d, 0) if axis == "X" else (0, cy + d)
            points.append((axis + ("−" if sign < 0 else "+"), point))
    lines = ["Центр и пересечения с осями X, Y", "Координаты — мм, E — Вт/м²"]
    for name, point in points:
        if point is None:
            lines.append(f"{name}: нет пересечения с осью")
        else:
            x, y = point
            lines.append(f"{name}: ({x:.1f}; {y:.1f}), E = {illuminance(x, y, p):.8g}")
    lines += ["", "По пикселям внутри круга:",
              f"Минимум: {values.min():.8g}",
              f"Максимум: {values.max():.8g}",
              f"Среднее: {values.mean():.8g}"]
    return "\n".join(lines)


def main():
    fig = plt.figure(figsize=(14, 8))
    fig.canvas.manager.set_window_title("ЛР 1. Освещение плоскости")
    scene = fig.add_axes([0.25, 0.50, 0.32, 0.43], projection="3d")
    top = fig.add_axes([0.66, 0.53, 0.29, 0.37])
    profile = fig.add_axes([0.28, 0.10, 0.30, 0.27])
    numbers = fig.add_axes([0.66, 0.08, 0.32, 0.29])
    fields = [
        ("W", "Высота = ширина (H = W), мм", 2000, 100, 10000),
        ("Wres", "Разрешение Hres = Wres, пикс.", 400, 200, 800),
        ("xL", "Координата источника X, мм", -400, -10000, 10000),
        ("yL", "Координата источника Y, мм", 300, -10000, 10000),
        ("zL", "Высота источника Z, мм", 1000, 100, 10000),
        ("I0", "Сила излучения I₀, Вт/ср", 100, 0.01, 10000),
        ("cx", "Координата центра круга X, мм", 0, -5000, 5000),
        ("cy", "Координата центра круга Y, мм", 0, -5000, 5000),
        ("R", "Радиус круга R, мм", 800, 0.001, 5000),
    ]
    boxes = {}
    for i, (key, label, value, low, high) in enumerate(fields):
        y = 0.88 - i * 0.075
        fig.text(0.03, y + 0.044, label, fontsize=10)
        boxes[key] = TextBox(fig.add_axes([0.03, y, 0.18, 0.035]), "", initial=str(value))
    message = fig.text(0.025, 0.20, "", fontsize=9)
    apply_button = Button(fig.add_axes([0.03, 0.13, 0.18, 0.045]), "Рассчитать")
    save_button = Button(fig.add_axes([0.03, 0.065, 0.18, 0.045]), "Сохранить PNG и значения")

    def show_message(text):
        message.set_text(text)
        fig.canvas.draw_idle()

    def update(event=None):
        try:
            p = {key: float(box.text.replace(",", ".")) for key, box in boxes.items()}
        except ValueError:
            show_message("Введите числа во все поля")
            return
        for key, label, value, low, high in fields:
            if not low <= p[key] <= high:
                show_message(f"{label}:\nот {low} до {high}")
                return
        if not p["Wres"].is_integer():
            show_message("Число пикселей должно быть целым")
            return
        p["H"] = p["W"]
        p["Hres"] = p["Wres"] = int(p["Wres"])
        if abs(p["cx"]) + p["R"] > p["W"] / 2 or abs(p["cy"]) + p["R"] > p["H"] / 2:
            show_message("Круг должен помещаться\nвнутри прямоугольника")
            return
        x, y, mask, e, gray = calculate(p)
        if not mask.any():
            show_message("Увеличьте радиус круга")
            return
        view = scene.elev, scene.azim
        for ax in (scene, top, profile, numbers):
            ax.clear()
        scene.computed_zorder = False
        stride = max(p["Wres"], p["Hres"]) // 50
        colors = plt.cm.gray(gray[::stride, ::stride] / 255)
        colors[~mask[::stride, ::stride]] = (0.5, 0.5, 0.5, 1)
        scene.plot_surface(x[::stride, ::stride], y[::stride, ::stride],
                           np.zeros_like(x[::stride, ::stride]), facecolors=colors,
                           rstride=1, cstride=1, shade=False, zorder=1)
        scene.scatter(p["xL"], p["yL"], p["zL"], color="orange", marker="*", s=150, zorder=3)
        scene.plot([p["xL"]] * 2, [p["yL"]] * 2, [0, p["zL"]], "--", color="orange", zorder=2)
        scene.scatter(p["xL"], p["yL"], 0, color="orange", s=25, zorder=3)
        scene.set(xlabel="X, мм", ylabel="Y, мм", zlabel="Z, мм",
                  zlim=(0, p["zL"] * 1.2), title="Плоскость и свет — вращение мышью")
        scene.view_init(*view)
        top.imshow(gray, origin="lower", cmap="gray", vmin=0, vmax=255,
                   extent=(-p["W"] / 2, p["W"] / 2, -p["H"] / 2, p["H"] / 2))
        top.plot([p["cx"] - p["R"], p["cx"] + p["R"]], [p["cy"]] * 2, "r--")
        top.set(xlabel="X, мм", ylabel="Y, мм", title="Освещение круга: вид сверху\nЯркость 0–255")
        section_x = np.linspace(p["cx"] - p["R"], p["cx"] + p["R"], 500)
        profile.plot(section_x, illuminance(section_x, p["cy"], p))
        profile.set(xlabel="X, мм", ylabel="Освещённость E, Вт/м²",
                    title="Сечение по красной линии\nЧерез центр круга, вдоль X")
        profile.grid()
        text = result_text(p, e[mask])
        numbers.axis("off")
        numbers.text(0, 1, text, va="top", fontsize=10, linespacing=1.6)
        show_message("Графики обновлены")
        return p, gray, text

    def save(event):
        result = update()
        if result is None:
            return
        p, gray, text = result
        folder = Path(__file__).resolve().parent / "results"
        folder.mkdir(exist_ok=True)
        Image.fromarray(np.flipud(gray)).save(folder / "illumination.png")
        parameters = "\n".join(f"{key} = {value:g}" for key, value in p.items())
        (folder / "values.txt").write_text(parameters + "\n\n" + text, encoding="utf-8")
        show_message("Сохранено в results:\nillumination.png и values.txt")

    for box in boxes.values():
        box.on_text_change(update)
    apply_button.on_clicked(update)
    save_button.on_clicked(save)
    fig._widgets = boxes, apply_button, save_button
    update()
    return fig


if __name__ == "__main__":
    main()
    plt.show()
