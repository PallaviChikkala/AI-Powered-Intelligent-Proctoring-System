import React from 'react';
import { motion } from 'framer-motion';
import { useReducedMotion } from './WebGLGuard';

/**
 * Smooth 3D perspective entrance wrapper for sections and cards.
 */
export default function SectionReveal3D({ children, className = '', delay = 0 }) {
  const reducedMotion = useReducedMotion();

  if (reducedMotion) {
    return <div className={className}>{children}</div>;
  }

  return (
    <motion.div
      initial={{ opacity: 0, y: 16, rotateX: 4 }}
      whileInView={{ opacity: 1, y: 0, rotateX: 0 }}
      viewport={{ once: true, amount: 0.08 }}
      transition={{
        duration: 0.42,
        delay,
        ease: [0.22, 1, 0.36, 1]
      }}
      style={{ transformPerspective: 1200 }}
      className={className}
    >
      {children}
    </motion.div>
  );
}
