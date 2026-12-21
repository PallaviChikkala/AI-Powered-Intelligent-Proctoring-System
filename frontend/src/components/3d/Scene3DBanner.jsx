import React, { Suspense, lazy } from 'react';

const PageEnvironment3D = lazy(() => import('./PageEnvironment3D'));

/**
 * Prominent 3D Environment Banner rendered on every Student and Admin page.
 */
export default function Scene3DBanner({
  scene,
  badge = 'Interactive 3D Environment',
  title,
  subtitle,
  children,
  heightClass = 'h-[220px] sm:h-[260px]'
}) {
  return (
    <section className="relative rounded-2xl border border-border glass-3d overflow-hidden">
      <div className="grid grid-cols-1 lg:grid-cols-12 items-center">
        {(title || subtitle || children) && (
          <div className="lg:col-span-5 p-5 sm:p-6 space-y-2.5 z-10">
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-primary/10 text-primary text-[11px] font-semibold uppercase tracking-wider">
              <span className="w-1.5 h-1.5 rounded-full bg-secondary animate-pulse" />
              {badge}
            </span>
            {title && <h3 className="text-lg sm:text-xl font-bold text-ink tracking-tight">{title}</h3>}
            {subtitle && <p className="text-xs sm:text-sm text-ink-muted leading-relaxed">{subtitle}</p>}
            {children && <div className="pt-1">{children}</div>}
          </div>
        )}

        <div className={`${title || subtitle || children ? 'lg:col-span-7' : 'lg:col-span-12'} relative`}>
          <Suspense
            fallback={
              <div className={`w-full ${heightClass} flex items-center justify-center text-xs text-ink-muted`}>
                Loading 3D Scene...
              </div>
            }
          >
            <PageEnvironment3D scene={scene} className={heightClass} />
          </Suspense>
          <div className="pointer-events-none absolute bottom-2.5 right-3 px-2.5 py-1 rounded-md glass-3d text-[10px] font-medium text-ink-muted">
            Drag or move cursor to explore 3D scene
          </div>
        </div>
      </div>
    </section>
  );
}
