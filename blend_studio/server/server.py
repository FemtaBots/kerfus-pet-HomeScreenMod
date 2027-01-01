"""Local Blend Pose Studio server. Blender inspects uploads; the browser poses the exported rig."""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import threading
import time
import uuid
from pathlib import Path

from flask import Flask, jsonify, request, send_from_directory
from werkzeug.utils import secure_filename

ROOT = Path(__file__).resolve().parent.parent
WEB_DIR = ROOT / "web"
SERVER_DIR = Path(__file__).resolve().parent
SAMPLE_BLEND = ROOT / "samples" / "mannequin.blend"
SESSION_ROOT = ROOT / ".sessions"
THREE_DIR = ROOT / "node_modules" / "three"

ALLOWED_EXTENSIONS = {".blend", ".glb", ".gltf", ".fbx", ".obj"}
MAX_UPLOAD_BYTES = 150 * 1024 * 1024
MAX_SESSIONS = 12
BLENDER_TIMEOUT_SEC = 120
HOST = "127.0.0.1"
PORT = int(os.environ.get("BLEND_STUDIO_PORT", "8765"))

app = Flask(__name__, static_folder=None)
app.config["MAX_CONTENT_LENGTH"] = MAX_UPLOAD_BYTES

_job_lock = threading.Lock()
_sessions: dict[str, Path] = {}


def blender_bin() -> str:
    found = shutil.which("blender")
    if not found:
        raise RuntimeError("Blender is not installed or not on PATH.")
    return found


def run_blender(script: Path, args: list[str], timeout: int = BLENDER_TIMEOUT_SEC) -> subprocess.CompletedProcess:
    command = [blender_bin(), "--background", "--python", str(script), "--", *args]
    return subprocess.run(
        command,
        check=False,
        capture_output=True,
        text=True,
        timeout=timeout,
    )


def ensure_sample() -> None:
    SAMPLE_BLEND.parent.mkdir(parents=True, exist_ok=True)
    if SAMPLE_BLEND.exists() and SAMPLE_BLEND.stat().st_size > 0:
        return
    result = run_blender(SERVER_DIR / "create_mannequin.py", [str(SAMPLE_BLEND)], timeout=90)
    if result.returncode != 0 or not SAMPLE_BLEND.exists():
        raise RuntimeError(result.stderr or result.stdout or "Failed to create the sample mannequin.")


def prune_sessions() -> None:
    if len(_sessions) <= MAX_SESSIONS:
        return
    ordered = sorted(_sessions.items(), key=lambda item: item[1].stat().st_mtime)
    while len(_sessions) > MAX_SESSIONS and ordered:
        session_id, path = ordered.pop(0)
        _sessions.pop(session_id, None)
        shutil.rmtree(path, ignore_errors=True)


def detect_extension(filename: str) -> str:
    ext = Path(filename).suffix.lower()
    if ext not in ALLOWED_EXTENSIONS:
        raise ValueError("Supported files are .blend, .glb, .gltf, .fbx, and .obj.")
    return ext


def looks_like_allowed_file(path: Path, ext: str) -> bool:
    header = path.read_bytes()[:16]
    if ext == ".blend":
        return header.startswith(b"BLENDER")
    if ext == ".glb":
        return header.startswith(b"glTF")
    if ext == ".gltf":
        text = path.read_text(encoding="utf-8", errors="ignore").lstrip()
        return text.startswith("{")
    if ext == ".fbx":
        return header.startswith(b"Kaydara") or b"FBX" in header
    if ext == ".obj":
        return True
    return False


def export_session(source_path: Path, display_name: str) -> dict:
    session_id = uuid.uuid4().hex
    session_dir = SESSION_ROOT / session_id
    session_dir.mkdir(parents=True, exist_ok=True)
    result = run_blender(SERVER_DIR / "blender_export.py", [str(source_path), str(session_dir)])
    scene_json = session_dir / "scene.json"
    scene_glb = session_dir / "scene.glb"
    if not scene_json.exists():
        shutil.rmtree(session_dir, ignore_errors=True)
        detail = (result.stderr or result.stdout or "Blender export failed.").strip()
        raise RuntimeError(detail[-2000:])
    payload = json.loads(scene_json.read_text(encoding="utf-8"))
    if not payload.get("ok") or not scene_glb.exists():
        shutil.rmtree(session_dir, ignore_errors=True)
        raise RuntimeError(payload.get("error") or "Blender could not export this file.")
    payload["sessionId"] = session_id
    payload["displayName"] = display_name
    payload["modelUrl"] = f"/api/sessions/{session_id}/scene.glb"
    _sessions[session_id] = session_dir
    prune_sessions()
    return payload


