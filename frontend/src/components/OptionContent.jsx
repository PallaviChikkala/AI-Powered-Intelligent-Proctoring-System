import React from 'react';
import MathText from './MathText';
import QuestionImage from './QuestionImage';

const ALLOWED_OPT_IMG_EXTS = ['png', 'jpg', 'jpeg', 'webp'];
const ALLOWED_OPT_IMG_MIMES = ['image/png', 'image/jpeg', 'image/jpg', 'image/webp'];
const MAX_OPT_IMG_BYTES = 5 * 1024 * 1024;

export function validateOptionImageFile(file) {
  if (!file) return 'No file selected.';
  const name = file.name || '';
  const ext = name.includes('.') ? name.split('.').pop().toLowerCase() : '';
  const mime = (file.type || '').toLowerCase();
  if (!ALLOWED_OPT_IMG_EXTS.includes(ext) || (mime && !ALLOWED_OPT_IMG_MIMES.includes(mime))) {
    return 'Only PNG, JPG, JPEG, and WebP images are supported.';
  }
  if (file.size === 0) return 'Selected image file is empty.';
  if (file.size > MAX_OPT_IMG_BYTES) return 'Image file size must be 5 MB or smaller.';
  return null;
}

/**
 * Returns true if an option contains any non-blank text or image content.
 */
export function optionHasContent(opt) {
  if (!opt) return false;
  if (typeof opt.optionText === 'string' && opt.optionText.trim().length > 0) return true;
  if (opt.imageUrl) return true;
  if (Array.isArray(opt.contentBlocks)) {
    return opt.contentBlocks.some(
      (b) =>
        b &&
        ((b.type === 'image' && Boolean(b.url)) ||
          (b.type === 'text' && typeof b.text === 'string' && b.text.trim().length > 0))
    );
  }
  return false;
}

/**
 * Detects replacement characters, missing-glyph tofu boxes, or Private Use Area
 * characters caused by corrupted PDF math font encodings.
 */
export function hasCorruptedGlyphs(text) {
  if (!text || typeof text !== 'string') return false;
  return /[\ufffd\u239b-\u23b3\u25a0-\u25ff\ue000-\uf8ff\x00-\x08\x0b\x0c\x0e-\x1f\x7f-\x9f]/.test(text);
}

/**
 * Consistently renders an MCQ/objective option supporting:
 *  - Text only (with KaTeX math rendering)
 *  - Image only
 *  - Ordered mixed text + image blocks (e.g., text -> image -> text -> image)
 * Preserves aspect ratio and prevents horizontal overflow.
 */
export default function OptionContent({
  option,
  maxImageHeightClass = 'max-h-36',
  allowZoom = true,
  className = ''
}) {
  if (!option) return null;

  const blocks =
    Array.isArray(option.contentBlocks) && option.contentBlocks.length > 0
      ? option.contentBlocks
      : [
          ...(option.optionText ? [{ type: 'text', text: option.optionText }] : []),
          ...(option.imageUrl ? [{ type: 'image', url: option.imageUrl, originalName: '' }] : [])
        ];

  if (blocks.length === 0) {
    return <span className={`italic text-ink-muted text-xs ${className}`}>(Empty option)</span>;
  }

  return (
    <div className={`flex flex-wrap items-center gap-2 min-w-0 max-w-full overflow-x-auto ${className}`}>
      {blocks.map((block, idx) => {
        if (!block) return null;
        if (block.type === 'image' && block.url) {
          return (
            <span
              key={`img-${idx}-${block.url}`}
              className="inline-block max-w-full align-middle"
              onClick={(e) => {
                // Prevent clicking the zoom button on an exam option from toggling the radio/checkbox unexpectedly
                if (e.target.closest('button')) {
                  e.stopPropagation();
                }
              }}
            >
              <QuestionImage
                src={block.url}
                alt={`Option ${option.optionLabel || ''} figure ${idx + 1}`}
                maxHeightClass={maxImageHeightClass}
                allowZoom={allowZoom}
                className="p-1.5"
              />
            </span>
          );
        }
        if (block.type === 'text' && block.text) {
          return (
            <span key={`txt-${idx}`} className="min-w-0 max-w-full break-words">
              <MathText text={block.text} inline />
            </span>
          );
        }
        return null;
      })}
    </div>
  );
}
