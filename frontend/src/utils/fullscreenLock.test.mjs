import test from 'node:test';
import assert from 'node:assert/strict';
import {
  acquireExamLockdown,
  enterFullscreen,
  getBrowserName,
  getLockdownCapabilities,
  isEditableElement,
  isFullscreenActive,
  isKeyboardLockSupported,
  lockEscapeKey,
  releaseExamLockdown
} from './fullscreenLock.js';

function createMockEnv({ fsSucceeds = true, kbSupported = true, kbLockSucceeds = true, secure = true, ua = 'Chrome/130.0' } = {}) {
  const calls = [];
  const doc = {
    fullscreenElement: null,
    fullscreenEnabled: true,
    documentElement: {
      async requestFullscreen(opts) {
        calls.push(['requestFullscreen', opts]);
        if (!fsSucceeds) {
          throw new Error('Fullscreen denied');
        }
        doc.fullscreenElement = doc.documentElement;
      }
    },
    async exitFullscreen() {
      calls.push(['exitFullscreen']);
      doc.fullscreenElement = null;
    }
  };

  const nav = {
    userAgent: ua,
    ...(kbSupported
      ? {
          keyboard: {
            async lock(keys) {
              calls.push(['keyboard.lock', keys]);
              if (!kbLockSucceeds) throw new Error('Lock rejected');
            },
            unlock() {
              calls.push(['keyboard.unlock']);
            }
          }
        }
      : {})
  };

  const win = {
    isSecureContext: secure,
    Notification: { permission: 'default' }
  };

  return { doc, nav, win, calls };
}

test('acquires fullscreen with navigationUI hide and locks Escape on supported Chromium', async () => {
  const env = createMockEnv({ fsSucceeds: true, kbSupported: true, kbLockSucceeds: true, secure: true });
  const res = await acquireExamLockdown({ requireFullscreen: true, ...env });

  assert.equal(res.ok, true);
  assert.equal(res.fullscreenActive, true);
  assert.equal(res.keyboardLocked, true);
  assert.equal(res.keyboardLockReason, 'LOCKED');
  assert.deepEqual(env.calls, [
    ['requestFullscreen', { navigationUI: 'hide' }],
    ['keyboard.lock', ['Escape']]
  ]);
  assert.equal(isFullscreenActive(env.doc), true);

  releaseExamLockdown({ exitFs: true, doc: env.doc, nav: env.nav });
  assert.equal(isFullscreenActive(env.doc), false);
  assert.deepEqual(env.calls.slice(2), [['keyboard.unlock'], ['exitFullscreen']]);
});

test('refuses to start when mandatory fullscreen fails and never attempts keyboard lock', async () => {
  const env = createMockEnv({ fsSucceeds: false, kbSupported: true });
  const res = await acquireExamLockdown({ requireFullscreen: true, ...env });

  assert.equal(res.ok, false);
  assert.equal(res.fullscreenActive, false);
  assert.equal(res.keyboardLocked, false);
  assert.equal(env.calls.some((c) => c[0] === 'keyboard.lock'), false);
});

test('gracefully falls back on unsupported browsers (Firefox/Safari) without Keyboard Lock API', async () => {
  const env = createMockEnv({ fsSucceeds: true, kbSupported: false, ua: 'Mozilla/5.0 Firefox/132.0' });
  const caps = getLockdownCapabilities(env.doc, env.nav, env.win);
  assert.equal(caps.browser, 'Mozilla Firefox');
  assert.equal(caps.fullscreenSupported, true);
  assert.equal(caps.keyboardLockSupported, false);
  assert.ok(caps.limitations.some((l) => l.includes('Keyboard Lock API')));

  const res = await acquireExamLockdown({ requireFullscreen: true, ...env });
  assert.equal(res.ok, true);
  assert.equal(res.fullscreenActive, true);
  assert.equal(res.keyboardLocked, false);
  assert.equal(res.keyboardLockReason, 'API_UNSUPPORTED');
});

test('refuses keyboard lock in insecure context (non-HTTPS/non-localhost)', async () => {
  const env = createMockEnv({ fsSucceeds: true, kbSupported: true, secure: false });
  await enterFullscreen(env.doc);
  const kb = await lockEscapeKey(env.doc, env.nav, env.win);
  assert.equal(kb.locked, false);
  assert.equal(kb.reason, 'INSECURE_CONTEXT');
  assert.equal(isKeyboardLockSupported(env.nav), true);
});

test('detects Edge and Chrome accurately and protects editable inputs', () => {
  assert.equal(getBrowserName({ userAgent: 'Mozilla/5.0 Chrome/130.0 Edg/130.0' }), 'Microsoft Edge');
  assert.equal(getBrowserName({ userAgent: 'Mozilla/5.0 Chrome/130.0 Safari/537.36' }), 'Google Chrome');
  assert.equal(isEditableElement({ tagName: 'TEXTAREA' }), true);
  assert.equal(isEditableElement({ tagName: 'INPUT' }), true);
  assert.equal(isEditableElement({ tagName: 'DIV', isContentEditable: true }), true);
  assert.equal(isEditableElement({ tagName: 'BUTTON' }), false);
});
