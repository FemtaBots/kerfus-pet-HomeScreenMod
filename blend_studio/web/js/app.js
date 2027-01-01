import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import { TransformControls } from "three/addons/controls/TransformControls.js";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { boneWorldPosition, solveCCD, solveTwoBone } from "./ik.js";

const viewport = document.getElementById("viewport");
const statusText = document.getElementById("statusText");
const statsText = document.getElementById("statsText");
const emptyState = document.getElementById("emptyState");
const dropOverlay = document.getElementById("dropOverlay");

const state = {
  sceneData: null,
  modelRoot: null,
  bones: [],
  boneByName: new Map(),
  restPose: new Map(),
  markers: new Map(),
  selected: null,
  mode: "fk",
  symmetry: false,
  isolate: false,
  pinned: new Set(),
  clipboard: null,
  history: [],
  future: [],
  mixer: null,
  action: null,
  clipDuration: 0,
  poseMode: true,
  ikTargets: [],
  weightBackup: [],
  library: JSON.parse(localStorage.getItem("blendPoseLibrary") || "[]"),
};

const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
viewport.appendChild(renderer.domElement);

const scene = new THREE.Scene();
scene.background = new THREE.Color(0x0d0f12);
const camera = new THREE.PerspectiveCamera(45, 1, 0.01, 200);
camera.position.set(2.3, 1.6, 2.8);

const pmrem = new THREE.PMREMGenerator(renderer);
scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;

const hemi = new THREE.HemisphereLight(0xf2f4f7, 0x2a2e35, 0.85);
const key = new THREE.DirectionalLight(0xfff1dc, 1.35);
key.position.set(3, 5, 2);
scene.add(hemi, key, new THREE.GridHelper(8, 16, 0x3a414c, 0x242930));

const orbit = new OrbitControls(camera, renderer.domElement);
orbit.enableDamping = true;
orbit.target.set(0, 1.0, 0);

const transform = new TransformControls(camera, renderer.domElement);
transform.setSpace("local");
transform.addEventListener("dragging-changed", (event) => {
  orbit.enabled = !event.value;
  if (!event.value) pushHistory();
});
transform.addEventListener("objectChange", () => {
  if (state.selected && state.symmetry) applySymmetry(state.selected);
  refreshMarkers();
  syncSlidersFromBone();
});
scene.add(transform.getHelper());

const markerGroup = new THREE.Group();
scene.add(markerGroup);
const ikGroup = new THREE.Group();
scene.add(ikGroup);
const raycaster = new THREE.Raycaster();
const pointer = new THREE.Vector2();
const clock = new THREE.Clock();
const loader = new GLTFLoader();

function setStatus(text) {
  statusText.textContent = text;
}

function setBusy(busy, text) {
  document.getElementById("sampleButton").disabled = busy;
  document.getElementById("fileInput").disabled = busy;
  if (text) setStatus(text);
}

function resize() {
  const width = viewport.clientWidth;
  const height = viewport.clientHeight;
  camera.aspect = width / Math.max(height, 1);
  camera.updateProjectionMatrix();
  renderer.setSize(width, height, false);
}

function sanitizeName(name) {
  return String(name || "").replace(/\s/g, "_").replace(/[\[\].:\/]/g, "");
}

function displayBoneName(bone) {
  return bone?.userData?.originalName || bone?.name || "";
}

function namesMatch(left, right) {
  return sanitizeName(left).toLowerCase() === sanitizeName(right).toLowerCase();
}

function sideOf(name) {
  const raw = String(name || "");
  if (/(\.|_|-)?left$/i.test(raw) || /L$/.test(raw) || /\.l$/i.test(raw) || /_l$/i.test(raw)) return "L";
  if (/(\.|_|-)?right$/i.test(raw) || /R$/.test(raw) || /\.r$/i.test(raw) || /_r$/i.test(raw)) return "R";
  return null;
}

function oppositeName(name) {
  const raw = String(name || "");
  const swaps = [
    [/\.L$/, ".R"],
    [/\.R$/, ".L"],
    [/_L$/, "_R"],
    [/_R$/, "_L"],
    [/Left$/i, raw.endsWith("LEFT") ? "RIGHT" : "Right"],
    [/Right$/i, raw.endsWith("RIGHT") ? "LEFT" : "Left"],
    [/L$/, "R"],
    [/R$/, "L"],
  ];
  for (const [pattern, replacement] of swaps) {
    if (pattern.test(raw)) return raw.replace(pattern, replacement);
  }
  return null;
}

function findBone(name) {
  if (!name) return null;
  if (state.boneByName.has(name)) return state.boneByName.get(name);
  const wanted = sanitizeName(name).toLowerCase();
  return state.bones.find((bone) => sanitizeName(bone.name).toLowerCase() === wanted
    || sanitizeName(displayBoneName(bone)).toLowerCase() === wanted) || null;
}

function boneHasToken(bone, token) {
  const haystack = `${bone.name} ${displayBoneName(bone)}`.toLowerCase();
  return haystack.includes(token.toLowerCase());
}

