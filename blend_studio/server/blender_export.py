"""Inspect a Blender-readable scene and export a GLB plus structured metadata."""

import json
import os
import sys
import traceback

import bpy


SUPPORTED_IMPORTS = {
    ".blend": None,
    ".glb": "gltf",
    ".gltf": "gltf",
    ".fbx": "fbx",
    ".obj": "obj",
}


def argv_after_dash():
    if "--" in sys.argv:
        return sys.argv[sys.argv.index("--") + 1 :]
    return []


def fail(message, out_dir):
    payload = {"ok": False, "error": message}
    with open(os.path.join(out_dir, "scene.json"), "w", encoding="utf-8") as handle:
        json.dump(payload, handle, indent=2)
    print(message, file=sys.stderr)
    sys.exit(1)


def load_source(path):
    ext = os.path.splitext(path)[1].lower()
    if ext not in SUPPORTED_IMPORTS:
        raise RuntimeError(f"Unsupported file type: {ext}")
    if ext == ".blend":
        bpy.ops.wm.open_mainfile(filepath=path)
        return
    bpy.ops.wm.read_factory_settings(use_empty=True)
    kind = SUPPORTED_IMPORTS[ext]
    if kind == "gltf":
        bpy.ops.import_scene.gltf(filepath=path)
    elif kind == "fbx":
        bpy.ops.import_scene.fbx(filepath=path)
    elif kind == "obj":
        bpy.ops.wm.obj_import(filepath=path)


def vec(value):
    return [round(float(value[0]), 6), round(float(value[1]), 6), round(float(value[2]), 6)]


def image_info(image):
    if image is None:
        return None
    width = int(image.size[0]) if image.size else 0
    height = int(image.size[1]) if image.size else 0
    return {
        "name": image.name,
        "filepath": image.filepath,
        "packed": bool(image.packed_file),
        "width": width,
        "height": height,
        "colorspace": getattr(image.colorspace_settings, "name", ""),
        "fileFormat": image.file_format,
        "source": image.source,
    }


def material_info(material):
    textures = []
    nodes_summary = []
    node_tree = getattr(material, "node_tree", None)
    if node_tree:
        for node in node_tree.nodes:
            nodes_summary.append({"name": node.name, "type": node.bl_idname})
            if node.bl_idname == "ShaderNodeTexImage" and node.image:
                textures.append(
                    {
                        "node": node.name,
                        "image": image_info(node.image),
                    }
                )
    principled = None
    if node_tree:
        for node in node_tree.nodes:
            if node.bl_idname == "ShaderNodeBsdfPrincipled":
                principled = {
                    "baseColor": [round(float(c), 5) for c in node.inputs["Base Color"].default_value],
                    "metallic": round(float(node.inputs["Metallic"].default_value), 5),
                    "roughness": round(float(node.inputs["Roughness"].default_value), 5),
                    "alpha": round(float(node.inputs["Alpha"].default_value), 5),
                }
                break
    return {
        "name": material.name,
        "useNodes": bool(node_tree),
        "blendMethod": getattr(material, "blend_method", ""),
        "principled": principled,
        "textures": textures,
        "nodes": nodes_summary,
    }


def constraint_info(constraint):
    info = {
        "name": constraint.name,
        "type": constraint.type,
        "influence": round(float(constraint.influence), 5),
        "mute": bool(constraint.mute),
        "target": getattr(getattr(constraint, "target", None), "name", None),
        "subtarget": getattr(constraint, "subtarget", "") or None,
    }
    if constraint.type == "IK":
        info["chainCount"] = int(getattr(constraint, "chain_count", 0))
        info["iterations"] = int(getattr(constraint, "iterations", 0))
    return info


def bone_info(arm_obj, bone):
    pose_bone = arm_obj.pose.bones.get(bone.name)
    constraints = []
    custom_shape = None
    if pose_bone is not None:
        constraints = [constraint_info(item) for item in pose_bone.constraints]
        if pose_bone.custom_shape is not None:
            custom_shape = pose_bone.custom_shape.name
    return {
        "name": bone.name,
        "parent": bone.parent.name if bone.parent else None,
        "children": [child.name for child in bone.children],
        "head": vec(bone.head_local),
        "tail": vec(bone.tail_local),
        "length": round(float(bone.length), 6),
        "connected": bool(bone.use_connect),
        "deform": bool(bone.use_deform),
        "inheritRotation": bool(bone.use_inherit_rotation),
        "layersHint": None,
        "constraints": constraints,
        "customShape": custom_shape,
    }


