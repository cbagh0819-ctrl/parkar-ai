from pathlib import Path
from dotenv import load_dotenv

# Ensure local .env variables are loaded cleanly on backend startup (never leaked to Android APK)
ROOT_DIR = Path(__file__).resolve().parents[2]
load_dotenv(ROOT_DIR / ".env", override=False)