function capturePose() {
  return state.bones.map((bone) => ({
    name: bone.name,
    position: bone.position.toArray(),
    quaternion: bone.quaternion.toArray(),
    scale: bone.scale.toArray(),
  }));
}

function applyPose(snapshot) {
  if (!snapshot) return;
  for (const item of snapshot) {
    const bone = state.boneByName.get(item.name);
    if (!bone) continue;
    bone.position.fromArray(item.position);
    bone.quaternion.fromArray(item.quaternion);
    bone.scale.fromArray(item.scale);
  }
  updateSkeletons();
  refreshMarkers();
  syncSlidersFromBone();
}

function pushHistory() {
  if (!state.bones.length) return;
  state.history.push(capturePose());
  if (state.history.length > 80) state.history.shift();
  state.future = [];
  updateHistoryButtons();
}

function updateHistoryButtons() {
  document.getElementById("undoButton").disabled = state.history.length < 2;
  document.getElementById("redoButton").disabled = state.future.length === 0;
}

function updateSkeletons() {
  if (!state.modelRoot) return;
  state.modelRoot.traverse((obj) => {
    if (obj.isSkinnedMesh) obj.skeleton.update();
  });
  state.modelRoot.updateMatrixWorld(true);
}

function rememberRestPose() {
  state.restPose.clear();
  for (const bone of state.bones) {
    state.restPose.set(bone.name, {
      position: bone.position.clone(),
      quaternion: bone.quaternion.clone(),
      scale: bone.scale.clone(),
    });
  }
}

function resetBone(bone) {
  const rest = state.restPose.get(bone.name);
  if (!rest) return;
  bone.position.copy(rest.position);
  bone.quaternion.copy(rest.quaternion);
  bone.scale.copy(rest.scale);
}

function resetPose() {
  for (const bone of state.bones) resetBone(bone);
  updateSkeletons();
  refreshMarkers();
  syncSlidersFromBone();
}

function collectBones(root) {
  const bones = [];
  const seen = new Set();
  root.traverse((obj) => {
    if (obj.isBone && !seen.has(obj.uuid)) {
      seen.add(obj.uuid);
      bones.push(obj);
    }
    if (obj.isSkinnedMesh) {
      for (const bone of obj.skeleton.bones) {
        if (!seen.has(bone.uuid)) {
          seen.add(bone.uuid);
          bones.push(bone);
        }
      }
    }
  });
  return bones;
}

function clearMarkers() {
  for (const marker of state.markers.values()) {
    marker.geometry.dispose();
    marker.material.dispose();
  }
  state.markers.clear();
  markerGroup.clear();
}

function rebuildMarkers() {
  clearMarkers();
  const geometry = new THREE.SphereGeometry(0.018, 12, 12);
  geometry.userData = {};
  for (const bone of state.bones) {
    const material = new THREE.MeshBasicMaterial({ color: 0x7eb0d6, depthTest: false });
    const marker = new THREE.Mesh(geometry.clone(), material);
    marker.userData.baseScale = 1;
    marker.userData.boneName = bone.name;
    marker.renderOrder = 10;
    markerGroup.add(marker);
    state.markers.set(bone.name, marker);
  }
  refreshMarkers();
}

function refreshMarkers() {
  for (const bone of state.bones) {
    const marker = state.markers.get(bone.name);
    if (!marker) continue;
    boneWorldPosition(bone, marker.position);
    const selected = state.selected === bone;
    const pinned = state.pinned.has(bone.name);
    marker.material.color.set(selected ? 0xd7a15a : pinned ? 0xd36b6b : 0x7eb0d6);
    marker.visible = document.getElementById("xrayToggle").checked && boneVisible(bone) && state.ikTargets.length === 0;
    const base = marker.userData.baseScale || 1;
    marker.scale.setScalar(base * (selected ? 1.45 : 1));
  }
}

function boneVisible(bone) {
  if (!state.isolate || !state.selected) return true;
  let current = bone;
  while (current) {
    if (current === state.selected) return true;
    current = current.parent && current.parent.isBone ? current.parent : null;
  }
  current = state.selected;
  while (current) {
    if (current === bone) return true;
    current = current.parent && current.parent.isBone ? current.parent : null;
  }
  return bone.parent === state.selected || state.selected.parent === bone;
}

function selectBone(bone) {
  state.selected = bone || null;
  if (bone && state.mode !== "ik") {
    transform.attach(bone);
    transform.setMode(state.mode === "translate" ? "translate" : "rotate");
  } else {
    transform.detach();
  }
  document.getElementById("selectionHud").textContent = bone ? displayBoneName(bone) : "No bone selected";
  renderBoneInspector();
  renderArmaturePanel();
  syncSlidersFromBone();
  refreshMarkers();
  if (document.getElementById("weightsToggle").checked) applyWeightHeatmap();
}

