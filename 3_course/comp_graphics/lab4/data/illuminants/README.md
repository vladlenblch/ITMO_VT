# Официальные спектры CIE

CSV сохранены без изменений. Адреса, DOI и опубликованные MD5 указаны
в `sources.json`; контрольные суммы проверены при добавлении.

- [D50](https://www.cie.co.at/datatable/cie-standard-illuminant-d50) — исходный шаг 1 нм.
- [D65](https://www.cie.co.at/datatable/cie-standard-illuminant-d65) — исходный шаг 1 нм.
- [D75](https://cie.co.at/datatable/relative-spectral-power-distributions-cie-illuminant-d75) — исходный шаг 5 нм.

В каждой строке: длина волны в нм, относительная спектральная мощность.
`load_illuminant` выбирает 41 отсчет 380–780 нм с шагом 10 нм без интерполяции.
`normalize_spectrum` затем нормирует форму по интегралу на этой сетке.
