import React from 'react';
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
import { useTheme } from '../context/ThemeContext';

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
      {/* Hero Section */}
      <section className="relative rounded-2xl border border-border bg-surface p-6 sm:p-8 lg:p-10 shadow-sm">
        <div className="max-w-3xl space-y-5">
            <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-full border border-border bg-surface-alt text-xs font-semibold text-secondary">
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
                AI-Proctored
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

            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 pt-3 max-w-lg">
              <div className="p-3 rounded-xl bg-surface-alt border border-border">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <CheckCircle2 className="w-3.5 h-3.5 text-success" />
                  5-Step Check
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">ID, Cam, Mic &amp; Screen</p>
              </div>
              <div className="p-3 rounded-xl bg-surface-alt border border-border">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <Activity className="w-3.5 h-3.5 text-secondary" />
                  STOMP Live
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">Real-time Telemetry</p>
              </div>
              <div className="p-3 rounded-xl bg-surface-alt border border-border">
                <p className="text-xs font-bold text-ink flex items-center gap-1.5">
                  <Layers className="w-3.5 h-3.5 text-accent" />
                  AI Ready
                </p>
                <p className="text-[11px] text-ink-muted mt-0.5">OCR &amp; MCQ Engine</p>
              </div>
            </div>
        </div>
      </section>

      {/* Portal Login Cards */}
      <section className="space-y-4">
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
          <div className="enterprise-card p-6 sm:p-7 flex flex-col justify-between gap-5">
            <div className="space-y-3">
              <div className="w-12 h-12 rounded-2xl bg-primary/15 text-primary flex items-center justify-center border border-primary/25">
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
          </div>

          <div className="enterprise-card p-6 sm:p-7 flex flex-col justify-between gap-5">
            <div className="space-y-3">
              <div className="w-12 h-12 rounded-2xl bg-secondary/15 text-secondary flex items-center justify-center border border-secondary/25">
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
          </div>
        </div>
      </section>

      {/* Core Platform Capabilities */}
      <section className="space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-2">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              Platform Architecture
            </p>
            <h2 className="text-xl sm:text-2xl font-bold text-ink tracking-tight">
              Purpose-Built for University Placement Assessments
            </h2>
          </div>
          <Link to="/officer/login" className="text-xs font-semibold text-primary hover:underline inline-flex items-center gap-1">
            Officer Portal <ArrowRight className="w-3.5 h-3.5" />
          </Link>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
          {CAPABILITIES.map((cap) => {
            const Icon = cap.icon;
            return (
              <div key={cap.title} className="enterprise-card p-5 space-y-3">
                <div className={`w-11 h-11 rounded-xl flex items-center justify-center border border-border/60 ${cap.tone}`}>
                  <Icon className="w-5 h-5" />
                </div>
                <h3 className="text-base font-semibold text-ink">{cap.title}</h3>
                <p className="text-xs text-ink-muted leading-relaxed">{cap.desc}</p>
              </div>
            );
          })}
        </div>
      </section>

      {/* 3-Step Examination Lifecycle */}
      <section className="enterprise-card p-6 sm:p-8 space-y-6">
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
              <div key={item.step} className="enterprise-card p-5 bg-surface-alt/60 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="font-mono text-xs font-bold px-2.5 py-1 rounded-md bg-primary/10 text-primary">
                    STEP {item.step}
                  </span>
                  <Icon className="w-4 h-4 text-secondary" />
                </div>
                <h3 className="text-sm font-semibold text-ink">{item.title}</h3>
                <p className="text-xs text-ink-muted leading-relaxed">{item.desc}</p>
              </div>
            );
          })}
        </div>
      </section>

      {/* Quick Portal Access Footer Cards */}
      <section className="grid grid-cols-1 md:grid-cols-2 gap-5">
        <div className="enterprise-card p-6 flex items-center justify-between gap-4">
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
          <div className="hidden sm:flex w-14 h-14 rounded-2xl bg-primary/10 text-primary items-center justify-center shrink-0">
            <Award className="w-7 h-7" />
          </div>
        </div>

        <div className="enterprise-card p-6 flex items-center justify-between gap-4">
          <div className="space-y-1.5">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              Administrative Control
            </span>
            <h3 className="text-lg font-bold text-ink">Placement Officer Portal</h3>
            <p className="text-xs text-ink-muted">
              Manage cohorts, schedule exams, generate AI questions, review violations, and export reports.
            </p>
            <div className="pt-2">
              <Link to="/admin" className="btn-secondary text-xs">
                Open Officer Portal <ArrowRight className="w-3.5 h-3.5" />
              </Link>
            </div>
          </div>
          <div className="hidden sm:flex w-14 h-14 rounded-2xl bg-secondary/10 text-secondary items-center justify-center shrink-0">
            <ShieldCheck className="w-7 h-7" />
          </div>
        </div>
      </section>
    </div>
  );
}
