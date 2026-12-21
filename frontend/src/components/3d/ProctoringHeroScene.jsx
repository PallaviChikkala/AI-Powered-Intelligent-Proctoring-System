import React, { useMemo, useRef } from 'react';
import { Canvas, useFrame } from '@react-three/fiber';
import { Float, RoundedBox, Sparkles, Torus } from '@react-three/drei';
import * as THREE from 'three';
import { useTheme } from '../../context/ThemeContext';
import { WebGLGuard, useIsMobileOrLowPower, useReducedMotion } from './WebGLGuard';

function ExaminationWorkstation({ primary, secondary, accent, reducedMotion }) {
  const groupRef = useRef(null);
  const ring1Ref = useRef(null);
  const ring2Ref = useRef(null);
  const aiCoreRef = useRef(null);
  const cameraNodeRef = useRef(null);
  const shieldNodeRef = useRef(null);

  useFrame((state) => {
    const t = state.clock.getElapsedTime();
    if (groupRef.current && !reducedMotion) {
      const targetRotY = state.pointer.x * 0.22 + Math.sin(t * 0.35) * 0.06;
      const targetRotX = -state.pointer.y * 0.1 + 0.08;
      groupRef.current.rotation.y = THREE.MathUtils.lerp(groupRef.current.rotation.y, targetRotY, 0.05);
      groupRef.current.rotation.x = THREE.MathUtils.lerp(groupRef.current.rotation.x, targetRotX, 0.05);
    }
    if (ring1Ref.current && !reducedMotion) {
      ring1Ref.current.rotation.z = t * 0.28;
      ring1Ref.current.rotation.x = Math.PI / 2.4 + Math.sin(t * 0.5) * 0.08;
    }
    if (ring2Ref.current && !reducedMotion) {
      ring2Ref.current.rotation.z = -t * 0.2;
      ring2Ref.current.rotation.y = t * 0.15;
    }
    if (aiCoreRef.current && !reducedMotion) {
      aiCoreRef.current.rotation.y = t * 0.55;
      aiCoreRef.current.rotation.x = t * 0.3;
    }
    if (cameraNodeRef.current && !reducedMotion) {
      cameraNodeRef.current.position.y = 0.85 + Math.sin(t * 1.4) * 0.09;
    }
    if (shieldNodeRef.current && !reducedMotion) {
      shieldNodeRef.current.position.y = -0.35 + Math.cos(t * 1.2) * 0.08;
    }
  });

  const screenGlowMat = useMemo(
    () =>
      new THREE.MeshStandardMaterial({
        color: '#0f172a',
        emissive: primary,
        emissiveIntensity: 0.32,
        roughness: 0.2,
        metalness: 0.1
      }),
    [primary]
  );

  return (
    <group ref={groupRef} position={[0, -0.15, 0]}>
      {/* Main 3D Examination Laptop */}
      <Float speed={reducedMotion ? 0 : 1.5} rotationIntensity={0.08} floatIntensity={0.22}>
        <group rotation={[0.12, -0.22, 0]}>
          {/* Laptop Base / Keyboard Deck */}
          <RoundedBox args={[2.5, 0.1, 1.75]} radius={0.04} smoothness={4} position={[0, -0.58, 0.35]}>
            <meshStandardMaterial color="#1e293b" metalness={0.68} roughness={0.28} />
          </RoundedBox>
          {/* Keyboard Recessed Area */}
          <RoundedBox args={[2.1, 0.02, 0.95]} radius={0.02} smoothness={2} position={[0, -0.525, 0.18]}>
            <meshStandardMaterial color="#0f172a" metalness={0.4} roughness={0.6} />
          </RoundedBox>
          {/* Trackpad */}
          <RoundedBox args={[0.72, 0.015, 0.45]} radius={0.02} smoothness={2} position={[0, -0.525, 0.92]}>
            <meshStandardMaterial color="#334155" metalness={0.5} roughness={0.35} />
          </RoundedBox>

          {/* Laptop Lid / Display */}
          <group position={[0, 0.18, -0.52]} rotation={[-0.14, 0, 0]}>
            <RoundedBox args={[2.5, 1.58, 0.07]} radius={0.04} smoothness={4}>
              <meshStandardMaterial color="#1e293b" metalness={0.72} roughness={0.25} />
            </RoundedBox>

            {/* Screen Panel */}
            <mesh position={[0, 0, 0.038]} material={screenGlowMat}>
              <planeGeometry args={[2.32, 1.4]} />
            </mesh>

            {/* Screen UI Header Bar */}
            <mesh position={[0, 0.56, 0.042]}>
              <planeGeometry args={[2.22, 0.16]} />
              <meshBasicMaterial color={primary} />
            </mesh>

            {/* Screen Left: Exam Question Card */}
            <RoundedBox args={[1.38, 0.92, 0.015]} radius={0.02} position={[-0.38, -0.08, 0.046]}>
              <meshStandardMaterial color="#1e293b" emissive={primary} emissiveIntensity={0.18} />
            </RoundedBox>
            {/* Question Progress Bars on Screen */}
            <mesh position={[-0.52, 0.2, 0.056]}>
              <planeGeometry args={[0.92, 0.07]} />
              <meshBasicMaterial color={secondary} />
            </mesh>
            <mesh position={[-0.45, 0.02, 0.056]}>
              <planeGeometry args={[1.05, 0.05]} />
              <meshBasicMaterial color="#94a3b8" />
            </mesh>
            <mesh position={[-0.48, -0.14, 0.056]}>
              <planeGeometry args={[0.98, 0.05]} />
              <meshBasicMaterial color="#64748b" />
            </mesh>
            <mesh position={[-0.55, -0.34, 0.056]}>
              <planeGeometry args={[0.55, 0.12]} />
              <meshBasicMaterial color={accent} />
            </mesh>

            {/* Screen Right: Live AI Proctoring Feed */}
            <RoundedBox args={[0.72, 0.54, 0.015]} radius={0.02} position={[0.72, 0.11, 0.046]}>
              <meshStandardMaterial color="#0f172a" emissive={secondary} emissiveIntensity={0.28} />
            </RoundedBox>
            {/* Face Detection Bounding Frame */}
            <mesh position={[0.72, 0.11, 0.058]}>
              <ringGeometry args={[0.14, 0.165, 32]} />
              <meshBasicMaterial color={secondary} />
            </mesh>

            {/* Screen Right Bottom: Biometric Verified Pill */}
            <RoundedBox args={[0.72, 0.3, 0.015]} radius={0.02} position={[0.72, -0.38, 0.046]}>
              <meshStandardMaterial color="#064e3b" emissive="#10b981" emissiveIntensity={0.35} />
            </RoundedBox>

            {/* Webcam Sensor Dot */}
            <mesh position={[0, 0.72, 0.042]}>
              <circleGeometry args={[0.026, 20]} />
              <meshBasicMaterial color="#22c55e" />
            </mesh>
          </group>
        </group>
      </Float>

      {/* Orbital Biometric Scan Rings */}
      <Torus ref={ring1Ref} args={[2.05, 0.016, 16, 96]} position={[0, 0.05, 0]}>
        <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.65} roughness={0.2} />
      </Torus>
      <Torus ref={ring2Ref} args={[2.45, 0.012, 16, 96]} position={[0, 0.05, 0]} rotation={[0.5, 0.4, 0]}>
        <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.55} roughness={0.2} />
      </Torus>

      {/* Floating 3D AI Neural Core (Top Right) */}
      <group position={[1.85, 0.85, 0.3]} ref={cameraNodeRef}>
        <mesh ref={aiCoreRef}>
          <icosahedronGeometry args={[0.32, 0]} />
          <meshStandardMaterial
            color={accent}
            emissive={accent}
            emissiveIntensity={0.45}
            metalness={0.5}
            roughness={0.2}
            wireframe
          />
        </mesh>
        <mesh>
          <sphereGeometry args={[0.16, 24, 24]} />
          <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.7} />
        </mesh>
      </group>

      {/* Floating 3D Security / Proctoring Shield Node (Bottom Left) */}
      <group position={[-1.9, -0.35, 0.55]} ref={shieldNodeRef}>
        <RoundedBox args={[0.56, 0.66, 0.12]} radius={0.08} smoothness={4} rotation={[0.1, 0.35, 0]}>
          <meshStandardMaterial
            color={primary}
            emissive={primary}
            emissiveIntensity={0.35}
            metalness={0.6}
            roughness={0.2}
          />
        </RoundedBox>
        <mesh position={[0, 0, 0.08]} rotation={[0.1, 0.35, 0]}>
          <octahedronGeometry args={[0.15, 0]} />
          <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.8} />
        </mesh>
      </group>

      {/* Floating 3D Camera / Vision Node (Top Left) */}
      <Float speed={reducedMotion ? 0 : 2} floatIntensity={0.3}>
        <group position={[-1.65, 1.0, -0.1]} rotation={[0.15, 0.4, 0]}>
          <RoundedBox args={[0.48, 0.34, 0.28]} radius={0.06} smoothness={3}>
            <meshStandardMaterial color="#334155" metalness={0.75} roughness={0.25} />
          </RoundedBox>
          <mesh position={[0, 0, 0.16]} rotation={[Math.PI / 2, 0, 0]}>
            <cylinderGeometry args={[0.11, 0.13, 0.1, 24]} />
            <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.5} metalness={0.8} />
          </mesh>
        </group>
      </Float>

      {!reducedMotion && (
        <Sparkles count={36} scale={[5.2, 3.4, 3.2]} size={1.8} speed={0.35} opacity={0.55} color={secondary} />
      )}
    </group>
  );
}

