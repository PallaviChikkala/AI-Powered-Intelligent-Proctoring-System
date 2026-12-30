import { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';

function readConnectionInfo() {
  if (typeof navigator === 'undefined') {
    return { type: null, effectiveType: null, downlink: null, rtt: null };
  }
  const conn = navigator.connection || navigator.mozConnection || navigator.webkitConnection;
  if (!conn) {
    return { type: null, effectiveType: null, downlink: null, rtt: null };
  }
  return {
    type: conn.type || null,
    effectiveType: conn.effectiveType || null,
    downlink: typeof conn.downlink === 'number' ? conn.downlink : null,
    rtt: typeof conn.rtt === 'number' ? conn.rtt : null
  };
}

/**
 * Monitors real connectivity to the NEXA examination server.
 * Combines `navigator.onLine` / online/offline events + Network Information API
 * with an actual lightweight authenticated ping (`GET /api/health/ping`) so
 * a connected local Wi-Fi without backend reachability is accurately detected.
 */
export function useNetworkMonitor({ active = true, pingIntervalMs = 15000, onStateTransition } = {}) {
  const [net, setNet] = useState(() => ({
    status: typeof navigator !== 'undefined' && !navigator.onLine ? 'DISCONNECTED' : 'CONNECTED', // CONNECTED | UNSTABLE | RECONNECTING | DISCONNECTED
    browserOnline: typeof navigator !== 'undefined' ? navigator.onLine : true,
    latencyMs: null,
    connectionType: null,
    effectiveType: null,
    lastCheckedAt: null,
    lastDisconnectedAt: null,
    lastReconnectedAt: null
  }));

  const prevStatusRef = useRef(net.status);
  const inFlightRef = useRef(false);
  const consecutiveFailuresRef = useRef(0);
  const transitionCbRef = useRef(onStateTransition);

  useEffect(() => {
    transitionCbRef.current = onStateTransition;
  }, [onStateTransition]);

  useEffect(() => {
    if (!active) return undefined;
    let mounted = true;
    let retryTimer = null;

    const updateStatus = (nextStatus, patch = {}) => {
      if (!mounted) return;
      const prev = prevStatusRef.current;
      const nowIso = new Date().toISOString();
      setNet((curr) => ({
        ...curr,
        status: nextStatus,
        lastCheckedAt: nowIso,
        ...(nextStatus === 'DISCONNECTED' && prev !== 'DISCONNECTED' ? { lastDisconnectedAt: nowIso } : {}),
        ...(nextStatus === 'CONNECTED' && prev === 'DISCONNECTED' ? { lastReconnectedAt: nowIso } : {}),
        ...patch
      }));
      if (prev !== nextStatus) {
        prevStatusRef.current = nextStatus;
        if (transitionCbRef.current) {
          transitionCbRef.current({ prev, next: nextStatus, at: nowIso, ...patch });
        }
      }
    };

    const runPing = async (isRetry = false) => {
      if (!mounted || inFlightRef.current) return;
      const info = readConnectionInfo();
      const connPatch = {
        browserOnline: typeof navigator !== 'undefined' ? navigator.onLine : true,
        connectionType: info.type,
        effectiveType: info.effectiveType
      };

      if (typeof navigator !== 'undefined' && !navigator.onLine) {
        updateStatus('DISCONNECTED', { ...connPatch, latencyMs: null });
        return;
      }

      if (isRetry && prevStatusRef.current === 'DISCONNECTED') {
        updateStatus('RECONNECTING', connPatch);
      }

      inFlightRef.current = true;
      const start = performance.now();
      try {
        await api.get('/health/ping', { timeout: 6000 });
        consecutiveFailuresRef.current = 0;
        const latencyMs = Math.round(performance.now() - start);
        const slowEffective = info.effectiveType === 'slow-2g' || info.effectiveType === '2g';
        const nextStatus = latencyMs > 2000 || slowEffective ? 'UNSTABLE' : 'CONNECTED';
        updateStatus(nextStatus, { ...connPatch, latencyMs });
      } catch {
        consecutiveFailuresRef.current += 1;
        // Avoid false DISCONNECTED warnings on a single transient blip; retry quickly first
        if (consecutiveFailuresRef.current >= 2 || prevStatusRef.current === 'DISCONNECTED') {
          updateStatus('DISCONNECTED', { ...connPatch, latencyMs: null });
        } else {
          updateStatus('UNSTABLE', { ...connPatch, latencyMs: null });
        }
        if (mounted && !retryTimer) {
          retryTimer = setTimeout(() => {
            retryTimer = null;
            runPing(true);
          }, prevStatusRef.current === 'DISCONNECTED' ? 5000 : 3000);
        }
      } finally {
        inFlightRef.current = false;
      }
    };

    const onOnline = () => {
      updateStatus('RECONNECTING', { browserOnline: true });
      runPing(true);
    };

    const onOffline = () => {
      updateStatus('DISCONNECTED', { browserOnline: false, latencyMs: null });
    };

    const onConnChange = () => {
      const info = readConnectionInfo();
      setNet((curr) => ({ ...curr, connectionType: info.type, effectiveType: info.effectiveType }));
      runPing(false);
    };

    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    const connObj = navigator.connection || navigator.mozConnection || navigator.webkitConnection;
    connObj?.addEventListener?.('change', onConnChange);

    runPing(false);
    const interval = setInterval(() => runPing(false), pingIntervalMs);

    return () => {
      mounted = false;
      clearInterval(interval);
      if (retryTimer) clearTimeout(retryTimer);
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
      connObj?.removeEventListener?.('change', onConnChange);
    };
  }, [active, pingIntervalMs]);

  return net;
}
