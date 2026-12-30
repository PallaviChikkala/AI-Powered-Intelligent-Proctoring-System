import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Eye, EyeOff, Lock, Mail, ShieldCheck } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import BrandLogo from '../../components/BrandLogo';
import ForgotPasswordModal from '../../components/auth/ForgotPasswordModal';

export default function OfficerLoginPage() {
  const navigate = useNavigate();
  const { loginOfficer } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [forgotOpen, setForgotOpen] = useState(false);

  const handleLogin = async (e) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    try {
      await loginOfficer({ email, password });
      navigate('/admin');
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen bg-canvas flex flex-col items-center justify-center p-4 sm:p-6">
      <div className="w-full max-w-md space-y-6">
        {/* Top Centered Official Branding */}
        <div className="flex flex-col items-center text-center">
          <BrandLogo variant="auth" />
        </div>

        {/* Centered Login Card */}
        <div className="enterprise-card p-6 sm:p-8 space-y-5 shadow-lg">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div className="flex items-center gap-2.5">
                <div className="w-9 h-9 rounded-xl bg-secondary text-white flex items-center justify-center">
                  <ShieldCheck className="w-5 h-5" />
                </div>
                <div>
                  <h2 className="text-base font-bold text-ink">Officer Sign In</h2>
                  <p className="text-[11px] text-ink-muted">Authorized Placement Administration</p>
                </div>
              </div>
              <Link to="/student/login" className="text-xs font-semibold text-primary hover:underline">
                Student Login &rarr;
              </Link>
            </div>

            {error && (
              <div className="p-3 rounded-xl border border-danger/50 bg-red-500/10 text-xs text-danger">
                {error}
              </div>
            )}

            <form onSubmit={handleLogin} className="space-y-4">
              <div>
                <label className="text-xs font-medium text-ink-muted">Official Email ID</label>
                <div className="relative mt-1">
                  <Mail className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="officer@nitandhra.ac.in"
                    className="enterprise-input pl-10"
                  />
                </div>
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Password</label>
                <div className="relative mt-1">
                  <Lock className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                  <input
                    type={showPassword ? 'text' : 'password'}
                    required
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Enter your password"
                    className="enterprise-input pl-10 pr-10"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((v) => !v)}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-muted hover:text-ink"
                    aria-label="Toggle password visibility"
                  >
                    {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>
              </div>

              <div className="flex justify-end text-xs">
                <button
                  type="button"
                  onClick={() => setForgotOpen(true)}
                  className="font-semibold text-secondary hover:underline"
                >
                  Forgot Password?
                </button>
              </div>

              <button type="submit" disabled={loading} className="btn-primary w-full py-2.5">
                {loading ? 'Signing In...' : 'Login to Officer Portal'}
              </button>
            </form>

            <p className="pt-3 border-t border-border text-center text-[11px] text-ink-muted">
              Officer accounts are provisioned by authorized Placement Administration staff.
            </p>
        </div>
        <p className="text-center text-[11px] text-ink-muted">
          <span className="font-semibold text-ink">NEXA</span> · NIT Andhra Pradesh · Examination and AI Monitoring Platform
        </p>
      </div>

      <ForgotPasswordModal
        open={forgotOpen}
        portal="officer"
        onClose={() => setForgotOpen(false)}
      />
    </div>
  );
}
