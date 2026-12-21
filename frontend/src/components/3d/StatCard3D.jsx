import React, { useEffect, useState } from 'react';
import TiltCard3D from './TiltCard3D';
import { useReducedMotion } from './WebGLGuard';

/**
 * Animated 3D KPI Statistic Card with depth-layered icon badge and smooth count-up.
 */
export default function StatCard3D({
  label,
  value,
  icon: Icon,
  tone = 'text-primary bg-primary/10',
  subtitle,
  suffix = ''
}) {
  const reducedMotion = useReducedMotion();
  const numericTarget = typeof value === 'number' ? value : Number(value);
  const isNumeric = !Number.isNaN(numericTarget) && value !== '' && value !== null;
  const [displayValue, setDisplayValue] = useState(isNumeric && !reducedMotion ? 0 : value);

  useEffect(() => {
    if (!isNumeric || reducedMotion) {
      setDisplayValue(value);
      return;
    }
    let frame;
    const duration = 550;
    const start = performance.now();
    const step = (now) => {
      const progress = Math.min((now - start) / duration, 1);
      const eased = 1 - Math.pow(1 - progress, 3);
      setDisplayValue(Math.round(numericTarget * eased));
      if (progress < 1) {
        frame = requestAnimationFrame(step);
      }
    };
    frame = requestAnimationFrame(step);
    return () => cancelAnimationFrame(frame);
  }, [numericTarget, isNumeric, reducedMotion, value]);

  return (
    <TiltCard3D className="group p-4 sm:p-5 flex items-center justify-between gap-3" maxTilt={7}>
      <div className="min-w-0">
        <p className="text-xs font-medium text-ink-muted truncate">{label}</p>
        <p className="text-2xl sm:text-3xl font-bold text-ink tabular-nums mt-1 tracking-tight">
          {isNumeric ? displayValue : value}
          {suffix}
        </p>
        {subtitle && <p className="text-[11px] text-ink-muted mt-1 truncate">{subtitle}</p>}
      </div>
      {Icon && (
        <div
          className={`w-11 h-11 rounded-xl flex items-center justify-center shrink-0 icon-badge-3d border border-border/60 ${tone}`}
        >
          <Icon className="w-5 h-5" />
        </div>
      )}
    </TiltCard3D>
  );
}
