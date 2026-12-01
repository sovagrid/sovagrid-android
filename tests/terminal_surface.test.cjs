/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const test = require('node:test');

const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/terminal/terminal.js'), 'utf8');

function screen({ missingTerminal = false, fitFailure = false } = {}) {
  const calls = [], terminals = [], frames = [];
  const container = { style: {} };
  const document = { documentElement: { style: {} }, body: { style: {} }, getElementById: () => container };
  const window = { addEventListener() {}, visualViewport: { addEventListener() {} } };
  const context = {
    document, window, matchMedia: () => ({ matches: false }),
    requestAnimationFrame: (frame) => frames.push(frame),
    ResizeObserver: class { observe() {} },
    FitAddon: { FitAddon: class { fit() { if (fitFailure) throw new Error('font measurement unavailable'); } } },
    CanvasAddon: { CanvasAddon: class {} },
    AndroidTerminal: Object.fromEntries(['ready', 'resize', 'input', 'drained', 'failed', 'cursorMode'].map((name) =>
      [name, (...args) => calls.push({ name, args })])),
  };
  if (!missingTerminal) context.Terminal = class {
    constructor(options) { this.options = options; this.cols = 80; this.rows = 24; this.textarea = {}; this.modes = { applicationCursorKeysMode: false }; terminals.push(this); }
    loadAddon() {}
    open() {}
    attachCustomKeyEventHandler(callback) { this.keyHandler = callback; }
    onWriteParsed(callback) { this.parsed = callback; }
    onData(callback) { this.input = callback; }
    write(data, drained) { calls.push({ name: 'write', args: [data] }); drained(); }
    paste(data) { this.input(data); }
    focus() { calls.push({ name: 'focus', args: [] }); }
  };
  vm.runInNewContext(source, context);
  for (const frame of frames.splice(0)) frame();
  return { calls, terminals, window, container };
}

test('ordinary xterm input, output and keyboard remain the upstream terminal API', () => {
  const h = screen();
  assert.deepEqual(h.calls.filter((call) => call.name === 'ready'), [{ name: 'ready', args: [80, 24] }]);
  h.terminals[0].input('cd /tmp\r');
  h.window.sovaWrite('/tmp\r\n$ ');
  h.window.sovaPaste('pwd\r');
  h.window.sovaFocus();
  assert.deepEqual(h.calls.filter((call) => call.name === 'input').map((call) => call.args[0]), ['cd /tmp\r', 'pwd\r']);
  assert.equal(h.calls.filter((call) => call.name === 'drained').length, 1);
  assert.equal(h.calls.filter((call) => call.name === 'focus').length, 1);
  assert.equal(h.calls.filter((call) => call.name === 'failed').length, 0);
  assert.equal(h.terminals[0].keyHandler({}), false);
});

test('a missing or unusable terminal reports failure and never announces SSH screen readiness', () => {
  for (const options of [{ missingTerminal: true }, { fitFailure: true }]) {
    const h = screen(options);
    assert.equal(h.calls.filter((call) => call.name === 'ready').length, 0);
    assert.equal(h.calls.filter((call) => call.name === 'failed').length, 1);
  }
});

test('the selected app theme controls the terminal independently of the system WebView theme', () => {
  const h = screen();
  h.window.sovaTheme(true);
  assert.equal(h.terminals[0].options.theme.background, '#101c2b');
  assert.equal(h.container.style.backgroundColor, '#101c2b');
  h.window.sovaTheme(false);
  assert.equal(h.terminals[0].options.theme.background, '#f5f8fc');
  assert.equal(h.container.style.backgroundColor, '#f5f8fc');
});


test('native arrows follow xterm application cursor mode after remote output is parsed', () => {
  const h = screen();
  assert.deepEqual(h.calls.filter(c => c.name === 'cursorMode').map(c => c.args[0]), [false]);
  h.terminals[0].modes.applicationCursorKeysMode = true;
  h.terminals[0].parsed();
  h.window.sovaWrite('rendered');
  h.terminals[0].modes.applicationCursorKeysMode = false;
  h.terminals[0].parsed();
  assert.deepEqual(h.calls.filter(c => c.name === 'cursorMode').map(c => c.args[0]), [false, true, false]);
});
