"""Write docs/openapi.json from the real app (no model is loaded).

    python scripts/export_openapi.py
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from app.auth import SupabaseAuth  # noqa: E402
from app.config import Settings  # noqa: E402
from app.main import create_app  # noqa: E402


def build() -> dict:
    # Schema does not depend on engine mode; development is used only to enable /openapi.json.
    # Auth is the production contract: a placeholder project URL, no network at build time.
    auth = SupabaseAuth("https://example.supabase.co", None, "authenticated")
    return create_app(Settings(env="development", engine="mock"), auth=auth).openapi()


def render() -> str:
    return json.dumps(build(), ensure_ascii=False, indent=2, sort_keys=True) + "\n"


if __name__ == "__main__":
    out = ROOT / "docs" / "openapi.json"
    out.write_text(render(), encoding="utf-8", newline="\n")
    print("wrote", out)
