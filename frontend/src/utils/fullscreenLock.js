/**
 * Centralized Browser Fullscreen & Keyboard Lock Manager for NEXA.
 *
 * Inspired by Safe Exam Browser (SEB) kiosk-mode principles using ONLY
 * legitimate, standard Web APIs — no SEB installation or external runtime required.
 *
 * Browser API reality & honest limitations:
 * - Fullscreen API (`requestFullscreen({ navigationUI: 'hide' })`): supported in
 *   modern Chrome, Edge, Firefox, and Safari (requires user gesture).
 * - Keyboard Lock API (`navigator.keyboard.lock(['Escape'])`): supported in
 *   Chromium browsers (Chrome, Edge, Opera) in secure contexts (HTTPS / localhost)
 *   while fullscreen is active. Blocks a short single press of Escape from exiting
 *   fullscreen. Per the W3C specification, pressing & holding Escape (~2 seconds)
 *   ALWAYS remains a browser-enforced safety hatch that exits fullscreen.
 * - Firefox and Safari do NOT implement Keyboard Lock; graceful fallback uses
 *   fullscreen monitoring, Escape-key interception where delivered, and re-entry gating.
 * - No web application can globally block OS-level shortcuts such as Alt+Tab,
 *   Win+Tab, Ctrl+Alt+Del, or OS notifications.
 */

export const LOCKED_KEY_CODES = Object.freeze(['Escape']);

export function getFullscreenElement(doc = typeof document !== 'undefined' ? document : null) {
  if (!doc) return null;
  return (
    doc.fullscreenElement ||
    doc.webkitFullscreenElement ||
    doc.mozFullScreenElement ||
    doc.msFullscreenElement ||
    null
  );
}

export function isFullscreenActive(doc = typeof document !== 'undefined' ? document : null) {
  return Boolean(getFullscreenElement(doc));
}

export function isFullscreenSupported(doc = typeof document !== 'undefined' ? document : null) {
  if (!doc) return false;
  const el = doc.documentElement;
  if (!el) return false;
  const hasMethod = Boolean(
    el.requestFullscreen ||
      el.webkitRequestFullscreen ||
      el.mozRequestFullScreen ||
      el.msRequestFullscreen
  );
  const enabled = doc.fullscreenEnabled ?? doc.webkitFullscreenEnabled ?? true;
  return Boolean(hasMethod && enabled);
}

export function isKeyboardLockSupported(nav = typeof navigator !== 'undefined' ? navigator : null) {
  return Boolean(
    nav &&
      nav.keyboard &&
      typeof nav.keyboard.lock === 'function' &&
      typeof nav.keyboard.unlock === 'function'
  );
}

export function isSecureContextAvailable(win = typeof window !== 'undefined' ? window : null) {
  if (!win) return false;
  return Boolean(win.isSecureContext);
}

