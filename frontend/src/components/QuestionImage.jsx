import React, { useEffect, useState } from 'react';
import { ImageOff, Maximize2, X } from 'lucide-react';
import { api } from '../api/client';

/**
 * Renders a question image while preserving aspect ratio and authenticating
 * requests via the app's Axios client (works with both cookie and tab Bearer tokens).
 * Also supports local blob:/data: preview URLs directly before upload.
 */
export default function QuestionImage({
  src,
  alt = 'Question diagram',
  className = '',
  maxHeightClass = 'max-h-[360px]',
  allowZoom = true,
  caption = ''
}) {
  const [resolvedUrl, setResolvedUrl] = useState(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [zoomed, setZoomed] = useState(false);

  useEffect(() => {
    if (!src) {
      setResolvedUrl(null);
      setFailed(false);
      setLoading(false);
      return;
    }

    if (src.startsWith('blob:') || src.startsWith('data:')) {
      setResolvedUrl(src);
      setFailed(false);
      setLoading(false);
      return;
    }

    let cancelled = false;
    let objectUrl = null;

    // Axios client has baseURL '/api', so strip leading '/api' when fetching protected API endpoints.
    const requestPath = src.startsWith('/api/') ? src.slice(4) : src;

    setLoading(true);
    setFailed(false);

    api
      .get(requestPath, { responseType: 'blob' })
      .then((res) => {
        if (cancelled) return;
        objectUrl = URL.createObjectURL(res.data);
        setResolvedUrl(objectUrl);
      })
      .catch(() => {
        if (cancelled) return;
        setFailed(true);
        setResolvedUrl(null);
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
    };
  }, [src]);

  useEffect(() => {
    if (!zoomed) return;
    const onKeyDown = (e) => {
      if (e.key === 'Escape') setZoomed(false);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [zoomed]);

  if (!src) return null;

  return (
    <>
      <figure
        className={`rounded-xl border border-border bg-white/95 dark:bg-slate-900/70 p-2.5 inline-block max-w-full ${className}`}
      >
        {loading ? (
          <div className="h-32 w-56 max-w-full rounded-lg bg-surface-alt animate-pulse flex items-center justify-center text-xs text-ink-muted">
            Loading image...
          </div>
        ) : failed || !resolvedUrl ? (
          <div className="h-24 px-4 rounded-lg bg-surface-alt flex items-center gap-2 text-xs text-ink-muted">
            <ImageOff className="w-4 h-4 shrink-0" />
            <span>Unable to load question image</span>
          </div>
        ) : (
          <div className="relative group inline-block max-w-full">
            <img
              src={resolvedUrl}
              alt={alt}
              onClick={allowZoom ? () => setZoomed(true) : undefined}
              className={`block ${maxHeightClass} w-auto max-w-full h-auto object-contain rounded-lg mx-auto ${
                allowZoom ? 'cursor-zoom-in' : ''
              }`}
            />
            {allowZoom && (
              <button
                type="button"
                onClick={() => setZoomed(true)}
                title="Inspect full size"
                className="absolute top-2 right-2 p-1.5 rounded-lg bg-black/60 text-white opacity-80 sm:opacity-0 sm:group-hover:opacity-100 transition hover:bg-black/80"
              >
                <Maximize2 className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        )}
        {caption && (
          <figcaption className="mt-1.5 text-[11px] text-ink-muted truncate max-w-full text-center">
            {caption}
          </figcaption>
        )}
      </figure>

      {zoomed && resolvedUrl && (
        <div
          className="fixed inset-0 z-[100] bg-black/80 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setZoomed(false)}
          role="dialog"
          aria-modal="true"
          aria-label="Question image zoom view"
        >
          <div
            className="relative max-w-[95vw] max-h-[92vh] bg-white dark:bg-slate-950 rounded-2xl p-3 shadow-2xl border border-white/15"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => setZoomed(false)}
              className="absolute -top-3 -right-3 w-8 h-8 rounded-full bg-slate-900 text-white border border-white/20 flex items-center justify-center hover:bg-slate-800 shadow-lg"
              aria-label="Close zoom preview"
            >
              <X className="w-4 h-4" />
            </button>
            <img
              src={resolvedUrl}
              alt={alt}
              className="max-w-[90vw] max-h-[84vh] w-auto h-auto object-contain rounded-lg"
            />
            {caption && (
              <p className="mt-2 text-center text-xs text-ink-muted">{caption}</p>
            )}
          </div>
        </div>
      )}
    </>
  );
}
