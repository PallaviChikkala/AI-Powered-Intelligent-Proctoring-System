import React, { useRef } from 'react';
import { Canvas, useFrame } from '@react-three/fiber';
import { Float, OrbitControls, RoundedBox, Sparkles, Torus } from '@react-three/drei';
import * as THREE from 'three';
import { useTheme } from '../../context/ThemeContext';
import { WebGLGuard, useIsMobileOrLowPower, useReducedMotion } from './WebGLGuard';

function InteractiveRig({ children, reducedMotion }) {
  const ref = useRef(null);
  useFrame((state) => {
    if (!ref.current || reducedMotion) return;
    const t = state.clock.getElapsedTime();
    ref.current.rotation.y = THREE.MathUtils.lerp(
      ref.current.rotation.y,
      state.pointer.x * 0.25 + Math.sin(t * 0.3) * 0.08,
      0.05
    );
    ref.current.rotation.x = THREE.MathUtils.lerp(
      ref.current.rotation.x,
      -state.pointer.y * 0.12 + 0.08,
      0.05
    );
  });
  return <group ref={ref}>{children}</group>;
}

function SceneContent({ scene, primary, secondary, accent, reducedMotion }) {
  const rotRef = useRef(null);
  useFrame((state) => {
    if (!rotRef.current || reducedMotion) return;
    rotRef.current.rotation.y = state.clock.getElapsedTime() * 0.35;
  });

  switch (scene) {
    case 'student-dashboard':
      return (
        <group>
          <Float speed={1.5} floatIntensity={0.25}>
            {/* 3D Academic Pedestal & Cap */}
            <RoundedBox args={[1.6, 0.14, 1.6]} radius={0.04} position={[0, 0.35, 0]} rotation={[0.1, 0.4, 0]}>
              <meshStandardMaterial color={primary} metalness={0.5} roughness={0.25} />
            </RoundedBox>
            <mesh position={[0, 0.05, 0]}>
              <cylinderGeometry args={[0.55, 0.65, 0.5, 24]} />
              <meshStandardMaterial color="#1e293b" metalness={0.6} roughness={0.3} />
            </mesh>
            {/* Floating Exam Tablets */}
            <RoundedBox args={[0.7, 0.9, 0.06]} radius={0.03} position={[-1.5, 0.1, 0.3]} rotation={[0.1, 0.4, -0.1]}>
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.25} />
            </RoundedBox>
            <RoundedBox args={[0.7, 0.9, 0.06]} radius={0.03} position={[1.5, 0.15, 0.2]} rotation={[-0.1, -0.4, 0.1]}>
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.25} />
            </RoundedBox>
          </Float>
          <Torus args={[2.1, 0.02, 16, 80]} rotation={[Math.PI / 2.3, 0, 0]}>
            <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
          </Torus>
        </group>
      );

    case 'student-exams':
      return (
        <group>
          <Float speed={1.5} floatIntensity={0.22}>
            {/* 3D Exam Laptop */}
            <RoundedBox args={[2.2, 0.08, 1.4]} radius={0.04} position={[0, -0.45, 0.3]}>
              <meshStandardMaterial color="#1e293b" metalness={0.7} roughness={0.25} />
            </RoundedBox>
            <group position={[0, 0.25, -0.4]} rotation={[-0.12, 0, 0]}>
              <RoundedBox args={[2.2, 1.35, 0.06]} radius={0.04}>
                <meshStandardMaterial color="#1e293b" metalness={0.7} roughness={0.25} />
              </RoundedBox>
              <mesh position={[0, 0, 0.035]}>
                <planeGeometry args={[2.0, 1.18]} />
                <meshStandardMaterial color="#0f172a" emissive={primary} emissiveIntensity={0.35} />
              </mesh>
            </group>
            {/* Floating Exam Sheets */}
            <RoundedBox args={[0.55, 0.72, 0.03]} radius={0.02} position={[-1.6, 0.3, 0.2]} rotation={[0.1, 0.3, 0.1]}>
              <meshStandardMaterial color="#f8fafc" emissive={secondary} emissiveIntensity={0.15} />
            </RoundedBox>
            <RoundedBox args={[0.55, 0.72, 0.03]} radius={0.02} position={[1.6, 0.2, 0.2]} rotation={[-0.1, -0.3, -0.1]}>
              <meshStandardMaterial color="#f8fafc" emissive={accent} emissiveIntensity={0.15} />
            </RoundedBox>
          </Float>
        </group>
      );

    case 'student-history':
      return (
        <group>
          {/* 3D Spatial Timeline Rail */}
          <mesh rotation={[0, 0, Math.PI / 2]}>
            <cylinderGeometry args={[0.04, 0.04, 4.2, 16]} />
            <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.5} />
          </mesh>
          {[-1.5, -0.5, 0.5, 1.5].map((x, i) => (
            <Float key={x} speed={1.5 + i * 0.2} floatIntensity={0.2}>
              <mesh position={[x, 0, 0]}>
                <sphereGeometry args={[0.22, 24, 24]} />
                <meshStandardMaterial
                  color={i % 2 === 0 ? secondary : accent}
                  emissive={i % 2 === 0 ? secondary : accent}
                  emissiveIntensity={0.45}
                />
              </mesh>
              <RoundedBox args={[0.55, 0.7, 0.06]} radius={0.03} position={[x, i % 2 === 0 ? 0.65 : -0.65, 0]}>
                <meshStandardMaterial color="#1e293b" emissive={primary} emissiveIntensity={0.2} />
              </RoundedBox>
            </Float>
          ))}
        </group>
      );

    case 'student-results':
    case 'admin-results':
      return (
        <group>
          <Float speed={1.4} floatIntensity={0.2}>
            {/* 3D Performance Bar Chart */}
            {[
              { x: -1.1, h: 0.8, c: primary },
              { x: -0.4, h: 1.35, c: secondary },
              { x: 0.3, h: 1.75, c: accent },
              { x: 1.0, h: 1.15, c: primary }
            ].map((b, i) => (
              <RoundedBox key={i} args={[0.42, b.h, 0.42]} radius={0.05} position={[b.x, b.h / 2 - 0.7, 0]}>
                <meshStandardMaterial color={b.c} emissive={b.c} emissiveIntensity={0.3} metalness={0.4} roughness={0.25} />
              </RoundedBox>
            ))}
            {/* Floating Achievement Octahedron */}
            <mesh ref={rotRef} position={[0.3, 1.35, 0]}>
              <octahedronGeometry args={[0.32, 0]} />
              <meshStandardMaterial color="#f59e0b" emissive="#f59e0b" emissiveIntensity={0.6} metalness={0.7} />
            </mesh>
          </Float>
        </group>
      );

    case 'student-notifications':
    case 'admin-notifications':
      return (
        <group>
          <Float speed={1.8} floatIntensity={0.3}>
            {/* 3D Notification Bell / Beacon */}
            <mesh position={[0, 0.15, 0]}>
              <coneGeometry args={[0.65, 0.9, 32]} />
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.35} metalness={0.5} />
            </mesh>
            <mesh position={[0, -0.35, 0]}>
              <sphereGeometry args={[0.18, 24, 24]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
            </mesh>
          </Float>
          <Torus args={[1.35, 0.02, 16, 64]} rotation={[Math.PI / 2, 0, 0]}>
            <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
          </Torus>
          <Torus args={[1.85, 0.015, 16, 64]} rotation={[Math.PI / 2, 0, 0]}>
            <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.5} />
          </Torus>
        </group>
      );

    case 'student-profile':
    case 'admin-students':
      return (
        <group>
          <Float speed={1.5} floatIntensity={0.25}>
            {/* 3D Student ID Card */}
            <RoundedBox args={[2.1, 1.3, 0.08]} radius={0.08} rotation={[0.05, -0.2, 0]}>
              <meshStandardMaterial color="#1e293b" emissive={primary} emissiveIntensity={0.2} metalness={0.6} roughness={0.25} />
            </RoundedBox>
            {/* Avatar / Biometric Node */}
            <mesh position={[-0.55, 0.05, 0.06]}>
              <cylinderGeometry args={[0.32, 0.32, 0.05, 32]} rotation={[Math.PI / 2, 0, 0]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.5} />
            </mesh>
            {/* Info Bars */}
            <mesh position={[0.35, 0.25, 0.06]}>
              <boxGeometry args={[0.85, 0.12, 0.02]} />
              <meshBasicMaterial color={accent} />
            </mesh>
            <mesh position={[0.35, 0, 0.06]}>
              <boxGeometry args={[0.85, 0.08, 0.02]} />
              <meshBasicMaterial color="#94a3b8" />
            </mesh>
          </Float>
        </group>
      );

    case 'settings':
      return (
        <group>
          <Float speed={1.6} floatIntensity={0.25}>
            {/* 3D Theme Palette Spheres & Prism */}
            <mesh ref={rotRef}>
              <icosahedronGeometry args={[0.75, 1]} />
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.35} metalness={0.5} roughness={0.2} />
            </mesh>
            <mesh position={[-1.4, 0.3, 0.2]}>
              <sphereGeometry args={[0.32, 24, 24]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.5} />
            </mesh>
            <mesh position={[1.4, -0.2, 0.2]}>
              <sphereGeometry args={[0.32, 24, 24]} />
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.5} />
            </mesh>
          </Float>
        </group>
      );

    case 'admin-questions':
    case 'admin-ai':
      return (
        <group>
          <Float speed={1.7} floatIntensity={0.25}>
            {/* Central AI Neural Core */}
            <mesh ref={rotRef}>
              <icosahedronGeometry args={[0.85, 1]} />
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.4} wireframe />
            </mesh>
            <mesh>
              <octahedronGeometry args={[0.45, 0]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.65} />
            </mesh>
            {/* Floating Document / Question Cards */}
            <RoundedBox args={[0.6, 0.8, 0.05]} radius={0.03} position={[-1.55, 0.2, 0.2]} rotation={[0.1, 0.35, 0]}>
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.25} />
            </RoundedBox>
            <RoundedBox args={[0.6, 0.8, 0.05]} radius={0.03} position={[1.55, -0.15, 0.2]} rotation={[-0.1, -0.35, 0]}>
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.25} />
            </RoundedBox>
          </Float>
        </group>
      );

    case 'admin-monitoring':
    case 'admin-violations':
      return (
        <group>
          <Float speed={1.5} floatIntensity={0.2}>
            {/* 3D Surveillance Camera / Security Shield */}
            <RoundedBox args={[1.1, 0.75, 0.65]} radius={0.12}>
              <meshStandardMaterial color="#1e293b" metalness={0.75} roughness={0.25} />
            </RoundedBox>
            <mesh position={[0, 0, 0.42]} rotation={[Math.PI / 2, 0, 0]}>
              <cylinderGeometry args={[0.26, 0.3, 0.22, 32]} />
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.55} metalness={0.8} />
            </mesh>
            {/* Side Monitoring Screens */}
            <RoundedBox args={[0.85, 0.6, 0.05]} radius={0.03} position={[-1.55, 0.1, 0]} rotation={[0, 0.35, 0]}>
              <meshStandardMaterial color="#0f172a" emissive={primary} emissiveIntensity={0.35} />
            </RoundedBox>
            <RoundedBox args={[0.85, 0.6, 0.05]} radius={0.03} position={[1.55, 0.1, 0]} rotation={[0, -0.35, 0]}>
              <meshStandardMaterial color="#0f172a" emissive={accent} emissiveIntensity={0.35} />
            </RoundedBox>
          </Float>
          <Torus args={[1.95, 0.02, 16, 80]} rotation={[Math.PI / 2.2, 0, 0]}>
            <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
          </Torus>
        </group>
      );

    default:
      // admin-dashboard, admin-exams
      return (
        <group>
          <Float speed={1.5} floatIntensity={0.22}>
            <RoundedBox args={[1.3, 1.3, 1.3]} radius={0.14} ref={rotRef}>
              <meshStandardMaterial color={primary} emissive={primary} emissiveIntensity={0.28} metalness={0.55} roughness={0.25} />
            </RoundedBox>
            <Torus args={[1.65, 0.025, 16, 72]} rotation={[Math.PI / 2.4, 0.3, 0]}>
              <meshStandardMaterial color={secondary} emissive={secondary} emissiveIntensity={0.6} />
            </Torus>
            <Torus args={[2.05, 0.02, 16, 72]} rotation={[-Math.PI / 3, 0.4, 0]}>
              <meshStandardMaterial color={accent} emissive={accent} emissiveIntensity={0.5} />
            </Torus>
          </Float>
        </group>
      );
  }
}

