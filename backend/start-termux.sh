#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$(dirname "$0")"

if ! python -c "import fastapi, sqlalchemy, pwdlib, jwt, websockets, uvicorn" >/dev/null 2>&1; then
  echo "Installing FIXER local API dependencies..."
  python -m pip install -r requirements.txt
fi

echo "Starting FIXER local API at http://127.0.0.1:8000"
echo "Keep Termux running while testing the Android app."
exec python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
