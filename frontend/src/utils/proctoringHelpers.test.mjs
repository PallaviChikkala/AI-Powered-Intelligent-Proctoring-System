import test from 'node:test';
import assert from 'node:assert/strict';
import { createVisibilityTracker, isQuestionAnswered } from './proctoringHelpers.mjs';

test('tab switch tracker counts single visibility hide/return cycle without duplicating blur', () => {
  const tracker = createVisibilityTracker();
  assert.equal(tracker.handleBlur(false), 'IGNORED_BLUR_ONLY');
  assert.equal(tracker.handleVisibilityChange(true, 1000), null);
  // Duplicate hidden event before return does not reset timestamp or double count
  assert.equal(tracker.handleVisibilityChange(true, 2000), null);
  const inc = tracker.handleVisibilityChange(false, 6000);
  assert.equal(inc.durationSeconds, 5);
  assert.equal(tracker.getIncidents().length, 1);
});

test('tab switch tracker handles incomplete close while page hidden', () => {
  const tracker = createVisibilityTracker();
  tracker.handleVisibilityChange(true, 10000);
  const unload = tracker.handleUnload(14000);
  assert.equal(unload.incompleteClose, true);
  assert.equal(unload.durationSeconds, 4);
});

test('isQuestionAnswered handles all supported question types', () => {
  assert.equal(isQuestionAnswered({ selectedOptionId: 4 }), true);
  assert.equal(isQuestionAnswered({ selectedOptionIds: [1, 2] }), true);
  assert.equal(isQuestionAnswered({ submittedBooleanAnswer: false }), true);
  assert.equal(isQuestionAnswered({ submittedTextAnswer: 'Hash chaining' }), true);
  assert.equal(isQuestionAnswered({ submittedTextAnswer: '   ', selectedOptionIds: [] }), false);
});
