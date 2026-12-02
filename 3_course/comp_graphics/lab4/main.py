#!/usr/bin/env python3
"""ЛР4: восстановление спектра по RGB и сравнение со спектральной сценой."""
from __future__ import annotations
import os
from pathlib import Path
BASE=Path(__file__).resolve().parent
os.environ.setdefault('MPLCONFIGDIR',str(BASE/'.cache'/'matplotlib'))
import argparse
import csv
import json
from dataclasses import asdict
import numpy as np
from PIL import Image
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
import lab4_model as m
from spectrum_plot import make_spectra_figure
from difference_plot import make_difference_figure


def write_csv(path,header,rows):
    with path.open('w',encoding='utf-8-sig',newline='') as f:
        writer=csv.writer(f); writer.writerow(header); writer.writerows(rows)


def plot_spectra(output,w,r):
    fig = make_spectra_figure(w,r)
    fig.savefig(output/'spectra_white.png',dpi=180); plt.close(fig)


def plot_images(output,images,reflectance_tilt_pct=0.,sphere_color='white',sphere_spectrum='regular'):
    fig,axes=plt.subplots(1,3,figsize=(12,3.7),layout='constrained')
    for ax,k,label in zip(axes,('rgb_1','rgb_2','rgb_A'),
            ('image_1 · спектральная сцена','image_2 · расчет в RGB','image_A · спектр из RGB')):
        ax.imshow(images[k]); ax.set_title(label,fontsize=10); ax.axis('off')
    title = (f'{m.core.SPHERE_COLORS[sphere_color]} · {m.core.SPHERE_SPECTRA[sphere_spectrum]} спектр · '
             f'перепад отражения {reflectance_tilt_pct:g} %')
    fig.suptitle(title,fontsize=13)
    fig.savefig(output/'comparison_white.png',dpi=160); plt.close(fig)


def spectrum_stats(original,recovered):
    # Ошибка на каждой длине волны: ΔS(λ) = S_A(λ) - S(λ).
    difference = recovered - original
    # RMSE = sqrt(mean(ΔS²)); max_error = max(|ΔS|).
    rmse = float(np.sqrt(np.mean(difference**2)))
    max_abs_error = float(np.max(np.abs(difference)))
    # Интеграл спектра на нашей сетке: ∫S(λ)dλ ≈ Σ S(λ)·10 нм.
    original_integral = float(np.sum(original) * 10)
    recovered_integral = float(np.sum(recovered) * 10)
    return dict(rmse=rmse, max_abs_error=max_abs_error,
                original_integral=original_integral, recovered_integral=recovered_integral)


