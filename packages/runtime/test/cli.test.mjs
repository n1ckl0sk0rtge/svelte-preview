import assert from 'node:assert/strict';
import { execFile, spawn } from 'node:child_process';
import { once } from 'node:events';
import { mkdir, mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { createInterface } from 'node:readline';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

const exec = promisify(execFile);
const cli = fileURLToPath(new URL('../bin/svelte-preview.mjs', import.meta.url));
const skillPath = path.join('.agents', 'skills', 'svelte-preview', 'SKILL.md');

test('the preview CLI starts and loads the configured Vite env mode', { timeout: 10_000 }, async t => {
  // Give Vite two conflicting values so preloading the default .env would break this launch.
  const root = await mkdtemp(fileURLToPath(new URL('../node_modules/.svelte-preview-cli-', import.meta.url)));
  let child;
  let stopped;
  t.after(async () => {
    child?.kill();
    await stopped;
    await rm(root, { recursive: true, force: true });
  });
  await writeFile(path.join(root, 'package.json'), '{"type":"module"}');
  await writeFile(path.join(root, '.env'), 'VITE_PREVIEW_CLI_MODE=default');
  await writeFile(path.join(root, '.env.preview'), 'VITE_PREVIEW_CLI_MODE=preview');
  await writeFile(path.join(root, 'mode.js'), 'export const mode = import.meta.env.VITE_PREVIEW_CLI_MODE;');

  // Run the same interpreter and Bun flag that the IDE uses, then read the readiness message.
  const args = process.versions.bun ? ['--no-env-file', cli] : [cli];
  child = spawn(process.execPath, args, { cwd: root, stdio: ['ignore', 'pipe', 'inherit'] });
  stopped = once(child, 'close');
  let url;
  for await (const line of createInterface({ input: child.stdout, signal: t.signal })) {
    if (!line.startsWith('SVELTE_PREVIEW_READY ')) continue;
    ({ url } = JSON.parse(line.slice('SVELTE_PREVIEW_READY '.length)));
    break;
  }

  // Check that the server applies Vite's mode-specific value and can shut down cleanly.
  assert.ok(url, 'Expected a preview server readiness message');
  const response = await fetch(new URL('mode.js', url), { signal: t.signal });
  assert.equal(response.status, 200);
  const moduleSource = Buffer.from(await response.text()).toString('base64');
  const { mode } = await import(`data:text/javascript;base64,${moduleSource}`);
  assert.equal(mode, 'preview');
  child.kill(process.platform === 'win32' ? 'SIGTERM' : 'SIGINT');
  const [exitCode] = await stopped;
  if (process.platform !== 'win32') assert.equal(exitCode, 0);
});

test('the CLI installs the bundled skill into the selected project and preserves local edits', async t => {
  // Use empty projects so installing a skill cannot depend on launching the preview runtime.
  const root = await mkdtemp(path.join(os.tmpdir(), 'svelte-preview-skill-'));
  t.after(() => rm(root, { recursive: true, force: true }));
  const project = path.join(root, 'example project');
  await mkdir(project);
  const run = (...args) => exec(process.execPath, [cli, ...args], { cwd: root, timeout: 10_000 });
  const bundled = await readFile(new URL('../skills/svelte-preview/SKILL.md', import.meta.url), 'utf8');

  // Document both CLI modes and default to installing in the working directory.
  assert.match((await run('--help')).stdout, /svelte-preview install-skill/);
  assert.match((await run('install-skill')).stdout, /Svelte Preview skill installed at/);
  assert.equal(await readFile(path.join(root, skillPath), 'utf8'), bundled);

  // Concurrent installs into an explicit root publish one complete copy.
  const install = () => run('install-skill', '--root', project);
  await Promise.all([install(), install()]);
  const installed = path.join(project, skillPath);
  assert.equal(await readFile(installed, 'utf8'), bundled);
  assert.deepEqual(await readdir(path.dirname(installed)), ['SKILL.md']);

  // Reinstalling over a customized skill reports the conflict and keeps the user's file.
  const customized = bundled + '\nCustom project guidance.\n';
  await writeFile(installed, customized);
  await assert.rejects(install(), { code: 1, stderr: /A different skill already exists/ });
  assert.equal(await readFile(installed, 'utf8'), customized);
  assert.deepEqual(await readdir(path.dirname(installed)), ['SKILL.md']);
});
