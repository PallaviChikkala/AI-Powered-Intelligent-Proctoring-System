import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ThemeProvider } from './context/ThemeContext';
import { PortalProvider } from './context/PortalContext';
import { ProctoringStreamProvider } from './context/ProctoringStreamContext';
import { AuthProvider } from './context/AuthContext';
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
import StudentNotificationsPage from './pages/student/StudentNotificationsPage';
import StudentProfilePage from './pages/student/StudentProfilePage';

import AdminDashboard from './pages/admin/AdminDashboard';
import StudentManagementPage from './pages/admin/StudentManagementPage';
import ExaminationManagementPage from './pages/admin/ExaminationManagementPage';
import QuestionBankPage from './pages/admin/QuestionBankPage';
import AiQuestionGeneratorPage from './pages/admin/AiQuestionGeneratorPage';
import LiveMonitoringPage from './pages/admin/LiveMonitoringPage';
import ViolationReportsPage from './pages/admin/ViolationReportsPage';
import AdminResultsPage from './pages/admin/AdminResultsPage';
import AdminNotificationsPage from './pages/admin/AdminNotificationsPage';

export default function App() {
  return (
    <ErrorBoundary>
      <ThemeProvider>
        <AuthProvider>
          <PortalProvider>
            <ProctoringStreamProvider>
              <BrowserRouter>
              <Routes>
                <Route path="/student/login" element={<StudentLoginPage />} />
                <Route path="/student/register" element={<StudentRegisterPage />} />
                <Route path="/officer/login" element={<OfficerLoginPage />} />
                <Route path="/student/exam/:attemptId" element={<ExamInterfacePage />} />

              <Route
                path="*"
                element={
                  <Layout>
                    <Routes>
                      <Route path="/" element={<HomePage />} />
                      <Route path="/student" element={<StudentDashboard />} />
                      <Route path="/student/exams" element={<StudentExaminations />} />
                      <Route path="/student/readiness/:examId" element={<ExamReadinessPage />} />
                      <Route path="/student/history" element={<StudentHistoryPage />} />
                      <Route path="/student/results" element={<StudentResultsPage />} />
                      <Route path="/student/notifications" element={<StudentNotificationsPage />} />
                      <Route path="/student/profile" element={<StudentProfilePage />} />
                      <Route path="/student/settings" element={<ThemeSettingsPanel />} />

                      <Route path="/admin" element={<AdminDashboard />} />
                      <Route path="/admin/students" element={<StudentManagementPage />} />
                      <Route path="/admin/examinations" element={<ExaminationManagementPage />} />
                      <Route path="/admin/questions" element={<QuestionBankPage />} />
                      <Route path="/admin/ai-generator" element={<AiQuestionGeneratorPage />} />
                      <Route path="/admin/monitoring" element={<LiveMonitoringPage />} />
                      <Route path="/admin/violations" element={<ViolationReportsPage defaultTab="violations" />} />
                      <Route path="/admin/reports" element={<ViolationReportsPage defaultTab="reports" />} />
                      <Route path="/admin/results" element={<AdminResultsPage />} />
                      <Route path="/admin/notifications" element={<AdminNotificationsPage />} />
                      <Route path="/admin/settings" element={<ThemeSettingsPanel />} />
                    </Routes>
                  </Layout>
                }
              />
            </Routes>
          </BrowserRouter>
        </ProctoringStreamProvider>
      </PortalProvider>
      </AuthProvider>
    </ThemeProvider>
    </ErrorBoundary>
  );
}
