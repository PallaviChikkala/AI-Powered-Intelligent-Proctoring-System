import React from 'react';

const STATUS_MAP = {
  VERIFIED: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' },
  ACTIVE: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800', label: 'Ongoing' },
  ONGOING: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800', label: 'Ongoing' },
  PUBLISHED: { dot: 'bg-blue-600', cls: 'bg-blue-50 text-blue-800 border-blue-200 dark:bg-blue-950/50 dark:text-blue-300 dark:border-blue-800', label: 'Scheduled' },
  APPROVED: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' },
  LOW: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' },
  COMPLETED: { dot: 'bg-slate-500', cls: 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-800 dark:text-slate-300 dark:border-slate-700', label: 'Completed' },
  EXPIRED: { dot: 'bg-slate-500', cls: 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-800 dark:text-slate-300 dark:border-slate-700', label: 'Completed' },
  SUBMITTED: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' },

  PENDING: { dot: 'bg-amber-600', cls: 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:border-amber-800' },
  PENDING_REVIEW: { dot: 'bg-amber-600', cls: 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:border-amber-800' },
  AWAITING_REVIEW: { dot: 'bg-amber-600', cls: 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:border-amber-800' },
  MEDIUM: { dot: 'bg-amber-600', cls: 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:border-amber-800' },
  AUTO_SUBMITTED: { dot: 'bg-amber-600', cls: 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:border-amber-800' },

  SCHEDULED: { dot: 'bg-blue-600', cls: 'bg-blue-50 text-blue-800 border-blue-200 dark:bg-blue-950/50 dark:text-blue-300 dark:border-blue-800', label: 'Scheduled' },
  PROCESSING: { dot: 'bg-blue-600', cls: 'bg-blue-50 text-blue-800 border-blue-200 dark:bg-blue-950/50 dark:text-blue-300 dark:border-blue-800' },
  IN_PROGRESS: { dot: 'bg-blue-600', cls: 'bg-blue-50 text-blue-800 border-blue-200 dark:bg-blue-950/50 dark:text-blue-300 dark:border-blue-800' },
  EASY: { dot: 'bg-emerald-600', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' },
  HARD: { dot: 'bg-red-600', cls: 'bg-red-50 text-red-800 border-red-200 dark:bg-red-950/50 dark:text-red-300 dark:border-red-800' },

  REJECTED: { dot: 'bg-red-600', cls: 'bg-red-50 text-red-800 border-red-200 dark:bg-red-950/50 dark:text-red-300 dark:border-red-800' },
  HIGH: { dot: 'bg-red-600', cls: 'bg-red-50 text-red-800 border-red-200 dark:bg-red-950/50 dark:text-red-300 dark:border-red-800' },
  CRITICAL: { dot: 'bg-red-700', cls: 'bg-red-100 text-red-900 border-red-300 dark:bg-red-950/70 dark:text-red-200 dark:border-red-700' },
  REVIEWED_CONFIRMED: { dot: 'bg-red-600', cls: 'bg-red-50 text-red-800 border-red-200 dark:bg-red-950/50 dark:text-red-300 dark:border-red-800' },

  CLOSED: { dot: 'bg-slate-500', cls: 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-800 dark:text-slate-300 dark:border-slate-700', label: 'Completed' },
  DRAFT: { dot: 'bg-slate-500', cls: 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-800 dark:text-slate-300 dark:border-slate-700', label: 'Draft' },
  REVIEWED_DISMISSED: { dot: 'bg-slate-500', cls: 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-800 dark:text-slate-300 dark:border-slate-700' }
};

export default function StatusBadge({ status, label }) {
  const key = String(status || '').toUpperCase();
  const cfg = STATUS_MAP[key] || {
    dot: 'bg-slate-400',
    cls: 'bg-surface-alt text-ink-muted border-border'
  };
  return (
    <span className={`inline-flex items-center gap-1.5 px-2 py-0.5 rounded text-[11px] font-semibold border whitespace-nowrap ${cfg.cls}`}>
      <span className={`w-1.5 h-1.5 rounded-full ${cfg.dot}`} />
      {label || cfg.label || String(status || 'UNKNOWN').replace(/_/g, ' ')}
    </span>
  );
}