function renderBoneInspector() {
  const panel = document.getElementById("boneInspector");
  panel.replaceChildren();
  if (!state.selected) {
    panel.classList.add("muted");
    panel.textContent = "Select a bone in the viewport or armature tree.";
    return;
  }
  panel.classList.remove("muted");
  const bone = state.selected;
  const meta = findBoneMeta(bone.name);
  const lines = [
    `Name: ${displayBoneName(bone)}`,
    `Parent: ${bone.parent && bone.parent.isBone ? displayBoneName(bone.parent) : "—"}`,
    `Children: ${bone.children.filter((child) => child.isBone).length}`,
  ];
  if (meta) {
    lines.push(`Length: ${meta.length}`);
    lines.push(`Deform: ${meta.deform ? "yes" : "no"}`);
    if (meta.constraints.length) {
      lines.push(`Constraints: ${meta.constraints.map((item) => item.type).join(", ")}`);
    }
  }
  for (const line of lines) {
    const row = document.createElement("div");
    row.textContent = line;
    panel.appendChild(row);
  }
}

function findBoneMeta(name) {
  if (!state.sceneData) return null;
  for (const object of state.sceneData.objects) {
    const bones = object.armature?.bones || [];
    const match = bones.find((bone) => namesMatch(bone.name, name));
    if (match) return match;
  }
  return null;
}

function syncSlidersFromBone() {
  const bone = state.selected;
  const rest = bone ? state.restPose.get(bone.name) : null;
  const euler = new THREE.Euler();
  if (bone && rest) {
    const delta = rest.quaternion.clone().invert().multiply(bone.quaternion);
    euler.setFromQuaternion(delta, "XYZ");
  }
  for (const input of document.querySelectorAll("#rotationSliders input")) {
    const degrees = THREE.MathUtils.radToDeg(euler[input.dataset.axis] || 0);
    input.value = String(Math.round(degrees));
    input.nextElementSibling.textContent = `${Math.round(degrees)}°`;
  }
}

function applySliderRotation() {
  if (!state.selected) return;
  const rest = state.restPose.get(state.selected.name);
  if (!rest) return;
  const euler = new THREE.Euler(
    THREE.MathUtils.degToRad(Number(document.querySelector('#rotationSliders input[data-axis="x"]').value)),
    THREE.MathUtils.degToRad(Number(document.querySelector('#rotationSliders input[data-axis="y"]').value)),
    THREE.MathUtils.degToRad(Number(document.querySelector('#rotationSliders input[data-axis="z"]').value)),
    "XYZ",
  );
  state.selected.quaternion.copy(rest.quaternion).multiply(new THREE.Quaternion().setFromEuler(euler));
  if (state.symmetry) applySymmetry(state.selected);
  updateSkeletons();
  refreshMarkers();
}

function applySymmetry(bone) {
  const other = findBone(oppositeName(displayBoneName(bone)) || oppositeName(bone.name));
  if (!other) return;
  other.quaternion.set(bone.quaternion.x, -bone.quaternion.y, -bone.quaternion.z, bone.quaternion.w);
  other.position.set(-bone.position.x, bone.position.y, bone.position.z);
}

function mirrorPose() {
  const snapshot = capturePose();
  for (const item of snapshot) {
    const otherName = oppositeName(item.name);
    if (!otherName || item.name > otherName) continue;
    const other = snapshot.find((entry) => entry.name === otherName);
    const bone = findBone(item.name);
    const otherBone = findBone(otherName);
    if (!other || !bone || !otherBone) continue;
    bone.quaternion.set(other.quaternion[0], -other.quaternion[1], -other.quaternion[2], other.quaternion[3]);
    otherBone.quaternion.set(item.quaternion[0], -item.quaternion[1], -item.quaternion[2], item.quaternion[3]);
  }
  updateSkeletons();
  refreshMarkers();
}

function chainFrom(bone, length) {
  const chain = [bone];
  let current = bone;
  while (chain.length < length && current.parent && current.parent.isBone) {
    current = current.parent;
    chain.unshift(current);
  }
  return chain;
}

function findBoneByHints(hints) {
  const lower = hints.map((hint) => hint.toLowerCase());
  return state.bones.find((bone) => {
    const haystack = `${bone.name} ${displayBoneName(bone)}`.toLowerCase();
    return lower.every((hint) => haystack.includes(hint));
  }) || null;
}

function findLimbBone(token, side) {
  return state.bones.find((bone) => boneHasToken(bone, token) && sideOf(displayBoneName(bone) || bone.name) === side) || null;
}

function restoreOriginalBoneNames(payload) {
  const originals = [];
  for (const object of payload.objects || []) {
    for (const bone of object.armature?.bones || []) originals.push(bone.name);
  }
  for (const bone of state.bones) {
    const match = originals.find((name) => namesMatch(name, bone.name));
    bone.userData.originalName = match || bone.name;
  }
  state.boneByName = new Map();
  for (const bone of state.bones) {
    state.boneByName.set(bone.name, bone);
    state.boneByName.set(displayBoneName(bone), bone);
  }
}