export function getBrowserName(nav = typeof navigator !== 'undefined' ? navigator : null) {
  const ua = String(nav?.userAgent || '');
  if (/Edg\//i.test(ua)) return 'Microsoft Edge';
  if (/OPR\//i.test(ua)) return 'Opera';
  if (/Chrome\//i.test(ua) && !/Edg\//i.test(ua)) return 'Google Chrome';
  if (/Firefox\//i.test(ua)) return 'Mozilla Firefox';
  if (/Safari\//i.test(ua) && !/Chrome\//i.test(ua)) return 'Safari';
  return 'Browser';
}

export function getNotificationPermissionStatus(win = typeof window !== 'undefined' ? window : null) {
  if (!win || typeof win.Notification === 'undefined') return 'UNSUPPORTED';
  return String(win.Notification.permission || 'default').toUpperCase();
}

export function getLockdownCapabilities(
  doc = typeof document !== 'undefined' ? document : null,
  nav = typeof navigator !== 'undefined' ? navigator : null,
  win = typeof window !== 'undefined' ? window : null
) {
  const fullscreenSupported = isFullscreenSupported(doc);
  const secureContext = isSecureContextAvailable(win);
  const keyboardLockSupported = isKeyboardLockSupported(nav) && secureContext;
  const browser = getBrowserName(nav);
  const notificationPermission = getNotificationPermissionStatus(win);

  const limitations = [];
  if (!fullscreenSupported) {
    limitations.push(`${browser} does not support or has disabled the Fullscreen API.`);
  }
  if (!secureContext) {
    limitations.push('Keyboard Lock requires HTTPS or localhost (secure context).');
  } else if (!isKeyboardLockSupported(nav)) {
    limitations.push(
      `${browser} does not support the W3C Keyboard Lock API. Single-press Escape may exit fullscreen; fullscreen-exit detection and mandatory re-entry remain active.`
    );
  } else {
    limitations.push(
      'Short Escape presses are locked in fullscreen, but holding Escape for ~2 seconds always exits fullscreen by browser security policy.'
    );
  }
  limitations.push(
    'Standard browsers cannot block OS-level shortcuts (Alt+Tab, Win key, Ctrl+Alt+Del) or native OS notifications; tab switching and focus loss are actively monitored.'
  );

  return {
    browser,
    secureContext,
    fullscreenSupported,
    keyboardLockSupported,
    notificationPermission,
    limitations
  };
}

/**
 * Request browser fullscreen with navigation chrome hidden where supported.
 * Must be called from a user-initiated gesture (click/keypress).
 */
export async function enterFullscreen(
  doc = typeof document !== 'undefined' ? document : null
) {
  if (!doc || !doc.documentElement) {
    return { ok: false, error: 'Document fullscreen target is unavailable.' };
  }
  if (isFullscreenActive(doc)) {
    return { ok: true, alreadyActive: true };
  }
  const el = doc.documentElement;
  try {
    if (typeof el.requestFullscreen === 'function') {
      try {
        await el.requestFullscreen({ navigationUI: 'hide' });
      } catch (optErr) {
        // Older engines may reject options object — retry bare call
        if (optErr?.name === 'TypeError') {
          await el.requestFullscreen();
        } else {
          throw optErr;
        }
      }
    } else if (typeof el.webkitRequestFullscreen === 'function') {
      await Promise.resolve(el.webkitRequestFullscreen());
    } else if (typeof el.mozRequestFullScreen === 'function') {
      await Promise.resolve(el.mozRequestFullScreen());
    } else if (typeof el.msRequestFullscreen === 'function') {
      await Promise.resolve(el.msRequestFullscreen());
    } else {
      return { ok: false, error: 'Fullscreen mode is not supported by this browser.' };
    }

    const active = isFullscreenActive(doc);
    return active
      ? { ok: true, alreadyActive: false }
      : { ok: false, error: 'Browser did not enter fullscreen mode. Please allow fullscreen and try again.' };
  } catch (err) {
    const reason = err?.message || err?.name || 'Fullscreen request was denied by the browser.';
    return { ok: false, error: reason };
  }
}

/**
 * Acquire W3C Keyboard Lock for Escape key while fullscreen is active.
 * Gracefully degrades when unsupported or denied.
 */
export async function lockEscapeKey(
  doc = typeof document !== 'undefined' ? document : null,
  nav = typeof navigator !== 'undefined' ? navigator : null,
  win = typeof window !== 'undefined' ? window : null
) {
  if (!isFullscreenActive(doc)) {
    return { locked: false, supported: isKeyboardLockSupported(nav), reason: 'NOT_FULLSCREEN' };
  }
  if (!isSecureContextAvailable(win)) {
    return { locked: false, supported: false, reason: 'INSECURE_CONTEXT' };
  }
  if (!isKeyboardLockSupported(nav)) {
    return { locked: false, supported: false, reason: 'API_UNSUPPORTED' };
  }
  try {
    await nav.keyboard.lock([...LOCKED_KEY_CODES]);
    return { locked: true, supported: true, reason: 'LOCKED', keys: [...LOCKED_KEY_CODES] };
  } catch (err) {
    return {
      locked: false,
      supported: true,
      reason: 'LOCK_DENIED',
      error: err?.message || err?.name || 'Keyboard lock request was rejected.'
    };
  }
}

/**
 * Atomically acquire fullscreen (with navigationUI: 'hide') and the Escape keyboard lock.
 * Designed to run inside a direct user click handler BEFORE starting the exam timer.
 */
export async function acquireExamLockdown({
  requireFullscreen = true,
  doc = typeof document !== 'undefined' ? document : null,
  nav = typeof navigator !== 'undefined' ? navigator : null,
  win = typeof window !== 'undefined' ? window : null
} = {}) {
  const fs = await enterFullscreen(doc);
  if (!fs.ok) {
    if (requireFullscreen) {
      return {
        ok: false,
        fullscreenActive: false,
        keyboardLocked: false,
        keyboardLockSupported: isKeyboardLockSupported(nav) && isSecureContextAvailable(win),
        keyboardLockReason: 'NOT_FULLSCREEN',
        error: fs.error || 'Fullscreen mode is required before starting the examination.'
      };
    }
  }

  const kb = fs.ok
    ? await lockEscapeKey(doc, nav, win)
    : { locked: false, supported: isKeyboardLockSupported(nav), reason: 'NOT_FULLSCREEN' };

  return {
    ok: requireFullscreen ? fs.ok : true,
    fullscreenActive: fs.ok,
    keyboardLocked: kb.locked,
    keyboardLockSupported: kb.supported,
    keyboardLockReason: kb.reason,
    error: fs.ok ? null : fs.error || null,
    kbError: kb.error || null
  };
}

/**
 * Safely release keyboard lock and exit fullscreen when an exam attempt is finalized.
 */
export function releaseExamLockdown({
  exitFs = true,
  doc = typeof document !== 'undefined' ? document : null,
  nav = typeof navigator !== 'undefined' ? navigator : null
} = {}) {
  try {
    if (isKeyboardLockSupported(nav)) {
      nav.keyboard.unlock();
    }
  } catch {
    // Ignore unlock errors during teardown
  }

  if (exitFs && doc && isFullscreenActive(doc)) {
    try {
      const exitFn =
        doc.exitFullscreen ||
        doc.webkitExitFullscreen ||
        doc.mozCancelFullScreen ||
        doc.msExitFullscreen;
      if (typeof exitFn === 'function') {
        Promise.resolve(exitFn.call(doc)).catch(() => {});
      }
    } catch {
      // Ignore exit errors during teardown
    }
  }
}

/**
 * Determine whether a keydown event is targeting an editable input so normal typing
 * (e.g., short-answer / paragraph questions) is never accidentally broken.
 */
export function isEditableElement(target) {
  if (!target || typeof target !== 'object') return false;
  const tag = String(target.tagName || '').toUpperCase();
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true;
  return Boolean(target.isContentEditable);
}