def run(scene,output):
    if not (200<=scene.width_px<=800 and 200<=scene.height_px<=800):
        raise ValueError('Разрешение по каждой оси должно быть 200–800 пикселей')
    m.validate_scene(scene)
    output.mkdir(parents=True,exist_ok=True)
    # Из таблицы получаем λ (41 значение) и функции CIE x̄, ȳ, z̄ (41×3).
    w,cmf=m.core.load_cie_xyz(BASE/'CIE_XYZ_1931_10nm.xls')
    summary={'scene':asdict(scene),'wavelength_nm':w.tolist(),
             'basis':{'centers_nm':[440,550,610],'sigma_nm':40},
             'rgb_to_xyz':m.RGB_TO_XYZ.tolist(),
             'xyz_to_rgb':m.core.XYZ_TO_RGB.tolist(),
             'units':{'spectral_radiance':'W/(m^2 sr nm)','radiance':'W/(m^2 sr)',
                      'luminance':'cd/m^2','source_spectrum':'1/nm'},
             'normalization':'one maximum of positive CIE RGB across all three routes; no gamma'}
    # Весь физический расчет — в render(); нормировка в 0–255 идет отдельно.
    r=m.render(scene,w,cmf)
    images,maximum=m.monitor_images(r)
    for key,name in [('rgb_1','image_1'),('rgb_2','image_2'),('rgb_A','image_A')]:
        Image.fromarray(images[key]).save(output/f'{name}_white.png')
        if name=='image_A':
            Image.fromarray(images[key]).save(output/'image_A.png')
    mask=r['mask']; statistics={}
    for k in ('rgb_1','rgb_2'):
        # ΔRGB = RGB_A - RGB_reference в мониторных уровнях 0–255.
        d=images['rgb_A'].astype(float)-images[k].astype(float)
        # Фон исключаем маской. MAE = mean(|ΔRGB|); RMSE = sqrt(mean(ΔRGB²)).
        surface_difference = d[mask]
        mae = float(np.mean(np.abs(surface_difference)))
        rmse = float(np.sqrt(np.mean(surface_difference**2)))
        max_monitor_error = int(np.max(np.abs(surface_difference)))
        # Дополнительно сравниваем физические RGB до мониторной нормировки.
        absolute_rgb_difference = r['rgb_A'] - r[k]
        max_absolute_error = float(np.max(np.abs(absolute_rgb_difference)))
        statistics[k]={'mae_0_255':mae, 'rmse_0_255':rmse,
                       'max_abs_0_255':max_monitor_error,
                       'max_abs_rgb_absolute':max_absolute_error}
    extrema={}
    for k in ('radiance_1','radiance_A','luminance_1','luminance_A'):
        # Минимум и максимум яркости только на сфере, включая неосвещенные точки.
        extrema[k]={'min':float(r[k][mask].min()),'max':float(r[k][mask].max())}
    info=dict(source_rgb=r['source_rgb'].tolist(),kd_rgb=r['kd_rgb'].tolist(),
              source_reconstruction=r['source_info'],material_reconstruction=r['material_info'],
              source_spectrum_comparison=spectrum_stats(r['source'],r['source_A']),
              reflectance_comparison=spectrum_stats(r['rho'],r['rho_A']),
              monitor_maximum=maximum,visible_pixels=int(mask.sum()),
              image_comparison=statistics,extrema=extrema,three_points=m.measurements(r))
    # Индивидуальные цвета, методы и ошибки восстановления каждой лампы.
    info['lights'] = [dict(index=i+1, spectrum=name, source_rgb=r['source_rgbs'][i].tolist(),
                          reconstruction=r['source_infos'][i],
                          spectrum_comparison=spectrum_stats(r['sources'][i],r['sources_A'][i]))
                      for i,name in enumerate(scene.light_spectra)]
    summary['white']=info
    # Прежние столбцы относятся к первой лампе; для остальных добавляем свои пары спектров.
    extra_headers = [f'source_{i+1}_{kind}_1_per_nm'
                     for i in range(1,len(scene.light_spectra)) for kind in ('original','recovered')]
    spectrum_rows = [[w[j],r['source'][j],r['source_A'][j],r['rho'][j],r['rho_A'][j],
                      *[value for i in range(1,len(scene.light_spectra))
                        for value in (r['sources'][i,j],r['sources_A'][i,j])]] for j in range(len(w))]
    write_csv(output/'spectra_white.csv',
              ['wavelength_nm','source_original_1_per_nm','source_recovered_1_per_nm','rho_original','rho_recovered',
               *extra_headers], spectrum_rows)
    write_csv(output/'points_white.csv',
              ['point','row','col','x_mm','y_mm','z_mm','L_1_W_m2_sr','L_A_W_m2_sr','Lv_1_cd_m2','Lv_A_cd_m2'],
              [[p['label'],*p['pixel_row_col'],*p['point_mm'],p['radiance_1_w_m2_sr'],p['radiance_A_w_m2_sr'],
                p['luminance_1_cd_m2'],p['luminance_A_cd_m2']] for p in info['three_points']])
    np.savez_compressed(output/'absolute_white.npz',wavelength_nm=w,mask=mask,
                        source_spectra=r['sources'],source_spectra_A=r['sources_A'],
                        reflectance=r['rho'],reflectance_A=r['rho_A'],
                        light_spectra=np.asarray(scene.light_spectra),
                        points_mm=r['points'].astype(np.float32),
                        spectral_radiance_A=r['spectral_A'].astype(np.float32),
                        rgb_A=r['rgb_A'].astype(np.float32),rgb_1=r['rgb_1'].astype(np.float32),
                        rgb_2=r['rgb_2'].astype(np.float32),
                        radiance_A=r['radiance_A'].astype(np.float32),
                        radiance_1=r['radiance_1'].astype(np.float32),
                        luminance_A=r['luminance_A'].astype(np.float32))
    plot_spectra(output,w,r)
    plot_images(output,images,scene.reflectance_tilt_pct,scene.sphere_color,scene.sphere_spectrum)
    make_difference_figure(r, maximum).savefig(output/'difference_white.png', dpi=160)
    print(f"white: L_A=[{extrema['radiance_A']['min']:.6f}, {extrema['radiance_A']['max']:.6f}] W/(m² sr); "
          f"MAE(A,1)={statistics['rgb_1']['mae_0_255']:.6f}; method={r['material_info']['method']}")
    del r
    (output/'results.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
    return summary


def scene_from_dict(data):
    """JSON хранит координаты списками; расчетная сцена использует кортежи."""
    data = data.copy()
    for key in ('observer', 'sphere_center', 'light_intensities', 'light_spectra'):
        if key in data:
            data[key] = tuple(data[key])
    if 'light_positions' in data:
        data['light_positions'] = tuple(map(tuple, data['light_positions']))
    return m.core.Scene(**data)


def show(output, scene=None):
    """Окно настройки сцены, предпросмотра и сохранения полного расчета."""
    import tkinter as tk
    from lab4_gui import Lab4App

    # При --view-only настройки берем из сохраненного расчета, а не из другой сцены.
    if scene is None:
        results_path = output/'results.json'
        data = json.loads(results_path.read_text(encoding='utf-8')) if results_path.exists() else {}
        scene = scene_from_dict(data.get('scene', {}))
    root = tk.Tk()
    app = Lab4App(root, scene, output, run)
    root.mainloop()


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--scene',type=Path,default=BASE/'scene.json')
    p.add_argument('--output-dir',type=Path,default=BASE/'output')
    p.add_argument('--show',action='store_true',help='Открыть окно просмотра после расчета')
    p.add_argument('--view-only',action='store_true',help='Показать уже сохраненные результаты без пересчета')
    args=p.parse_args()
    scene = None
    if not args.view_only:
        data=json.loads(args.scene.read_text(encoding='utf-8')) if args.scene.exists() else {}
        scene = scene_from_dict(data)
        run(scene,args.output_dir)
    if args.show or args.view_only: show(args.output_dir,scene)

if __name__=='__main__': main()
