import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { mkdtemp, mkdir, readFile, rename, symlink, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';

const script = join(dirname(fileURLToPath(import.meta.url)), 'recovery.mjs');
const hash = data => createHash('sha256').update(data).digest('hex');
const revision = '1'.repeat(40);
const migrations = Array.from({ length: 10 }, (_, index) => String(index + 1).padStart(3, '0') + ':-111');

async function fixture() {
  const work = await mkdtemp(join(tmpdir(), 'invitemagic-dr-test-'));
  const id = randomUUID();
  const root = join(work, id);
  const configPath = join(work, 'config.json');
  const artifact = join(work, 'trusted-release');
  const objects = {
    'application.jar': Buffer.from('synthetic release'),
    'database.sql': Buffer.from('synthetic SQL payload'),
    'managed/sample.png': Buffer.from('synthetic object'),
  };
  await mkdir(join(root, 'managed'), { recursive: true, mode: 0o700 });
  await mkdir(join(root, 'legacy'), { mode: 0o700 });
  await writeFile(artifact, objects['application.jar']);
  for (const [name, data] of Object.entries(objects)) await writeFile(join(root, name), data);
  const manifest = { format: 1, status: 'complete', id, checkpointUtc: new Date().toISOString(),
    revision, consistency: 'stopped-writers-super-read-only', roots: ['managed','legacy'],
    mysqlVersion: '8.4.11', collation: 'utf8mb4_unicode_ci', migrations: [...migrations], tables: ['customers\t1'],
    objects: Object.entries(objects).map(([key, data]) => ({ key, bytes: data.length, sha256: hash(data) })) };
  const config = { revision, migrations, artifact, maxBytes: 1024 };
  const record = async () => {
    const bytes = Buffer.from(JSON.stringify(manifest));
    await writeFile(join(root, 'manifest.json'), bytes);
    config.manifestSha256 = hash(bytes);
    await writeFile(configPath, JSON.stringify(config));
  };
  const run = (action = 'verify', location = root) => spawnSync(process.execPath,
    [script, action, configPath, location], { encoding: 'utf8', windowsHide: true, timeout: 10000 });
  await record();
  return { root, configPath, artifact, manifest, config, record, run };
}

test('accepts an intact signed-off inventory and detects silent corruption', async () => {
  const f = await fixture();
  assert.equal(f.run().status, 0);
  await writeFile(join(f.root, 'managed/sample.png'), 'synthetic obJect');
  assert.match(f.run().stderr, /SHA-256 mismatch/);
});

test('verifies separately recorded manifest digest and rejects incomplete sets', async () => {
  const f = await fixture();
  const name = join(f.root, 'manifest.json');
  await writeFile(name, (await readFile(name, 'utf8')) + '\n');
  assert.match(f.run().stderr, /independently recorded receipt/);
  await f.record();
  await rename(f.root, f.root + '.incomplete');
  assert.match(f.run('verify', f.root + '.incomplete').stderr, /Incomplete/);
});

test('rejects version drift, missing members and unsafe names', async () => {
  const f = await fixture();
  f.manifest.migrations[7] = '008:999';
  await f.record();
  assert.match(f.run().stderr, /checksums differ/);
  f.manifest.migrations[7] = '008:-111';
  await f.record();
  await rename(join(f.root, 'managed/sample.png'), join(f.root, 'legacy/sample.png'));
  assert.match(f.run().stderr, /inventory/);
  f.manifest.objects[2].key = 'managed/../application.jar';
  await f.record();
  assert.match(f.run().stderr, /Unsafe backup object key/);
});

test('refuses malformed targets before connecting', async () => {
  const f = await fixture();
  f.config.database = { host: '127.0.0.1', port: 3306, schema: 'invitemagic', serverUuid: randomUUID() };
  f.config.mysql = process.execPath;
  f.config.timeoutSeconds = 1;
  await f.record();
  assert.match(f.run('restore').stderr, /private credential file|high loopback/);
});

test('refuses insufficient budget', async () => {
  const f = await fixture();
  f.config.maxBytes = 1;
  await f.record();
  assert.match(f.run().stderr, /byte limit exceeded/);
});

test('refuses a symlink member', async t => {
  const f = await fixture();
  const linked = join(f.root, 'legacy/link.png');
  try { await symlink(join(f.root, 'managed/sample.png'), linked); } catch (error) {
    if (process.platform === 'win32' && ['EPERM','EACCES'].includes(error.code)) {
      t.skip('Native symlink creation is unavailable on this Windows host');
      return;
    }
    throw error;
  }
  assert.match(f.run().stderr, /regular, unlinked file/);
});
