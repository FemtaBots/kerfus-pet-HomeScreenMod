"""Build a rigged studio mannequin with materials, textures, shape keys, and an idle action."""

import math
import os
import sys

import bpy
from mathutils import Vector


def argv_after_dash():
    if "--" in sys.argv:
        return sys.argv[sys.argv.index("--") + 1 :]
    return []


def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def make_image(name, color_a, color_b, size=256, tiles=8):
    image = bpy.data.images.new(name, width=size, height=size, alpha=False)
    pixels = []
    tile = size // tiles
    for y in range(size):
        for x in range(size):
            use_a = ((x // tile) + (y // tile)) % 2 == 0
            color = color_a if use_a else color_b
            pixels.extend(color)
    image.pixels = pixels
    image.pack()
    return image


def principled(name, color, roughness=0.45, metallic=0.0, image=None):
    material = bpy.data.materials.new(name)
    if material.node_tree is None:
        material.use_nodes = True
    nodes = material.node_tree.nodes
    links = material.node_tree.links
    nodes.clear()
    output = nodes.new("ShaderNodeOutputMaterial")
    output.location = (300, 0)
    bsdf = nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.location = (0, 0)
    bsdf.inputs["Base Color"].default_value = (*color, 1.0)
    bsdf.inputs["Roughness"].default_value = roughness
    bsdf.inputs["Metallic"].default_value = metallic
    links.new(bsdf.outputs["BSDF"], output.inputs["Surface"])
    if image is not None:
        tex = nodes.new("ShaderNodeTexImage")
        tex.image = image
        tex.location = (-300, 0)
        links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    return material


def add_mesh_object(name, primitive, location, scale, material):
    getattr(bpy.ops.mesh, primitive)(location=location)
    obj = bpy.context.active_object
    obj.name = name
    obj.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    if obj.data.materials:
        obj.data.materials[0] = material
    else:
        obj.data.materials.append(material)
    return obj


def join_meshes(objects, name):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    bpy.ops.object.join()
    joined = bpy.context.active_object
    joined.name = name
    joined.data.name = name
    return joined


def create_armature():
    arm_data = bpy.data.armatures.new("MannequinArmature")
    arm_obj = bpy.data.objects.new("MannequinRig", arm_data)
    bpy.context.collection.objects.link(arm_obj)
    bpy.context.view_layer.objects.active = arm_obj
    arm_obj.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")

    def bone(name, head, tail, parent=None, connect=False):
        edit_bone = arm_data.edit_bones.new(name)
        edit_bone.head = Vector(head)
        edit_bone.tail = Vector(tail)
        if parent is not None:
            edit_bone.parent = arm_data.edit_bones[parent]
            edit_bone.use_connect = connect
        return edit_bone

    bone("root", (0, 0, 0), (0, 0, 0.12))
    bone("hips", (0, 0, 0.95), (0, 0, 1.08), "root")
    bone("spine", (0, 0, 1.08), (0, 0, 1.28), "hips", True)
    bone("chest", (0, 0, 1.28), (0, 0, 1.48), "spine", True)
    bone("neck", (0, 0, 1.48), (0, 0, 1.60), "chest", True)
    bone("head", (0, 0, 1.60), (0, 0, 1.82), "neck", True)

    for side, sign in (("L", 1.0), ("R", -1.0)):
        bone(f"shoulder.{side}", (0.04 * sign, 0, 1.46), (0.18 * sign, 0, 1.46), "chest")
        bone(f"upper_arm.{side}", (0.18 * sign, 0, 1.46), (0.46 * sign, 0, 1.46), f"shoulder.{side}", True)
        bone(f"forearm.{side}", (0.46 * sign, 0, 1.46), (0.70 * sign, 0, 1.46), f"upper_arm.{side}", True)
        bone(f"hand.{side}", (0.70 * sign, 0, 1.46), (0.84 * sign, 0, 1.46), f"forearm.{side}", True)
        bone(f"thumb.01.{side}", (0.74 * sign, -0.03, 1.44), (0.80 * sign, -0.07, 1.40), f"hand.{side}")
        bone(f"thumb.02.{side}", (0.80 * sign, -0.07, 1.40), (0.84 * sign, -0.10, 1.37), f"thumb.01.{side}", True)
        bone(f"index.01.{side}", (0.84 * sign, -0.015, 1.47), (0.90 * sign, -0.015, 1.47), f"hand.{side}")
        bone(f"index.02.{side}", (0.90 * sign, -0.015, 1.47), (0.95 * sign, -0.015, 1.47), f"index.01.{side}", True)
        bone(f"middle.01.{side}", (0.84 * sign, 0.01, 1.465), (0.91 * sign, 0.01, 1.465), f"hand.{side}")
        bone(f"middle.02.{side}", (0.91 * sign, 0.01, 1.465), (0.97 * sign, 0.01, 1.465), f"middle.01.{side}", True)

        bone(f"thigh.{side}", (0.10 * sign, 0, 0.95), (0.10 * sign, 0, 0.52), "hips")
        bone(f"shin.{side}", (0.10 * sign, 0, 0.52), (0.10 * sign, 0, 0.12), f"thigh.{side}", True)
        bone(f"foot.{side}", (0.10 * sign, 0, 0.12), (0.10 * sign, -0.16, 0.04), f"shin.{side}", True)
        bone(f"toe.{side}", (0.10 * sign, -0.16, 0.04), (0.10 * sign, -0.24, 0.03), f"foot.{side}", True)

    bpy.ops.object.mode_set(mode="OBJECT")
    return arm_obj


def create_body(materials):
    skin = materials["skin"]
    cloth = materials["cloth"]
    accent = materials["accent"]
    parts = []

    parts.append(add_mesh_object("pelvis", "primitive_uv_sphere_add", (0, 0, 1.00), (0.16, 0.11, 0.12), cloth))
    parts.append(add_mesh_object("torso", "primitive_uv_sphere_add", (0, 0, 1.30), (0.18, 0.12, 0.22), cloth))
    parts.append(add_mesh_object("neck_mesh", "primitive_cylinder_add", (0, 0, 1.54), (0.05, 0.05, 0.07), skin))
    parts.append(add_mesh_object("head_mesh", "primitive_uv_sphere_add", (0, 0, 1.72), (0.11, 0.12, 0.13), skin))
    parts.append(add_mesh_object("eye_l", "primitive_uv_sphere_add", (0.04, -0.10, 1.74), (0.018, 0.012, 0.018), accent))
    parts.append(add_mesh_object("eye_r", "primitive_uv_sphere_add", (-0.04, -0.10, 1.74), (0.018, 0.012, 0.018), accent))
    parts.append(add_mesh_object("mouth", "primitive_cube_add", (0, -0.105, 1.66), (0.035, 0.012, 0.008), accent))

    for side, sign in (("L", 1.0), ("R", -1.0)):
        parts.append(add_mesh_object(f"upper_arm_mesh.{side}", "primitive_cylinder_add", (0.32 * sign, 0, 1.46), (0.045, 0.045, 0.14), skin))
        parts[-1].rotation_euler = (0, math.radians(90), 0)
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=False)
        parts.append(add_mesh_object(f"forearm_mesh.{side}", "primitive_cylinder_add", (0.58 * sign, 0, 1.46), (0.038, 0.038, 0.12), skin))
        parts[-1].rotation_euler = (0, math.radians(90), 0)
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=False)
        parts.append(add_mesh_object(f"hand_mesh.{side}", "primitive_uv_sphere_add", (0.77 * sign, 0, 1.46), (0.05, 0.03, 0.04), skin))
        parts.append(add_mesh_object(f"thigh_mesh.{side}", "primitive_cylinder_add", (0.10 * sign, 0, 0.74), (0.06, 0.06, 0.21), cloth))
        parts.append(add_mesh_object(f"shin_mesh.{side}", "primitive_cylinder_add", (0.10 * sign, 0, 0.32), (0.048, 0.048, 0.20), skin))
        parts.append(add_mesh_object(f"foot_mesh.{side}", "primitive_cube_add", (0.10 * sign, -0.08, 0.05), (0.05, 0.12, 0.035), accent))

    body = join_meshes(parts, "MannequinBody")
    bpy.ops.object.shade_smooth()
    modifier = body.modifiers.new("Subsurf", "SUBSURF")
    modifier.levels = 1
    modifier.render_levels = 1
    bpy.ops.object.modifier_apply(modifier="Subsurf")
    return body


