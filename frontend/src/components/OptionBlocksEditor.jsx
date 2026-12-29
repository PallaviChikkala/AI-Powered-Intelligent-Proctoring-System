import React, { useRef, useState } from 'react';
import {
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  ImagePlus,
  Plus,
  RefreshCw,
  Trash2
} from 'lucide-react';
import { api } from '../api/client';
import QuestionImage from './QuestionImage';
import { hasCorruptedGlyphs, validateOptionImageFile } from './OptionContent';

export function normalizeOptionBlocks(opt) {
  if (Array.isArray(opt?.contentBlocks) && opt.contentBlocks.length > 0) {
    return opt.contentBlocks.map((b) => ({ ...b }));
  }
  const initial = [];
  if (opt?.optionText && opt.optionText.length > 0) {
    initial.push({ type: 'text', text: opt.optionText });
  }
  if (opt?.imageUrl) {
    initial.push({ type: 'image', url: opt.imageUrl, originalName: '' });
  }
  if (initial.length === 0) {
    initial.push({ type: 'text', text: '' });
  }
  return initial;
}

export function summarizeOptionText(blocks) {
  return blocks
    .filter((b) => b && b.type === 'text' && typeof b.text === 'string' && b.text.trim())
    .map((b) => b.text.trim())
    .join(' ');
}

export function firstOptionImageUrl(blocks) {
  const found = blocks.find((b) => b && b.type === 'image' && b.url);
  return found ? found.url : null;
}

/**
 * Rich ordered mixed-content editor for a single MCQ/Checkboxes option.
 * Supports:
 *  - Text only, image only, or any ordered combination (Text+Image, Image+Text, Text+Image+Text, Image+Text+Image)
 *  - Both saved questions (immediate upload to POST /api/questions/{id}/option-image)
 *    and unsaved inline questions (local pendingFile + blob: preview uploaded on save)
 *  - Explicit Add Text / Add Image / Replace Image / Remove Image controls directly below the content
 *  - Adding or removing an image NEVER erases existing text
 */