export default function PageEnvironment3D({ scene = 'admin-dashboard', className = 'h-[240px] sm:h-[280px]' }) {
  const { activeColors } = useTheme();
  const reducedMotion = useReducedMotion();
  const isMobile = useIsMobileOrLowPower();

  const fallback = (
    <div
      className={`w-full ${className} rounded-2xl border border-border glass-3d flex items-center justify-center`}
      style={{
        background: `linear-gradient(135deg, ${activeColors.primary}18, ${activeColors.secondary}18)`
      }}
    >
      <span className="text-xs font-medium text-ink-muted">Interactive 3D Environment</span>
    </div>
  );

  return (
    <div className={`w-full ${className}`}>
      <WebGLGuard fallback={fallback}>
        <Canvas
          dpr={isMobile ? [1, 1.25] : [1, 1.75]}
          camera={{ position: [0, 0.3, 4.6], fov: 40 }}
          gl={{ antialias: true, alpha: true }}
        >
          <ambientLight intensity={0.8} />
          <directionalLight position={[4, 6, 5]} intensity={1.3} />
          <pointLight position={[-4, 2, 3]} intensity={0.85} color={activeColors.secondary} />
          <pointLight position={[3, -2, 2]} intensity={0.75} color={activeColors.accent} />

          <InteractiveRig reducedMotion={reducedMotion}>
            <SceneContent
              scene={scene}
              primary={activeColors.primary}
              secondary={activeColors.secondary}
              accent={activeColors.accent}
              reducedMotion={reducedMotion}
            />
            {!reducedMotion && (
              <Sparkles count={28} scale={[5, 3, 3]} size={1.6} speed={0.3} opacity={0.45} color={activeColors.secondary} />
            )}
          </InteractiveRig>
          <OrbitControls enableZoom={false} enablePan={false} autoRotate={false} />
        </Canvas>
      </WebGLGuard>
    </div>
  );
}
