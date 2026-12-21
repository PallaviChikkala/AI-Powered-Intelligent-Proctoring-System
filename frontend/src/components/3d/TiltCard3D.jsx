import React, { useRef, useState } from 'react';
import { useIsMobileOrLowPower, useReducedMotion } from './WebGLGuard';

/**
 * Interactive 3D perspective card with smooth mouse-tracking tilt and specular glare.
 * Automatically disables heavy tilt on mobile/touch or when prefers-reduced-motion is enabled.
 */
export default function TiltCard3D({
  children,
  className = '',
  maxTilt = 6,
  scale = 1.012,
  glare = true,
  onClick,
  as: Component = 'div',
  ...rest
}) {
  const cardRef = useRef(null);
  const reducedMotion = useReducedMotion();
  const isMobile = useIsMobileOrLowPower();
  const [transform, setTransform] = useState('');
  const [glarePos, setGlarePos] = useState({ x: 50, y: 50, opacity: 0 });

  const disabled = reducedMotion || isMobile;

  const handleMouseMove = (e) => {
    if (disabled || !cardRef.current) return;
    const rect = cardRef.current.getBoundingClientRect();
    const px = (e.clientX - rect.left) / rect.width;
    const py = (e.clientY - rect.top) / rect.height;
    const rotateY = (px - 0.5) * maxTilt * 2;
    const rotateX = (0.5 - py) * maxTilt * 2;

    setTransform(
      `perspective(1000px) rotateX(${rotateX.toFixed(2)}deg) rotateY(${rotateY.toFixed(2)}deg) scale3d(${scale}, ${scale}, ${scale})`
    );
    if (glare) {
      setGlarePos({ x: px * 100, y: py * 100, opacity: 0.14 });
    }
  };

  const handleMouseLeave = () => {
    setTransform('');
    if (glare) {
      setGlarePos((prev) => ({ ...prev, opacity: 0 }));
    }
  };

  return (
    <Component
      ref={cardRef}
      onClick={onClick}
      onMouseMove={handleMouseMove}
      onMouseLeave={handleMouseLeave}
      style={{
        transform: transform || 'perspective(1000px) rotateX(0deg) rotateY(0deg) scale3d(1, 1, 1)',
        transition: transform
          ? 'transform 90ms cubic-bezier(0.22, 1, 0.36, 1)'
          : 'transform 320ms cubic-bezier(0.22, 1, 0.36, 1)'
      }}
      className={`relative enterprise-card preserve-3d overflow-hidden ${className}`}
      {...rest}
    >
      {glare && !disabled && (
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 z-10 transition-opacity duration-200"
          style={{
            opacity: glarePos.opacity,
            background: `radial-gradient(circle 220px at ${glarePos.x}% ${glarePos.y}%, rgba(255,255,255,0.65), transparent 70%)`
          }}
        />
      )}
      {children}
    </Component>
  );
}
