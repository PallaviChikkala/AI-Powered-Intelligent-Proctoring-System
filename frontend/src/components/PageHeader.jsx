import React from 'react';

export default function PageHeader({ eyebrow, title, description, actions }) {
  return (
    <div className="enterprise-card px-5 py-4 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
      <div className="min-w-0">
        {eyebrow && (
          <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
            {eyebrow}
          </p>
        )}
        <h2 className="text-lg sm:text-xl font-bold text-ink tracking-tight mt-0.5">
          {title}
        </h2>
        {description && (
          <p className="text-xs sm:text-sm text-ink-muted mt-0.5 max-w-3xl">
            {description}
          </p>
        )}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2 shrink-0">{actions}</div>}
    </div>
  );
}
