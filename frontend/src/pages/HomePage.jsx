import React, { Suspense, lazy } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  ArrowRight,
  Award,
  BookOpen,
  Camera,
  CheckCircle2,
  ClipboardList,
  Cpu,
  Eye,
  GraduationCap,
  Layers,
  Lock,
  Palette,
  ShieldCheck,
  Sparkles,
  Users
} from 'lucide-react';
import TiltCard3D from '../components/3d/TiltCard3D';
import SectionReveal3D from '../components/3d/SectionReveal3D';
import { useTheme } from '../context/ThemeContext';

const ProctoringHeroScene = lazy(() => import('../components/3d/ProctoringHeroScene'));

const CAPABILITIES = [
  {
    title: 'AI Vision & Biometric Proctoring',
    desc: 'Continuous face detection, head-pose tracking, multi-person alerts, and mobile phone recognition via isolated AI integration.',
    icon: Eye,
    tone: 'text-primary bg-primary/10'
  },
  {
    title: '5-Step Examination Readiness',
    desc: 'College ID OCR verification, live webcam check, microphone level calibration, and full-screen capture before exam entry.',
    icon: Camera,
    tone: 'text-secondary bg-secondary/10'
  },
  {
    title: 'AI Question Generator & Diagrams',
    desc: 'Upload PDF/DOCX study materials or Google Drive links to generate Easy, Medium, and Hard MCQs with officer approval.',
    icon: Sparkles,
    tone: 'text-accent bg-accent/10'
  },
  {
    title: 'Live WebSocket Telemetry',
    desc: 'Placement officers monitor active candidates in real time with hardware health indicators, risk scoring, and evidence logs.',
    icon: Activity,
    tone: 'text-secondary bg-secondary/10'
  },
  {
    title: 'Distraction-Free Exam Runner',
    desc: 'Server-validated countdown timer, auto-saving responses, question review palette, and duplicate-submission protection.',
    icon: ClipboardList,
    tone: 'text-primary bg-primary/10'
  },
  {
    title: '12+ Institutional Theme Studio',
    desc: 'Full Light/Dark mode, 12 curated university palettes, and live HEX token customization across every portal surface.',
    icon: Palette,
    tone: 'text-accent bg-accent/10'
  }
];

const WORKFLOW_STEPS = [
  {
    step: '01',
    title: 'Verify Identity & Hardware',
    desc: 'Students complete College ID upload, webcam, microphone, and screen-share readiness checks.',
    icon: ShieldCheck
  },
  {
    step: '02',
    title: 'Conduct Proctored Assessment',
    desc: 'Timed MCQ examination with automatic answer persistence and continuous AI telemetry hooks.',
    icon: Lock
  },
  {
    step: '03',
    title: 'Monitor & Review Incidents',
    desc: 'Placement officers inspect live sessions, review flagged evidence screenshots, and export PDF/CSV reports.',
    icon: Cpu
  }
];

