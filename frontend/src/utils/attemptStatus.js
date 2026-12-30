export function isFinalizedAttemptStatus(status) {
  const s = String(status || '').toUpperCase();
  return (
    s === 'SUBMITTED' ||
    s === 'AUTO_SUBMITTED' ||
    s === 'TERMINATED' ||
    s === 'EXPIRED' ||
    s === 'COMPLETED' ||
    s === 'FINALIZED'
  );
}

export function getFinalizedAttemptLabel(status) {
  const s = String(status || '').toUpperCase();
  if (s === 'AUTO_SUBMITTED') return 'Automatically Submitted';
  if (s === 'TERMINATED') return 'Terminated';
  if (s === 'EXPIRED') return 'Expired';
  return 'Submitted';
}