@app.get("/")
def index():
    return send_from_directory(WEB_DIR, "index.html")


@app.get("/favicon.ico")
def favicon():
    return ("", 204)


@app.get("/css/<path:filename>")
def css(filename: str):
    return send_from_directory(WEB_DIR / "css", filename)


@app.get("/js/<path:filename>")
def js(filename: str):
    return send_from_directory(WEB_DIR / "js", filename)


@app.get("/vendor/three/<path:filename>")
def three_vendor(filename: str):
    return send_from_directory(THREE_DIR, filename)


@app.get("/api/health")
def health():
    blender_version = None
    blender_ok = False
    try:
        probe = subprocess.run(
            [blender_bin(), "--version"],
            check=False,
            capture_output=True,
            text=True,
            timeout=20,
        )
        blender_ok = probe.returncode == 0
        blender_version = (probe.stdout or "").splitlines()[0] if probe.stdout else None
    except Exception as exc:  # noqa: BLE001
        blender_version = str(exc)
    return jsonify(
        {
            "ok": blender_ok,
            "blenderVersion": blender_version,
            "sampleReady": SAMPLE_BLEND.exists(),
        }
    )


@app.post("/api/import")
def import_file():
    uploaded = request.files.get("file")
    if uploaded is None or not uploaded.filename:
        return jsonify({"ok": False, "error": "Choose a .blend or supported 3D file."}), 400
    try:
        ext = detect_extension(secure_filename(uploaded.filename) or uploaded.filename)
    except ValueError as exc:
        return jsonify({"ok": False, "error": str(exc)}), 400

    SESSION_ROOT.mkdir(parents=True, exist_ok=True)
    incoming = SESSION_ROOT / f"upload-{uuid.uuid4().hex}{ext}"
    uploaded.save(incoming)
    if incoming.stat().st_size <= 0 or incoming.stat().st_size > MAX_UPLOAD_BYTES:
        incoming.unlink(missing_ok=True)
        return jsonify({"ok": False, "error": "The file is empty or larger than 150 MB."}), 400
    if not looks_like_allowed_file(incoming, ext):
        incoming.unlink(missing_ok=True)
        return jsonify({"ok": False, "error": "The file contents do not match the selected type."}), 400

    display_name = Path(uploaded.filename).name[:180]
    if not _job_lock.acquire(blocking=False):
        incoming.unlink(missing_ok=True)
        return jsonify({"ok": False, "error": "Another import is already running."}), 409
    try:
        payload = export_session(incoming, display_name)
        return jsonify(payload)
    except subprocess.TimeoutExpired:
        return jsonify({"ok": False, "error": "Blender timed out while reading the file."}), 504
    except Exception as exc:  # noqa: BLE001
        return jsonify({"ok": False, "error": str(exc)}), 500
    finally:
        incoming.unlink(missing_ok=True)
        _job_lock.release()


@app.post("/api/sample")
def import_sample():
    if not _job_lock.acquire(blocking=False):
        return jsonify({"ok": False, "error": "Another import is already running."}), 409
    try:
        ensure_sample()
        payload = export_session(SAMPLE_BLEND, "mannequin.blend")
        return jsonify(payload)
    except subprocess.TimeoutExpired:
        return jsonify({"ok": False, "error": "Blender timed out while preparing the sample."}), 504
    except Exception as exc:  # noqa: BLE001
        return jsonify({"ok": False, "error": str(exc)}), 500
    finally:
        _job_lock.release()


@app.get("/api/sessions/<session_id>/scene.glb")
def session_glb(session_id: str):
    if not session_id.isalnum() or session_id not in _sessions:
        return jsonify({"ok": False, "error": "Unknown session."}), 404
    return send_from_directory(_sessions[session_id], "scene.glb", mimetype="model/gltf-binary")


@app.get("/api/sessions/<session_id>/scene.json")
def session_json(session_id: str):
    if not session_id.isalnum() or session_id not in _sessions:
        return jsonify({"ok": False, "error": "Unknown session."}), 404
    return send_from_directory(_sessions[session_id], "scene.json", mimetype="application/json")


def main() -> None:
    SESSION_ROOT.mkdir(parents=True, exist_ok=True)
    if not THREE_DIR.exists():
        raise SystemExit("Three.js is missing. Run npm install inside blend_studio.")
    ensure_sample()
    print(f"Blend Pose Studio running at http://{HOST}:{PORT}", flush=True)
    app.run(host=HOST, port=PORT, debug=False, threaded=True)


if __name__ == "__main__":
    main()
