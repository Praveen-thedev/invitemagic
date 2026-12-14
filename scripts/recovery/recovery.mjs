import { createHash, randomUUID } from 'node:crypto';
import { createReadStream, createWriteStream } from 'node:fs';
import * as fs from 'node:fs/promises';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';

const schemaPattern = /^[a-z][a-z0-9_]{0,62}$/;
const restoreSchemaPattern = /^invite_recovery_[a-f0-9]{16}$/;
const revisionPattern = /^[a-f0-9]{40}$/;
const uuidPattern = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/;
const hashPattern = /^[a-f0-9]{64}$/;
const rootNames = ['managed', 'legacy'];
const v010Tables = (
  'asset_maintenance_audit billing_attempts billing_grants billing_order_keys billing_orders '
  + 'billing_refund_observations billing_webhook_inbox cinematic_render_jobs cinematic_render_snapshots '
  + 'cinematic_video_admission cinematic_video_assets customers flyway_schema_history invitation_asset_versions '
  + 'invitation_generation_operations invitation_guests invitation_messages invitation_personalizations '
  + 'invitation_rsvp_settings invitation_rsvps invitation_share_links invitation_studio_drafts invitations '
  + 'studio_couple_photos templates user_accounts wedding_ceremonies wedding_events '
  + 'wedding_microsite_publications wedding_microsites'
).split(' ').sort();
const maxManifestBytes = 32 * 1024 * 1024;
const forbiddenPath = /[\\:<>"|?*\x00-\x1f]/;
class RecoveryError extends Error {}
const fail = message => { throw new RecoveryError(message); };
const check = (condition, message) => { if (!condition) fail(message); };
const utc = () => new Date().toISOString();
const operation = new AbortController();
let deadline = 0;
const checkedName = name =>
  typeof name === 'string' && name !== '.' && name !== '..' && name !== ''
  && !forbiddenPath.test(name) && !/[. ]$/.test(name)
  && !/^(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\.|$)/i.test(name);

function within(parent, child) {
  const rel = path.relative(parent, child);
  return rel === '' || (!path.isAbsolute(rel) && rel !== '..' && !rel.startsWith('..' + path.sep));
}

async function canonical(value, type = 'directory') {
  operation.signal.throwIfAborted();
  check(typeof value === 'string' && path.isAbsolute(value), 'Use absolute configured paths');
  const normalized = path.resolve(value);
  const root = path.parse(normalized).root;
  let item = root;
  for (const part of normalized.slice(root.length).split(path.sep).filter(Boolean)) {
    item = path.join(item, part);
    check(!(await fs.lstat(item)).isSymbolicLink(), 'Linked path component is forbidden');
  }
  const stat = await fs.lstat(normalized);
  check(type === 'directory' ? stat.isDirectory() : stat.isFile(), 'Configured path has the wrong type');
  return await fs.realpath(normalized);
}

function disjoint(paths) {
  for (let i = 0; i < paths.length; i++) {
    for (let j = i + 1; j < paths.length; j++) {
      check(!within(paths[i], paths[j]) && !within(paths[j], paths[i]), 'Recovery paths overlap');
    }
  }
}

async function privateDirectory(value) {
  const dir = await canonical(value);
  if (process.platform !== 'win32') {
    check(((await fs.stat(dir)).mode & 0o077) === 0, 'Recovery directory must be private');
  }
  return dir;
}

async function requireMissing(file, message) {
  try { await fs.lstat(file); } catch (error) {
    if (error.code === 'ENOENT') return;
    throw error;
  }
  fail(message);
}

async function readJson(file) {
  const safe = await canonical(file, 'file');
  check((await fs.stat(safe)).size <= maxManifestBytes, 'JSON file exceeds safety limit');
  return JSON.parse(await fs.readFile(safe, 'utf8'));
}

function relativePath(key) {
  check(typeof key === 'string' && key.split('/').every(checkedName), 'Unsafe backup object key');
  return key.split('/').join(path.sep);
}

async function* files(root, prefix = '') {
  const dir = prefix ? path.join(root, relativePath(prefix)) : root;
  for (const name of (await fs.readdir(dir)).sort()) {
    operation.signal.throwIfAborted();
    check(checkedName(name), 'Unsupported file name in storage tree');
    const key = prefix ? prefix + '/' + name : name;
    const full = path.join(root, relativePath(key));
    const stat = await fs.lstat(full);
    if (stat.isDirectory()) {
      yield* files(root, key);
    } else {
      check(stat.isFile() && !stat.isSymbolicLink() && stat.nlink === 1, 'Backup member must be a regular, unlinked file');
      yield { key, full, bytes: stat.size };
    }
  }
}

function budget(maximum) {
  check(Number.isSafeInteger(maximum) && maximum > 0, 'A positive byte limit is required');
  let used = 0;
  return bytes => {
    used += bytes;
    check(used <= maximum, 'Backup byte limit exceeded');
  };
}

async function digest(file, account = () => {}, destination) {
  const hash = createHash('sha256');
  let bytes = 0;
  const transformer = new Transform({
    transform(chunk, encoding, done) {
      try {
        account(chunk.length);
        bytes += chunk.length;
        hash.update(chunk);
        done(null, chunk);
      } catch (error) { done(error); }
    }
  });
  if (destination) {
    await fs.mkdir(path.dirname(destination), { recursive: true, mode: 0o700 });
    await pipeline(createReadStream(file), transformer, createWriteStream(destination, { flags: 'wx', mode: 0o600 }),
      { signal: operation.signal });
  } else {
    await pipeline(createReadStream(file), transformer, async source => { for await (const _ of source) { /* hash only */ } },
      { signal: operation.signal });
  }
  return { bytes, sha256: hash.digest('hex') };
}

async function command(executable, args, config, input, output, account) {
  const remaining = deadline - Date.now();
  check(remaining > 0, 'Recovery exceeded its total operation timeout');
  const env = { ...process.env };
  delete env.MYSQL_PWD;
  delete env.MYSQL_HOST;
  delete env.MYSQL_TCP_PORT;
  const child = spawn(executable, args, { env, windowsHide: true, stdio: ['pipe', 'pipe', 'ignore'] });
  let timeout = false;
  const timer = setTimeout(() => { timeout = true; child.kill(); }, Math.min(remaining, config.timeoutSeconds * 1000));
  const exit = new Promise((resolve, reject) => {
    child.once('error', () => reject(new Error('Cannot start configured MySQL executable')));
    child.once('close', code => resolve(code));
  });
  let data = '';
  const stream = output
    ? new Transform({
      transform(chunk, encoding, done) {
        try { account(chunk.length); done(null, chunk); } catch (error) { done(error); }
      }
    })
    : null;
  const out = stream
    ? pipeline(child.stdout, stream, createWriteStream(output, { flags: 'wx', mode: 0o600 }))
    : pipeline(child.stdout, async source => {
      for await (const chunk of source) {
        data += chunk.toString('utf8');
        check(data.length <= 1024 * 1024, 'Unexpected MySQL output length');
      }
    });
  const stdin = input ? pipeline(createReadStream(input), child.stdin) : (child.stdin.end(), Promise.resolve());
  try {
    const [code] = await Promise.all([exit, out, stdin]);
    check(code === 0 && !timeout, 'MySQL operation failed or timed out');
    return data.trim();
  } finally {
    clearTimeout(timer);
    if (child.exitCode === null) child.kill();
  }
}

async function database(config, restore) {
  const db = config.database;
  check(db && schemaPattern.test(db.schema) && uuidPattern.test(db.serverUuid), 'Invalid database identity');
  check(typeof db.host === 'string' && /^[a-zA-Z0-9.-]{1,253}$/.test(db.host)
    && Number.isInteger(db.port) && db.port >= 1024 && db.port <= 65535, 'Invalid database endpoint');
  check(Number.isInteger(config.timeoutSeconds) && config.timeoutSeconds >= 1
    && config.timeoutSeconds <= 7200, 'Set a bounded SQL command timeout');
  const mysql = await canonical(config.mysql, 'file');
  let defaults = ['--no-defaults', '--no-login-paths'];
  if (db.optionsFile) {
    const optionFile = await canonical(db.optionsFile, 'file');
    if (process.platform !== 'win32') check(((await fs.stat(optionFile)).mode & 0o077) === 0, 'MySQL options file must be private');
    const content = await fs.readFile(optionFile, 'utf8');
    check(/^\s*\[client\]\s*$/m.test(content)
      && content.split(/\r?\n/).every(line => /^\s*(?:\[client\]|(?:user|password|ssl-mode|ssl-ca)\s*=.*)?\s*$/.test(line)),
    'MySQL options file has unsupported entries');
    if (db.host !== '127.0.0.1') {
      check(content.split(/\r?\n/).filter(line => /^\s*ssl-mode\s*=/.test(line)).length === 1
        && /^\s*ssl-mode\s*=\s*VERIFY_IDENTITY\s*$/m.test(content), 'Networked backup requires MySQL TLS identity verification');
    }
    defaults = ['--defaults-file=' + optionFile, '--no-login-paths'];
  } else {
    check(db.host === '127.0.0.1' && db.port !== 3306, 'A private credential file is required outside the disposable fixture');
    defaults.push('--user=root');
  }
  const endpoint = [...defaults, '--protocol=TCP', '--host=' + db.host, '--port=' + db.port];
  const query = (sql, schema) => command(mysql, [...endpoint, '--batch', '--raw', '--skip-column-names',
    '--local-infile=0', ...(schema ? ['--database=' + schema] : []), '--execute=' + sql], config);
  const identity = async () => {
    const [uuid, datadir, version, readOnly] = (await query('SELECT @@server_uuid,@@datadir,@@version,@@global.super_read_only')).split('\t');
    check(uuid === db.serverUuid && /^8\.4\./.test(version), 'Database server identity or version mismatch');
    check(path.resolve(datadir) === path.resolve(db.dataDirectory), 'Database data directory mismatch');
    return { version, readOnly: readOnly === '1' };
  };
  if (restore) {
    check(db.host === '127.0.0.1' && db.port !== 3306 && restoreSchemaPattern.test(db.schema),
      'Restore requires a high loopback fixture port and random recovery schema');
    const data = await canonical(db.dataDirectory);
    const disposable = await privateDirectory(config.disposableRoot);
    check(data !== disposable && within(disposable, data), 'Target data directory is outside the disposable root');
    const marker = await readJson(path.join(disposable, 'restore-target.json'));
    check(marker.kind === 'invitemagic-disposable-restore' && marker.serverUuid === db.serverUuid
      && marker.port === db.port && marker.schema === db.schema && marker.dataDirectory === data,
    'Restore target marker does not identify this instance');
    check((await query("SELECT COUNT(*) FROM information_schema.USER_PRIVILEGES WHERE PRIVILEGE_TYPE='SHOW DATABASES' AND GRANTEE=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1)))")) === '1',
      'Restore preflight account cannot certify the complete server schema inventory');
    check((await query("SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME NOT IN ('mysql','performance_schema','information_schema','sys')")) === '',
      'Restore server already contains an application schema');
  }
  return { db, query, identity, endpoint, mysql };
}

async function history(query, schema) {
  const rows = await query("SELECT CONCAT_WS(':',version,checksum) FROM flyway_schema_history WHERE success=1 AND type='SQL' ORDER BY installed_rank", schema);
  const migrations = rows ? rows.split(/\r?\n/) : [];
  check(migrations.length === 10 && migrations.every((row, i) => row.match(/^(\d+):-?\d+$/)?.[1] === String(i + 1).padStart(3, '0')),
    'Flyway history must contain the exact V001–V010 SQL chain');
  const invalid = await query("SELECT COUNT(*) FROM flyway_schema_history WHERE success=0 OR type <> 'SQL' OR checksum IS NULL", schema);
  check(invalid === '0', 'Flyway history contains unexpected entries');
  return migrations;
}

async function tableCounts(query, schema) {
  const names = (await query("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME", schema)).split(/\r?\n/);
  check(JSON.stringify([...names].sort()) === JSON.stringify(v010Tables), 'Source or restored V010 table inventory is incomplete or unexpected');
  const rows = await query(names.map(name => "SELECT '" + name + "',COUNT(*) FROM `" + name + "`").join(' UNION ALL '), schema);
  return rows.split(/\r?\n/).sort();
}

function writersOffline(config) {
  check(Array.isArray(config.writerPids) && config.writerPids.length > 0, 'Provide the stopped, supervisor-fenced application process identities');
  for (const pid of config.writerPids) {
    check(Number.isSafeInteger(pid) && pid > 0, 'Invalid writer process identity');
    try { process.kill(pid, 0); } catch (error) {
      if (error.code === 'ESRCH') continue;
      fail('Unable to prove writer process is stopped');
    }
    fail('A recorded application writer is still running');
  }
}

async function sourceBarrier(config, conn) {
  writersOffline(config);
  const state = await conn.identity();
  check(state.readOnly, 'Source MySQL must be externally fenced with super_read_only=ON');
  check((await conn.query('SELECT COUNT(*) FROM performance_schema.replication_applier_status')) === '0',
    'A replication applier can write while the source is fenced');
  return state;
}

async function backup(config, dryRun) {
  check(revisionPattern.test(config.revision), 'Provide the full source revision');
  const base = await privateDirectory(config.backupDirectory);
  const artifact = await canonical(config.artifact, 'file');
  const roots = {};
  for (const name of rootNames) roots[name] = await canonical(config.roots?.[name]);
  disjoint([base, artifact, ...Object.values(roots)]);
  const account = budget(config.maxBytes);
  const disk = await fs.statfs(base);
  check(disk.bavail * disk.bsize >= config.maxBytes, 'Insufficient free space for configured backup ceiling');
  const conn = await database(config, false);
  const identity = await sourceBarrier(config, conn);
  const migrations = await history(conn.query, conn.db.schema);
  const collation = await conn.query('SELECT @@collation_database', conn.db.schema);
  check(/^utf8mb4_[a-z0-9_]+$/.test(collation), 'Unsupported source schema collation');
  check((await conn.query("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND (TABLE_TYPE<>'BASE TABLE' OR ENGINE<>'InnoDB')", conn.db.schema)) === '0',
    'Unexpected non-InnoDB tables or views need a separate recovery plan');
  check((await conn.query('SELECT (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=DATABASE()) + (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=DATABASE()) + (SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE())', conn.db.schema)) === '0',
    'Routines, events or triggers need a separate recovery plan');
  const tables = await tableCounts(conn.query, conn.db.schema);
  const lock = path.join(base, '.backup.lock');
  await requireMissing(lock, 'Backup directory is locked by a running or interrupted capture');
  if (dryRun) return { status: 'ready', migrations: migrations.length };
  const guard = await fs.open(lock, 'wx', 0o600);
  const id = randomUUID();
  const begun = utc();
  const started = performance.now();
  const stage = path.join(base, id + '.incomplete');
  const objects = [];
  const copy = async (key, source) => {
    objects.push({ key, ...await digest(source, account, path.join(stage, relativePath(key))) });
  };
  try {
    await fs.mkdir(stage, { mode: 0o700 });
    const dump = path.join(stage, 'database.sql');
    const mysqldump = await canonical(config.mysqldump, 'file');
    await command(mysqldump, [...conn.endpoint, '--single-transaction', '--skip-lock-tables',
      '--skip-add-locks', '--skip-add-drop-table', '--no-tablespaces', '--set-gtid-purged=OFF',
      '--no-create-db', '--hex-blob', '--default-character-set=utf8mb4', conn.db.schema], config, undefined, dump, account);
    objects.push({ key: 'database.sql', ...await digest(dump) });
    await copy('application.jar', artifact);
    for (const name of rootNames) {
      await fs.mkdir(path.join(stage, name), { mode: 0o700 });
      for await (const item of files(roots[name])) await copy(name + '/' + item.key, item.full);
    }
    await sourceBarrier(config, conn);
    check(JSON.stringify(await history(conn.query, conn.db.schema)) === JSON.stringify(migrations), 'Source history changed during capture');
    check(JSON.stringify(await tableCounts(conn.query, conn.db.schema)) === JSON.stringify(tables), 'Source table counts changed during capture');
    const expected = new Map(objects.map(item => [item.key, item]));
    for (const name of rootNames) {
      let count = 0;
      for await (const item of files(roots[name])) {
        const old = expected.get(name + '/' + item.key);
        check(old && old.bytes === item.bytes && old.sha256 === (await digest(item.full)).sha256, 'Source storage changed during capture');
        count++;
      }
      check(count === objects.filter(item => item.key.startsWith(name + '/')).length, 'Source storage inventory changed during capture');
    }
    const manifest = { format: 1, status: 'complete', id, checkpointUtc: begun, finishedUtc: utc(),
      durationMs: Math.round(performance.now() - started), revision: config.revision,
      mysqlVersion: identity.version, collation, migrations, tables, roots: rootNames, consistency: 'stopped-writers-super-read-only', objects };
    await fs.writeFile(path.join(stage, 'manifest.json'), JSON.stringify(manifest, null, 2) + '\n', { flag: 'wx', mode: 0o600 });
    await verify(config, stage, true);
    const manifestSha256 = (await digest(path.join(stage, 'manifest.json'))).sha256;
    await fs.rename(stage, path.join(base, id));
    return { status: 'complete', id, manifestSha256, durationMs: manifest.durationMs, objects: objects.length,
      bytes: objects.reduce((sum, item) => sum + item.bytes, 0) };
  } finally {
    await guard.close();
    await fs.unlink(lock);
  }
}

async function verify(config, location, staging = false) {
  const root = await privateDirectory(location);
  const manifestPath = await canonical(path.join(root, 'manifest.json'), 'file');
  if (!staging) {
    check(hashPattern.test(config.manifestSha256) && (await digest(manifestPath)).sha256 === config.manifestSha256,
      'Backup manifest digest differs from the independently recorded receipt');
  }
  const m = await readJson(manifestPath);
  check(m.format === 1 && m.status === 'complete' && uuidPattern.test(m.id)
    && path.basename(root) === m.id + (staging ? '.incomplete' : ''), 'Incomplete or unsupported backup set');
  check(revisionPattern.test(m.revision) && m.revision === config.revision && /^8\.4\./.test(m.mysqlVersion)
    && JSON.stringify(m.roots) === JSON.stringify(rootNames) && m.consistency === 'stopped-writers-super-read-only'
    && /^utf8mb4_[a-z0-9_]+$/.test(m.collation)
    && Array.isArray(m.tables) && m.tables.every(entry => /^[a-z][a-z0-9_]{0,62}\t\d+$/.test(entry))
    && Number.isFinite(Date.parse(m.checkpointUtc)) && Date.parse(m.checkpointUtc) <= Date.now(),
  'Backup is incompatible with the selected release');
  check(Array.isArray(config.migrations) && config.migrations.length === 10
    && JSON.stringify(m.migrations) === JSON.stringify(config.migrations), 'Backup Flyway checksums differ from the trusted release');
  check(Array.isArray(m.objects) && m.objects.length <= 100000, 'Invalid backup inventory size');
  const expected = new Map();
  const folded = new Set();
  for (const item of m.objects) {
    relativePath(item.key);
    check(item.key === 'database.sql' || item.key === 'application.jar' || rootNames.some(rootName => item.key.startsWith(rootName + '/')),
      'Unexpected backup object');
    check(!folded.has(item.key.toLowerCase()) && hashPattern.test(item.sha256)
      && Number.isSafeInteger(item.bytes) && item.bytes >= 0, 'Invalid or duplicate backup object metadata');
    expected.set(item.key, item);
    folded.add(item.key.toLowerCase());
  }
  check(expected.has('database.sql') && expected.has('application.jar'), 'Required backup objects are missing');
  const release = await canonical(config.artifact, 'file');
  check((await digest(release)).sha256 === expected.get('application.jar').sha256, 'Application artifact digest mismatch');
  for (const name of rootNames) await canonical(path.join(root, name));
  const account = budget(config.maxBytes);
  for await (const file of files(root)) {
    if (file.key === 'manifest.json') continue;
    const item = expected.get(file.key);
    check(item && item.bytes === file.bytes && item.sha256 === (await digest(file.full, account)).sha256,
      'Backup object inventory or SHA-256 mismatch');
    expected.delete(file.key);
  }
  check(expected.size === 0, 'Backup object is missing');
  return { root, manifest: m };
}

async function restore(config, location, dryRun) {
  const start = performance.now();
  const { root, manifest } = await verify(config, location);
  const conn = await database(config, true);
  await conn.identity();
  const disposable = await privateDirectory(config.disposableRoot);
  const marker = path.join(disposable, '.restore.incomplete');
  await requireMissing(marker, 'Restore directory contains an interrupted import marker');
  await requireMissing(path.join(disposable, '.restore.complete'), 'Restore directory has a completed import marker');
  const roots = {};
  for (const name of rootNames) {
    const dir = await privateDirectory(config.roots?.[name]);
    check(dir !== disposable && within(disposable, dir) && (await fs.readdir(dir)).length === 0,
      'Restore media roots must be empty directories in the disposable workspace');
    roots[name] = dir;
  }
  disjoint([root, path.resolve(conn.db.dataDirectory), ...Object.values(roots)]);
  check(manifest.mysqlVersion === (await conn.identity()).version, 'Restore requires matching MySQL versions');
  const mediaBytes = manifest.objects.filter(item => rootNames.some(name => item.key.startsWith(name + '/')))
    .reduce((sum, item) => sum + item.bytes, 0);
  const disk = await fs.statfs(disposable);
  check(disk.bavail * disk.bsize >= config.maxBytes && config.maxBytes >= mediaBytes,
    'Insufficient free space for configured restore ceiling');
  const age = Date.now() - Date.parse(manifest.checkpointUtc);
  if (dryRun) return { status: 'ready', ageMs: age };
  const markerFile = await fs.open(marker, 'wx', 0o600);
  await markerFile.writeFile(manifest.id + '\n');
  await markerFile.close();
  await conn.query('CREATE DATABASE `' + conn.db.schema + '` CHARACTER SET utf8mb4 COLLATE ' + manifest.collation);
  const account = budget(config.maxBytes);
  for (const item of manifest.objects) {
    const [name, ...key] = item.key.split('/');
    if (!roots[name]) continue;
    const result = await digest(path.join(root, relativePath(item.key)), account, path.join(roots[name], relativePath(key.join('/'))));
    check(result.bytes === item.bytes && result.sha256 === item.sha256, 'Restored media digest mismatch');
  }
  check((await digest(path.join(root, 'database.sql'))).sha256 === manifest.objects.find(item => item.key === 'database.sql').sha256,
    'Database backup digest changed before import');
  await command(conn.mysql, [...conn.endpoint, '--binary-mode', '--local-infile=0',
    '--database=' + conn.db.schema], config, path.join(root, 'database.sql'));
  check(JSON.stringify(await history(conn.query, conn.db.schema)) === JSON.stringify(manifest.migrations),
    'Restored history differs from checkpoint');
  check(JSON.stringify(await tableCounts(conn.query, conn.db.schema)) === JSON.stringify(manifest.tables),
    'Restored table counts differ from checkpoint');
  await fs.rename(marker, path.join(disposable, '.restore.complete'));
  return { status: 'restored', id: manifest.id, ageMs: age, durationMs: Math.round(performance.now() - start) };
}

const [action, configFile, backupSet] = process.argv.slice(2);
let operationTimer;
try {
  check(configFile && ['backup', 'backup-plan', 'verify', 'restore', 'restore-plan'].includes(action),
    'Use backup-plan, backup, verify, restore-plan or restore with a private config and required backup set');
  const config = await readJson(path.resolve(configFile));
  const seconds = config.operationSeconds ?? 1800;
  check(Number.isInteger(seconds) && seconds >= 1 && seconds <= 14400, 'Set a bounded total operation timeout');
  deadline = Date.now() + seconds * 1000;
  operationTimer = setTimeout(() => operation.abort(new RecoveryError('Recovery exceeded its total operation timeout')), seconds * 1000);
  let result;
  if (action === 'backup' || action === 'backup-plan') {
    result = await backup(config, action === 'backup-plan');
  } else {
    check(backupSet, 'Provide the backup set path');
    result = action === 'verify'
      ? { status: 'verified', id: (await verify(config, path.resolve(backupSet))).manifest.id }
      : await restore(config, path.resolve(backupSet), action === 'restore-plan');
  }
  console.log(JSON.stringify(result));
} catch (error) {
  // Never print DB output, customer paths, connection options or SQL.
  console.error(operation.signal.aborted ? 'Recovery exceeded its total operation timeout'
    : error instanceof RecoveryError ? error.message
    : error instanceof SyntaxError ? 'Recovery JSON is invalid'
    : 'Recovery failed with an operating-system or stream error');
  process.exitCode = 1;
} finally {
  clearTimeout(operationTimer);
}
