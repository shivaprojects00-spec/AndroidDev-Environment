#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$(dirname "$0")"

echo "Installing FIXER development and test dependencies..."
python -m pip install -r requirements-dev.txt

echo
echo "Running the complete FIXER backend test suite..."
python -m pytest -q
