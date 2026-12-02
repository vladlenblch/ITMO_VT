"""Пересобрать числовые вставки LaTeX из включенных в проект CSV и JSON."""
from pathlib import Path
import csv
import json

ROOT = Path(__file__).resolve().parent
results = json.loads((ROOT/'data/results.json').read_text(encoding='utf-8'))
white = results['white']
spectrum = white['source_spectrum_comparison']


def number(value, digits=6):
    return f'{value:.{digits}f}'.replace('.', '{,}')


def scientific(value):
    mantissa, exponent = f'{value:.5e}'.split('e')
    return mantissa.replace('.', '{,}') + r'\times10^{' + str(int(exponent)) + '}'


def math_cell(value, digits=6):
    return r'\(' + number(value, digits) + r'\)'


values = {
    'SourceR': number(white['source_rgb'][0], 9),
    'SourceG': number(white['source_rgb'][1], 9),
    'SourceB': number(white['source_rgb'][2], 9),
    'CoeffA': number(white['source_reconstruction']['basis_coefficients'][0], 12),
    'CoeffB': number(white['source_reconstruction']['basis_coefficients'][1], 12),
    'CoeffC': number(white['source_reconstruction']['basis_coefficients'][2], 12),
    'ConditionNumber': number(white['source_reconstruction']['basis_condition_number'], 6),
    'MonitorMaximum': number(white['monitor_maximum'], 9),
    'VisiblePixels': str(white['visible_pixels']),
    'XYZError': scientific(white['source_reconstruction']['max_xyz_error']),
    'SpectrumRMSE': number(spectrum['rmse'], 12),
    'SpectrumMaxError': number(spectrum['max_abs_error'], 12),
    'OriginalIntegral': number(spectrum['original_integral'], 9),
    'RecoveredIntegral': number(spectrum['recovered_integral'], 9),
    'AbsoluteRGBError': scientific(white['image_comparison']['rgb_1']['max_abs_rgb_absolute']),
    'RecoveredPowerOne': number(results['scene']['light_intensities'][0]*spectrum['recovered_integral'], 6),
    'RecoveredPowerTwo': number(results['scene']['light_intensities'][1]*spectrum['recovered_integral'], 6),
    'EnergyChange': number((spectrum['recovered_integral']/spectrum['original_integral']-1)*100, 6),
}
macros = ['\\newcommand{\\' + key + '}{' + value + '}' for key, value in values.items()]
(ROOT/'data/numbers.tex').write_text('% Значения из data/results.json\n'+'\n'.join(macros)+'\n', encoding='utf-8')
coordinates, radiances = [], []
for point in white['three_points']:
    coordinates.append(' & '.join([
        point['label'], str(tuple(point['pixel_row_col'])),
        *[math_cell(value, 3) for value in point['point_mm']],
    ]) + r' \\')
    radiances.append(' & '.join([
        point['label'], *[math_cell(point[key], 6 if key.startswith('radiance') else 3)
            for key in ('radiance_1_w_m2_sr', 'radiance_A_w_m2_sr',
                        'luminance_1_cd_m2', 'luminance_A_cd_m2')],
    ]) + r' \\')
(ROOT/'data/point_coordinates.tex').write_text('\n'.join(coordinates)+'\n', encoding='utf-8')
(ROOT/'data/point_radiance.tex').write_text('\n'.join(radiances)+'\n', encoding='utf-8')
extrema = []
for key, label in (
    ('radiance_1', r'$L_1$, Вт/(м$^2\cdot$ср)'),
    ('radiance_A', r'$L_A$, Вт/(м$^2\cdot$ср)'),
    ('luminance_1', r'$L_{v,1}$, кд/м$^2$'),
    ('luminance_A', r'$L_{v,A}$, кд/м$^2$'),
):
    item = white['extrema'][key]
    extrema.append(' & '.join([label, math_cell(item['min']), math_cell(item['max'])]) + r' \\')
(ROOT/'data/extrema.tex').write_text('\n'.join(extrema)+'\n', encoding='utf-8')
with (ROOT/'data/spectra_white.csv').open(encoding='utf-8-sig') as stream:
    rows = list(csv.DictReader(stream))
spectral_rows = []
for row in rows:
    spectral_rows.append(' & '.join([
        row['wavelength_nm'].removesuffix('.0'),
        *[math_cell(float(row[key]), 8 if key.startswith('source') else 0)
          for key in ('source_original_1_per_nm', 'source_recovered_1_per_nm',
                      'rho_original', 'rho_recovered')],
    ]) + r' \\')
(ROOT/'data/spectral_rows.tex').write_text('\n'.join(spectral_rows)+'\n', encoding='utf-8')

# Макросы разворачиваются непосредственно внутри выравнивания таблицы.
row_macros = []
for name, filename in [('PointCoordinates', 'point_coordinates.tex'),
                       ('PointRadiance', 'point_radiance.tex'),
                       ('ExtremaRows', 'extrema.tex'),
                       ('SpectralRows', 'spectral_rows.tex')]:
    rows_text = (ROOT/'data'/filename).read_text(encoding='utf-8')
    row_macros.append('\\newcommand{\\' + name + '}{%\n' + rows_text + '}\n')
(ROOT/'data/table_rows.tex').write_text(''.join(row_macros), encoding='utf-8')