function zeroShapeKeys() {
  if (!state.modelRoot) return;
  state.modelRoot.traverse((obj) => {
    if (!obj.morphTargetInfluences) return;
    for (let index = 0; index < obj.morphTargetInfluences.length; index += 1) {
      obj.morphTargetInfluences[index] = 0;
    }
  });
}

function clearIkTargets() {
  for (const target of state.ikTargets) {
    target.mesh.geometry.dispose();
    target.mesh.material.dispose();
  }
  state.ikTargets = [];
  ikGroup.clear();
}

function addIkTarget(endBone, solver) {
  const mesh = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.07),
    new THREE.MeshBasicMaterial({ color: 0xffb14a, depthTest: false }),
  );
  boneWorldPosition(endBone, mesh.position);
  mesh.renderOrder = 20;
  mesh.userData.ik = true;
  ikGroup.add(mesh);
  state.ikTargets.push({ mesh, endBone, solver });
}

function solveIkTarget(target) {
  const end = target.endBone;
  if (target.solver === "two-bone") {
    const mid = end.parent;
    const root = mid && mid.parent;
    if (root && mid && root.isBone && mid.isBone) {
      const pole = mid.getWorldPosition(new THREE.Vector3());
      solveTwoBone(root, mid, end, target.mesh.position, pole);
    }
  } else {
    solveCCD(chainFrom(end, 4), target.mesh.position, 14);
  }
  updateSkeletons();
  refreshMarkers();
}

function applyWeightHeatmap() {
  restoreMaterials();
  if (!state.modelRoot || !state.selected) return;
  state.modelRoot.traverse((obj) => {
    if (!obj.isSkinnedMesh) return;
    const boneIndex = obj.skeleton.bones.findIndex((bone) => bone.name === state.selected.name);
    if (boneIndex < 0) return;
    const geometry = obj.geometry;
    const skinIndex = geometry.attributes.skinIndex;
    const skinWeight = geometry.attributes.skinWeight;
    if (!skinIndex || !skinWeight) return;
    const colors = new Float32Array(skinIndex.count * 3);
    for (let i = 0; i < skinIndex.count; i += 1) {
      let influence = 0;
      for (let k = 0; k < 4; k += 1) {
        if (skinIndex.getComponent(i, k) === boneIndex) influence = skinWeight.getComponent(i, k);
      }
      colors[i * 3] = influence;
      colors[i * 3 + 1] = 0.15 + influence * 0.55;
      colors[i * 3 + 2] = 1 - influence;
    }
    geometry.setAttribute("color", new THREE.BufferAttribute(colors, 3));
    const materials = Array.isArray(obj.material) ? obj.material : [obj.material];
    state.weightBackup.push({ mesh: obj, materials: materials.map((material) => material.clone()) });
    const heat = materials.map((material) => {
      const clone = material.clone();
      clone.vertexColors = true;
      clone.map = null;
      return clone;
    });
    obj.material = Array.isArray(obj.material) ? heat : heat[0];
  });
}

function restoreMaterials() {
  for (const entry of state.weightBackup) {
    entry.mesh.material = Array.isArray(entry.mesh.material) ? entry.materials : entry.materials[0];
  }
  state.weightBackup = [];
}

function renderScenePanel() {
  const panel = document.getElementById("scenePanel");
  panel.replaceChildren();
  if (!state.sceneData) return;
  const query = document.getElementById("searchInput").value.trim().toLowerCase();
  for (const object of state.sceneData.objects) {
    if (query && !object.name.toLowerCase().includes(query) && !object.type.toLowerCase().includes(query)) continue;
    const button = document.createElement("button");
    button.className = "tree-item";
    button.type = "button";
    button.textContent = `${object.name}  ·  ${object.type}`;
    const meta = document.createElement("div");
    meta.className = "tree-meta";
    const bits = [];
    if (object.mesh) bits.push(`${object.mesh.vertices} verts`);
    if (object.armature) bits.push(`${object.armature.boneCount} bones`);
    if (object.materials.length) bits.push(object.materials.join(", "));
    meta.textContent = bits.join(" · ") || "No mesh data";
    button.appendChild(meta);
    panel.appendChild(button);
  }
}

function renderArmaturePanel() {
  const panel = document.getElementById("armaturePanel");
  panel.replaceChildren();
  const query = document.getElementById("searchInput").value.trim().toLowerCase();
  for (const bone of state.bones) {
    if (query && !displayBoneName(bone).toLowerCase().includes(query) && !bone.name.toLowerCase().includes(query)) continue;
    const button = document.createElement("button");
    button.className = `tree-item${state.selected === bone ? " selected" : ""}`;
    button.type = "button";
    button.dataset.bone = displayBoneName(bone);
    const depth = (() => {
      let count = 0;
      let current = bone.parent;
      while (current && current.isBone) {
        count += 1;
        current = current.parent;
      }
      return count;
    })();
    button.style.paddingLeft = `${0.55 + depth * 0.55}rem`;
    button.textContent = displayBoneName(bone);
    button.addEventListener("click", () => selectBone(bone));
    panel.appendChild(button);
  }
}