def object_info(obj):
    mesh_stats = None
    shape_keys = []
    materials = []
    modifiers = [modifier.type for modifier in obj.modifiers]
    if obj.type == "MESH" and obj.data:
        mesh_stats = {
            "vertices": len(obj.data.vertices),
            "edges": len(obj.data.edges),
            "polygons": len(obj.data.polygons),
            "uvLayers": [layer.name for layer in obj.data.uv_layers],
            "vertexGroups": [group.name for group in obj.vertex_groups],
        }
        if obj.data.shape_keys:
            shape_keys = [block.name for block in obj.data.shape_keys.key_blocks]
            for block in obj.data.shape_keys.key_blocks:
                if block.name != "Basis":
                    block.value = 0.0
        materials = [slot.material.name for slot in obj.material_slots if slot.material]
    armature = None
    if obj.type == "ARMATURE" and obj.data:
        armature = {
            "name": obj.data.name,
            "bones": [bone_info(obj, bone) for bone in obj.data.bones],
            "boneCount": len(obj.data.bones),
        }
    return {
        "name": obj.name,
        "type": obj.type,
        "parent": obj.parent.name if obj.parent else None,
        "visible": bool(obj.visible_get()),
        "location": vec(obj.location),
        "rotationEuler": vec(obj.rotation_euler),
        "scale": vec(obj.scale),
        "materials": materials,
        "modifiers": modifiers,
        "mesh": mesh_stats,
        "shapeKeys": shape_keys,
        "armature": armature,
        "action": obj.animation_data.action.name if obj.animation_data and obj.animation_data.action else None,
    }


def action_curve_count(action):
    if hasattr(action, "fcurves"):
        return len(action.fcurves)
    count = 0
    for layer in getattr(action, "layers", []):
        for strip in getattr(layer, "strips", []):
            for bag in getattr(strip, "channelbags", []):
                count += len(getattr(bag, "fcurves", []))
    return count


def collect_scene(source_path):
    scene = bpy.context.scene
    images = [image_info(image) for image in bpy.data.images]
    materials = [material_info(material) for material in bpy.data.materials]
    actions = []
    for action in bpy.data.actions:
        frame_range = [round(float(action.frame_range[0]), 3), round(float(action.frame_range[1]), 3)]
        actions.append(
            {
                "name": action.name,
                "frameRange": frame_range,
                "fcurves": action_curve_count(action),
            }
        )
    objects = [object_info(obj) for obj in scene.objects]
    armatures = [item for item in objects if item["type"] == "ARMATURE"]
    meshes = [item for item in objects if item["type"] == "MESH"]
    return {
        "ok": True,
        "sourceName": os.path.basename(source_path),
        "blenderVersion": bpy.app.version_string,
        "scene": {
            "name": scene.name,
            "frameStart": int(scene.frame_start),
            "frameEnd": int(scene.frame_end),
            "fps": int(scene.render.fps),
            "unitSystem": scene.unit_settings.system,
        },
        "counts": {
            "objects": len(objects),
            "meshes": len(meshes),
            "armatures": len(armatures),
            "bones": sum(item["armature"]["boneCount"] for item in armatures),
            "materials": len(materials),
            "images": len(images),
            "actions": len(actions),
        },
        "objects": objects,
        "materials": materials,
        "images": images,
        "actions": actions,
        "collections": [collection.name for collection in bpy.data.collections],
    }


def export_glb(path):
    bpy.ops.export_scene.gltf(
        filepath=path,
        export_format="GLB",
        export_skins=True,
        export_animations=True,
        export_morph=True,
        export_materials="EXPORT",
        export_image_format="AUTO",
        export_yup=True,
        export_apply=False,
        export_def_bones=False,
        export_leaf_bone=False,
        export_extras=True,
        export_reset_pose_bones=True,
    )


def main():
    args = argv_after_dash()
    if len(args) != 2:
        print("Usage: blender_export.py -- <source> <out_dir>", file=sys.stderr)
        sys.exit(2)
    source_path, out_dir = args
    os.makedirs(out_dir, exist_ok=True)
    try:
        load_source(source_path)
        payload = collect_scene(source_path)
        export_glb(os.path.join(out_dir, "scene.glb"))
        with open(os.path.join(out_dir, "scene.json"), "w", encoding="utf-8") as handle:
            json.dump(payload, handle, indent=2)
        print("EXPORT_OK")
    except Exception as exc:
        traceback.print_exc()
        fail(str(exc), out_dir)


if __name__ == "__main__":
    main()
