import assert from 'node:assert/strict';
import test from 'node:test';

// Simple in-memory localStorage shim so examAnswerStore exercises its real persistence paths in Node.
const backing = new Map();
globalThis.localStorage = {
  getItem: (k) => (backing.has(k) ? backing.get(k) : null),
  setItem: (k, v) => backing.set(k, String(v)),
  removeItem: (k) => backing.delete(k),
  clear: () => backing.clear()
};

import {
  buildAnswerRequestPayload,
  cacheActiveSession,
  cacheServerAnswer,
  clearAttemptLocalData,
  getAttemptAnswers,
  getCachedSession,
  getPendingAnswers,
  markAnswerSynced,
  mergeServerAndLocalAnswers,
  saveLocalAnswer
} from './examAnswerStore.js';

test('saves all question types locally and preserves latest edit while offline', async () => {
  backing.clear();
  const attemptId = '9001';

  // MCQ changed twice offline -> latest option MUST win
  const r1 = await saveLocalAnswer(attemptId, { questionId: 101, selectedOptionId: 1, selectedOptionIds: [1] });
  const r2 = await saveLocalAnswer(attemptId, { questionId: 101, selectedOptionId: 3, selectedOptionIds: [3] });
  assert.ok(r2.revision > r1.revision);
  assert.ok(r2.clientUpdatedAtMs > r1.clientUpdatedAtMs);
  assert.equal(r2.selectedOptionId, 3);

  // Multi-select checkboxes
  await saveLocalAnswer(attemptId, {
    questionId: 102,
    selectedOptionId: 10,
    selectedOptionIds: [10, 12],
    markedForReview: true
  });

  // Descriptive text answer
  await saveLocalAnswer(attemptId, {
    questionId: 103,
    submittedTextAnswer: 'Kirchhoff current law conserves charge at a node.'
  });

  // True/False answer
  await saveLocalAnswer(attemptId, {
    questionId: 104,
    submittedBooleanAnswer: false
  });

  const pending = await getPendingAnswers(attemptId);
  assert.equal(pending.length, 4);
  const byQ = new Map(pending.map((p) => [p.questionId, p]));
  assert.equal(byQ.get('101').selectedOptionId, 3);
  assert.deepEqual(byQ.get('102').selectedOptionIds, [10, 12]);
  assert.equal(byQ.get('102').markedForReview, true);
  assert.equal(byQ.get('103').submittedTextAnswer, 'Kirchhoff current law conserves charge at a node.');
  assert.equal(byQ.get('104').submittedBooleanAnswer, false);

  const reqPayload = buildAnswerRequestPayload(byQ.get('101'));
  assert.equal(reqPayload.questionId, 101);
  assert.equal(reqPayload.selectedOptionId, 3);
  assert.ok(reqPayload.clientUpdatedAtMs > 0);
});

test('markAnswerSynced is race-safe when student edits again during in-flight PUT', async () => {
  backing.clear();
  const attemptId = '9002';

  const rev1 = await saveLocalAnswer(attemptId, { questionId: 201, selectedOptionId: 11 });
  // Student changes answer to 22 while rev1 PUT is still in flight
  const rev2 = await saveLocalAnswer(attemptId, { questionId: 201, selectedOptionId: 22 });

  // rev1 resolves first -> MUST NOT clear rev2!
  const ack1 = await markAnswerSynced(attemptId, 201, rev1.revision, rev1.clientUpdatedAtMs);
  assert.equal(ack1.cleared, false);
  assert.equal(ack1.hasNewerPending, true);

  const pendingAfterRev1 = await getPendingAnswers(attemptId);
  assert.equal(pendingAfterRev1.length, 1);
  assert.equal(pendingAfterRev1[0].selectedOptionId, 22);
  assert.equal(pendingAfterRev1[0].revision, rev2.revision);

  // rev2 resolves -> NOW clears pending cleanly
  const ack2 = await markAnswerSynced(attemptId, 201, rev2.revision, rev2.clientUpdatedAtMs);
  assert.equal(ack2.cleared, true);
  assert.equal(ack2.hasNewerPending, false);
  assert.equal((await getPendingAnswers(attemptId)).length, 0);
});

test('mergeServerAndLocalAnswers never overwrites newer server answer with older local edit', () => {
  const serverQuestions = [
    { questionId: 1, selectedOptionId: 99, clientUpdatedAtMs: 2000 },
    { questionId: 2, selectedOptionId: 10, clientUpdatedAtMs: 1000 },
    { questionId: 3, selectedOptionId: null, clientUpdatedAtMs: null }
  ];
  const localRecords = [
    // Older queued offline answer -> MUST be ignored
    { questionId: '1', selectedOptionId: 11, clientUpdatedAtMs: 1500, pendingSync: true },
    // Newer queued offline answer -> MUST win and remain pending
    { questionId: '2', selectedOptionId: 20, clientUpdatedAtMs: 1800, pendingSync: true },
    // Unsynced new offline answer -> MUST be restored
    { questionId: '3', submittedTextAnswer: 'Offline essay', clientUpdatedAtMs: 1900, pendingSync: true }
  ];

  const { questions, mergedPending } = mergeServerAndLocalAnswers(serverQuestions, localRecords);
  assert.equal(questions[0].selectedOptionId, 99);
  assert.equal(questions[1].selectedOptionId, 20);
  assert.equal(questions[2].submittedTextAnswer, 'Offline essay');
  assert.deepEqual(mergedPending.map((p) => p.questionId), ['2', '3']);
});

test('offline session cache recovers after refresh and clears only on finalization', async () => {
  backing.clear();
  const attemptId = '9003';
  await cacheActiveSession({
    attemptId: 9003,
    examTitle: 'Midsem',
    status: 'IN_PROGRESS',
    questions: [{ questionId: 301, questionText: 'Q1', selectedOptionId: null }]
  });
  await cacheServerAnswer(attemptId, {
    questionId: 301,
    selectedOptionId: 5,
    clientUpdatedAtMs: 5000
  });
  await saveLocalAnswer(attemptId, {
    questionId: 301,
    selectedOptionId: 6,
    clientUpdatedAtMs: 6000
  });

  const cached = await getCachedSession(attemptId);
  assert.equal(cached.session.examTitle, 'Midsem');
  const recs = await getAttemptAnswers(attemptId);
  assert.equal(recs.length, 1);
  assert.equal(recs[0].selectedOptionId, 6);

  await clearAttemptLocalData(attemptId);
  assert.equal(await getCachedSession(attemptId), null);
  assert.equal((await getAttemptAnswers(attemptId)).length, 0);
});
