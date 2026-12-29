import React from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, GraduationCap, ShieldCheck } from 'lucide-react';
import BrandLogo from '../components/BrandLogo';

export default function HomePage() {
  return (
    <div className="min-h-[calc(100vh-8rem)] flex items-center justify-center py-8 px-2">
      <div className="w-full max-w-4xl space-y-10">
        {/* Brand Header */}
        <header className="text-center space-y-5 max-w-3xl mx-auto">
          <BrandLogo variant="hero" />
          <p className="text-sm sm:text-base text-ink-muted leading-relaxed max-w-2xl mx-auto">
            An intelligent university assessment platform for secure examinations, AI-assisted
            proctoring, examination management and academic evaluation.
          </p>
        </header>

        {/* Portal Login Cards */}
        <section className="grid grid-cols-1 md:grid-cols-2 gap-6 items-stretch">
          <div className="enterprise-card p-6 sm:p-8 flex flex-col justify-between gap-6">
            <div className="space-y-3">
              <div className="w-11 h-11 rounded-xl bg-primary/10 text-primary flex items-center justify-center border border-primary/20">
                <GraduationCap className="w-6 h-6" />
              </div>
              <h2 className="text-xl font-bold text-ink">Student Login</h2>
              <p className="text-sm text-ink-muted leading-relaxed">
                Access your scheduled examinations, complete examination readiness checks, submit
                assessments and review your academic results.
              </p>
            </div>
            <Link to="/student/login" className="btn-primary w-full py-3 text-sm font-semibold">
              Student Login
              <ArrowRight className="w-4 h-4" />
            </Link>
          </div>

          <div className="enterprise-card p-6 sm:p-8 flex flex-col justify-between gap-6">
            <div className="space-y-3">
              <div className="w-11 h-11 rounded-xl bg-secondary/10 text-secondary flex items-center justify-center border border-secondary/20">
                <ShieldCheck className="w-6 h-6" />
              </div>
              <h2 className="text-xl font-bold text-ink">Placement Officer Login</h2>
              <p className="text-sm text-ink-muted leading-relaxed">
                Manage student eligibility, create and schedule assessments, oversee AI-proctored
                examinations, review incidents and evaluate results.
              </p>
            </div>
            <Link to="/officer/login" className="btn-primary w-full py-3 text-sm font-semibold">
              Placement Officer Login
              <ArrowRight className="w-4 h-4" />
            </Link>
          </div>
        </section>
      </div>
    </div>
  );
}
