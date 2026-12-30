import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ThemeProvider } from './context/ThemeContext';
import { PortalProvider } from './context/PortalContext';
import { ProctoringStreamProvider } from './context/ProctoringStreamContext';
import { AuthProvider, useAuth } from './context/AuthContext';
import Layout from './components/Layout';
import ErrorBoundary from './components/ErrorBoundary';
import ThemeSettingsPanel from './components/ThemeSettingsPanel';
import HomePage from './pages/HomePage';
import StudentLoginPage from './pages/auth/StudentLoginPage';
import StudentRegisterPage from './pages/auth/StudentRegisterPage';
import OfficerLoginPage from './pages/auth/OfficerLoginPage';

import StudentDashboard from './pages/student/StudentDashboard';
import StudentExaminations from './pages/student/StudentExaminations';
import ExamReadinessPage from './pages/student/ExamReadinessPage';
import ExamInterfacePage from './pages/student/ExamInterfacePage';
import StudentHistoryPage from './pages/student/StudentHistoryPage';
import StudentResultsPage from './pages/student/StudentResultsPage';
import StudentAnswerReviewPage from './pages/student/StudentAnswerReviewPage';
import StudentNotificationsPage from './pages/student/StudentNotificationsPage';
import StudentProfilePage from './pages/student/StudentProfilePage';

import AdminDashboard from './pages/admin/AdminDashboard';
import StudentManagementPage from './pages/admin/StudentManagementPage';
import ExaminationManagementPage from './pages/admin/ExaminationManagementPage';
import AiQuestionGeneratorPage from './pages/admin/AiQuestionGeneratorPage';
import ViolationReportsPage from './pages/admin/ViolationReportsPage';
import AdminResultsPage from './pages/admin/AdminResultsPage';
import AdminPerformanceAnalyticsPage from './pages/admin/AdminPerformanceAnalyticsPage';
import AdminNotificationsPage from './pages/admin/AdminNotificationsPage';

function ProtectedRoute({ requiredRole, children }) {
  const { user, loading } = useAuth();
  if (loading) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-canvas text-ink-muted text-sm">
        Verifying institutional session...
      </div>
    );
  }
  if (!user) {
    return <Navigate to={requiredRole === 'OFFICER' ? '/officer/login' : '/student/login'} replace />;
  }
  if (requiredRole && user.role !== requiredRole) {
    return <Navigate to={user.role === 'OFFICER' ? '/admin' : '/student'} replace />;
  }
  return children;
}

export default function App() {
  return (
    <ErrorBoundary>
      <BrowserRouter>
        <ThemeProvider>
          <AuthProvider>
            <PortalProvider>
              <ProctoringStreamProvider>
              <Routes>
                <Route path="/student/login" element={<StudentLoginPage />} />
                <Route path="/student/register" element={<Navigate to="/student/login" replace />} />
                <Route path="/officer/login" element={<OfficerLoginPage />} />
                <Route
                  path="/student/exam/:attemptId"
                  element={
                    <ProtectedRoute requiredRole="STUDENT">
                      <ExamInterfacePage />
                    </ProtectedRoute>
                  }
                />

              <Route
                path="*"
                element={
                  <Layout>
                    <Routes>
                      <Route path="/" element={<HomePage />} />
                      <Route path="/student" element={<ProtectedRoute requiredRole="STUDENT"><StudentDashboard /></ProtectedRoute>} />
                      <Route path="/student/exams" element={<ProtectedRoute requiredRole="STUDENT"><StudentExaminations /></ProtectedRoute>} />
                      <Route path="/student/readiness/:examId" element={<ProtectedRoute requiredRole="STUDENT"><ExamReadinessPage /></ProtectedRoute>} />
                      <Route path="/student/history" element={<ProtectedRoute requiredRole="STUDENT"><StudentHistoryPage /></ProtectedRoute>} />
                      <Route path="/student/results" element={<ProtectedRoute requiredRole="STUDENT"><StudentResultsPage /></ProtectedRoute>} />
                      <Route path="/student/results/:resultId/review" element={<ProtectedRoute requiredRole="STUDENT"><StudentAnswerReviewPage /></ProtectedRoute>} />
                      <Route path="/student/notifications" element={<ProtectedRoute requiredRole="STUDENT"><StudentNotificationsPage /></ProtectedRoute>} />
                      <Route path="/student/profile" element={<ProtectedRoute requiredRole="STUDENT"><StudentProfilePage /></ProtectedRoute>} />
                      <Route path="/student/settings" element={<ProtectedRoute requiredRole="STUDENT"><ThemeSettingsPanel /></ProtectedRoute>} />

                      <Route path="/admin" element={<ProtectedRoute requiredRole="OFFICER"><AdminDashboard /></ProtectedRoute>} />
                      <Route path="/admin/students" element={<ProtectedRoute requiredRole="OFFICER"><StudentManagementPage /></ProtectedRoute>} />
                      <Route path="/admin/examinations" element={<ProtectedRoute requiredRole="OFFICER"><ExaminationManagementPage /></ProtectedRoute>} />
                      <Route path="/admin/ai-generator" element={<ProtectedRoute requiredRole="OFFICER"><AiQuestionGeneratorPage /></ProtectedRoute>} />
                      <Route path="/admin/violations" element={<ProtectedRoute requiredRole="OFFICER"><ViolationReportsPage defaultTab="violations" /></ProtectedRoute>} />
                      <Route path="/admin/reports" element={<ProtectedRoute requiredRole="OFFICER"><ViolationReportsPage defaultTab="reports" /></ProtectedRoute>} />
                      <Route path="/admin/results" element={<ProtectedRoute requiredRole="OFFICER"><AdminResultsPage /></ProtectedRoute>} />
                      <Route path="/admin/analytics" element={<ProtectedRoute requiredRole="OFFICER"><AdminPerformanceAnalyticsPage /></ProtectedRoute>} />
                      <Route path="/admin/notifications" element={<ProtectedRoute requiredRole="OFFICER"><AdminNotificationsPage /></ProtectedRoute>} />
                      <Route path="/admin/settings" element={<ProtectedRoute requiredRole="OFFICER"><ThemeSettingsPanel /></ProtectedRoute>} />
                    </Routes>
                  </Layout>
                }
              />
              </Routes>
              </ProctoringStreamProvider>
            </PortalProvider>
          </AuthProvider>
        </ThemeProvider>
      </BrowserRouter>
    </ErrorBoundary>
  );
}
