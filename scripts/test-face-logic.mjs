import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const logic = readFileSync(
  join(root, 'kerfus_ouo/android/app/src/main/java/com/zgqinc/kerfusouo/domain/FaceCycleLogic.kt'),
  'utf8',
);
const canvas = readFileSync(
  join(root, 'kerfus_ouo/android/app/src/main/java/com/zgqinc/kerfusouo/ui/components/KerfusFaceCanvas.kt'),
  'utf8',
);
const activity = readFileSync(
  join(root, 'kerfus_ouo/android/app/src/main/java/com/zgqinc/kerfusouo/MainActivity.kt'),
  'utf8',
);
const viewModel = readFileSync(
  join(root, 'kerfus_ouo/android/app/src/main/java/com/zgqinc/kerfusouo/ui/KerfusViewModel.kt'),
  'utf8',
);
const manifest = readFileSync(
  join(root, 'kerfus_ouo/android/app/src/main/AndroidManifest.xml'),
  'utf8',
);
const poses = JSON.parse(
  readFileSync(join(root, 'kerfus_ouo/android/app/src/main/assets/kerfus_poses.json'), 'utf8'),
);

assert.match(logic, /Expression\.IDLE/);
assert.match(logic, /val DEFAULT_FACE: Expression = Expression\.IDLE/);
assert.match(logic, /val CUTE_FACE: Expression = Expression\.HAPPY_1/);
assert.match(logic, /val WINK_FACE: Expression = Expression\.HAPPY_2/);
assert.match(logic, /const val LONG_PRESS_MS: Long = 450L/);
assert.match(logic, /const val IDLE_AFTER_MS: Long = 8_000L/);
assert.match(logic, /const val WINK_DURATION_MS: Long = 400L/);
assert.match(logic, /Expression\.HAPPY_3/);
assert.match(logic, /Expression\.ANGRY_1/);
assert.match(logic, /Expression\.ANGRY_2/);
assert.match(logic, /Expression\.SLEEP/);
assert.match(logic, /Expression\.DIZZY/);

const order = [
  'IDLE',
  'HAPPY_1',
  'HAPPY_2',
  'HAPPY_3',
  'ANGRY_1',
  'ANGRY_2',
  'SLEEP',
  'DIZZY',
];
for (const name of order) {
  assert.match(logic, new RegExp(`Expression\\.${name}`));
}

function nextTapFace(current) {
  const index = order.indexOf(current);
  const nextIndex = index < 0 ? 0 : (index + 1) % order.length;
  return order[nextIndex];
}

function shouldIdleWink(now, lastInteraction, lastWink, current) {
  return current !== 'HAPPY_2' && now - lastInteraction >= 8000 && now - lastWink >= 12000;
}

let face = 'IDLE';
const seen = new Set([face]);
for (let i = 0; i < order.length; i += 1) {
  face = nextTapFace(face);
  seen.add(face);
}
assert.equal(face, 'IDLE');
assert.equal(seen.size, 8);

assert.equal(shouldIdleWink(20_000, 0, 0, 'IDLE'), true);
assert.equal(shouldIdleWink(3_000, 0, 0, 'IDLE'), false);
assert.equal(shouldIdleWink(20_000, 0, 0, 'HAPPY_2'), false);
assert.equal(shouldIdleWink(15_000, 0, 10_000, 'IDLE'), false);

assert.match(canvas, /min\(w \/ SRC_W, h \/ SRC_H\)/);
assert.match(canvas, /FaceCycleLogic\.LONG_PRESS_MS/);
assert.match(canvas, /latestLongPress\(\)/);
assert.match(canvas, /latestTap\(\)/);
assert.doesNotMatch(canvas, /onOpenSettings/);
assert.doesNotMatch(canvas, /cornerBtnAlpha/);

assert.match(viewModel, /FaceCycleLogic\.nextTapFace/);
assert.match(viewModel, /FaceCycleLogic\.CUTE_FACE/);
assert.match(viewModel, /FaceCycleLogic\.WINK_FACE/);
assert.match(viewModel, /FaceCycleLogic\.DEFAULT_FACE/);
assert.match(activity, /handleOnBackPressed/);
assert.doesNotMatch(activity, /SettingsSheet/);
assert.doesNotMatch(activity, /github\.com/);

assert.match(manifest, /android.intent.category.HOME/);
assert.match(manifest, /android.intent.category.DEFAULT/);
assert.match(manifest, /android.intent.category.LAUNCHER/);
assert.match(manifest, /android:launchMode="singleTask"/);
assert.doesNotMatch(manifest, /INTERNET/);
assert.doesNotMatch(manifest, /READ_EXTERNAL_STORAGE/);
assert.doesNotMatch(manifest, /WRITE_EXTERNAL_STORAGE/);
assert.doesNotMatch(manifest, /SYSTEM_ALERT_WINDOW/);

assert.equal(poses.w, 1920);
assert.equal(poses.h, 1080);
for (const clip of ['happy_1', 'happy_2', 'happy_3', 'angry_1', 'angry_2', 'sleep']) {
  assert.ok(poses.clips[clip], `missing clip ${clip}`);
}
assert.ok(Array.isArray(poses.idleClips) && poses.idleClips.length > 0);
assert.ok(Array.isArray(poses.dizzySpiral) && poses.dizzySpiral.length > 0);

console.log('face logic tests passed');
