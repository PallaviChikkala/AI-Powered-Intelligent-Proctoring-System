import React, { useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  Edit3,
  Eye,
  EyeOff,
  ImagePlus,
  Plus,
  RefreshCw,
  Trash2,
  X
} from 'lucide-react';
import QuestionImage from '../QuestionImage';
import MathText from '../MathText';
import OptionContent, { hasCorruptedGlyphs, optionHasContent } from '../OptionContent';
import OptionBlocksEditor from '../OptionBlocksEditor';

export const QUESTION_TYPE_OPTIONS = [
  { value: 'MCQ', label: 'MCQ (Single Choice)' },
  { value: 'MULTIPLE_CHOICE', label: 'Multiple Choice (Single Correct)' },
  { value: 'CHECKBOXES', label: 'Multiple Select (Checkboxes)' },
  { value: 'TRUE_FALSE', label: 'True / False' },
  { value: 'SHORT_ANSWER', label: 'Short Answer' },
  { value: 'PARAGRAPH', label: 'Descriptive / Paragraph' },
  { value: 'THEORY', label: 'Theory / Long Answer' }
];

const OBJECTIVE_TYPES = new Set(['MCQ', 'MULTIPLE_CHOICE', 'CHECKBOXES', 'DROPDOWN']);
const DESCRIPTIVE_TYPES = new Set(['SHORT_ANSWER', 'PARAGRAPH', 'THEORY']);
const ALLOWED_IMAGE_EXTS = ['png', 'jpg', 'jpeg', 'webp'];
const ALLOWED_IMAGE_MIMES = ['image/png', 'image/jpeg', 'image/jpg', 'image/webp'];
const MAX_IMAGE_BYTES = 5 * 1024 * 1024; // 5 MB

const LABELS = ['A', 'B', 'C', 'D', 'E', 'F', 'G', 'H'];

function createDefaultOptions() {
  return [
    { optionLabel: 'A', optionText: '', isCorrect: true, sortOrder: 0 },
    { optionLabel: 'B', optionText: '', isCorrect: false, sortOrder: 1 },
    { optionLabel: 'C', optionText: '', isCorrect: false, sortOrder: 2 },
    { optionLabel: 'D', optionText: '', isCorrect: false, sortOrder: 3 }
  ];
}

