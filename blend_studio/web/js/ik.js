import * as THREE from "three";

const _worldPos = new THREE.Vector3();
const _jointPos = new THREE.Vector3();
const _effectorPos = new THREE.Vector3();
const _toEffector = new THREE.Vector3();
const _toTarget = new THREE.Vector3();
const _axis = new THREE.Vector3();
const _parentQuat = new THREE.Quaternion();
const _delta = new THREE.Quaternion();
const _next = new THREE.Quaternion();

export function boneWorldPosition(bone, target = new THREE.Vector3()) {
  return bone.getWorldPosition(target);
}

export function solveCCD(chain, targetWorld, iterations = 12, tolerance = 0.001) {
  if (chain.length < 2) return 0;
  const effector = chain[chain.length - 1];
  let error = Infinity;
  for (let iter = 0; iter < iterations; iter += 1) {
    for (let index = chain.length - 2; index >= 0; index -= 1) {
      const joint = chain[index];
      joint.getWorldPosition(_jointPos);
      effector.getWorldPosition(_effectorPos);
      _toEffector.copy(_effectorPos).sub(_jointPos);
      _toTarget.copy(targetWorld).sub(_jointPos);
      if (_toEffector.lengthSq() < 1e-10 || _toTarget.lengthSq() < 1e-10) continue;
      _toEffector.normalize();
      _toTarget.normalize();
      const dot = THREE.MathUtils.clamp(_toEffector.dot(_toTarget), -1, 1);
      if (dot > 0.999999) continue;
      _axis.copy(_toEffector).cross(_toTarget);
      if (_axis.lengthSq() < 1e-10) continue;
      _axis.normalize();
      const angle = Math.acos(dot);
      _delta.setFromAxisAngle(_axis, angle);
      joint.getWorldQuaternion(_next);
      _next.premultiply(_delta);
      if (joint.parent) {
        joint.parent.getWorldQuaternion(_parentQuat).invert();
        joint.quaternion.copy(_parentQuat.multiply(_next));
      } else {
        joint.quaternion.copy(_next);
      }
      joint.updateMatrixWorld(true);
    }
    effector.getWorldPosition(_effectorPos);
    error = _effectorPos.distanceTo(targetWorld);
    if (error <= tolerance) break;
  }
  return error;
}

export function solveTwoBone(root, mid, end, targetWorld, poleWorld) {
  const rootPos = root.getWorldPosition(new THREE.Vector3());
  const midPos = mid.getWorldPosition(new THREE.Vector3());
  const endPos = end.getWorldPosition(new THREE.Vector3());
  const upperLen = rootPos.distanceTo(midPos);
  const lowerLen = midPos.distanceTo(endPos);
  const reach = THREE.MathUtils.clamp(rootPos.distanceTo(targetWorld), 0.0001, upperLen + lowerLen - 0.0001);

  const toTarget = targetWorld.clone().sub(rootPos).normalize();
  const poleDir = (poleWorld || midPos).clone().sub(rootPos);
  const planeNormal = new THREE.Vector3().crossVectors(toTarget, poleDir);
  if (planeNormal.lengthSq() < 1e-8) planeNormal.set(0, 1, 0);
  planeNormal.normalize();
  const bendAxis = new THREE.Vector3().crossVectors(planeNormal, toTarget).normalize();

  const cosRoot = THREE.MathUtils.clamp(
    (upperLen * upperLen + reach * reach - lowerLen * lowerLen) / (2 * upperLen * reach),
    -1,
    1,
  );
  const rootAngle = Math.acos(cosRoot);
  const desiredMid = rootPos
    .clone()
    .add(toTarget.clone().multiplyScalar(Math.cos(rootAngle) * upperLen))
    .add(bendAxis.clone().multiplyScalar(Math.sin(rootAngle) * upperLen));

  aimBone(root, mid, desiredMid);
  root.updateMatrixWorld(true);
  aimBone(mid, end, targetWorld);
  mid.updateMatrixWorld(true);
  return end.getWorldPosition(_worldPos).distanceTo(targetWorld);
}

function aimBone(bone, child, targetWorld) {
  const bonePos = bone.getWorldPosition(new THREE.Vector3());
  const childPos = child.getWorldPosition(new THREE.Vector3());
  const current = childPos.sub(bonePos);
  const desired = targetWorld.clone().sub(bonePos);
  if (current.lengthSq() < 1e-10 || desired.lengthSq() < 1e-10) return;
  current.normalize();
  desired.normalize();
  const rotation = new THREE.Quaternion().setFromUnitVectors(current, desired);
  const worldQuat = bone.getWorldQuaternion(new THREE.Quaternion()).premultiply(rotation);
  if (bone.parent) {
    const parentQuat = bone.parent.getWorldQuaternion(new THREE.Quaternion()).invert();
    bone.quaternion.copy(parentQuat.multiply(worldQuat));
  } else {
    bone.quaternion.copy(worldQuat);
  }
}
