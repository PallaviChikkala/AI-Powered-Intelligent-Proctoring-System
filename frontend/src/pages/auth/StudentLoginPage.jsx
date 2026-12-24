import React, { Suspense, lazy, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Eye, EyeOff, GraduationCap, KeyRound, Lock, Mail, ShieldCheck } from 'lucide-react';
import { api } from '../../api/client';
import { useAuth } from '../../context/AuthContext';
import TiltCard3D from '../../components/3d/TiltCard3D';

const PageEnvironment3D = lazy(() => import('../../components/3d/PageEnvironment3D'));

export default function StudentLoginPage() {
  const navigate = useNavigate();
  const { loginStudent } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [rememberMe, setRememberMe] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  // First-login mandatory password change modal
  const [forceChangeOpen, setForceChangeOpen] = useState(false);
  const [currentTempPass, setCurrentTempPass] = useState('');
  const [chosenPass, setChosenPass] = useState('');
  const [chosenConfirm, setChosenConfirm] = useState('');
  const [forceChangeMsg, setForceChangeMsg] = useState('');
  const [forceChangeLoading, setForceChangeLoading] = useState(false);

  // Forgot Password modal state
  const [forgotOpen, setForgotOpen] = useState(false);
  const [forgotStep, setForgotStep] = useState(1);
  const [forgotEmail, setForgotEmail] = useState('');
  const [otp, setOtp] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [forgotMsg, setForgotMsg] = useState('');

  // First-time master-sheet student activation state
  const [activateOpen, setActivateOpen] = useState(false);
  const [actEmail, setActEmail] = useState('');
  const [actCode, setActCode] = useState('');
  const [actPassword, setActPassword] = useState('');
  const [actConfirm, setActConfirm] = useState('');
  const [actMsg, setActMsg] = useState('');
  const [actLoading, setActLoading] = useState(false);

  const handleActivateAccount = async (e) => {
    e.preventDefault();
    setActMsg('');
    if (actPassword !== actConfirm) {
      setActMsg('Passwords do not match.');
      return;
    }
    setActLoading(true);
    try {
      await api.post('/auth/student/activate-account', {
        email: actEmail,
        studentCode: actCode,
        newPassword: actPassword
      });
      setEmail(actEmail);
      setPassword('');
      setActivateOpen(false);
      setError('');
    } catch (err) {
      setActMsg(err.message);
    } finally {
      setActLoading(false);
    }
  };

  const handleLogin = async (e) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    try {
      const profile = await loginStudent({ email, password, rememberMe });
      if (profile?.mustChangePassword) {
        setCurrentTempPass(password);
        setChosenPass('');
        setChosenConfirm('');
        setForceChangeMsg('');
        setForceChangeOpen(true);
      } else {
        navigate('/student');
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  const handleForceChangePassword = async (e) => {
    e.preventDefault();
    setForceChangeMsg('');
    if (chosenPass !== chosenConfirm) {
      setForceChangeMsg('Passwords do not match.');
      return;
    }
    setForceChangeLoading(true);
    try {
      await api.post('/auth/student/change-password', {
        currentPassword: currentTempPass,
        newPassword: chosenPass
      });
      setForceChangeOpen(false);
      navigate('/student');
    } catch (err) {
      setForceChangeMsg(err.message);
    } finally {
      setForceChangeLoading(false);
    }
  };

  const handleSendResetOtp = async (e) => {
    e.preventDefault();
    setForgotMsg('');
    await api.post('/auth/student/forgot-password', { email: forgotEmail });
    setForgotStep(2);
    setForgotMsg('If the email is registered, a 6-digit OTP has been sent.');
  };

  const handleResetPassword = async (e) => {
    e.preventDefault();
    if (newPassword !== confirmPassword) {
      setForgotMsg('Passwords do not match.');
      return;
    }
    try {
      await api.post('/auth/student/reset-password', {
        email: forgotEmail,
        otp,
        newPassword
      });
      setForgotOpen(false);
      setForgotStep(1);
    } catch (err) {
      setForgotMsg(err.message);
    }
  };

  return (
    <div className="min-h-screen bg-canvas bg-grid-3d flex items-center justify-center p-4 sm:p-6">
      <div className="max-w-5xl w-full grid grid-cols-1 lg:grid-cols-12 gap-6 items-center">
        {/* Left 3D Student Branding */}
        <div className="lg:col-span-6 space-y-4">
          <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-full border border-border bg-surface/80 text-xs font-semibold text-primary">
            <GraduationCap className="w-4 h-4" />
            <span>UniProctor • Student Portal</span>
          </div>
          <h1 className="text-3xl sm:text-4xl font-bold text-ink tracking-tight">
            Student Portal
          </h1>
          <p className="text-sm text-ink-muted leading-relaxed">
            Welcome to UniProctor – Your University Placement Assessment Portal.
          </p>
          <div className="rounded-2xl border border-border glass-3d overflow-hidden h-[240px] sm:h-[280px]">
            <Suspense fallback={<div className="h-full flex items-center justify-center text-xs text-ink-muted">Loading 3D Scene...</div>}>
              <PageEnvironment3D scene="student-dashboard" className="h-full" />
            </Suspense>
          </div>
        </div>

        {/* Right Login Form */}
        <div className="lg:col-span-6">
          <TiltCard3D className="glass-3d p-6 sm:p-8 space-y-5" maxTilt={3}>
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div className="flex items-center gap-2.5">
                <div className="w-9 h-9 rounded-xl bg-primary text-white flex items-center justify-center">
                  <ShieldCheck className="w-5 h-5" />
                </div>
                <div>
                  <h2 className="text-base font-bold text-ink">Candidate Sign In</h2>
                  <p className="text-[11px] text-ink-muted">University Placement Cell</p>
                </div>
              </div>
              <Link to="/officer/login" className="text-xs font-semibold text-secondary hover:underline">
                Officer Login &rarr;
              </Link>
            </div>

            {error && (
              <div className="p-3 rounded-xl border border-danger/50 bg-red-500/10 text-xs text-danger">
                {error}
              </div>
            )}

            <form onSubmit={handleLogin} className="space-y-4">
              <div>
                <label className="text-xs font-medium text-ink-muted">Student College Email ID</label>
                <div className="relative mt-1">
                  <Mail className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="student@university.edu"
                    className="enterprise-input pl-9"
                  />
                </div>
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Password</label>
                <div className="relative mt-1">
                  <Lock className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
                  <input
                    type={showPassword ? 'text' : 'password'}
                    required
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Enter your password"
                    className="enterprise-input pl-9 pr-10"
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

              <div className="flex items-center justify-between text-xs">
                <label className="inline-flex items-center gap-2 cursor-pointer text-ink-muted">
                  <input
                    type="checkbox"
                    checked={rememberMe}
                    onChange={(e) => setRememberMe(e.target.checked)}
                  />
                  Remember Me
                </label>
                <button
                  type="button"
                  onClick={() => { setForgotStep(1); setForgotMsg(''); setForgotOpen(true); }}
                  className="font-semibold text-primary hover:underline"
                >
                  Forgot Password?
                </button>
              </div>

              <button type="submit" disabled={loading} className="btn-primary w-full py-2.5">
                {loading ? 'Signing In...' : 'Login to Student Portal'}
              </button>
            </form>

            <div className="pt-3 border-t border-border text-center text-xs text-ink-muted">
              Only authorized students from the Placement Officer&apos;s Master Sheet can sign in.
              <br />
              Initial password is the part of your registered email before <span className="font-mono font-semibold">@</span>.
            </div>
          </TiltCard3D>
        </div>
      </div>

      {forceChangeOpen && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-md w-full p-6 space-y-4">
            <div className="border-b border-border pb-2.5">
              <h3 className="font-bold text-sm text-ink flex items-center gap-2">
                <KeyRound className="w-4 h-4 text-primary" /> Change Temporary Password
              </h3>
              <p className="text-[11px] text-ink-muted mt-1">
                For security, please replace your initial email-prefix password before entering the student portal.
              </p>
            </div>
            {forceChangeMsg && <p className="text-xs text-danger">{forceChangeMsg}</p>}
            <form onSubmit={handleForceChangePassword} className="space-y-3">
              <input
                type="password"
                required
                minLength={6}
                value={chosenPass}
                onChange={(e) => setChosenPass(e.target.value)}
                placeholder="New Password (min 6 chars)"
                className="enterprise-input"
              />
              <input
                type="password"
                required
                minLength={6}
                value={chosenConfirm}
                onChange={(e) => setChosenConfirm(e.target.value)}
                placeholder="Confirm New Password"
                className="enterprise-input"
              />
              <button type="submit" disabled={forceChangeLoading} className="btn-primary w-full text-xs">
                {forceChangeLoading ? 'Updating...' : 'Save New Password & Continue'}
              </button>
            </form>
          </div>
        </div>
      )}

      {activateOpen && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <h3 className="font-bold text-sm text-ink flex items-center gap-2">
                <ShieldCheck className="w-4 h-4 text-secondary" /> First-Time Student Activation
              </h3>
              <button type="button" onClick={() => setActivateOpen(false)} className="text-xs text-ink-muted">Close</button>
            </div>
            <p className="text-xs text-ink-muted">
              Enter your college email and roll number from the Officer&apos;s Master Sheet to set your personal password.
            </p>
            {actMsg && <p className="text-xs text-danger">{actMsg}</p>}
            <form onSubmit={handleActivateAccount} className="space-y-3">
              <input
                type="email"
                required
                value={actEmail}
                onChange={(e) => setActEmail(e.target.value)}
                placeholder="College Email Address"
                className="enterprise-input"
              />
              <input
                required
                value={actCode}
                onChange={(e) => setActCode(e.target.value)}
                placeholder="Roll Number / Registration Number"
                className="enterprise-input font-mono"
              />
              <input
                type="password"
                required
                minLength={6}
                value={actPassword}
                onChange={(e) => setActPassword(e.target.value)}
                placeholder="Choose Password (min 6 chars)"
                className="enterprise-input"
              />
              <input
                type="password"
                required
                minLength={6}
                value={actConfirm}
                onChange={(e) => setActConfirm(e.target.value)}
                placeholder="Confirm Password"
                className="enterprise-input"
              />
              <button type="submit" disabled={actLoading} className="btn-primary w-full text-xs">
                {actLoading ? 'Activating...' : 'Activate & Set Password'}
              </button>
            </form>
          </div>
        </div>
      )}

      {forgotOpen && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <h3 className="font-bold text-sm text-ink flex items-center gap-2">
                <KeyRound className="w-4 h-4 text-primary" /> Student Password Reset
              </h3>
              <button type="button" onClick={() => setForgotOpen(false)} className="text-xs text-ink-muted">Close</button>
            </div>
            {forgotMsg && <p className="text-xs text-accent">{forgotMsg}</p>}
            {forgotStep === 1 ? (
              <form onSubmit={handleSendResetOtp} className="space-y-3">
                <input
                  type="email"
                  required
                  value={forgotEmail}
                  onChange={(e) => setForgotEmail(e.target.value)}
                  placeholder="Enter registered college email"
                  className="enterprise-input"
                />
                <button type="submit" className="btn-primary w-full text-xs">Send Reset OTP</button>
              </form>
            ) : (
              <form onSubmit={handleResetPassword} className="space-y-3">
                <input
                  required
                  maxLength={6}
                  value={otp}
                  onChange={(e) => setOtp(e.target.value)}
                  placeholder="6-digit OTP"
                  className="enterprise-input font-mono"
                />
                <input
                  type="password"
                  required
                  minLength={6}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  placeholder="New Password"
                  className="enterprise-input"
                />
                <input
                  type="password"
                  required
                  minLength={6}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  placeholder="Confirm New Password"
                  className="enterprise-input"
                />
                <button type="submit" className="btn-primary w-full text-xs">Update Password</button>
              </form>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
