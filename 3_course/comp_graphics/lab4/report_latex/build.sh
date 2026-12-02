#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
xelatex -interaction=nonstopmode -halt-on-error -output-directory=build report.tex
xelatex -interaction=nonstopmode -halt-on-error -output-directory=build report.tex
cp build/report.pdf report.pdf
