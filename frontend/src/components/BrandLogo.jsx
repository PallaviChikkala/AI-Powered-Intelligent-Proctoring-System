import React from 'react';

/**
 * Official NEXA — NIT Andhra Pradesh branding.
 * Uses the exact uploaded NIT Andhra Pradesh logo with original aspect ratio preserved.
 */
export default function BrandLogo({
  variant = 'header', // 'header' | 'hero' | 'auth'
  className = ''
}) {
  if (variant === 'hero') {
    return (
      <div className={`inline-flex flex-col sm:flex-row items-center justify-center gap-4 sm:gap-5 text-center sm:text-left ${className}`}>
        <div className="w-20 h-20 sm:w-24 sm:h-24 rounded-full bg-white p-1.5 border border-border shadow-md shrink-0 flex items-center justify-center">
          <img
            src="/nit-andhra-pradesh-logo.jpg"
            alt="NIT Andhra Pradesh"
            className="w-full h-full object-contain rounded-full"
          />
        </div>
        <div className="min-w-0">
          <h1 className="text-4xl sm:text-5xl font-bold text-ink tracking-tight leading-tight">
            NEXA
          </h1>
          <p className="text-sm sm:text-base font-semibold text-ink mt-1">
            NIT Andhra Pradesh
          </p>
          <p className="text-xs sm:text-sm text-ink-muted mt-0.5">
            Examination and AI Monitoring Platform
          </p>
        </div>
      </div>
    );
  }

  if (variant === 'auth') {
    return (
      <div className={`flex items-center gap-3.5 ${className}`}>
        <div className="w-16 h-16 rounded-full bg-white p-1 border border-border shadow-sm shrink-0 flex items-center justify-center">
          <img
            src="/nit-andhra-pradesh-logo.jpg"
            alt="NIT Andhra Pradesh"
            className="w-full h-full object-contain rounded-full"
          />
        </div>
        <div className="min-w-0 text-left">
          <p className="text-2xl font-bold text-ink tracking-tight leading-tight">
            NEXA
          </p>
          <p className="text-xs font-semibold text-ink mt-0.5 leading-snug">
            NIT Andhra Pradesh
          </p>
          <p className="text-[11px] text-ink-muted leading-snug">
            Examination and AI Monitoring Platform
          </p>
        </div>
      </div>
    );
  }

  // Default: compact crisp top header variant (works on light & dark navbars)
  return (
    <div className={`flex items-center gap-2.5 min-w-0 ${className}`}>
      <div className="w-9 h-9 sm:w-10 sm:h-10 rounded-full bg-white p-0.5 border border-white/40 shadow-sm shrink-0 flex items-center justify-center">
        <img
          src="/nit-andhra-pradesh-logo.jpg"
          alt="NIT Andhra Pradesh"
          className="w-full h-full object-contain rounded-full"
        />
      </div>
      <div className="min-w-0 leading-tight">
        <span className="block text-sm sm:text-base font-bold tracking-tight truncate">
          NEXA
        </span>
        <span className="block text-[10px] sm:text-[11px] font-medium opacity-85 truncate max-w-[180px] sm:max-w-none">
          NIT Andhra Pradesh
        </span>
      </div>
    </div>
  );
}
