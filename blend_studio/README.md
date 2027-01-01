# Blend Pose Studio

A local technical studio for opening Blender scenes, recognizing rigs and materials, and posing the exported armature.

The server sends each upload through Blender, writes a structured scene report, and exports a skinned GLB. The browser then provides FK, IK, symmetry, shape keys, texture inspection, and animation review.

## Requirements

- Blender 4.2 or newer on `PATH`
- Python 3.12 with Flask
- Node.js, for the local Three.js viewer bundle

## Run

```bash
cd blend_studio
npm install
python3 -m pip install flask
python3 server/server.py
```

Open [http://127.0.0.1:8765](http://127.0.0.1:8765).

Use **Load sample rig** or open a `.blend`, `.glb`, `.gltf`, `.fbx`, or `.obj` file.

## What it recognizes

- Scene objects, collections, and actions
- Armatures, bone hierarchy, deform flags, and constraints
- Meshes, vertex groups, UV layers, and shape keys
- Materials, Principled values, packed or external image textures

## Posing tools

- FK rotation gizmos and per-axis sliders
- Translation for root or unconstrained bones
- Two-bone IK targets for arms and legs
- CCD solving for short chains
- Left/right mirroring and symmetry posing
- Finger curl, head look-at, bone pinning, and chain isolation
- Pose copy, paste, library, undo, and redo
- Weight heatmap for the selected bone
- Shape-key sliders and action playback

## Test

```bash
cd blend_studio
npm test
```
