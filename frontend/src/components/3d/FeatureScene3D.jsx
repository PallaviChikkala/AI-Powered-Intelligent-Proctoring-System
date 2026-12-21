import React, { useRef } from 'react';
import { Canvas, useFrame } from '@react-three/fiber';
import { Float, RoundedBox, Torus } from '@react-three/drei';
import { useTheme } from '../../context/ThemeContext';
import { WebGLGuard, useIsMobileOrLowPower, useReducedMotion } from './WebGLGuard';

function VariantMesh({ variant, primary, secondary, accent, reducedMotion }) {
  const ref = useRef(null);

  useFrame((state) => {
    if (!ref.current || reducedMotion) return;
    const t = state.clock.getElapsedTime();
    ref.current.rotation.y = t * 0.45;
    ref.current.rotation.x = Math.sin(t * 0.4) * 0.16;
  });

  return (
    <Float speed={reducedMotion ? 0 : 1.8} floatIntensity={0.25} rotationIntensity={0.15}>
      <group ref={ref}>
        {variant === 'ai-brain' && (
          <>
            <mesh>
              <icosahedronGeometry args={[0.85, 1]} />
              <meshStandardMaterial
                color={accent}
                emissive={accent}
                emissiveIntensity={0.35}
                wireframe
              />
            </mesh>
            <mesh>
              <octahedronGeometry args={[0.45, 0]} />
              <meshStandardMaterial
                color={secondary}
                emissive={secondary}
                emissiveIntensity={0.55}
                metalness={0.5}
                roughness={0.2}
              />
            </mesh>
            <Torus args={[1.15, 0.025, 12, 48]} rotation={[Math.PI / 3, 0.3, 0]}>
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.5} />
            </Torus>
          </>
        )}

        {variant === 'camera-shield' && (
          <>
            <RoundedBox args={[1.15, 0.85, 0.55]} radius={0.12} smoothness={4}>
              <meshStandardMaterial color="#1e293b" metalness={0.75} roughness={0.25} />
            </RoundedBox>
            <mesh position={[0, 0, 0.36]} rotation={[Math.PI / 2, 0, 0]}>
              <cylinderGeometry args={[0.26, 0.3, 0.2, 24]} />
              <meshStandardMaterial
                color={secondary}
                emissive={secondary}
                emissiveIntensity={0.45}
                metalness={0.7}
                roughness={0.2}
              />
            </mesh>
            <Torus args={[1.1, 0.025, 12, 48]} rotation={[0.4, 0.2, 0]}>
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.5} />
            </Torus>
          </>
        )}

        {variant === 'analytics-orb' && (
          <>
            <mesh position={[-0.45, -0.25, 0]}>
              <boxGeometry args={[0.28, 0.65, 0.28]} />
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.3} />
            </mesh>
            <mesh position={[0, -0.05, 0]}>
              <boxGeometry args={[0.28, 1.05, 0.28]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.35} />
            </mesh>
            <mesh position={[0.45, 0.12, 0]}>
              <boxGeometry args={[0.28, 1.4, 0.28]} />
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.4} />
            </mesh>
          </>
        )}

        {variant === 'exam-cube' && (
          <>
            <RoundedBox args={[1.05, 1.05, 1.05]} radius={0.14} smoothness={4}>
              <meshStandardMaterial
                color={primary}
                emissive={primary}
                emissiveIntensity={0.28}
                metalness={0.55}
                roughness={0.25}
              />
            </RoundedBox>
            <Torus args={[1.05, 0.03, 12, 48]} rotation={[Math.PI / 2.5, 0.4, 0]}>
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
            </Torus>
          </>
        )}
      </group>
    </Float>
  );
}

export default function FeatureScene3D({ variant = 'ai-brain', className = 'w-28 h-28' }) {
  const { activeColors } = useTheme();
  const reducedMotion = useReducedMotion();
  const isMobile = useIsMobileOrLowPower();

  // On small mobile screens, render a crisp CSS 3D badge instead of spinning up extra WebGL contexts
  if (isMobile) {
    return (
      <div
        className={`${className} rounded-2xl border border-border flex items-center justify-center glass-3d`}
        aria-hidden="true"
      >
        <div
          className="w-8 h-8 rounded-xl shadow-inner"
          style={{
            background: `linear-gradient(135deg, ${activeColors.primary}, ${activeColors.secondary})`
          }}
        />
      </div>
    );
  }

  return (
    <div className={className} aria-hidden="true">
      <WebGLGuard fallback={null}>
        <Canvas
          dpr={[1, 1.5]}
          camera={{ position: [0, 0, 3.3], fov: 38 }}
          gl={{ antialias: true, alpha: true }}
        >
          <ambientLight intensity={0.85} />
          <directionalLight position={[3, 4, 4]} intensity={1.2} />
          <pointLight position={[-3, -2, 3]} intensity={0.7} color={activeColors.secondary} />
          <VariantMesh
            variant={variant}
            primary={activeColors.primary}
            secondary={activeColors.secondary}
            accent={activeColors.accent}
            reducedMotion={reducedMotion}
          />
        </Canvas>
      </WebGLGuard>
    </div>
  );
}