export function createEmptyDraftQuestion(defaultSubject = '') {
  return {
    localKey: `new-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    id: null,
    questionType: 'MCQ',
    questionText: '',
    subject: defaultSubject || 'General',
    topic: '',
    difficulty: 'MEDIUM',
    marks: 2,
    explanation: '',
    expectedAnswer: '',
    correctBooleanAnswer: true,
    options: createDefaultOptions(),
    imageUrl: null,
    imageOriginalName: null,
    pendingImageFile: null,
    pendingImagePreviewUrl: null,
    removeImage: false,
    dirty: true
  };
}

export function validateQuestionImageFile(file) {
  if (!file) return 'No file selected.';
  const name = file.name || '';
  const ext = name.includes('.') ? name.split('.').pop().toLowerCase() : '';
  const mime = (file.type || '').toLowerCase();
  if (!ALLOWED_IMAGE_EXTS.includes(ext) || (mime && !ALLOWED_IMAGE_MIMES.includes(mime))) {
    return 'Only PNG, JPG, JPEG, and WebP images are supported.';
  }
  if (file.size === 0) {
    return 'Selected image file is empty.';
  }
  if (file.size > MAX_IMAGE_BYTES) {
    return 'Image file size must be 5 MB or smaller.';
  }
  return null;
}

export function validateInlineQuestion(q, indexLabel = '') {
  const prefix = indexLabel ? `${indexLabel}: ` : '';
  if (!q.questionText || !q.questionText.trim()) {
    return `${prefix}Question text is required.`;
  }
  const marks = Number(q.marks);
  if (!Number.isFinite(marks) || marks < 1 || marks > 100) {
    return `${prefix}Marks must be between 1 and 100.`;
  }
  if (OBJECTIVE_TYPES.has(q.questionType)) {
    const opts = Array.isArray(q.options) ? q.options : [];
    for (const o of opts) {
      if (hasCorruptedGlyphs(o.optionText)) {
        return `${prefix}Option ${o.optionLabel} contains corrupted PDF font glyphs.`;
      }
      if (o.needsReview) {
        return `${prefix}Option ${o.optionLabel} requires math review before saving.`;
      }
    }
    const filled = opts.filter(optionHasContent);
    if (filled.length < 2) {
      return `${prefix}Objective questions require at least 2 non-empty options (text or image).`;
    }
    const hasCorrect = filled.some((o) => Boolean(o.isCorrect));
    if (!hasCorrect) {
      return `${prefix}Mark at least one option as the correct answer.`;
    }
  } else if (q.questionType === 'TRUE_FALSE') {
    if (q.correctBooleanAnswer !== true && q.correctBooleanAnswer !== false) {
      return `${prefix}Select True or False as the correct answer.`;
    }
  }
  return null;
}

function getEffectiveImagePreview(q) {
  if (q.pendingImagePreviewUrl) return q.pendingImagePreviewUrl;
  if (q.removeImage) return null;
  return q.imageUrl || null;
}

function getEffectiveImageName(q) {
  if (q.pendingImageFile) return q.pendingImageFile.name;
  if (q.removeImage) return null;
  return q.imageOriginalName || null;
}

function typeLabel(type) {
  return QUESTION_TYPE_OPTIONS.find((t) => t.value === type)?.label || type;
}

export default function ExamQuestionsEditor({
  questions,
  onChange,
  defaultSubject = '',
  onSyncTotalMarks
}) {
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingIndex, setEditingIndex] = useState(null); // null = adding new
  const [draft, setDraft] = useState(null);
  const [draftError, setDraftError] = useState('');
  const [previewDraft, setPreviewDraft] = useState(false);
  const [previewModalQuestion, setPreviewModalQuestion] = useState(null);
  const fileInputRef = useRef(null);
  const cardFileInputRef = useRef(null);
  const cardUploadIdxRef = useRef(null);

  const sumMarks = questions.reduce((acc, q) => acc + (Number(q.marks) || 0), 0);

  const openAdd = () => {
    setEditingIndex(null);
    setDraft(createEmptyDraftQuestion(defaultSubject));
    setDraftError('');
    setPreviewDraft(false);
    setEditorOpen(true);
  };

  const openEdit = (idx) => {
    const src = questions[idx];
    setEditingIndex(idx);
    setDraft({
      ...src,
      options: Array.isArray(src.options) && src.options.length > 0
        ? src.options.map((o, i) => ({ ...o, optionLabel: o.optionLabel || LABELS[i] || String(i + 1) }))
        : createDefaultOptions()
    });
    setDraftError('');
    setPreviewDraft(false);
    setEditorOpen(true);
  };

  const closeEditor = () => {
    if (draft?.pendingImagePreviewUrl && draft.pendingImagePreviewUrl !== questions[editingIndex]?.pendingImagePreviewUrl) {
      URL.revokeObjectURL(draft.pendingImagePreviewUrl);
    }
    setEditorOpen(false);
    setDraft(null);
    setEditingIndex(null);
    setDraftError('');
    setPreviewDraft(false);
  };

  const handleDraftTypeChange = (nextType) => {
    setDraft((prev) => {
      const next = { ...prev, questionType: nextType };
      if (OBJECTIVE_TYPES.has(nextType)) {
        if (!Array.isArray(prev.options) || prev.options.length < 2) {
          next.options = createDefaultOptions();
        } else if (nextType !== 'CHECKBOXES') {
          // Ensure only one option is marked correct for single-choice types
          let foundFirst = false;
          next.options = prev.options.map((o) => {
            if (o.isCorrect && !foundFirst) {
              foundFirst = true;
              return o;
            }
            return { ...o, isCorrect: false };
          });
          if (!foundFirst && next.options.length > 0) {
            next.options[0] = { ...next.options[0], isCorrect: true };
          }
        }
      } else if (nextType === 'TRUE_FALSE') {
        if (next.correctBooleanAnswer !== true && next.correctBooleanAnswer !== false) {
          next.correctBooleanAnswer = true;
        }
      }
      return next;
    });
    setDraftError('');
  };

  const handleOptionTextChange = (optIdx, text) => {
    setDraft((prev) => ({
      ...prev,
      options: prev.options.map((o, i) => (i === optIdx ? { ...o, optionText: text } : o))
    }));
  };

  const handleMarkCorrect = (optIdx) => {
    setDraft((prev) => {
      if (prev.questionType === 'CHECKBOXES') {
        return {
          ...prev,
          options: prev.options.map((o, i) => (i === optIdx ? { ...o, isCorrect: !o.isCorrect } : o))
        };
      }
      return {
        ...prev,
        options: prev.options.map((o, i) => ({ ...o, isCorrect: i === optIdx }))
      };
    });
  };

  const addOption = () => {
    setDraft((prev) => {
      const nextIdx = prev.options.length;
      if (nextIdx >= LABELS.length) return prev;
      return {
        ...prev,
        options: [
          ...prev.options,
          {
            optionLabel: LABELS[nextIdx],
            optionText: '',
            contentBlocks: [{ type: 'text', text: '' }],
            isCorrect: false,
            sortOrder: nextIdx
          }
        ]
      };
    });
  };

  const removeOption = (optIdx) => {
    setDraft((prev) => {
      if (prev.options.length <= 2) return prev;
      const filtered = prev.options
        .filter((_, i) => i !== optIdx)
        .map((o, i) => ({ ...o, optionLabel: LABELS[i] || String(i + 1), sortOrder: i }));
      if (!filtered.some((o) => o.isCorrect)) {
        filtered[0].isCorrect = true;
      }
      return { ...prev, options: filtered };
    });
  };

  const handleDraftImageSelect = (file) => {
    if (!file) return;
    const validationErr = validateQuestionImageFile(file);
    if (validationErr) {
      setDraftError(validationErr);
      return;
    }
    setDraftError('');
    const previewUrl = URL.createObjectURL(file);
    setDraft((prev) => {
      if (prev.pendingImagePreviewUrl && prev.pendingImagePreviewUrl !== questions[editingIndex]?.pendingImagePreviewUrl) {
        URL.revokeObjectURL(prev.pendingImagePreviewUrl);
      }
      return {
        ...prev,
        pendingImageFile: file,
        pendingImagePreviewUrl: previewUrl,
        removeImage: false
      };
    });
  };

  const handleDraftImageRemove = () => {
    setDraft((prev) => {
      if (prev.pendingImagePreviewUrl && prev.pendingImagePreviewUrl !== questions[editingIndex]?.pendingImagePreviewUrl) {
        URL.revokeObjectURL(prev.pendingImagePreviewUrl);
      }
      return {
        ...prev,
        pendingImageFile: null,
        pendingImagePreviewUrl: null,
        removeImage: true
      };
    });
  };

  const handleSaveDraft = () => {
    const err = validateInlineQuestion(draft);
    if (err) {
      setDraftError(err);
      return;
    }

    const cleanedOptions = OBJECTIVE_TYPES.has(draft.questionType)
      ? draft.options
          .filter(optionHasContent)
          .map((o, i) => ({
            ...o,
            optionLabel: LABELS[i] || String(i + 1),
            optionText: (o.optionText || '').trim(),
            isCorrect: Boolean(o.isCorrect),
            sortOrder: i
          }))
      : draft.questionType === 'TRUE_FALSE'
      ? [
          { optionLabel: 'True', optionText: 'True', isCorrect: draft.correctBooleanAnswer === true, sortOrder: 0 },
          { optionLabel: 'False', optionText: 'False', isCorrect: draft.correctBooleanAnswer === false, sortOrder: 1 }
        ]
      : [];

    const saved = {
      ...draft,
      questionText: draft.questionText.trim(),
      subject: (draft.subject || defaultSubject || 'General').trim(),
      topic: (draft.topic || draft.subject || defaultSubject || 'General').trim(),
      marks: Number(draft.marks),
      explanation: draft.explanation?.trim() || '',
      expectedAnswer: draft.expectedAnswer?.trim() || '',
      options: cleanedOptions,
      dirty: true
    };

    const next = [...questions];
    if (editingIndex === null) {
      next.push(saved);
    } else {
      next[editingIndex] = saved;
    }
    onChange(next);
    setEditorOpen(false);
    setDraft(null);
    setEditingIndex(null);
    setDraftError('');
    setPreviewDraft(false);
  };

  const moveQuestion = (idx, dir) => {
    const target = idx + dir;
    if (target < 0 || target >= questions.length) return;
    const next = [...questions];
    const [item] = next.splice(idx, 1);
    next.splice(target, 0, item);
    onChange(next);
  };

  const deleteQuestion = (idx) => {
    const q = questions[idx];
    if (!window.confirm(`Remove Question ${idx + 1} from this examination?`)) return;
    if (q.pendingImagePreviewUrl) {
      URL.revokeObjectURL(q.pendingImagePreviewUrl);
    }
    const next = questions.filter((_, i) => i !== idx);
    onChange(next);
    if (editingIndex === idx) {
      closeEditor();
    }
  };

  const handleCardImageSelect = (e) => {
    const file = e.target.files?.[0];
    const idx = cardUploadIdxRef.current;
    e.target.value = '';
    if (!file || idx === null || idx === undefined) return;
    const err = validateQuestionImageFile(file);
    if (err) {
      setDraftError(err);
      return;
    }
    setDraftError('');
    const previewUrl = URL.createObjectURL(file);
    const next = questions.map((q, i) => {
      if (i !== idx) return q;
      if (q.pendingImagePreviewUrl) {
        URL.revokeObjectURL(q.pendingImagePreviewUrl);
      }
      return {
        ...q,
        pendingImageFile: file,
        pendingImagePreviewUrl: previewUrl,
        removeImage: false
      };
    });
    onChange(next);
  };

  const removeCardImage = (idx) => {
    const next = questions.map((q, i) => {
      if (i !== idx) return q;
      if (q.pendingImagePreviewUrl) {
        URL.revokeObjectURL(q.pendingImagePreviewUrl);
      }
      return {
        ...q,
        pendingImageFile: null,
        pendingImagePreviewUrl: null,
        removeImage: true
      };
    });
    onChange(next);
  };

  const renderPreviewCard = (q, orderNum) => {
    const imgSrc = getEffectiveImagePreview(q);
    const imgName = getEffectiveImageName(q);
    return (
      <div className="rounded-xl border border-border bg-surface p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-border">
          <div className="flex items-center gap-2">
            <span className="px-2 py-0.5 rounded bg-primary text-white text-[11px] font-semibold">
              Q{orderNum}
            </span>
            <span className="text-[11px] text-ink-muted font-medium">
              {typeLabel(q.questionType)} &bull; {q.difficulty || 'MEDIUM'}
            </span>
          </div>
          <span className="text-xs font-semibold text-accent">{q.marks} Marks</span>
        </div>

        <p className="text-sm font-medium text-ink whitespace-pre-wrap leading-relaxed">
          {q.questionText || '(Question text empty)'}
        </p>

        {imgSrc && (
          <div>
            <QuestionImage
              src={imgSrc}
              alt={`Question ${orderNum} diagram`}
              caption={imgName || ''}
              maxHeightClass="max-h-64"
            />
          </div>
        )}

        {OBJECTIVE_TYPES.has(q.questionType) && (
          <div className="space-y-1.5">
            {(q.options || [])
              .filter(optionHasContent)
              .map((o, i) => (
                <div
                  key={i}
                  className={`flex items-start gap-2.5 p-2.5 rounded-lg border text-xs min-w-0 ${
                    o.isCorrect
                      ? 'border-emerald-500/60 bg-emerald-500/10 text-ink font-medium'
                      : 'border-border bg-surface-alt/50 text-ink-muted'
                  }`}
                >
                  <span
                    className={`w-5 h-5 rounded flex items-center justify-center text-[10px] font-bold shrink-0 ${
                      o.isCorrect ? 'bg-emerald-600 text-white' : 'bg-surface border border-border text-ink'
                    }`}
                  >
                    {o.optionLabel || LABELS[i]}
                  </span>
                  <div className="flex-1 min-w-0">
                    <OptionContent option={o} maxImageHeightClass="max-h-28" />
                  </div>
                  {o.isCorrect && (
                    <span className="inline-flex items-center gap-1 text-[10px] font-semibold text-emerald-700 dark:text-emerald-300 shrink-0">
                      <CheckCircle2 className="w-3.5 h-3.5" /> Correct
                    </span>
                  )}
                </div>
              ))}
          </div>
        )}

        {q.questionType === 'TRUE_FALSE' && (
          <div className="flex gap-2 text-xs">
            {[true, false].map((v) => {
              const isRight = q.correctBooleanAnswer === v;
              return (
                <span
                  key={String(v)}
                  className={`px-3 py-1.5 rounded-lg border font-medium ${
                    isRight
                      ? 'border-emerald-500/60 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
                      : 'border-border bg-surface-alt/50 text-ink-muted'
                  }`}
                >
                  {v ? 'True' : 'False'} {isRight ? '✓' : ''}
                </span>
              );
            })}
          </div>
        )}

        {DESCRIPTIVE_TYPES.has(q.questionType) && (
          <div className="p-2.5 rounded-lg border border-dashed border-border text-xs text-ink-muted">
            Student will enter a {q.questionType === 'SHORT_ANSWER' ? 'short text response' : 'written descriptive response'}.
            {q.expectedAnswer && (
              <p className="mt-1.5 text-ink">
                <strong>Expected Answer / Key:</strong> {q.expectedAnswer}
              </p>
            )}
          </div>
        )}

        {q.explanation && (
          <p className="text-[11px] text-ink-muted bg-surface-alt/60 rounded-lg p-2">
            <strong>Explanation:</strong> {q.explanation}
          </p>
        )}
      </div>
    );
  };

  return (
    <div className="border border-border rounded-xl p-3.5 sm:p-4 space-y-3 bg-surface-alt/30">
      <input
        ref={cardFileInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={handleCardImageSelect}
      />

      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-ink">
            Exam Questions ({questions.length})
          </p>
          <p className="text-[11px] text-ink-muted">
            Total marks from questions: <strong className="text-ink tabular-nums">{sumMarks}</strong>
            {onSyncTotalMarks && questions.length > 0 && (
              <button
                type="button"
                onClick={() => onSyncTotalMarks(sumMarks)}
                className="ml-2 text-accent hover:underline font-semibold"
              >
                Sync to Total Marks
              </button>
            )}
          </p>
        </div>
        <button
          type="button"
          onClick={openAdd}
          className="btn-primary text-xs py-1.5 px-3 min-h-[32px]"
        >
          <Plus className="w-3.5 h-3.5" /> Add Question
        </button>
      </div>

      {!editorOpen && draftError && (
        <div className="p-2.5 rounded-lg border border-danger/50 bg-red-500/10 text-xs text-danger">
          {draftError}
        </div>
      )}

      {/* Question List */}
      {questions.length === 0 && !editorOpen ? (
        <div className="rounded-lg border border-dashed border-border p-5 text-center space-y-2">
          <p className="text-xs text-ink-muted">
            No questions added yet. Click <strong>Add Question</strong> to create MCQ, multiple-select, True/False, or descriptive questions with optional circuit/diagram images.
          </p>
        </div>
      ) : (
        <div className="space-y-2.5">
          {questions.map((q, idx) => {
            const imgSrc = getEffectiveImagePreview(q);
            const imgName = getEffectiveImageName(q);
            return (
              <div
                key={q.localKey || q.id || idx}
                className="rounded-xl border border-border bg-surface p-3 space-y-2.5"
              >
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="flex items-start gap-2.5 min-w-0 flex-1">
                    <span className="px-2 py-0.5 rounded bg-primary text-white text-[11px] font-bold tabular-nums shrink-0 mt-0.5">
                      #{idx + 1}
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="text-xs sm:text-sm font-medium text-ink break-words">
                        {q.questionText}
                      </p>
                      <div className="flex flex-wrap items-center gap-2 mt-1 text-[11px] text-ink-muted">
                        <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border font-medium text-ink">
                          {typeLabel(q.questionType)}
                        </span>
                        <span className="font-semibold text-accent">{q.marks} {q.marks === 1 ? 'mark' : 'marks'}</span>
                        <span>{q.difficulty || 'MEDIUM'}</span>
                        {imgSrc && (
                          <span className="text-emerald-700 dark:text-emerald-400 font-medium">
                            Image attached{imgName ? `: ${imgName}` : ''}
                          </span>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-1 shrink-0">
                    <button
                      type="button"
                      title="Move up"
                      disabled={idx === 0}
                      onClick={() => moveQuestion(idx, -1)}
                      className="p-1.5 rounded border border-border hover:bg-surface-alt disabled:opacity-35"
                    >
                      <ArrowUp className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      title="Move down"
                      disabled={idx === questions.length - 1}
                      onClick={() => moveQuestion(idx, 1)}
                      className="p-1.5 rounded border border-border hover:bg-surface-alt disabled:opacity-35"
                    >
                      <ArrowDown className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      title={imgSrc ? 'Replace image' : 'Add image'}
                      onClick={() => {
                        cardUploadIdxRef.current = idx;
                        cardFileInputRef.current?.click();
                      }}
                      className="inline-flex items-center gap-1 px-2 py-1 rounded border border-border text-[11px] font-medium hover:bg-surface-alt"
                    >
                      <ImagePlus className="w-3.5 h-3.5 text-secondary" />
                      <span className="hidden sm:inline">{imgSrc ? 'Replace Image' : 'Add Image'}</span>
                    </button>
                    <button
                      type="button"
                      title="Preview question"
                      onClick={() => setPreviewModalQuestion({ question: q, order: idx + 1 })}
                      className="p-1.5 rounded border border-border hover:bg-surface-alt"
                    >
                      <Eye className="w-3.5 h-3.5 text-accent" />
                    </button>
                    <button
                      type="button"
                      title="Edit question"
                      onClick={() => openEdit(idx)}
                      className="p-1.5 rounded border border-border hover:bg-surface-alt"
                    >
                      <Edit3 className="w-3.5 h-3.5 text-ink" />
                    </button>
                    <button
                      type="button"
                      title="Delete question"
                      onClick={() => deleteQuestion(idx)}
                      className="p-1.5 rounded border border-border hover:bg-red-500/10"
                    >
                      <Trash2 className="w-3.5 h-3.5 text-danger" />
                    </button>
                  </div>
                </div>

                {imgSrc && (
                  <div className="flex flex-wrap items-start gap-3 pt-1">
                    <QuestionImage
                      src={imgSrc}
                      alt={`Question ${idx + 1} preview`}
                      caption={imgName || ''}
                      maxHeightClass="max-h-36"
                    />
                    <button
                      type="button"
                      onClick={() => removeCardImage(idx)}
                      className="text-[11px] text-danger hover:underline inline-flex items-center gap-1 mt-1"
                    >
                      <Trash2 className="w-3 h-3" /> Remove Image
                    </button>
                  </div>
                )}

                {OBJECTIVE_TYPES.has(q.questionType) && (
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5 text-[11px]">
                    {(q.options || []).map((o, i) => (
                      <div
                        key={i}
                        className={`px-2 py-1 rounded border flex items-center gap-1.5 ${
                          o.isCorrect
                            ? 'border-emerald-500/50 bg-emerald-500/10 text-ink font-medium'
                            : 'border-border/70 bg-surface-alt/40 text-ink-muted'
                        }`}
                      >
                        <span className="font-bold shrink-0">{o.optionLabel || LABELS[i]}.</span>
                        <div className="min-w-0 flex-1">
                          <OptionContent option={o} maxImageHeightClass="max-h-16" allowZoom={false} />
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}

      {/* Inline Add / Edit Question Form */}
      {editorOpen && draft && (
        <div className="rounded-xl border-2 border-accent/60 bg-surface p-4 space-y-3.5 shadow-sm">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-2.5">
            <h4 className="text-xs font-bold uppercase tracking-wider text-ink">
              {editingIndex === null ? `New Question (#${questions.length + 1})` : `Edit Question (#${editingIndex + 1})`}
            </h4>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setPreviewDraft((v) => !v)}
                className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]"
              >
                {previewDraft ? <EyeOff className="w-3.5 h-3.5" /> : <Eye className="w-3.5 h-3.5" />}
                {previewDraft ? 'Back to Edit' : 'Preview Question'}
              </button>
              <button type="button" onClick={closeEditor} className="p-1 rounded hover:bg-surface-alt">
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>

          {draftError && (
            <div className="p-2.5 rounded-lg border border-danger/50 bg-red-500/10 text-xs text-danger">
              {draftError}
            </div>
          )}

          {previewDraft ? (
            renderPreviewCard(draft, editingIndex === null ? questions.length + 1 : editingIndex + 1)
          ) : (
            <div className="space-y-3 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-4 gap-3">
                <div className="sm:col-span-2">
                  <label className="font-medium text-ink-muted">Question Type *</label>
                  <select
                    value={draft.questionType}
                    onChange={(e) => handleDraftTypeChange(e.target.value)}
                    className="enterprise-input mt-1"
                  >
                    {QUESTION_TYPE_OPTIONS.map((opt) => (
                      <option key={opt.value} value={opt.value}>{opt.label}</option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="font-medium text-ink-muted">Marks *</label>
                  <input
                    type="number"
                    min="1"
                    max="100"
                    value={draft.marks}
                    onChange={(e) => setDraft({ ...draft, marks: e.target.value })}
                    className="enterprise-input mt-1"
                  />
                </div>
                <div>
                  <label className="font-medium text-ink-muted">Difficulty</label>
                  <select
                    value={draft.difficulty}
                    onChange={(e) => setDraft({ ...draft, difficulty: e.target.value })}
                    className="enterprise-input mt-1"
                  >
                    <option value="EASY">Easy</option>
                    <option value="MEDIUM">Medium</option>
                    <option value="HARD">Hard</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="font-medium text-ink-muted">Question Text *</label>
                <textarea
                  rows={3}
                  value={draft.questionText}
                  onChange={(e) => setDraft({ ...draft, questionText: e.target.value })}
                  placeholder="Enter the question text (e.g., Calculate the equivalent resistance across terminals A-B in the circuit diagram below...)"
                  className="enterprise-input mt-1"
                />
              </div>

              {/* Per-Question Image Upload Section */}
              <div className="rounded-lg border border-dashed border-border p-3 bg-surface-alt/40 space-y-2.5">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <p className="font-semibold text-ink">Question Image / Diagram (Optional)</p>
                    <p className="text-[11px] text-ink-muted">
                      PNG, JPG, JPEG, or WebP &bull; Max 5 MB &bull; Circuit diagrams, flowcharts, graphs, drawings
                    </p>
                  </div>
                  <div className="flex items-center gap-2">
                    <input
                      ref={fileInputRef}
                      type="file"
                      accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
                      className="hidden"
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        e.target.value = '';
                        handleDraftImageSelect(f);
                      }}
                    />
                    <button
                      type="button"
                      onClick={() => fileInputRef.current?.click()}
                      className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                    >
                      {getEffectiveImagePreview(draft) ? (
                        <><RefreshCw className="w-3.5 h-3.5" /> Replace Image</>
                      ) : (
                        <><ImagePlus className="w-3.5 h-3.5" /> Add Image</>
                      )}
                    </button>
                    {getEffectiveImagePreview(draft) && (
                      <button
                        type="button"
                        onClick={handleDraftImageRemove}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px] text-danger border-danger/40"
                      >
                        <Trash2 className="w-3.5 h-3.5" /> Remove Image
                      </button>
                    )}
                  </div>
                </div>

                {getEffectiveImagePreview(draft) && (
                  <div className="pt-1">
                    <QuestionImage
                      src={getEffectiveImagePreview(draft)}
                      alt="Question preview diagram"
                      caption={getEffectiveImageName(draft) || ''}
                      maxHeightClass="max-h-56"
                    />
                  </div>
                )}
              </div>

              {/* Objective Options */}
              {OBJECTIVE_TYPES.has(draft.questionType) && (
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <label className="font-medium text-ink-muted">
                      Answer Options ({draft.questionType === 'CHECKBOXES' ? 'check all correct answers' : 'select the single correct answer'}) *
                    </label>
                    {draft.options.length < LABELS.length && (
                      <button
                        type="button"
                        onClick={addOption}
                        className="text-xs font-semibold text-accent hover:underline inline-flex items-center gap-1"
                      >
                        <Plus className="w-3.5 h-3.5" /> Add Option
                      </button>
                    )}
                  </div>
                  <div className="space-y-2.5">
                    {draft.options.map((opt, i) => (
                      <OptionBlocksEditor
                        key={opt.id || `${opt.optionLabel}-${i}`}
                        questionId={draft.id || null}
                        option={opt}
                        optionIndex={i}
                        isCheckbox={draft.questionType === 'CHECKBOXES'}
                        radioName="draft-correct-option"
                        canRemove={draft.options.length > 2}
                        onRemove={() => removeOption(i)}
                        onChange={(updatedOpt) => {
                          const isMulti = draft.questionType === 'CHECKBOXES';
                          setDraft((prev) => ({
                            ...prev,
                            options: prev.options.map((o, idx) => {
                              if (idx === i) return updatedOpt;
                              if (!isMulti && updatedOpt.isCorrect && !opt.isCorrect) {
                                return { ...o, isCorrect: false };
                              }
                              return o;
                            })
                          }));
                        }}
                      />
                    ))}
                  </div>
                </div>
              )}

              {/* True / False */}
              {draft.questionType === 'TRUE_FALSE' && (
                <div className="space-y-1.5">
                  <label className="font-medium text-ink-muted">Correct Answer *</label>
                  <div className="flex gap-3">
                    {[true, false].map((val) => (
                      <label
                        key={String(val)}
                        className={`flex items-center gap-2 px-3 py-2 rounded-lg border cursor-pointer font-medium ${
                          draft.correctBooleanAnswer === val
                            ? 'border-accent bg-accent/10 text-ink'
                            : 'border-border bg-surface-alt/40 text-ink-muted'
                        }`}
                      >
                        <input
                          type="radio"
                          name="draft-tf"
                          checked={draft.correctBooleanAnswer === val}
                          onChange={() => setDraft({ ...draft, correctBooleanAnswer: val })}
                        />
                        {val ? 'True' : 'False'}
                      </label>
                    ))}
                  </div>
                </div>
              )}

              {/* Descriptive expected answer */}
              {DESCRIPTIVE_TYPES.has(draft.questionType) && (
                <div>
                  <label className="font-medium text-ink-muted">Expected Answer / Evaluation Key (Optional)</label>
                  <textarea
                    rows={2}
                    value={draft.expectedAnswer || ''}
                    onChange={(e) => setDraft({ ...draft, expectedAnswer: e.target.value })}
                    placeholder="Key points or model answer for manual evaluation..."
                    className="enterprise-input mt-1"
                  />
                </div>
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="font-medium text-ink-muted">Topic (Optional)</label>
                  <input
                    value={draft.topic || ''}
                    onChange={(e) => setDraft({ ...draft, topic: e.target.value })}
                    placeholder="e.g. Circuit Analysis, Trees, Kinematics"
                    className="enterprise-input mt-1"
                  />
                </div>
                <div>
                  <label className="font-medium text-ink-muted">Explanation (Optional)</label>
                  <input
                    value={draft.explanation || ''}
                    onChange={(e) => setDraft({ ...draft, explanation: e.target.value })}
                    placeholder="Brief rationale shown after grading"
                    className="enterprise-input mt-1"
                  />
                </div>
              </div>
            </div>
          )}

          <div className="flex justify-end gap-2 pt-2 border-t border-border">
            <button type="button" onClick={closeEditor} className="btn-secondary text-xs py-1.5 px-3">
              Cancel
            </button>
            <button type="button" onClick={handleSaveDraft} className="btn-primary text-xs py-1.5 px-3">
              {editingIndex === null ? 'Add to Exam' : 'Save Question Changes'}
            </button>
          </div>
        </div>
      )}

      {/* Standalone Question Preview Modal */}
      {previewModalQuestion && (
        <div
          className="fixed inset-0 z-[70] bg-black/60 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setPreviewModalQuestion(null)}
        >
          <div
            className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-5 space-y-3"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <h4 className="font-semibold text-sm text-ink">
                Student View Preview — Question #{previewModalQuestion.order}
              </h4>
              <button type="button" onClick={() => setPreviewModalQuestion(null)}>
                <X className="w-4 h-4" />
              </button>
            </div>
            {renderPreviewCard(previewModalQuestion.question, previewModalQuestion.order)}
            <div className="flex justify-end">
              <button type="button" onClick={() => setPreviewModalQuestion(null)} className="btn-secondary text-xs">
                Close Preview
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