function renderMaterialsPanel() {
  const panel = document.getElementById("materialsPanel");
  panel.replaceChildren();
  if (!state.sceneData) return;
  const query = document.getElementById("searchInput").value.trim().toLowerCase();
  for (const material of state.sceneData.materials) {
    if (query && !material.name.toLowerCase().includes(query)) continue;
    const card = document.createElement("div");
    card.className = "material-card";
    const title = document.createElement("strong");
    title.textContent = material.name;
    card.appendChild(title);
    if (material.principled) {
      const swatch = document.createElement("div");
      swatch.className = "swatch";
      const [r, g, b] = material.principled.baseColor;
      swatch.style.background = `rgb(${Math.round(r * 255)}, ${Math.round(g * 255)}, ${Math.round(b * 255)})`;
      card.appendChild(swatch);
      const stats = document.createElement("div");
      stats.className = "tree-meta";
      stats.textContent = `Metallic ${material.principled.metallic} · Roughness ${material.principled.roughness}`;
      card.appendChild(stats);
    }
    if (!material.textures.length) {
      const none = document.createElement("div");
      none.className = "tree-meta";
      none.textContent = "No image textures";
      card.appendChild(none);
    }
    for (const texture of material.textures) {
      const info = document.createElement("div");
      info.className = "tree-meta";
      const image = texture.image;
      info.textContent = image
        ? `${image.name} · ${image.width}×${image.height} · ${image.packed ? "packed" : "external"} · ${image.colorspace}`
        : texture.node;
      card.appendChild(info);
    }
    panel.appendChild(card);
  }
}

function renderShapeKeys() {
  const panel = document.getElementById("shapeKeyPanel");
  panel.replaceChildren();
  const rows = [];
  if (state.modelRoot) {
    state.modelRoot.traverse((obj) => {
      if (!obj.morphTargetDictionary || !obj.morphTargetInfluences) return;
      for (const [name, index] of Object.entries(obj.morphTargetDictionary)) {
        rows.push({ mesh: obj, name, index });
      }
    });
  }
  if (!rows.length) {
    panel.classList.add("muted");
    panel.textContent = "No shape keys in this scene.";
    return;
  }
  panel.classList.remove("muted");
  const grouped = new Map();
  for (const row of rows) {
    const meshName = row.mesh.name && !/^MannequinBody_\d+$/.test(row.mesh.name)
      ? (row.mesh.parent?.name || row.mesh.name)
      : (row.mesh.parent?.name || "Mesh");
    const key = `${meshName}::${row.name}`;
    if (!grouped.has(key)) grouped.set(key, { meshName, name: row.name, targets: [] });
    grouped.get(key).targets.push(row);
  }
  for (const group of grouped.values()) {
    const wrap = document.createElement("label");
    wrap.className = "shape-row";
    const label = document.createElement("span");
    label.textContent = `${group.meshName}: ${group.name}`;
    const input = document.createElement("input");
    input.type = "range";
    input.min = "0";
    input.max = "1";
    input.step = "0.01";
    input.value = "0";
    input.addEventListener("input", () => {
      for (const target of group.targets) {
        target.mesh.morphTargetInfluences[target.index] = Number(input.value);
      }
    });
    wrap.append(label, input);
    panel.appendChild(wrap);
  }
}

function renderPoseLibrary() {
  const list = document.getElementById("poseList");
  list.replaceChildren();
  for (const item of state.library) {
    const row = document.createElement("div");
    row.className = "library-row";
    const apply = document.createElement("button");
    apply.className = "pose-item";
    apply.type = "button";
    apply.textContent = item.name;
    apply.addEventListener("click", () => {
      applyPose(item.pose);
      pushHistory();
    });
    const remove = document.createElement("button");
    remove.type = "button";
    remove.textContent = "Delete";
    remove.addEventListener("click", () => {
      state.library = state.library.filter((entry) => entry.name !== item.name);
      localStorage.setItem("blendPoseLibrary", JSON.stringify(state.library));
      renderPoseLibrary();
    });
    row.append(apply, remove);
    list.appendChild(row);
  }
}

function characterBox() {
  const box = new THREE.Box3();
  let found = false;
  if (state.modelRoot) {
    state.modelRoot.traverse((obj) => {
      if (obj.isSkinnedMesh) {
        box.expandByObject(obj);
        found = true;
      }
    });
  }
  if (!found && state.modelRoot) box.setFromObject(state.modelRoot);
  return box;
}

function frameModel() {
  if (!state.modelRoot) return;
  const box = characterBox();
  const size = box.getSize(new THREE.Vector3());
  const center = box.getCenter(new THREE.Vector3());
  const radius = Math.max(size.x, size.y, size.z, 0.5);
  const markerScale = Math.max(radius * 0.018, 0.012);
  for (const marker of state.markers.values()) marker.userData.baseScale = markerScale / 0.018;
  transform.setSize(Math.min(1.1, Math.max(0.55, radius * 0.45)));
  orbit.target.copy(center);
  camera.position.copy(center).add(new THREE.Vector3(radius * 1.4, radius * 0.9, radius * 1.6));
  camera.near = radius / 100;
  camera.far = radius * 40;
  camera.updateProjectionMatrix();
  orbit.update();
}