function HeroFallback({ primary, secondary }) {
  return (
    <div className="relative w-full h-full flex items-center justify-center p-6">
      <div
        className="w-64 h-44 rounded-2xl border border-border/80 shadow-2xl flex flex-col items-center justify-center gap-2 glass-3d"
        style={{
          background: `linear-gradient(135deg, ${primary}22, ${secondary}22)`
        }}
      >
        <div className="w-12 h-12 rounded-xl bg-primary/20 border border-primary/40 flex items-center justify-center">
          <div className="w-4 h-4 rounded-full bg-secondary animate-pulse" />
        </div>
        <p className="text-xs font-semibold text-ink">AI Proctoring Environment</p>
        <p className="text-[11px] text-ink-muted">3D Interactive Ready</p>
      </div>
    </div>
  );
}

export default function ProctoringHeroScene({ className = '' }) {
  const { activeColors } = useTheme();
  const reducedMotion = useReducedMotion();
  const isMobile = useIsMobileOrLowPower();

  const fallback = <HeroFallback primary={activeColors.primary} secondary={activeColors.secondary} />;

  return (
    <div className={`w-full h-full min-h-[300px] sm:min-h-[380px] ${className}`}>
      <WebGLGuard fallback={fallback}>
        <Canvas
          dpr={isMobile ? [1, 1.25] : [1, 1.75]}
          camera={{ position: [0, 0.35, 5.1], fov: 40 }}
          gl={{ antialias: true, alpha: true, powerPreference: 'high-performance' }}
        >
          <ambientLight intensity={0.75} />
          <directionalLight position={[4, 6, 5]} intensity={1.35} color="#ffffff" />
          <pointLight position={[-4, 2, 3]} intensity={0.9} color={activeColors.secondary} />
          <pointLight position={[3, -2, 2]} intensity={0.75} color={activeColors.accent} />

          <ExaminationWorkstation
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
