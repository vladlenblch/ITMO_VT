"""Отчет ЛР4 с титульным листом, описанием работы и сравнением изображений."""
from pathlib import Path
from docx import Document
from docx.shared import Cm, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn

BASE = Path(__file__).resolve().parent
CONTENT = [('page', ''),
 ('h', '1 Цель работы и реализованное приложение'),
 ('p',
  'Цель работы — восстановить спектральное представление источников света и поверхности по их '
  'цвету в CIE RGB и сравнить результат с исходным спектральным расчетом. Для этого разработали '
  'приложение, которое строит изображение ламбертовской сферы под двумя точечными источниками '
  'света.'),
 ('h', 'Три способа расчета'),
 ('p',
  'image_1 — эталонный расчет по исходным спектрам. Для каждой длины волны вычисляем вклад обоих '
  'источников с учетом отражения материала, затем переводим спектральную яркость в XYZ и RGB.'),
 ('p',
  'image_2 — расчет непосредственно в RGB. Вместо спектров используем три цветовые компоненты '
  'источников и поканальные коэффициенты отражения поверхности. Геометрия и силы источников '
  'остаются теми же.'),
 ('p',
  'image_A — расчет по восстановленным спектрам. Сначала получаем RGB исходных источников и '
  'материала, затем восстанавливаем спектры по этим цветам и повторяем спектральный расчет.'),
 ('h', 'Как восстанавливаем спектры'),
 ('p',
  'Используем сетку от 380 до 780 нм с шагом 10 нм — всего 41 отсчет. RGB переводим в XYZ '
  'матрицей, обратной применяемой матрице XYZ → RGB. Спектр представляем суммой трех гладких '
  'гауссовых функций с центрами 440, 550 и 610 нм. Коэффициенты находим решением линейной системы '
  '3 × 3.'),
 ('p',
  'Если полученный спектр нарушает физические границы, применяем сглаживание с ограничениями по '
  'всем 41 значениям. Для источника требуется неотрицательность, для материала — отражение от 0 до '
  '1. При этом сохраняем целевой XYZ. Отражение материала восстанавливаем с учетом опорного света '
  'D65.'),
 ('h', 'Что добавили в приложение'),
 ('p',
  'Для каждого источника можно выбрать D50, D65, D75, RED или BLUE, изменить положение и силу '
  'излучения. Для сферы доступны белый, оранжевый, красный и синий цвета, обычный и узкий спектры '
  'отражения. Перепад ρ от −100 до +100 % меняет направление наклона отражения; коэффициент '
  'остается в пределах от 0 до 1.'),
 ('p',
  'Интерфейс автоматически обновляет три изображения, графики исходных и восстановленных спектров '
  'и две карты разности. Предпросмотр выполняется на уменьшенной сетке, кнопка сохранения '
  'запускает расчет в полном разрешении. Изображения, численные данные и настройки сцены '
  'сохраняются в файлы.'),
 ('page', ''),
 ('h', '2 Результат работы приложения'),
 ('p',
  'На скриншоте показана оранжевая сфера с обычным спектром отражения и нулевым перепадом ρ. Ее '
  'центр — (0; 0; 1800) мм, радиус — 300 мм. Источник RED расположен в (−900; −250; 3500) мм и '
  'имеет силу 312,509 Вт/ср, источник BLUE — в (850; 250; 3300) мм с силой 2500 Вт/ср.'),
 ('image', ('gui_orange_red_blue.png', 'Рисунок 1 — Предпросмотр оранжевой сферы под RED и BLUE')),
 ('h', 'Что видно на скриншоте'),
 ('p',
  'Слева расположено image_1, в центре — image_2, справа — image_A. У всех трех изображений '
  'одинаковы положение сферы, источники и общий масштаб нормировки. Поэтому наблюдаемые различия '
  'связаны со способом представления света и отражения.'),
 ('p',
  'В image_1 и image_A преобладают красные, синие и пурпурные оттенки. В image_2 хорошо заметен '
  'бирюзовый участок со стороны синего источника. Восстановленный спектральный результат визуально '
  'ближе к исходному спектральному изображению, однако полного совпадения нет.'),
 ('p',
  'На скриншоте средняя абсолютная ошибка PNG между image_A и image_1 равна 9,149157 уровня из '
  '255. Максимальная энергетическая яркость L_A составляет примерно 36,764 Вт/(м²·ср). Это '
  'показания предпросмотра со скриншота, а не результаты полного расчета 800 × 600.'),
 ('page', ''),
 ('h', '3 Почему расчет в RGB отличается'),
 ('p',
  'При спектральном расчете отраженный свет определяется произведением спектра источника и спектра '
  'отражения поверхности на каждой длине волны. Только после этого результат интегрируется с '
  'функциями сложения цветов и переводится в RGB.'),
 ('p',
  'При прямом расчете в RGB перемножаются уже полученные три компоненты источника и материала. '
  'Информация о распределении энергии по длинам волн к этому моменту потеряна. Умножение цветовых '
  'координат в общем случае не равно преобразованию произведения спектров, поэтому для цветной '
  'поверхности под RED и BLUE результат заметно отличается.'),
 ('image',
  ('difference_orange_red_blue.png',
   'Рисунок 2 — Карты разности для параметров примера на сетке 320 × 240')),
 ('p',
  'Слева сравниваются image_1 и image_2, справа — image_1 и image_A. Карты дополнительно '
  'рассчитаны по параметрам со скриншота; сила RED принята равной отображенным 312,509 Вт/ср. На '
  'каждой карте показан средний модуль ошибки по трем каналам до округления. Серый фон исключен из '
  'расчета. Шкалы независимы, поэтому величину ошибки сравниваем по числам, а не только по цвету.'),
 ('h', 'Почему image_A тоже не совпадает с image_1'),
 ('p',
  'Одному RGB могут соответствовать разные спектры — метамеры. Восстановление сохраняет цвет '
  'источника и цвет материала под опорным D65, но не обязано возвращать исходную форму спектра. '
  'После умножения восстановленных спектров источника и материала их цвет может отличаться от '
  'исходного. Поэтому близость image_A к image_1 не означает точного восстановления спектров.'),
 ('h', 'Вывод'),
 ('p',
  'Реализовали восстановление спектров по RGB, три маршрута расчета и наглядное сравнение '
  'результатов. Пример оранжевой сферы под RED и BLUE показывает ограничение поканальной '
  'RGB-модели: одинаковые исходные цветовые координаты не гарантируют одинаковый результат '
  'взаимодействия света с поверхностью. Спектральный расчет учитывает форму спектров, а '
  'восстановление по RGB дает лишь один из возможных вариантов.')]