function disposeModel() {
  transform.detach();
  clearIkTargets();
  restoreMaterials();
  clearMarkers();
  if (state.mixer) state.mixer.stopAllAction();
  if (state.modelRoot) {
    scene.remove(state.modelRoot);
    state.modelRoot.traverse((obj) => {
      if (obj.geometry) obj.geometry.dispose();
    });
  }
  state.modelRoot = null;
  state.bones = [];
  state.boneByName.clear();
  state.selected = null;
  state.mixer = null;
  state.action = null;
}

async function loadScenePayload(payload) {
  disposeModel();
  state.sceneData = payload;
  const gltf = await loader.loadAsync(payload.modelUrl);
  state.modelRoot = gltf.scene;
  scene.add(state.modelRoot);
  state.bones = collectBones(state.modelRoot);
  restoreOriginalBoneNames(payload);
  rememberRestPose();
  rebuildMarkers();
  zeroShapeKeys();
  if (gltf.animations.length) {
    state.mixer = new THREE.AnimationMixer(state.modelRoot);
    state.action = state.mixer.clipAction(gltf.animations[0]);
    state.clipDuration = gltf.animations[0].duration || 1;
    state.action.play();
    state.action.paused = true;
    state.clipName = gltf.animations[0].name || "Action";
  } else {
    state.clipName = null;
  }
  enterPoseMode();
  frameModel();
  emptyState.classList.add("hidden");
  document.getElementById("exportPoseButton").disabled = false;
  document.getElementById("shotButton").disabled = false;
  renderScenePanel();
  renderArmaturePanel();
  renderMaterialsPanel();
  renderShapeKeys();
  const counts = payload.counts;
  statsText.textContent = `${counts.objects} objects · ${counts.armatures} armatures · ${counts.bones} bones · ${counts.materials} materials · ${counts.images} images`;
  const clipNote = state.clipName ? ` · clip ${state.clipName}` : " · no animation clip";
  setStatus(`Loaded ${payload.displayName || payload.sourceName}${clipNote}`);
  state.history = [capturePose()];
  state.future = [];
  updateHistoryButtons();
}

async function importRequest(url, options) {
  setBusy(true, "Reading scene with Blender…");
  try {
    const response = await fetch(url, options);
    const payload = await response.json();
    if (!response.ok || !payload.ok) throw new Error(payload.error || "Import failed.");
    await loadScenePayload(payload);
  } catch (error) {
    setStatus(error.message);
  } finally {
    setBusy(false);
  }
}

function enterPoseMode() {
  state.poseMode = true;
  if (state.action) {
    state.action.stop();
    resetPose();
  }
  document.getElementById("modeHud").textContent = `POSE · ${state.mode.toUpperCase()}`;
  document.getElementById("timeline").value = "0";
  setStatus("Pose mode");
}

function curlFingers(amount) {
  pushHistory();
  for (const bone of state.bones) {
    if (!/(thumb|index|middle|ring|pinky|finger)/i.test(`${bone.name} ${displayBoneName(bone)}`)) continue;
    const rest = state.restPose.get(bone.name);
    if (!rest) continue;
    bone.quaternion.copy(rest.quaternion);
    bone.rotateX(amount);
  }
  updateSkeletons();
  refreshMarkers();
  setStatus(amount ? "Fingers curled" : "Fingers opened");
}

function lookAtCamera() {
  const head = findBoneByHints(["head"]) || state.bones.find((bone) => /head/i.test(`${bone.name} ${displayBoneName(bone)}`));
  if (!head) return;
  pushHistory();
  const headPos = head.getWorldPosition(new THREE.Vector3());
  const target = camera.position.clone();
  solveCCD(chainFrom(head, 3), target, 10);
  head.lookAt(target);
  updateSkeletons();
  refreshMarkers();
  setStatus(head ? "Head aimed toward the camera" : "No head bone found");
  void headPos;
}

function onPointerDown(event) {
  if (event.button !== 0 || transform.dragging) return;
  const rect = renderer.domElement.getBoundingClientRect();
  pointer.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
  pointer.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
  raycaster.setFromCamera(pointer, camera);
  const ikHits = raycaster.intersectObjects(ikGroup.children, false);
  if (ikHits.length) {
    state.draggingIk = state.ikTargets.find((target) => target.mesh === ikHits[0].object) || null;
    orbit.enabled = false;
    return;
  }
  const markerHits = raycaster.intersectObjects([...state.markers.values()].filter((marker) => marker.visible), false);
  if (markerHits.length) {
    const bone = state.boneByName.get(markerHits[0].object.userData.boneName);
    selectBone(bone);
  }
}

