export function isQuestionAnswered(q) {
  if (!q) return false;
  if (q.selectedOptionId != null) return true;
  if (Array.isArray(q.selectedOptionIds) && q.selectedOptionIds.length > 0) return true;
  if (q.submittedBooleanAnswer === true || q.submittedBooleanAnswer === false) return true;
  if (typeof q.submittedTextAnswer === 'string' && q.submittedTextAnswer.trim().length > 0) return true;
  return false;
}

export function createVisibilityTracker() {
  let hiddenSince = null;
  const incidents = [];
  return {
    handleVisibilityChange(isHidden, nowMs = Date.now()) {
      if (isHidden) {
        if (hiddenSince === null) hiddenSince = nowMs;
        return null;
      }
      if (hiddenSince !== null) {
        const durationSeconds = Math.max(1, Math.round((nowMs - hiddenSince) / 1000));
        hiddenSince = null;
        const inc = { durationSeconds, eventSource: 'PAGE_VISIBILITY', incompleteClose: false };
        incidents.push(inc);
        return inc;
      }
      return null;
    },
    handleBlur(isHidden) {
      // Blur without document becoming hidden does not count as confirmed tab switch
      return isHidden ? 'DEFERRED_TO_VISIBILITY' : 'IGNORED_BLUR_ONLY';
    },
    handleUnload(nowMs = Date.now()) {
      if (hiddenSince === null) return null;
      const durationSeconds = Math.max(1, Math.round((nowMs - hiddenSince) / 1000));
      hiddenSince = null;
      return { durationSeconds, eventSource: 'PAGE_UNLOAD_WHILE_HIDDEN', incompleteClose: true };
    },
    getIncidents: () => incidents
  };
}
