import numpy as np


def illuminance(x, y, p):
    dx = (np.asarray(x) - p["xL"]) / 1000
    dy = (np.asarray(y) - p["yL"]) / 1000
    z = p["zL"] / 1000
    return p["I0"] * z**2 / (dx**2 + dy**2 + z**2)**2


def main():
    p = dict(W=2000, H=2000, Wres=400, Hres=400,
             xL=-400, yL=300, zL=1000, I0=100, R=800)
    points = [("Центр круга", 0, 0),
              ("Пересечение с полуосью X−", -p["R"], 0),
              ("Пересечение с полуосью X+", p["R"], 0),
              ("Пересечение с полуосью Y−", 0, -p["R"]),
              ("Пересечение с полуосью Y+", 0, p["R"])]
    step = p["W"] / p["Wres"]
    x = (np.arange(p["Wres"]) + 0.5) * step - p["W"] / 2
    y = (np.arange(p["Hres"]) + 0.5) * step - p["H"] / 2
    x, y = np.meshgrid(x, y)
    mask = x**2 + y**2 <= p["R"]**2
    values = illuminance(x[mask], y[mask], p)
    rows = [
        "РАСЧЁТНЫЕ ЗНАЧЕНИЯ ДЛЯ ОТЧЁТА",
        "",
        f"Размер области: {p['W']} × {p['H']} мм.",
        f"Разрешение: {p['Wres']} × {p['Hres']} пикселей. Шаг сетки: {step:g} мм.",
        f"Центр круга: (0; 0; 0) мм. Радиус: {p['R']} мм.",
        f"Источник: ({p['xL']:g}; {p['yL']:g}; {p['zL']:g}) мм. I₀ = {p['I0']:g} Вт/ср.",
        "Ось ламбертовского источника направлена вдоль −Z, плоскость z = 0.",
        "",
        "ОСВЕЩЁННОСТЬ В ПЯТИ ТОЧКАХ",
        "Точка\tX, мм\tY, мм\tZ, мм\tE, Вт/м²",
    ]
    for name, x, y in points:
        value = f"{illuminance(x, y, p):.12f}".replace(".", ",")
        rows.append(f"{name}\t{x}\t{y}\t0\t{value}")
    rows += ["", "СТАТИСТИКА ВНУТРИ КРУГА", "Показатель\tE, Вт/м²"]
    for name, value in (("Минимум", values.min()), ("Максимум", values.max()), ("Среднее", values.mean())):
        rows.append(name + "\t" + f"{value:.12f}".replace(".", ","))
    rows += ["", f"Статистика рассчитана по центрам {mask.sum()} пикселей внутри круга.",
             "Среднее — арифметическое значение освещённости этих пикселей."]
    print("\n".join(rows))


if __name__ == "__main__":
    main()
