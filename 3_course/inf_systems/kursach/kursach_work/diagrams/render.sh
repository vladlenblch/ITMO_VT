#!/bin/sh
# Рендер всех диаграмм: PlantUML (.puml) -> PNG. Требуются Java и Graphviz (dot).
cd "$(dirname "$0")" && java -jar tools/plantuml.jar -charset UTF-8 -tpng *.puml && java -jar tools/plantuml.jar -charset UTF-8 -tsvg *.puml
