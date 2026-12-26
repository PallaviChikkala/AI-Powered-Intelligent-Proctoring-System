import { useEffect, useState } from 'react';

/**
 * Tracks real laptop battery information using the browser Battery Status API.
 * Gracefully reports `supported: false` when unavailable (e.g., Firefox/Safari or desktop without battery).
 * Never hardcodes or fakes battery percentages.
 */
export function useBatteryStatus() {
  const [battery, setBattery] = useState({
    checked: false,
    supported: false,
    level: null, // 0..100 integer
    charging: null, // boolean | null
    chargingTime: null,
    dischargingTime: null,
    severity: 'UNAVAILABLE' // NORMAL | LOW | CRITICAL | UNAVAILABLE
  });

  useEffect(() => {
    let batteryObj = null;
    let mounted = true;

    const computeSeverity = (pct, isCharging) => {
      if (pct === null || pct === undefined) return 'UNAVAILABLE';
      if (isCharging) return 'NORMAL';
      if (pct < 10) return 'CRITICAL';
      if (pct < 20) return 'LOW';
      return 'NORMAL';
    };

    const syncFromBattery = (b) => {
      if (!mounted || !b) return;
      const pct = Math.max(0, Math.min(100, Math.round(b.level * 100)));
      const charging = Boolean(b.charging);
      setBattery({
        checked: true,
        supported: true,
        level: pct,
        charging,
        chargingTime: Number.isFinite(b.chargingTime) ? b.chargingTime : null,
        dischargingTime: Number.isFinite(b.dischargingTime) ? b.dischargingTime : null,
        severity: computeSeverity(pct, charging)
      });
    };

    const onUpdate = () => syncFromBattery(batteryObj);

    if (typeof navigator === 'undefined' || typeof navigator.getBattery !== 'function') {
      setBattery((prev) => ({ ...prev, checked: true, supported: false, severity: 'UNAVAILABLE' }));
      return () => {
        mounted = false;
      };
    }

    navigator
      .getBattery()
      .then((b) => {
        if (!mounted) return;
        batteryObj = b;
        syncFromBattery(b);
        b.addEventListener('levelchange', onUpdate);
        b.addEventListener('chargingchange', onUpdate);
        b.addEventListener('chargingtimechange', onUpdate);
        b.addEventListener('dischargingtimechange', onUpdate);
      })
      .catch(() => {
        if (mounted) {
          setBattery((prev) => ({ ...prev, checked: true, supported: false, severity: 'UNAVAILABLE' }));
        }
      });

    return () => {
      mounted = false;
      if (batteryObj) {
        batteryObj.removeEventListener('levelchange', onUpdate);
        batteryObj.removeEventListener('chargingchange', onUpdate);
        batteryObj.removeEventListener('chargingtimechange', onUpdate);
        batteryObj.removeEventListener('dischargingtimechange', onUpdate);
      }
    };
  }, []);

  return battery;
}