def add_shape_keys(body):
    body.shape_key_add(name="Basis")
    blink = body.shape_key_add(name="Blink")
    smile = body.shape_key_add(name="Smile")
    brow = body.shape_key_add(name="BrowRaise")
    mesh = body.data
    for index, vertex in enumerate(mesh.vertices):
        co = vertex.co
        # Joined body origin sits at the pelvis, so facial regions are in local space.
        left_eye = (co.x - 0.04) ** 2 + (co.y + 0.10) ** 2 + (co.z - 0.74) ** 2
        right_eye = (co.x + 0.04) ** 2 + (co.y + 0.10) ** 2 + (co.z - 0.74) ** 2
        if left_eye < 0.0011 or right_eye < 0.0011:
            blink_co = blink.data[index].co.copy()
            blink_co.z = 0.74 + (blink_co.z - 0.74) * 0.15
            blink.data[index].co = blink_co
        if (co.x ** 2) / 0.0022 + ((co.y + 0.105) ** 2) / 0.0005 + ((co.z - 0.66) ** 2) / 0.00035 < 1.0:
            smile_co = smile.data[index].co.copy()
            smile_co.x *= 1.55
            smile_co.z += 0.012 if abs(smile_co.x) > 0.012 else -0.004
            smile.data[index].co = smile_co
        eye_vertex = left_eye < 0.0016 or right_eye < 0.0016
        if not eye_vertex and co.y < -0.08 and 0.775 < co.z < 0.81 and 0.02 < abs(co.x) < 0.075:
            brow_co = brow.data[index].co.copy()
            brow_co.z += 0.016
            brow.data[index].co = brow_co
    for key in (blink, smile, brow):
        key.value = 0.0


