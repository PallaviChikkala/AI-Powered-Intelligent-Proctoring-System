import React, { useEffect, useState } from 'react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import ResultsAnalyticsPanel from '../../components/admin/ResultsAnalyticsPanel';

export default function AdminPerformanceAnalyticsPage() {
  const [exams, setExams] = useState([]);
  const [examinationId, setExaminationId] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    let active = true;
    api
      .get('/examinations')
      .then((res) => {
        if (!active) return;
        setExams(res.data?.data || []);
      })
      .catch((err) => {
        if (!active) return;
        setError(err.message || 'Failed to load examinations.');
      });
    return () => {
      active = false;
    };
  }, []);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="NEXA · NIT Andhra Pradesh"
        title="Performance Analytics"
        description="Department-wise score distribution calculated from evaluated student results."
      />

      {error && (
        <div className="enterprise-card p-3 border-danger bg-red-500/10 text-xs text-danger">
          {error}
        </div>
      )}

      <ResultsAnalyticsPanel
        examinationId={examinationId}
        exams={exams}
        onExamChange={setExaminationId}
        onResetExam={() => setExaminationId('')}
      />
    </div>
  );
}
