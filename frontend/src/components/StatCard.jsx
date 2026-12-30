import React from 'react';

export default function StatCard({
  label,
  value,
  suffix = '',
  hint = '',
  icon: Icon,
  tone = 'text-primary bg-primary/10',
  className = ''
}) {
  return (
    <div className={`enterprise-card p-4 flex items-center justify-between gap-3 ${className}`}>
      <div className="min-w-0">
        <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted truncate">
          {label}
        </p>
        <p className="text-2xl font-bold text-ink tabular-nums mt-0.5">
          {value}
          {suffix}
        </p>
        {hint ? (
          <p className="text-[10px] text-ink-muted mt-0.5 truncate">{hint}</p>
        ) : null}
      </div>
      {Icon ? (
        <div className={`w-9 h-9 rounded-lg flex items-center justify-center shrink-0 ${tone}`}>
          <Icon className="w-4 h-4" />
        </div>
      ) : null}
    </div>
  );
}