def build_report():
    document = Document()
    section = document.sections[0]
    section.page_width, section.page_height = Cm(21), Cm(29.7)
    section.left_margin, section.right_margin = Cm(2.5), Cm(1.5)
    section.top_margin = section.bottom_margin = Cm(1.7)
    section.different_first_page_header_footer = True
    for name, size in [('Normal', 12), ('Title', 20), ('Heading 1', 14), ('Caption', 10)]:
        style = document.styles[name]
        style.font.name = 'Times New Roman'
        style.font.size = Pt(size)
        style.font.color.rgb = RGBColor(0, 0, 0)
        style.paragraph_format.space_after = Pt(6)
        style.paragraph_format.space_before = Pt(6 if name == 'Heading 1' else 0)
        style.paragraph_format.line_spacing = 1.05
        fonts = style.element.rPr.find(qn('w:rFonts'))
        if fonts is not None:
            for key in ('asciiTheme', 'hAnsiTheme', 'eastAsiaTheme', 'cstheme'):
                fonts.attrib.pop(qn('w:' + key), None)
    for element in list(document.styles.element.iter(qn('w:pBdr'))):
        element.getparent().remove(element)
    document.core_properties.title = 'Лабораторная работа 4 Построение спектра по цвету'
    document.core_properties.author = 'Кузьмин Дмитрий Анатольевич; Ларионов Владислав Васильевич; Калинин Дмитрий Викторович'
    footer = section.footer.paragraphs[0]
    footer.alignment = WD_ALIGN_PARAGRAPH.CENTER
    field = OxmlElement('w:fldSimple')
    field.set(qn('w:instr'), 'PAGE')
    footer._p.append(field)

    def p(text='', align=None, bold=False):
        paragraph = document.add_paragraph()
        paragraph.alignment = align
        paragraph.add_run(text).bold = bold
        return paragraph

    center, right = WD_ALIGN_PARAGRAPH.CENTER, WD_ALIGN_PARAGRAPH.RIGHT
    p('Национальный исследовательский университет ИТМО', center)
    p('Факультет программной инженерии и компьютерной техники', center)
    for _ in range(3): p()
    p('Алгоритмы компьютерной графики', center, True)
    paragraph = document.add_paragraph('Отчет по лабораторной работе 4', 'Title')
    paragraph.alignment = center
    p('Моделирование цветных изображений', center, True)
    p('Построение спектра по цвету', center, True)
    for _ in range(3): p()
    p('Выполнили студенты группы P3309', right)
    p('Кузьмин Дмитрий Анатольевич', right)
    p('Ларионов Владислав Васильевич', right)
    p('Калинин Дмитрий Викторович', right)
    p()
    p('Преподаватель', right)
    p('Жданов Дмитрий Дмитриевич', right)
    for _ in range(4): p()
    p('Санкт-Петербург 2026', center)

    for kind, value in CONTENT:
        if kind == 'page':
            document.add_page_break()
        elif kind == 'h':
            document.add_heading(value, 1)
        elif kind == 'p':
            p(value)
        elif kind == 'image':
            name, caption_text = value
            paragraph = document.add_paragraph()
            paragraph.alignment = center
            paragraph.paragraph_format.space_after = Pt(2)
            width = 16 if name == 'gui_orange_red_blue.png' else 17
            paragraph.add_run().add_picture(str(BASE / 'report_latex/figures' / name), width=Cm(width))
            caption = document.add_paragraph(caption_text, 'Caption')
            caption.alignment = center
    document.save(BASE / 'report.docx')
    build_latex()
    print(BASE / 'report.docx')


