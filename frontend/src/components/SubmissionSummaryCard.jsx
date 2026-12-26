import React from 'react';
import { AlertTriangle, CheckCircle2, Clock } from 'lucide-react';

export function formatAlertTimestamp(value) {
  if (!value) return '';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return String(value);
  return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

export function formatDateTime(value) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return String(value);
  return d.toLocaleString();
}

export function getSubmissionReasonDisplay({
  status,
  submissionReason,
  submissionSummaryMessage,
  violationCount,
  maxWarnings = 5
}) {
  if (submissionSummaryMessage) return submissionSummaryMessage;
  const r = String(submissionReason || '').toUpperCase();
  if (r === 'MAXIMUM_WARNINGS_REACHED') {
    const count = typeof violationCount === 'number' ? violationCount : maxWarnings;
    return `Maximum warning limit reached (${count}/${maxWarnings}).`;
  }
  if (r === 'TAB_SWITCH_LIMIT_EXCEEDED') {
    return 'Maximum tab-switch limit reached.';
  }
  if (r === 'DEADLINE_REACHED') {
    return 'Examination deadline reached. Saved answers were automatically submitted.';
  }
  if (r === 'TIME_EXPIRED') {
    return 'Examination timer expired. Saved answers were automatically submitted.';
  }
  if (r === 'MANUAL_SUBMIT' || status === 'SUBMITTED') {
    return 'Submitted manually by the candidate.';
  }
  return status === 'AUTO_SUBMITTED'
    ? `Examination was automatically submitted (${submissionReason || 'SYSTEM'}).`
    : 'Submitted by the candidate.';
}

export default function SubmissionSummaryCard({
  status,
  submissionReason,
  submissionSummaryMessage,
  violationCount = 0,
  maxWarnings = 5,
  submittedAt,
  violationBreakdown = [],
  violationTimeline = [],
  compact = false,
  showIcon = true,
  hideTechnicalDetails = false
}) {
  const isAuto = status === 'AUTO_SUBMITTED';
  const isWarningAuto =
    isAuto &&
    (String(submissionReason || '').toUpperCase() === 'MAXIMUM_WARNINGS_REACHED' ||
      String(submissionReason || '').toUpperCase() === 'TAB_SWITCH_LIMIT_EXCEEDED');

  const breakdown = Array.isArray(violationBreakdown) ? violationBreakdown : [];
  const timeline = Array.isArray(violationTimeline) ? violationTimeline : [];
  const totalConfirmed =
    breakdown.length > 0
      ? breakdown.reduce((sum, item) => sum + Number(item.count || 0), 0)
      : Number(violationCount || 0);

  const reasonText = getSubmissionReasonDisplay({
    status,
    submissionReason,
    submissionSummaryMessage,
    violationCount: totalConfirmed,
    maxWarnings
  });

  if (compact) {
    return (
      <div className="space-y-1.5 text-xs">
        <p className={`font-medium ${isWarningAuto ? 'text-danger' : 'text-ink-muted'}`}>
          {reasonText}
        </p>
        {breakdown.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {breakdown.map((item) => (
              <span
                key={`${item.violationType}-${item.label}`}
                className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-red-500/10 border border-red-400/40 text-red-800 dark:text-red-200 text-[11px] font-medium"
              >
                {item.label}: <strong>{item.count}</strong>
              </span>
            ))}
          </div>
        )}
      </div>
    );
  }

  return (
    <div
      className={`rounded-xl border p-4 text-left space-y-3 ${
        isWarningAuto
          ? 'bg-red-50/90 border-red-300 dark:bg-red-950/40 dark:border-red-800'
          : isAuto
          ? 'bg-amber-50/90 border-amber-300 dark:bg-amber-950/30 dark:border-amber-800'
          : 'bg-emerald-50/70 border-emerald-200 dark:bg-emerald-950/30 dark:border-emerald-800'
      }`}
    >
      <div className="flex items-start gap-2.5">
        {showIcon &&
          (isWarningAuto ? (
            <AlertTriangle className="w-5 h-5 text-red-600 dark:text-red-400 shrink-0 mt-0.5" />
          ) : isAuto ? (
            <Clock className="w-5 h-5 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5" />
          ) : (
            <CheckCircle2 className="w-5 h-5 text-emerald-600 dark:text-emerald-400 shrink-0 mt-0.5" />
          ))}
        <div className="min-w-0 space-y-0.5">
          <p className="text-sm font-bold text-ink">
            {isAuto ? 'Examination automatically submitted' : 'Examination submitted'}
          </p>
          <p className="text-xs text-ink-muted">
            <strong className="text-ink">Reason:</strong> {reasonText}
          </p>
        </div>
      </div>

      {(isWarningAuto || (isAuto && breakdown.length > 0) || timeline.length > 0) && (
        <div className="pt-2 border-t border-black/10 dark:border-white/10 space-y-2.5">
          {breakdown.length > 0 && (
            <div>
              <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted mb-1.5">
                Violation breakdown
              </p>
              <ul className="space-y-1 text-xs">
                {breakdown.map((item) => (
                  <li
                    key={`${item.violationType}-${item.label}`}
                    className="flex items-center justify-between px-2.5 py-1.5 rounded bg-white/70 dark:bg-black/20 border border-border"
                  >
                    <span className="font-medium text-ink">{item.label}</span>
                    <span className="font-bold tabular-nums text-danger">{item.count}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}

          {isWarningAuto && (
            <p className="text-xs font-semibold text-ink tabular-nums">
              Total confirmed violations: <span className="text-danger">{totalConfirmed}/{maxWarnings}</span>
            </p>
          )}

          {timeline.length > 0 && (
            <details className="text-xs">
              <summary className="cursor-pointer font-semibold text-ink-muted hover:text-ink select-none">
                View incident timestamps ({timeline.length})
              </summary>
              <ol className="mt-2 space-y-1.5 max-h-48 overflow-y-auto pr-1">
                {timeline.map((ev, idx) => (
                  <li
                    key={ev.id || ev.eventId || idx}
                    className="flex items-start justify-between gap-2 px-2.5 py-1.5 rounded bg-white/60 dark:bg-black/20 border border-border/70"
                  >
                    <div className="min-w-0">
                      <span className="font-semibold text-ink">
                        #{idx + 1} {ev.label}
                      </span>
                      {!hideTechnicalDetails && ev.description && (
                        <p className="text-[11px] text-ink-muted truncate">{ev.description}</p>
                      )}
                    </div>
                    <span className="font-mono text-[10px] text-ink-muted shrink-0">
                      {formatAlertTimestamp(ev.occurredAt)}
                    </span>
                  </li>
                ))}
              </ol>
            </details>
          )}
        </div>
      )}

      {submittedAt && (
        <p className="text-[11px] text-ink-muted pt-1 border-t border-black/10 dark:border-white/10">
          <strong className="text-ink">Submission time:</strong> {formatDateTime(submittedAt)}
        </p>
      )}
    </div>
  );
}