export default function HomePage() {
  const { activeColors } = useTheme();

  return (
    <div className="space-y-10 pb-8">
      {/* 3D Hero Section */}
      <section className="relative rounded-2xl border border-border overflow-hidden glass-3d p-6 sm:p-8 lg:p-10">
        {/* Depth-based ambient glow layers */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -top-24 -right-24 w-80 h-80 rounded-full blur-3xl opacity-25"
          style={{ background: activeColors.secondary }}
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -bottom-24 -left-24 w-80 h-80 rounded-full blur-3xl opacity-20"
          style={{ background: activeColors.primary }}
        />

        <div className="relative z-10 grid grid-cols-1 lg:grid-cols-12 gap-8 items-center">
          {/* Left Hero Copy & CTAs */}
          <div className="lg:col-span-6 space-y-5">
            <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-full border border-border bg-surface/80 text-xs font-semibold text-secondary shadow-sm">
              <ShieldCheck className="w-4 h-4" />
              <span>University Placement &amp; Assessment Platform</span>
            </div>

            <h1 className="text-3xl sm:text-4xl lg:text-5xl font-bold text-ink tracking-tight leading-[1.12]">
              Intelligent{' '}
              <span
                className="bg-clip-text text-transparent"
                style={{
                  backgroundImage: `linear-gradient(135deg, ${activeColors.primary}, ${activeColors.secondary}, ${activeColors.accent})`
                }}
              >
                3D Proctored
              </span>{' '}
              Examinations
            </h1>

            <p className="text-sm sm:text-base text-ink-muted leading-relaxed max-w-xl">
              An enterprise university assessment ecosystem combining live AI vision proctoring,
              5-step biometric readiness, automated question generation, and real-time placement
              officer telemetry.
            </p>

            <div className="flex flex-wrap items-center gap-3 pt-1">
              <Link to="/student/login" className="btn-primary px-5 py-2.5 text-sm">
                <GraduationCap className="w-4 h-4" />
                Student Login
                <ArrowRight className="w-4 h-4" />
              </Link>
              <Link to="/officer/login" className="btn-secondary px-5 py-2.5 text-sm">
                <Users className="w-4 h-4" />
                Placement Officer Login
              </Link>
              <Link to="/student/settings" className="btn-secondary px-4 py-2.5 text-sm">
                <Palette className="w-4 h-4 text-accent" />
                Theme Studio
              </Link>
            </div>

            {/* Depth Trust Indicators */}
            <div className="grid grid-cols-3 gap-3 pt-3 max-w-lg">
              <div className="p-3 rounded-xl bg-surface/75 border border-border shadow-sm">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <CheckCircle2 className="w-3.5 h-3.5 text-success" />
                  5-Step Check
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">ID, Cam, Mic &amp; Screen</p>
              </div>
              <div className="p-3 rounded-xl bg-surface/75 border border-border shadow-sm">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <Activity className="w-3.5 h-3.5 text-secondary" />
                  STOMP Live
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">Real-time Telemetry</p>
              </div>
              <div className="p-3 rounded-xl bg-surface/75 border border-border shadow-sm">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <Layers className="w-3.5 h-3.5 text-accent" />
                  AI Ready
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">OCR &amp; MCQ Engine</p>
              </div>
            </div>
          </div>

          {/* Right 3D Interactive Examination Workstation */}
          <div className="lg:col-span-6 relative">
            <div className="relative rounded-2xl border border-border/80 bg-surface-alt/50 overflow-hidden shadow-inner h-[320px] sm:h-[400px]">
              <Suspense
                fallback={
                  <div className="w-full h-full flex items-center justify-center text-xs text-ink-muted">
                    Initializing 3D Examination Environment...
                  </div>
                }
              >
                <ProctoringHeroScene className="h-full" />
              </Suspense>

              {/* Floating 3D HUD Badges */}
              <div className="pointer-events-none absolute top-3 left-3 px-3 py-1.5 rounded-lg glass-3d text-[11px] font-semibold text-ink flex items-center gap-2 animate-float-slow">
                <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                AI Vision Active
              </div>
              <div className="pointer-events-none absolute bottom-3 right-3 px-3 py-1.5 rounded-lg glass-3d text-[11px] font-medium text-ink-muted">
                Move cursor to inspect 3D environment
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Prominent 3D Portal Login Cards */}
      <SectionReveal3D className="space-y-4">
        <div className="text-center space-y-1.5">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
            University Placement &amp; Assessment Management System
          </p>
          <h2 className="text-2xl sm:text-3xl font-bold text-ink tracking-tight">
            Welcome to UniProctor
          </h2>
          <p className="text-xs sm:text-sm text-ink-muted max-w-2xl mx-auto">
            Select your portal below to sign in with verified university credentials and SMTP-secured authentication.
          </p>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-6 max-w-5xl mx-auto">
          <TiltCard3D className="glass-3d p-6 sm:p-7 flex flex-col justify-between gap-5" maxTilt={6}>
            <div className="space-y-3">
              <div className="w-12 h-12 rounded-2xl bg-primary/15 text-primary flex items-center justify-center icon-badge-3d border border-primary/25">
                <GraduationCap className="w-6 h-6" />
              </div>
              <h3 className="text-xl font-bold text-ink">Student Login</h3>
              <p className="text-xs sm:text-sm text-ink-muted leading-relaxed">
                Access your placement assessments, upcoming examinations, examination history, results and personal dashboard.
              </p>
            </div>
            <Link to="/student/login" className="btn-primary w-full py-3 text-sm font-bold tracking-wide">
              STUDENT LOGIN <ArrowRight className="w-4 h-4" />
            </Link>
          </TiltCard3D>

          <TiltCard3D className="glass-3d p-6 sm:p-7 flex flex-col justify-between gap-5" maxTilt={6}>
            <div className="space-y-3">
              <div className="w-12 h-12 rounded-2xl bg-secondary/15 text-secondary flex items-center justify-center icon-badge-3d border border-secondary/25">
                <ShieldCheck className="w-6 h-6" />
              </div>
              <h3 className="text-xl font-bold text-ink">Placement Officer Login</h3>
              <p className="text-xs sm:text-sm text-ink-muted leading-relaxed">
                Manage students, create question papers, schedule assessments, monitor examinations and evaluate results.
              </p>
            </div>
            <Link to="/officer/login" className="btn-primary w-full py-3 text-sm font-bold tracking-wide">
              OFFICER LOGIN <ArrowRight className="w-4 h-4" />
            </Link>
          </TiltCard3D>
        </div>
      </SectionReveal3D>

      {/* Core Platform Capabilities (3D Tilt Cards) */}
      <SectionReveal3D className="space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-2">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              Platform Architecture
            </p>
            <h2 className="text-xl sm:text-2xl font-bold text-ink tracking-tight">
              Purpose-Built for University Placement Assessments
            </h2>
          </div>
          <Link to="/admin/monitoring" className="text-xs font-semibold text-primary hover:underline inline-flex items-center gap-1">
            Inspect Live Monitoring <ArrowRight className="w-3.5 h-3.5" />
          </Link>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
          {CAPABILITIES.map((cap) => {
            const Icon = cap.icon;
            return (
              <TiltCard3D key={cap.title} className="group p-5 space-y-3" maxTilt={6}>
                <div className={`w-11 h-11 rounded-xl flex items-center justify-center icon-badge-3d border border-border/60 ${cap.tone}`}>
                  <Icon className="w-5 h-5" />
                </div>
                <h3 className="text-base font-semibold text-ink">{cap.title}</h3>
                <p className="text-xs text-ink-muted leading-relaxed">{cap.desc}</p>
              </TiltCard3D>
            );
          })}
        </div>
      </SectionReveal3D>

      {/* 3-Step Examination Lifecycle */}
      <SectionReveal3D className="enterprise-card p-6 sm:p-8 space-y-6">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-accent">
              End-to-End Integrity
            </p>
            <h2 className="text-lg sm:text-xl font-bold text-ink tracking-tight">
              Seamless Assessment Workflow
            </h2>
          </div>
          <div className="flex gap-2">
            <Link to="/student/exams" className="btn-secondary text-xs">
              <BookOpen className="w-3.5 h-3.5" /> View Exams
            </Link>
            <Link to="/admin/ai-generator" className="btn-primary text-xs">
              <Sparkles className="w-3.5 h-3.5" /> AI Question Studio
            </Link>
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-5">
          {WORKFLOW_STEPS.map((item) => {
            const Icon = item.icon;
            return (
              <TiltCard3D key={item.step} className="p-5 bg-surface-alt/60 space-y-3" maxTilt={5}>
                <div className="flex items-center justify-between">
                  <span className="font-mono text-xs font-bold px-2.5 py-1 rounded-md bg-primary/10 text-primary">
                    STEP {item.step}
                  </span>
                  <Icon className="w-4 h-4 text-secondary" />
                </div>
                <h3 className="text-sm font-semibold text-ink">{item.title}</h3>
                <p className="text-xs text-ink-muted leading-relaxed">{item.desc}</p>
              </TiltCard3D>
            );
          })}
        </div>
      </SectionReveal3D>

      {/* Quick Portal Access Footer Cards */}
      <SectionReveal3D className="grid grid-cols-1 md:grid-cols-2 gap-5">
        <TiltCard3D className="p-6 flex items-center justify-between gap-4" maxTilt={5}>
          <div className="space-y-1.5">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-primary">
              Candidate Workspace
            </span>
            <h3 className="text-lg font-bold text-ink">Student Examination Portal</h3>
            <p className="text-xs text-ink-muted">
              Access assigned drives, verify ID &amp; hardware, take proctored exams, and view results.
            </p>
            <div className="pt-2">
              <Link to="/student" className="btn-primary text-xs">
                Open Student Portal <ArrowRight className="w-3.5 h-3.5" />
              </Link>
            </div>
          </div>
          <div className="hidden sm:flex w-14 h-14 rounded-2xl bg-primary/10 text-primary items-center justify-center shrink-0 icon-badge-3d">
            <Award className="w-7 h-7" />
          </div>
        </TiltCard3D>

        <TiltCard3D className="p-6 flex items-center justify-between gap-4" maxTilt={5}>
          <div className="space-y-1.5">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              Administrative Control
            </span>
            <h3 className="text-lg font-bold text-ink">Placement Officer Portal</h3>
            <p className="text-xs text-ink-muted">
              Manage cohorts, schedule exams, generate AI questions, monitor live sessions, and export reports.
            </p>
            <div className="pt-2">
              <Link to="/admin" className="btn-secondary text-xs">
                Open Officer Portal <ArrowRight className="w-3.5 h-3.5" />
              </Link>
            </div>
          </div>
          <div className="hidden sm:flex w-14 h-14 rounded-2xl bg-secondary/10 text-secondary items-center justify-center shrink-0 icon-badge-3d">
            <ShieldCheck className="w-7 h-7" />
          </div>
        </TiltCard3D>
      </SectionReveal3D>
    </div>
  );
}