def build_latex():
    path = BASE / 'report_latex/report.tex'
    title = path.read_text().split(r'\setcounter{page}{2}')[0]

    def escape(text):
        mapping = {'\\': r'\textbackslash{}', '&': r'\&', '%': r'\%', '$': r'\$',
                   '#': r'\#', '_': r'\_', '{': r'\{', '}': r'\}',
                   'ρ': r'$\rho$', '→': r'$\to$', '≥': r'$\ge$', '≤': r'$\le$'}
        return ''.join(mapping.get(char, char) for char in text)

    body = [r'\setcounter{page}{2}']
    first_page = True
    for kind, value in CONTENT:
        if kind == 'page':
            if not first_page:
                body.append(r'\newpage')
            first_page = False
        elif kind == 'h':
            body.append(r'\subsection*{' + escape(value) + '}')
        elif kind == 'p':
            body.append(escape(value) + '\n')
        elif kind == 'image':
            name, caption = value
            width = r'.94\linewidth' if name == 'gui_orange_red_blue.png' else r'\linewidth'
            body.extend([r'\begin{center}', r'\includegraphics[width=' + width + ']{figures/' + name + r'}\\[3pt]',
                         r'{\small ' + escape(caption) + '}', r'\end{center}'])
    path.write_text(title + '\n'.join(body) + '\n' + r'\end{document}' + '\n')


if __name__ == '__main__':
    build_report()
