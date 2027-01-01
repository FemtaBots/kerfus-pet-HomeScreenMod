"""Headless check that Blender can build the sample rig and export armature metadata."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVER = ROOT / "server"


def run(script: Path, args: list[str]) -> None:
    result = subprocess.run(
        ["blender", "--background", "--python", str(script), "--", *args],
        check=False,
        capture_output=True,
        text=True,
        timeout=90,
    )
    if result.returncode != 0:
        sys.stderr.write(result.stdout)
        sys.stderr.write(result.stderr)
        raise SystemExit(result.returncode)


def main() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        blend_path = tmp_path / "mannequin.blend"
        export_dir = tmp_path / "export"
        run(SERVER / "create_mannequin.py", [str(blend_path)])
        run(SERVER / "blender_export.py", [str(blend_path), str(export_dir)])
        payload = json.loads((export_dir / "scene.json").read_text(encoding="utf-8"))
        assert payload["ok"] is True
        assert payload["counts"]["armatures"] >= 1
        assert payload["counts"]["bones"] >= 20
        assert payload["counts"]["materials"] >= 3
        assert payload["counts"]["images"] >= 2
        assert (export_dir / "scene.glb").stat().st_size > 1000
        bone_names = []
        for obj in payload["objects"]:
            if obj.get("armature"):
                bone_names.extend(bone["name"] for bone in obj["armature"]["bones"])
        assert "head" in bone_names
        assert "hand.L" in bone_names
        assert "foot.R" in bone_names
        shape_keys = [name for obj in payload["objects"] for name in obj.get("shapeKeys", [])]
        assert "Blink" in shape_keys
        print("export test passed", payload["counts"])


if __name__ == "__main__":
    main()
