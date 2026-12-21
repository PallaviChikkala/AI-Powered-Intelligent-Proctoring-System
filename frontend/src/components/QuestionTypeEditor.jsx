import React, { useState } from 'react';
import {
  AlignLeft,
  Calendar,
  CheckSquare,
  ChevronDown,
  CircleDot,
  Clock,
  Grid,
  ListFilter,
  Minus,
  Plus,
  SlidersHorizontal,
  Star,
  Trash2,
  Upload
} from 'lucide-react';

export const QUESTION_TYPES = [
  { id: 'SHORT_ANSWER', label: 'Short Answer', icon: Minus, group: 'Text' },
  { id: 'PARAGRAPH', label: 'Paragraph', icon: AlignLeft, group: 'Text' },
  { id: 'MULTIPLE_CHOICE', label: 'Multiple Choice', icon: CircleDot, group: 'Choice' },
  { id: 'CHECKBOXES', label: 'Checkboxes', icon: CheckSquare, group: 'Choice' },
  { id: 'DROPDOWN', label: 'Dropdown', icon: ListFilter, group: 'Choice' },
  { id: 'FILE_UPLOAD', label: 'File Upload', icon: Upload, group: 'Media' },
  { id: 'LINEAR_SCALE', label: 'Linear Scale', icon: SlidersHorizontal, group: 'Scale' },
  { id: 'RATING', label: 'Rating', icon: Star, group: 'Scale' },
  { id: 'MULTIPLE_CHOICE_GRID', label: 'Multiple Choice Grid', icon: Grid, group: 'Grid' },
  { id: 'CHECKBOX_GRID', label: 'Checkbox Grid', icon: Grid, group: 'Grid' },
  { id: 'DATE', label: 'Date', icon: Calendar, group: 'DateTime' },
  { id: 'TIME', label: 'Time', icon: Clock, group: 'DateTime' }
];

export function parseConfig(configJson) {
  try {
    return configJson ? JSON.parse(configJson) : {};
  } catch {
    return {};
  }
}