function onPointerMove(event) {
  if (!state.draggingIk) return;
  const rect = renderer.domElement.getBoundingClientRect();
  pointer.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
  pointer.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
  raycaster.setFromCamera(pointer, camera);
  const plane = new THREE.Plane();
  const cameraDir = camera.getWorldDirection(new THREE.Vector3());
  plane.setFromNormalAndCoplanarPoint(cameraDir, state.draggingIk.mesh.position);
  const hit = new THREE.Vector3();
  if (raycaster.ray.intersectPlane(plane, hit)) {
    state.draggingIk.mesh.position.copy(hit);
    solveIkTarget(state.draggingIk);
  }
}

function onPointerUp() {
  if (state.draggingIk) {
    state.draggingIk = null;
    orbit.enabled = true;
    pushHistory();
  }
}

function bindUi() {
  document.getElementById("fileInput").addEventListener("change", async (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    const body = new FormData();
    body.append("file", file);
    await importRequest("/api/import", { method: "POST", body });
    event.target.value = "";
  });
  document.getElementById("sampleButton").addEventListener("click", () => {
    importRequest("/api/sample", { method: "POST" });
  });
  document.getElementById("undoButton").addEventListener("click", () => {
    if (state.history.length < 2) return;
    state.future.push(state.history.pop());
    applyPose(state.history[state.history.length - 1]);
    updateHistoryButtons();
  });
  document.getElementById("redoButton").addEventListener("click", () => {
    const next = state.future.pop();
    if (!next) return;
    state.history.push(next);
    applyPose(next);
    updateHistoryButtons();
  });
  document.getElementById("exportPoseButton").addEventListener("click", () => {
    const blob = new Blob([JSON.stringify({ pose: capturePose() }, null, 2)], { type: "application/json" });
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    link.download = "pose.json";
    link.click();
    URL.revokeObjectURL(link.href);
  });
  document.getElementById("shotButton").addEventListener("click", () => {
    renderer.domElement.toBlob((blob) => {
      const link = document.createElement("a");
      link.href = URL.createObjectURL(blob);
      link.download = "blend-pose-studio.png";
      link.click();
      URL.revokeObjectURL(link.href);
    });
  });
  document.getElementById("resetPoseButton").addEventListener("click", () => {
    pushHistory();
    resetPose();
    pushHistory();
    setStatus("Pose reset");
  });
  document.getElementById("resetBoneButton").addEventListener("click", () => {
    if (!state.selected) return;
    pushHistory();
    resetBone(state.selected);
    updateSkeletons();
    refreshMarkers();
    syncSlidersFromBone();
    pushHistory();
  });
  document.getElementById("mirrorButton").addEventListener("click", () => {
    pushHistory();
    mirrorPose();
    pushHistory();
    setStatus("Mirrored left and right pose");
  });
  document.getElementById("copyPoseButton").addEventListener("click", () => {
    state.clipboard = capturePose();
    setStatus("Pose copied");
  });
  document.getElementById("pastePoseButton").addEventListener("click", () => {
    if (!state.clipboard) return;
    applyPose(state.clipboard);
    pushHistory();
  });
  document.getElementById("pinButton").addEventListener("click", () => {
    if (!state.selected) return;
    if (state.pinned.has(state.selected.name)) state.pinned.delete(state.selected.name);
    else state.pinned.add(state.selected.name);
    refreshMarkers();
  });
  document.getElementById("isolateButton").addEventListener("click", () => {
    state.isolate = !state.isolate;
    refreshMarkers();
  });
  document.getElementById("symmetryToggle").addEventListener("change", (event) => {
    state.symmetry = event.target.checked;
  });
  document.getElementById("xrayToggle").addEventListener("change", refreshMarkers);
  document.getElementById("weightsToggle").addEventListener("change", (event) => {
    if (event.target.checked) applyWeightHeatmap();
    else restoreMaterials();
  });
  document.getElementById("blendSlider").addEventListener("change", () => {
    pushHistory();
  });
  document.getElementById("blendSlider").addEventListener("input", (event) => {
    const amount = Number(event.target.value) / 100;
    const current = state.history[state.history.length - 1] || capturePose();
    for (const item of current) {
      const bone = state.boneByName.get(item.name);
      const rest = state.restPose.get(item.name);
      if (!bone || !rest) continue;
      bone.quaternion.fromArray(item.quaternion).slerp(rest.quaternion, amount);
    }
    updateSkeletons();
    refreshMarkers();
  });
  for (const button of document.querySelectorAll(".mode-button")) {
    button.addEventListener("click", () => {
      state.mode = button.dataset.mode;
      document.querySelectorAll(".mode-button").forEach((item) => item.classList.toggle("active", item === button));
      document.getElementById("modeHud").textContent = state.mode.toUpperCase();
      selectBone(state.selected);
    });
  }
  for (const input of document.querySelectorAll("#rotationSliders input")) {
    input.addEventListener("change", () => pushHistory());
    input.addEventListener("input", () => {
      input.nextElementSibling.textContent = `${input.value}°`;
      applySliderRotation();
    });
  }
  document.getElementById("curlFingersButton").addEventListener("click", () => curlFingers(0.55));
  document.getElementById("openFingersButton").addEventListener("click", () => curlFingers(0));
  document.getElementById("lookCameraButton").addEventListener("click", lookAtCamera);
  document.getElementById("armsIkButton").addEventListener("click", () => {
    clearIkTargets();
    for (const side of ["L", "R"]) {
      const hand = findLimbBone("hand", side);
      if (hand) addIkTarget(hand, "two-bone");
    }
    setStatus(state.ikTargets.length ? "Drag the arm targets" : "No hand bones found");
  });
  document.getElementById("legsIkButton").addEventListener("click", () => {
    clearIkTargets();
    for (const side of ["L", "R"]) {
      const foot = findLimbBone("foot", side);
      if (foot) addIkTarget(foot, "two-bone");
    }
    setStatus(state.ikTargets.length ? "Drag the leg targets" : "No foot bones found");
  });
  document.getElementById("clearIkButton").addEventListener("click", () => {
    clearIkTargets();
    setStatus("IK targets cleared");
  });
  document.getElementById("savePoseButton").addEventListener("click", () => {
    const name = document.getElementById("poseNameInput").value.trim() || `Pose ${state.library.length + 1}`;
    state.library = state.library.filter((item) => item.name !== name);
    state.library.push({ name, pose: capturePose() });
    localStorage.setItem("blendPoseLibrary", JSON.stringify(state.library));
    renderPoseLibrary();
  });
  document.getElementById("playButton").addEventListener("click", () => {
    if (!state.action) {
      setStatus("This scene has no animation clip");
      return;
    }
    state.poseMode = false;
    transform.detach();
    state.action.paused = false;
    state.action.play();
    document.getElementById("modeHud").textContent = "ANIMATE";
    setStatus(`Playing ${state.clipName || "clip"}`);
  });
  document.getElementById("pauseButton").addEventListener("click", () => {
    if (!state.action) {
      setStatus("This scene has no animation clip");
      return;
    }
    state.action.paused = true;
    setStatus("Animation paused");
  });
  document.getElementById("poseModeButton").addEventListener("click", enterPoseMode);
  document.getElementById("timeline").addEventListener("input", (event) => {
    if (!state.mixer || !state.action) return;
    state.poseMode = false;
    state.action.paused = true;
    state.action.play();
    state.mixer.setTime(Number(event.target.value) * state.clipDuration);
    document.getElementById("modeHud").textContent = "ANIMATE";
    refreshMarkers();
    setStatus(`Scrubbed ${state.clipName || "clip"}`);
  });
  document.getElementById("searchInput").addEventListener("input", () => {
    renderScenePanel();
    renderArmaturePanel();
    renderMaterialsPanel();
  });
  for (const tab of document.querySelectorAll("#leftTabs .tab")) {
    tab.addEventListener("click", () => {
      document.querySelectorAll("#leftTabs .tab").forEach((item) => item.classList.toggle("active", item === tab));
      document.querySelectorAll(".tab-panel").forEach((panel) => panel.classList.remove("active"));
      document.getElementById(`${tab.dataset.tab}Panel`).classList.add("active");
    });
  }
  window.addEventListener("dragover", (event) => {
    event.preventDefault();
    dropOverlay.classList.remove("hidden");
  });
  window.addEventListener("dragleave", () => dropOverlay.classList.add("hidden"));
  window.addEventListener("drop", async (event) => {
    event.preventDefault();
    dropOverlay.classList.add("hidden");
    const file = event.dataTransfer?.files?.[0];
    if (!file) return;
    const body = new FormData();
    body.append("file", file);
    await importRequest("/api/import", { method: "POST", body });
  });
  renderer.domElement.addEventListener("pointerdown", onPointerDown);
  window.addEventListener("pointermove", onPointerMove);
  window.addEventListener("pointerup", onPointerUp);
  window.addEventListener("resize", resize);
}

function animate() {
  requestAnimationFrame(animate);
  const delta = clock.getDelta();
  if (state.mixer && !state.poseMode) {
    state.mixer.update(delta);
    if (state.clipDuration > 0 && state.action) {
      document.getElementById("timeline").value = String((state.action.time % state.clipDuration) / state.clipDuration);
    }
  }
  if (state.pinned.size) {
    for (const name of state.pinned) {
      const bone = state.boneByName.get(name);
      if (!bone) continue;
      bone.updateMatrixWorld(true);
    }
  }
  orbit.update();
  refreshMarkers();
  renderer.render(scene, camera);
}

async function boot() {
  bindUi();
  renderPoseLibrary();
  resize();
  animate();
  try {
    const health = await fetch("/api/health").then((response) => response.json());
    document.getElementById("blenderStatus").textContent = health.ok
      ? health.blenderVersion
      : "Blender unavailable";
  } catch {
    document.getElementById("blenderStatus").textContent = "Server unavailable";
  }
}

boot();
