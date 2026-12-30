import React, { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { CheckCircle2, GraduationCap, MailCheck } from 'lucide-react';
import { api } from '../../api/client';

export default function StudentRegisterPage() {
  const navigate = useNavigate();
  const [step, setStep] = useState('REGISTER'); // REGISTER | OTP
  const [form, setForm] = useState({
    fullName: '',
    studentCode: '',
    email: '',
    phone: '',
    department: 'Computer Science & Engineering',
    yearOfStudy: 4,
    password: '',
    confirmPassword: ''
  });
  const [otp, setOtp] = useState('');
  const [cooldown, setCooldown] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [msg, setMsg] = useState('');

  useEffect(() => {
    if (cooldown <= 0) return;
    const t = setTimeout(() => setCooldown((c) => c - 1), 1000);
    return () => clearTimeout(t);
  }, [cooldown]);

  const handleRegister = async (e) => {
    e.preventDefault();
    if (form.password !== form.confirmPassword) {
      setError('Passwords do not match.');
      return;
    }
    setLoading(true);
    setError('');
    try {
      await api.post('/auth/student/register', {
        ...form,
        yearOfStudy: Number(form.yearOfStudy)
      });
      setStep('OTP');
      setCooldown(60);
      setMsg('A 6-digit verification OTP has been sent to your college email.');
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  const handleVerifyOtp = async (e) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    try {
      await api.post('/auth/student/verify-email', { email: form.email, otp });
      navigate('/student/login');
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  const handleResend = async () => {
    if (cooldown > 0) return;
    setError('');
    try {
      await api.post('/auth/resend-otp', {
        email: form.email,
        role: 'STUDENT',
        purpose: 'EMAIL_VERIFY'
      });
      setCooldown(60);
      setMsg('A new OTP has been sent.');
    } catch (err) {
      setError(err.message);
    }
  };

  return (
    <div className="min-h-screen bg-canvas flex items-center justify-center p-4 sm:p-6">
      <div className="enterprise-card max-w-xl w-full p-6 sm:p-8 space-y-5">
        <div className="flex items-center justify-between border-b border-border pb-3">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-primary text-white flex items-center justify-center">
              <GraduationCap className="w-5 h-5" />
            </div>
            <div>
              <h1 className="text-lg font-bold text-ink">Student Registration</h1>
              <p className="text-xs text-ink-muted">NEXA · NIT Andhra Pradesh — Examination and AI Monitoring Platform</p>
            </div>
          </div>
          <Link to="/student/login" className="text-xs font-semibold text-primary hover:underline">
            Back to Login
          </Link>
        </div>

        {error && <div className="p-3 rounded-xl border border-danger/50 bg-red-500/10 text-xs text-danger">{error}</div>}
        {msg && <div className="p-3 rounded-xl border border-emerald-500/40 bg-emerald-500/10 text-xs text-success">{msg}</div>}

        {step === 'REGISTER' ? (
          <form onSubmit={handleRegister} className="space-y-3.5 text-sm">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label className="text-xs font-medium text-ink-muted">Full Name *</label>
                <input required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">College Registration Number *</label>
                <input required value={form.studentCode} onChange={(e) => setForm({ ...form, studentCode: e.target.value })} placeholder="e.g., 22CSE104" className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">College Email Address *</label>
                <input type="email" required value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">Mobile Number</label>
                <input value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">Department *</label>
                <input required value={form.department} onChange={(e) => setForm({ ...form, department: e.target.value })} className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">Year of Study</label>
                <select value={form.yearOfStudy} onChange={(e) => setForm({ ...form, yearOfStudy: e.target.value })} className="enterprise-input mt-1">
                  <option value={1}>Year 1</option>
                  <option value={2}>Year 2</option>
                  <option value={3}>Year 3</option>
                  <option value={4}>Year 4</option>
                </select>
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">Password *</label>
                <input type="password" required minLength={6} value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} className="enterprise-input mt-1" />
              </div>
              <div>
                <label className="text-xs font-medium text-ink-muted">Confirm Password *</label>
                <input type="password" required minLength={6} value={form.confirmPassword} onChange={(e) => setForm({ ...form, confirmPassword: e.target.value })} className="enterprise-input mt-1" />
              </div>
            </div>
            <button type="submit" disabled={loading} className="btn-primary w-full py-2.5">
              {loading ? 'Registering...' : 'Register & Send Email OTP'}
            </button>
          </form>
        ) : (
          <form onSubmit={handleVerifyOtp} className="space-y-4 text-center">
            <MailCheck className="w-10 h-10 text-secondary mx-auto" />
            <p className="text-xs text-ink-muted">
              Enter the 6-digit OTP sent to <strong className="text-ink">{form.email}</strong> (valid for 5 minutes).
            </p>
            <input
              required
              maxLength={6}
              value={otp}
              onChange={(e) => setOtp(e.target.value)}
              placeholder="000000"
              className="enterprise-input text-center font-mono text-xl tracking-[0.4em] max-w-xs mx-auto"
            />
            <div className="flex flex-col sm:flex-row gap-2 justify-center">
              <button type="submit" disabled={loading} className="btn-primary text-xs">
                <CheckCircle2 className="w-4 h-4" /> Verify Email &amp; Activate
              </button>
              <button type="button" disabled={cooldown > 0} onClick={handleResend} className="btn-secondary text-xs">
                {cooldown > 0 ? `Resend OTP (${cooldown}s)` : 'Resend OTP'}
              </button>
            </div>
          </form>
        )}
        <p className="pt-3 border-t border-border text-center text-[11px] text-ink-muted">
          <span className="font-semibold text-ink">NEXA</span> · NIT Andhra Pradesh · Examination and AI Monitoring Platform
        </p>
      </div>
    </div>
  );
}