export default function OptionBlocksEditor({
  questionId,
  option,
  optionIndex,
  isCheckbox = false,
  radioName = 'edit-ext-correct',
  onChange,
  onRemove,
  canRemove = false
}) {
  const blocks = normalizeOptionBlocks(option);
  const addImgRef = useRef(null);
  const replaceIdxRef = useRef(null);
  const replaceImgRef = useRef(null);
  const [uploading, setUploading] = useState(false);
  const [uploadErr, setUploadErr] = useState('');

  const imageIndices = blocks
    .map((b, i) => (b && b.type === 'image' && b.url ? i : -1))
    .filter((i) => i >= 0);
  const hasAnyImage = imageIndices.length > 0;

  const emitBlocks = (nextBlocks, extraPatch = {}) => {
    onChange({
      ...option,
      contentBlocks: nextBlocks,
      optionText: summarizeOptionText(nextBlocks),
      imageUrl: firstOptionImageUrl(nextBlocks),
      ...extraPatch
    });
  };

  const handleUploadFile = async (file, replaceIdx = null) => {
    const valErr = validateOptionImageFile(file);
    if (valErr) {
      setUploadErr(valErr);
      return;
    }
    setUploadErr('');

    // Unsaved question (e.g., new inline question during exam creation): stage pending file for upload on save
    if (!questionId) {
      const previewUrl = URL.createObjectURL(file);
      const pendingBlock = {
        type: 'image',
        url: previewUrl,
        pendingFile: file,
        originalName: file.name
      };
      if (replaceIdx !== null && replaceIdx >= 0 && replaceIdx < blocks.length) {
        const old = blocks[replaceIdx];
        if (old?.pendingFile && old?.url?.startsWith('blob:')) {
          URL.revokeObjectURL(old.url);
        }
        const next = blocks.map((b, i) => (i === replaceIdx ? pendingBlock : b));
        emitBlocks(next);
      } else {
        emitBlocks([...blocks, pendingBlock]);
      }
      return;
    }

    setUploading(true);
    try {
      const fd = new FormData();
      fd.append('file', file);
      // Do NOT set Content-Type manually so Axios/browser includes the multipart boundary
      const res = await api.post(`/questions/${questionId}/option-image`, fd);
      const data = res.data?.data || {};
      const imgUrl = data.publicUrl || data.storageUrl;
      if (!imgUrl) {
        throw new Error('Server did not return an uploaded option image URL.');
      }
      const imgBlock = {
        type: 'image',
        url: imgUrl,
        originalName: data.originalName || file.name
      };
      if (replaceIdx !== null && replaceIdx >= 0 && replaceIdx < blocks.length) {
        const next = blocks.map((b, i) => (i === replaceIdx ? imgBlock : b));
        emitBlocks(next);
      } else {
        emitBlocks([...blocks, imgBlock]);
      }
    } catch (err) {
      setUploadErr(err.message || 'Failed to upload option image.');
    } finally {
      setUploading(false);
    }
  };

  const moveBlock = (idx, delta) => {
    const target = idx + delta;
    if (target < 0 || target >= blocks.length) return;
    const next = [...blocks];
    const tmp = next[idx];
    next[idx] = next[target];
    next[target] = tmp;
    emitBlocks(next);
  };

  const removeBlock = (idx) => {
    const old = blocks[idx];
    if (old?.pendingFile && old?.url?.startsWith('blob:')) {
      URL.revokeObjectURL(old.url);
    }
    const next = blocks.filter((_, i) => i !== idx);
    emitBlocks(next);
  };

  const isCorrupt = hasCorruptedGlyphs(option.optionText);
  const flagged = Boolean(option.needsReview) || isCorrupt;
  const label = option.optionLabel || String.fromCharCode(65 + optionIndex);

  return (
    <div
      className={`rounded-xl border p-3.5 space-y-3 bg-surface-alt/40 ${
        flagged ? 'border-amber-400 bg-amber-50/40 dark:bg-amber-950/20' : 'border-border'
      }`}
    >
      {/* Hidden file inputs (PNG, JPG, JPEG, WebP) */}
      <input
        ref={addImgRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          e.target.value = '';
          if (f) handleUploadFile(f, null);
        }}
      />
      <input
        ref={replaceImgRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          const rIdx = replaceIdxRef.current;
          replaceIdxRef.current = null;
          e.target.value = '';
          if (f) handleUploadFile(f, rIdx);
        }}
      />

      {/* Option Header */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <input
            type={isCheckbox ? 'checkbox' : 'radio'}
            name={isCheckbox ? undefined : radioName}
            checked={Boolean(option.isCorrect)}
            onChange={(e) =>
              onChange({
                ...option,
                isCorrect: e.target.checked
              })
            }
            title="Mark as correct answer"
            className="cursor-pointer"
          />
          <span className="font-mono text-xs font-bold px-2 py-0.5 rounded bg-primary/10 text-primary">
            Option {label}
          </span>
          {flagged && (
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[11px] font-semibold bg-amber-500/15 text-amber-800 dark:text-amber-300 border border-amber-400/50">
              <AlertTriangle className="w-3 h-3" /> Needs Review
            </span>
          )}
        </div>

        {canRemove && (
          <button
            type="button"
            onClick={onRemove}
            className="btn-secondary text-[11px] py-1 px-2 min-h-[28px] text-danger border-danger/30"
            title={`Remove Option ${label}`}
          >
            <Trash2 className="w-3 h-3" /> Remove Option
          </button>
        )}
      </div>

      {/* Warning */}
      {flagged && (
        <div className="text-[11px] text-amber-800 dark:text-amber-300 flex items-start gap-2">
          <AlertTriangle className="w-3.5 h-3.5 shrink-0 mt-0.5" />
          <span>
            {isCorrupt
              ? 'Corrupted PDF font glyphs detected. Replace with the original PDF crop or correct the text before approving.'
              : option.reviewReason || 'Verify this option against the original PDF crop.'}
          </span>
        </div>
      )}

      {/* Optional Mark Verified button when flagged for review */}
      {option.needsReview && !isCorrupt && (
        <div>
          <button
            type="button"
            onClick={() => onChange({ ...option, needsReview: false, reviewReason: null })}
            className="btn-secondary text-[11px] py-1 px-2.5 min-h-[26px]"
          >
            <CheckCircle2 className="w-3 h-3" /> Mark Verified
          </button>
        </div>
      )}

      {uploadErr && <p className="text-[11px] text-danger font-medium">{uploadErr}</p>}

      {/* Ordered Content Blocks (Text & Images in exact order) */}
      <div className="space-y-2">
        {blocks.map((block, bIdx) => (
          <div
            key={bIdx}
            className="rounded-lg border border-border bg-surface p-2.5 flex items-start gap-2"
          >
            <div className="flex flex-col gap-0.5 shrink-0 pt-0.5">
              <button
                type="button"
                disabled={bIdx === 0}
                onClick={() => moveBlock(bIdx, -1)}
                className="p-0.5 rounded hover:bg-surface-alt disabled:opacity-30"
                title="Move element up"
              >
                <ArrowUp className="w-3 h-3" />
              </button>
              <button
                type="button"
                disabled={bIdx === blocks.length - 1}
                onClick={() => moveBlock(bIdx, 1)}
                className="p-0.5 rounded hover:bg-surface-alt disabled:opacity-30"
                title="Move element down"
              >
                <ArrowDown className="w-3 h-3" />
              </button>
            </div>

            <div className="flex-1 min-w-0">
              {block.type === 'image' ? (
                <div className="flex flex-wrap items-center gap-3">
                  <QuestionImage
                    src={block.url}
                    alt={block.originalName || `Option ${label} image`}
                    caption=""
                    maxHeightClass="max-h-28"
                    className="p-1"
                  />
                  <div className="flex flex-wrap items-center gap-1.5">
                    {block.pendingFile && (
                      <span className="text-[10px] font-medium px-1.5 py-0.5 rounded bg-amber-500/15 text-amber-800 dark:text-amber-300">
                        Uploads on save
                      </span>
                    )}
                    <button
                      type="button"
                      disabled={uploading}
                      onClick={() => {
                        replaceIdxRef.current = bIdx;
                        replaceImgRef.current?.click();
                      }}
                      className="btn-secondary text-[11px] py-1 px-2 min-h-[26px]"
                    >
                      <RefreshCw className="w-3 h-3" /> Replace Image
                    </button>
                    <button
                      type="button"
                      onClick={() => removeBlock(bIdx)}
                      className="btn-secondary text-[11px] py-1 px-2 min-h-[26px] text-danger border-danger/30"
                    >
                      <Trash2 className="w-3 h-3" /> Remove Image
                    </button>
                  </div>
                </div>
              ) : (
                <input
                  value={block.text || ''}
                  onChange={(e) => {
                    const next = blocks.map((b, i) => (i === bIdx ? { ...b, text: e.target.value } : b));
                    emitBlocks(next);
                  }}
                  placeholder={`Enter Option ${label} text or LaTeX math (e.g. $G(s) = \\frac{1}{s}$)`}
                  className="enterprise-input text-xs font-mono"
                />
              )}
            </div>

            {block.type === 'text' && blocks.length > 1 && (
              <button
                type="button"
                onClick={() => removeBlock(bIdx)}
                className="text-danger p-1 hover:bg-red-500/10 rounded shrink-0"
                title="Remove text block"
              >
                <Trash2 className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        ))}
      </div>

      {/* Direct Option Controls (Add Text / Add Image / Replace Image / Remove Image) */}
      <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
        <button
          type="button"
          onClick={() => emitBlocks([...blocks, { type: 'text', text: '' }])}
          className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px]"
        >
          <Plus className="w-3 h-3" /> Add Text
        </button>
        <button
          type="button"
          disabled={uploading}
          onClick={() => addImgRef.current?.click()}
          className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px] disabled:opacity-50"
        >
          <ImagePlus className="w-3 h-3" /> {uploading ? 'Uploading...' : 'Add Image'}
        </button>
        {hasAnyImage && (
          <>
            <button
              type="button"
              disabled={uploading}
              onClick={() => {
                replaceIdxRef.current = imageIndices[0];
                replaceImgRef.current?.click();
              }}
              className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px] disabled:opacity-50"
            >
              <RefreshCw className="w-3 h-3" /> Replace Image
            </button>
            <button
              type="button"
              onClick={() => removeBlock(imageIndices[imageIndices.length - 1])}
              className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px] text-danger border-danger/30"
            >
              <Trash2 className="w-3 h-3" /> Remove Image
            </button>
          </>
        )}
      </div>

    </div>
  );
}