export default function QuestionTypeEditor({ question, onChange }) {
  const [dropdownOpen, setDropdownOpen] = useState(false);
  const currentType =
    QUESTION_TYPES.find((t) => t.id === question.questionType) || QUESTION_TYPES[2];
  const CurrentIcon = currentType.icon;

  const cfg = parseConfig(question.configJson);
  const updateCfg = (patch) =>
    onChange({ configJson: JSON.stringify({ ...cfg, ...patch }) });

  const options = question.options || [
    { optionLabel: 'A', optionText: '', isCorrect: true },
    { optionLabel: 'B', optionText: '', isCorrect: false }
  ];

  const addOption = () => {
    const nextLabel = String.fromCharCode(65 + options.length);
    onChange({
      options: [...options, { optionLabel: nextLabel, optionText: '', isCorrect: false }]
    });
  };

  const removeOption = (idx) => {
    if (options.length <= 2) return;
    const next = options
      .filter((_, i) => i !== idx)
      .map((o, i) => ({ ...o, optionLabel: String.fromCharCode(65 + i) }));
    onChange({ options: next });
  };

  const rows = cfg.rows || ['Row 1', 'Row 2'];
  const cols = cfg.cols || ['Col 1', 'Col 2'];

  return (
    <div className="space-y-4">
      {/* Top Controls: Google Forms-style 12-Type Dropdown + Marks + Required */}
      <div className="grid grid-cols-1 sm:grid-cols-12 gap-3 items-end">
        <div className="sm:col-span-6 relative">
          <label className="text-xs font-medium text-ink-muted block mb-1">Question Type</label>
          <button
            type="button"
            onClick={() => setDropdownOpen((v) => !v)}
            className="enterprise-input flex items-center justify-between gap-2 text-left"
          >
            <span className="flex items-center gap-2 font-medium text-ink">
              <CurrentIcon className="w-4 h-4 text-primary shrink-0" />
              {currentType.label}
            </span>
            <ChevronDown className="w-4 h-4 text-ink-muted" />
          </button>

          {dropdownOpen && (
            <div className="absolute z-30 mt-1 w-full rounded-xl border border-border bg-surface shadow-xl max-h-72 overflow-y-auto p-1.5 space-y-0.5">
              {QUESTION_TYPES.map((t) => {
                const Icon = t.icon;
                const active = t.id === currentType.id;
                return (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => {
                      onChange({ questionType: t.id });
                      setDropdownOpen(false);
                    }}
                    className={`w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-xs font-medium transition ${
                      active
                        ? 'bg-primary text-white'
                        : 'text-ink hover:bg-surface-alt'
                    }`}
                  >
                    <Icon className="w-4 h-4 shrink-0" />
                    <span>{t.label}</span>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        <div className="sm:col-span-3">
          <label className="text-xs font-medium text-ink-muted block mb-1">Marks *</label>
          <input
            type="number"
            min="1"
            value={question.marks}
            onChange={(e) => onChange({ marks: Number(e.target.value) })}
            className="enterprise-input"
          />
        </div>

        <div className="sm:col-span-3 flex items-center gap-2 pb-2">
          <input
            id="req-toggle"
            type="checkbox"
            checked={question.requiredQuestion !== false}
            onChange={(e) => onChange({ requiredQuestion: e.target.checked })}
          />
          <label htmlFor="req-toggle" className="text-xs font-medium text-ink cursor-pointer">
            Required
          </label>
        </div>
      </div>

      {/* Question Text */}
      <div>
        <label className="text-xs font-medium text-ink-muted">Question Text *</label>
        <textarea
          rows={2}
          value={question.questionText}
          onChange={(e) => onChange({ questionText: e.target.value })}
          placeholder="Enter your question..."
          className="enterprise-input mt-1"
        />
      </div>

      {/* Dynamic Fields by Type */}
      {question.questionType === 'SHORT_ANSWER' && (
        <div className="space-y-2 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <label className="text-xs font-medium text-ink-muted">Expected Answer (Optional / Manual Evaluation)</label>
          <input
            value={question.expectedAnswer || ''}
            onChange={(e) => onChange({ expectedAnswer: e.target.value })}
            placeholder="Short expected answer..."
            className="enterprise-input"
          />
        </div>
      )}

      {(question.questionType === 'PARAGRAPH' || question.questionType === 'THEORY') && (
        <div className="space-y-3 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div>
            <label className="text-xs font-medium text-ink-muted">Expected / Model Answer *</label>
            <textarea
              rows={3}
              value={question.expectedAnswer || ''}
              onChange={(e) => onChange({ expectedAnswer: e.target.value })}
              placeholder="Enter model answer for manual/AI-assisted evaluation..."
              className="enterprise-input mt-1"
            />
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Evaluation Criteria / Marking Rubric</label>
            <input
              value={question.markingRubric || ''}
              onChange={(e) => onChange({ markingRubric: e.target.value })}
              placeholder="e.g., 4 marks definition, 6 marks example"
              className="enterprise-input mt-1"
            />
          </div>
        </div>
      )}

      {(question.questionType === 'MULTIPLE_CHOICE' ||
        question.questionType === 'MCQ' ||
        question.questionType === 'DROPDOWN') && (
        <div className="space-y-2.5 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div className="flex items-center justify-between">
            <label className="text-xs font-medium text-ink-muted">Options (Select Correct Answer)</label>
            <button type="button" onClick={addOption} className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]">
              <Plus className="w-3 h-3" /> Add Option
            </button>
          </div>
          {options.map((opt, idx) => (
            <div key={opt.optionLabel} className="flex items-center gap-2">
              <input
                type="radio"
                name={`mc-${question.questionOrder}`}
                checked={opt.isCorrect}
                onChange={() =>
                  onChange({
                    options: options.map((o, i) => ({ ...o, isCorrect: i === idx }))
                  })
                }
              />
              <span className="font-mono text-xs font-semibold w-5">{opt.optionLabel}.</span>
              <input
                value={opt.optionText}
                onChange={(e) =>
                  onChange({
                    options: options.map((o, i) => (i === idx ? { ...o, optionText: e.target.value } : o))
                  })
                }
                placeholder={`Option ${opt.optionLabel}`}
                className="enterprise-input text-xs"
              />
              {options.length > 2 && (
                <button type="button" onClick={() => removeOption(idx)} className="text-danger p-1">
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
          ))}
        </div>
      )}

      {question.questionType === 'CHECKBOXES' && (
        <div className="space-y-2.5 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div className="flex items-center justify-between">
            <label className="text-xs font-medium text-ink-muted">Checkbox Options (Select 1 or more correct)</label>
            <button type="button" onClick={addOption} className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]">
              <Plus className="w-3 h-3" /> Add Option
            </button>
          </div>
          {options.map((opt, idx) => (
            <div key={opt.optionLabel} className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={opt.isCorrect}
                onChange={(e) =>
                  onChange({
                    options: options.map((o, i) => (i === idx ? { ...o, isCorrect: e.target.checked } : o))
                  })
                }
              />
              <span className="font-mono text-xs font-semibold w-5">{opt.optionLabel}.</span>
              <input
                value={opt.optionText}
                onChange={(e) =>
                  onChange({
                    options: options.map((o, i) => (i === idx ? { ...o, optionText: e.target.value } : o))
                  })
                }
                placeholder={`Option ${opt.optionLabel}`}
                className="enterprise-input text-xs"
              />
              {options.length > 2 && (
                <button type="button" onClick={() => removeOption(idx)} className="text-danger p-1">
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
          ))}
          <div>
            <label className="text-xs font-medium text-ink-muted">Partial Credit Rule</label>
            <select
              value={cfg.partialCredit || 'EXACT_MATCH'}
              onChange={(e) => updateCfg({ partialCredit: e.target.value })}
              className="enterprise-input mt-1 text-xs"
            >
              <option value="EXACT_MATCH">Exact Match Only</option>
              <option value="PROPORTIONAL">Proportional Partial Credit</option>
            </select>
          </div>
        </div>
      )}

      {question.questionType === 'FILE_UPLOAD' && (
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div>
            <label className="text-xs font-medium text-ink-muted">Permitted File Types</label>
            <input
              value={cfg.allowedTypes || '.pdf,.docx,.png,.jpg'}
              onChange={(e) => updateCfg({ allowedTypes: e.target.value })}
              className="enterprise-input mt-1 text-xs"
            />
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Max File Size (MB)</label>
            <input
              type="number"
              min="1"
              max="50"
              value={cfg.maxSizeMb || 10}
              onChange={(e) => updateCfg({ maxSizeMb: Number(e.target.value) })}
              className="enterprise-input mt-1 text-xs"
            />
          </div>
        </div>
      )}

      {question.questionType === 'LINEAR_SCALE' && (
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div>
            <label className="text-xs font-medium text-ink-muted">Min Value</label>
            <input type="number" value={cfg.min ?? 1} onChange={(e) => updateCfg({ min: Number(e.target.value) })} className="enterprise-input mt-1 text-xs" />
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Max Value</label>
            <input type="number" value={cfg.max ?? 5} onChange={(e) => updateCfg({ max: Number(e.target.value) })} className="enterprise-input mt-1 text-xs" />
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Min Label</label>
            <input value={cfg.minLabel || 'Low'} onChange={(e) => updateCfg({ minLabel: e.target.value })} className="enterprise-input mt-1 text-xs" />
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Max Label</label>
            <input value={cfg.maxLabel || 'High'} onChange={(e) => updateCfg({ maxLabel: e.target.value })} className="enterprise-input mt-1 text-xs" />
          </div>
        </div>
      )}

      {question.questionType === 'RATING' && (
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div>
            <label className="text-xs font-medium text-ink-muted">Rating Range (Stars)</label>
            <select value={cfg.maxStars || 5} onChange={(e) => updateCfg({ maxStars: Number(e.target.value) })} className="enterprise-input mt-1 text-xs">
              <option value={5}>5 Stars</option>
              <option value={10}>10 Stars</option>
            </select>
          </div>
          <div>
            <label className="text-xs font-medium text-ink-muted">Expected Rating (Optional)</label>
            <input type="number" min="1" max={cfg.maxStars || 5} value={cfg.expectedRating || ''} onChange={(e) => updateCfg({ expectedRating: Number(e.target.value) })} className="enterprise-input mt-1 text-xs" />
          </div>
        </div>
      )}

      {(question.questionType === 'MULTIPLE_CHOICE_GRID' || question.questionType === 'CHECKBOX_GRID') && (
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-ink-muted">Rows</label>
              <button type="button" onClick={() => updateCfg({ rows: [...rows, `Row ${rows.length + 1}`] })} className="btn-secondary text-xs py-0.5 px-2 min-h-[26px]">
                <Plus className="w-3 h-3" /> Add Row
              </button>
            </div>
            {rows.map((r, i) => (
              <input
                key={i}
                value={r}
                onChange={(e) => updateCfg({ rows: rows.map((x, idx) => (idx === i ? e.target.value : x)) })}
                className="enterprise-input text-xs"
              />
            ))}
          </div>
          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-ink-muted">Columns</label>
              <button type="button" onClick={() => updateCfg({ cols: [...cols, `Col ${cols.length + 1}`] })} className="btn-secondary text-xs py-0.5 px-2 min-h-[26px]">
                <Plus className="w-3 h-3" /> Add Col
              </button>
            </div>
            {cols.map((c, i) => (
              <input
                key={i}
                value={c}
                onChange={(e) => updateCfg({ cols: cols.map((x, idx) => (idx === i ? e.target.value : x)) })}
                className="enterprise-input text-xs"
              />
            ))}
          </div>
        </div>
      )}

      {question.questionType === 'DATE' && (
        <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <label className="text-xs font-medium text-ink-muted">Expected Date (Optional)</label>
          <input type="date" value={cfg.expectedDate || ''} onChange={(e) => updateCfg({ expectedDate: e.target.value })} className="enterprise-input mt-1 text-xs" />
        </div>
      )}

      {question.questionType === 'TIME' && (
        <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
          <label className="text-xs font-medium text-ink-muted">Expected Time (Optional)</label>
          <input type="time" value={cfg.expectedTime || ''} onChange={(e) => updateCfg({ expectedTime: e.target.value })} className="enterprise-input mt-1 text-xs" />
        </div>
      )}
    </div>
  );
}