def bind_and_weight(body, arm_obj):
    bpy.ops.object.select_all(action="DESELECT")
    body.select_set(True)
    arm_obj.select_set(True)
    bpy.context.view_layer.objects.active = arm_obj
    bpy.ops.object.parent_set(type="ARMATURE_AUTO")


def add_idle_action(arm_obj):
    action = bpy.data.actions.new("IdleBreath")
    arm_obj.animation_data_create()
    arm_obj.animation_data.action = action
    bpy.context.view_layer.objects.active = arm_obj
    bpy.ops.object.mode_set(mode="POSE")
    chest = arm_obj.pose.bones["chest"]
    head = arm_obj.pose.bones["head"]
    for frame, chest_z, head_x in ((1, 0.0, 0.0), (24, 0.03, 0.04), (48, 0.0, 0.0)):
        bpy.context.scene.frame_set(frame)
        chest.rotation_mode = "XYZ"
        head.rotation_mode = "XYZ"
        chest.rotation_euler = (chest_z, 0.0, 0.0)
        head.rotation_euler = (head_x, 0.0, 0.0)
        chest.keyframe_insert(data_path="rotation_euler", frame=frame)
        head.keyframe_insert(data_path="rotation_euler", frame=frame)
    bpy.ops.object.mode_set(mode="OBJECT")
    bpy.context.scene.frame_start = 1
    bpy.context.scene.frame_end = 48
    bpy.context.scene.render.fps = 24


def add_studio_props(materials):
    bpy.ops.mesh.primitive_plane_add(size=6.0, location=(0, 0, 0))
    floor = bpy.context.active_object
    floor.name = "StudioFloor"
    floor.data.materials.append(materials["floor"])

    light_data = bpy.data.lights.new("KeyLight", type="AREA")
    light_data.energy = 400
    light_data.size = 2.0
    light = bpy.data.objects.new("KeyLight", light_data)
    light.location = (2.2, -2.4, 3.2)
    bpy.context.collection.objects.link(light)

    camera_data = bpy.data.cameras.new("StudioCamera")
    camera = bpy.data.objects.new("StudioCamera", camera_data)
    camera.location = (2.4, -3.2, 1.7)
    camera.rotation_euler = (math.radians(72), 0, math.radians(36))
    bpy.context.collection.objects.link(camera)
    bpy.context.scene.camera = camera


def main():
    args = argv_after_dash()
    output = args[0] if args else os.path.abspath("mannequin.blend")
    os.makedirs(os.path.dirname(output) or ".", exist_ok=True)

    clear_scene()
    skin_image = make_image("SkinWeave", (0.86, 0.68, 0.56, 1), (0.78, 0.58, 0.48, 1), tiles=10)
    cloth_image = make_image("ClothWeave", (0.16, 0.22, 0.32, 1), (0.10, 0.14, 0.22, 1), tiles=12)
    floor_image = make_image("FloorGrid", (0.18, 0.19, 0.21, 1), (0.12, 0.13, 0.15, 1), tiles=16)

    materials = {
        "skin": principled("Skin", (0.82, 0.64, 0.54), roughness=0.52, image=skin_image),
        "cloth": principled("StudioCloth", (0.14, 0.20, 0.30), roughness=0.7, image=cloth_image),
        "accent": principled("Accent", (0.12, 0.12, 0.14), roughness=0.28, metallic=0.15),
        "floor": principled("Floor", (0.16, 0.17, 0.19), roughness=0.85, image=floor_image),
    }

    arm_obj = create_armature()
    body = create_body(materials)
    add_shape_keys(body)
    bind_and_weight(body, arm_obj)
    add_idle_action(arm_obj)
    add_studio_props(materials)

    bpy.ops.wm.save_as_mainfile(filepath=output)
    print(f"Wrote {output}")


if __name__ == "__main__":
    main()
