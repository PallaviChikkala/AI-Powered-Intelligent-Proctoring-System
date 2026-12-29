import React, { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  AlertCircle,
  ArrowLeft,
  CheckCircle2,
  Clock,
  HelpCircle,
  MinusCircle,
  XCircle
} from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import MathText from '../../components/MathText';
import QuestionImage from '../../components/QuestionImage';
import OptionContent from '../../components/OptionContent';

function formatPct(value) {
  const num = Number(value || 0);
  return Number.isInteger(num) ? `${num}%` : `${num.toFixed(2).replace(/\.?0+$/, '')}%`;
}

function outcomeMeta(status) {
  switch (status) {
    case 'CORRECT':
      return {
        label: 'Correct',
        icon: CheckCircle2,
        badgeClass: 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 border-emerald-500/30',
        borderClass: 'border-emerald-500/30'
      };
    case 'INCORRECT':
      return {
        label: 'Incorrect',
        icon: XCircle,
        badgeClass: 'bg-red-500/15 text-red-700 dark:text-red-300 border-red-500/30',
        borderClass: 'border-red-500/30'
      };
    case 'UNANSWERED':
      return {
        label: 'Unanswered',
        icon: MinusCircle,
        badgeClass: 'bg-slate-500/15 text-slate-700 dark:text-slate-300 border-slate-500/30',
        borderClass: 'border-border'
      };
    case 'MANUAL_EVALUATED':
      return {
        label: 'Evaluated',
        icon: CheckCircle2,
        badgeClass: 'bg-blue-500/15 text-blue-700 dark:text-blue-300 border-blue-500/30',
        borderClass: 'border-blue-500/30'
      };
    case 'PENDING_EVALUATION':
      return {
        label: 'Pending Evaluation',
        icon: Clock,
        badgeClass: 'bg-amber-500/15 text-amber-700 dark:text-amber-300 border-amber-500/30',
        borderClass: 'border-amber-500/30'
      };
    default:
      return {
        label: 'Evaluation Unavailable',
        icon: HelpCircle,
        badgeClass: 'bg-slate-500/15 text-slate-700 dark:text-slate-300 border-slate-500/30',
        borderClass: 'border-border'
      };
  }
}

export default function StudentAnswerReviewPage() {
  const { resultId } = useParams();
  const [review, setReview] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [filter, setFilter] = useState('ALL');

  useEffect(() => {
    setLoading(true);
    setError('');
    api
      .get(`/results/${resultId}/review`)
      .then((res) => setReview(res.data?.data || null))
      .catch((err) => {
        setError(err.message || 'Unable to load answer review for this examination.');
      })
      .finally(() => setLoading(false));
  }, [resultId]);

  const filteredQuestions = useMemo(() => {
    const qs = review?.questions || [];
    if (filter === 'ALL') return qs;
    return qs.filter((q) => q.outcomeStatus === filter);
  }, [review, filter]);

  if (loading) {
    return (
      <div className="space-y-4">
        <div className="enterprise-card p-6 h-28 animate-pulse" />
        <div className="enterprise-card p-6 h-48 animate-pulse" />
      </div>
    );
  }

  if (error || !review) {
    return (
      <div className="space-y-4 max-w-2xl mx-auto mt-6">
        <Link to="/student/results" className="btn-secondary text-xs inline-flex">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Results
        </Link>
        <div className="enterprise-card p-6 space-y-2 border-danger/40">
          <div className="flex items-center gap-2 text-danger font-semibold text-sm">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>Answer Review Unavailable</span>
          </div>
          <p className="text-xs text-ink-muted">
            {error || 'The requested examination answer review could not be found.'}
          </p>
        </div>
      </div>
    );
  }

  const pct =
    Number(review.totalMarks) > 0
      ? Number(((Number(review.obtainedMarks || 0) / Number(review.totalMarks)) * 100).toFixed(2))
      : Number(review.percentage || 0);

  const isSubjectiveType = (t) => t === 'SHORT_ANSWER' || t === 'PARAGRAPH' || t === 'THEORY';

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Question-Wise Answer Review"
        title={review.examinationTitle || review.examCode}
        description={`${review.examCode} • Released ${review.publishedAt ? new Date(review.publishedAt).toLocaleString() : ''}`}
        actions={
          <Link to="/student/results" className="btn-secondary text-xs">
            <ArrowLeft className="w-3.5 h-3.5" /> Back to Results
          </Link>
        }
      />

      {/* Result Summary Card */}
      <section className="enterprise-card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border pb-3">
          <div>
            <p className="text-xs text-ink-muted uppercase tracking-wider font-semibold">Examination Summary</p>
            <h2 className="text-lg font-bold text-ink mt-0.5">{review.examinationTitle}</h2>
          </div>
          <span
            className={`px-3 py-1 rounded-full text-xs font-bold border ${
              review.passed
                ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 border-emerald-500/30'
                : 'bg-red-500/15 text-red-700 dark:text-red-300 border-red-500/30'
            }`}
          >
            {review.passed ? 'Passed' : 'Did Not Meet Passing Score'}
          </span>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3 text-center tabular-nums">
          <div className="p-3 rounded-xl bg-surface-alt border border-border">
            <p className="text-[11px] uppercase tracking-wider text-ink-muted font-semibold">Marks</p>
            <p className="text-lg font-bold text-ink mt-0.5">
              {review.obtainedMarks} / {review.totalMarks}
            </p>
          </div>
          <div className="p-3 rounded-xl bg-surface-alt border border-border">
            <p className="text-[11px] uppercase tracking-wider text-ink-muted font-semibold">Percentage</p>
            <p className="text-lg font-bold text-primary mt-0.5">{formatPct(pct)}</p>
          </div>
          <div className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/20">
            <p className="text-[11px] uppercase tracking-wider text-emerald-700 dark:text-emerald-300 font-semibold">Correct</p>
            <p className="text-lg font-bold text-emerald-700 dark:text-emerald-300 mt-0.5">{review.correctCount}</p>
          </div>
          <div className="p-3 rounded-xl bg-red-500/10 border border-red-500/20">
            <p className="text-[11px] uppercase tracking-wider text-red-700 dark:text-red-300 font-semibold">Incorrect</p>
            <p className="text-lg font-bold text-red-700 dark:text-red-300 mt-0.5">{review.incorrectCount}</p>
          </div>
          <div className="p-3 rounded-xl bg-surface-alt border border-border">
            <p className="text-[11px] uppercase tracking-wider text-ink-muted font-semibold">Unanswered</p>
            <p className="text-lg font-bold text-ink mt-0.5">{review.unansweredCount}</p>
          </div>
          <div className="p-3 rounded-xl bg-surface-alt border border-border">
            <p className="text-[11px] uppercase tracking-wider text-ink-muted font-semibold">Total Questions</p>
            <p className="text-lg font-bold text-ink mt-0.5">{review.totalQuestions}</p>
          </div>
        </div>
      </section>

      {/* Filter Pills */}
      <div className="flex flex-wrap gap-2">
        {[
          { key: 'ALL', label: `All (${review.totalQuestions})` },
          { key: 'CORRECT', label: `Correct (${review.correctCount})` },
          { key: 'INCORRECT', label: `Incorrect (${review.incorrectCount})` },
          { key: 'UNANSWERED', label: `Unanswered (${review.unansweredCount})` }
        ].map((item) => (
          <button
            key={item.key}
            type="button"
            onClick={() => setFilter(item.key)}
            className={`px-3 py-1.5 rounded-lg text-xs font-semibold border transition ${
              filter === item.key
                ? 'bg-primary text-white border-primary'
                : 'bg-surface text-ink-muted border-border hover:text-ink hover:bg-surface-alt'
            }`}
          >
            {item.label}
          </button>
        ))}
      </div>

      {/* Question Cards */}
      {filteredQuestions.length === 0 ? (
        <div className="enterprise-card p-8 text-center text-xs text-ink-muted">
          No questions match the selected filter.
        </div>
      ) : (
        <div className="space-y-4">
          {filteredQuestions.map((q) => {
            const meta = outcomeMeta(q.outcomeStatus);
            const StatusIcon = meta.icon;
            const subjective = isSubjectiveType(q.questionType);
            const marksLabel =
              q.marksAwarded === null || q.marksAwarded === undefined
                ? `Pending / ${q.maxMarks}`
                : `${q.marksAwarded} / ${q.maxMarks}`;

            return (
              <article
                key={q.questionId}
                className={`enterprise-card p-5 space-y-4 border-l-4 ${meta.borderClass}`}
              >
                {/* Header */}
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs font-bold px-2 py-0.5 rounded bg-primary/10 text-primary">
                        Question {q.questionNumber}
                      </span>
                      <span className="text-[11px] font-medium px-2 py-0.5 rounded bg-surface-alt border border-border text-ink-muted">
                        {String(q.questionType || 'MCQ').replace(/_/g, ' ')}
                      </span>
                      <span
                        className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold border ${meta.badgeClass}`}
                      >
                        <StatusIcon className="w-3.5 h-3.5" />
                        {meta.label}
                      </span>
                    </div>
                  </div>
                  <div className="text-right shrink-0">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted font-semibold">Marks Awarded</p>
                    <p className="text-sm font-bold text-ink tabular-nums">{marksLabel}</p>
                  </div>
                </div>

                {/* Question Text & Images */}
                <div className="space-y-3">
                  <MathText text={q.questionText} className="text-sm sm:text-base font-medium text-ink leading-relaxed" />
                  {q.imageUrl && (
                    <QuestionImage src={q.imageUrl} alt={`Question ${q.questionNumber} diagram`} caption="" />
                  )}
                  {Array.isArray(q.additionalImageUrls) && q.additionalImageUrls.length > 0 && (
                    <div className="flex flex-wrap gap-3">
                      {q.additionalImageUrls.map((url, idx) => (
                        <QuestionImage key={url} src={url} alt={`Question ${q.questionNumber} figure ${idx + 2}`} />
                      ))}
                    </div>
                  )}
                </div>

                {/* MCQ / Objective Options */}
                {Array.isArray(q.options) && q.options.length > 0 && q.questionType !== 'TRUE_FALSE' && (
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    {q.options.map((opt) => {
                      const hasKey = q.outcomeStatus !== 'EVALUATION_UNAVAILABLE';
                      const isCorrectOpt = hasKey && opt.isCorrect;
                      const isWrongSelection = hasKey && opt.selectedByStudent && !opt.isCorrect;
                      let optClass = 'border-border bg-surface-alt/40 text-ink';
                      if (isCorrectOpt) {
                        optClass = 'border-emerald-500/50 bg-emerald-500/10 text-ink';
                      } else if (isWrongSelection) {
                        optClass = 'border-red-500/50 bg-red-500/10 text-ink';
                      } else if (opt.selectedByStudent) {
                        optClass = 'border-primary/50 bg-primary/10 text-ink';
                      }

                      return (
                        <div key={opt.id} className={`p-3 rounded-lg border text-xs flex items-start gap-2 min-w-0 ${optClass}`}>
                          <span className="font-bold shrink-0">{opt.optionLabel}.</span>
                          <div className="flex-1 min-w-0">
                            <OptionContent option={opt} maxImageHeightClass="max-h-36" />
                          </div>
                          <div className="flex items-center gap-1 shrink-0">
                            {isCorrectOpt && <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400" />}
                            {isWrongSelection && <XCircle className="w-4 h-4 text-red-600 dark:text-red-400" />}
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}

                {/* Submitted Answer & Authoritative Key */}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1 text-xs">
                  <div className="p-3 rounded-lg border border-border bg-surface-alt/60 space-y-1">
                    <p className="font-semibold text-ink-muted uppercase tracking-wider text-[10px]">
                      Your submitted answer
                    </p>
                    <div className="text-ink font-medium space-y-1.5">
                      {!subjective && Array.isArray(q.options) && q.options.some((o) => o.selectedByStudent) ? (
                        q.options
                          .filter((o) => o.selectedByStudent)
                          .map((o) => (
                            <div key={o.id} className="flex items-start gap-1.5 min-w-0">
                              <span className="font-semibold shrink-0">{o.optionLabel}.</span>
                              <OptionContent option={o} maxImageHeightClass="max-h-24" className="flex-1" />
                            </div>
                          ))
                      ) : q.submittedAnswer ? (
                        <MathText text={q.submittedAnswer} />
                      ) : (
                        <span className="italic text-ink-muted">Not answered</span>
                      )}
                    </div>
                  </div>

                  {!subjective && (
                    <div className="p-3 rounded-lg border border-border bg-surface-alt/60 space-y-1">
                      <p className="font-semibold text-ink-muted uppercase tracking-wider text-[10px]">
                        Correct answer
                      </p>
                      <div className="text-ink font-medium space-y-1.5">
                        {q.outcomeStatus === 'EVALUATION_UNAVAILABLE' ? (
                          <span className="italic text-ink-muted">Evaluation key unavailable</span>
                        ) : Array.isArray(q.options) && q.options.some((o) => o.isCorrect) ? (
                          q.options
                            .filter((o) => o.isCorrect)
                            .map((o) => (
                              <div key={o.id} className="flex items-start gap-1.5 min-w-0">
                                <span className="font-semibold shrink-0">{o.optionLabel}.</span>
                                <OptionContent option={o} maxImageHeightClass="max-h-24" className="flex-1" />
                              </div>
                            ))
                        ) : q.correctAnswer ? (
                          <MathText text={q.correctAnswer} />
                        ) : (
                          <span className="italic text-ink-muted">Evaluation key unavailable</span>
                        )}
                      </div>
                    </div>
                  )}

                  {subjective && (
                    <div className="p-3 rounded-lg border border-border bg-surface-alt/60 space-y-1">
                      <p className="font-semibold text-ink-muted uppercase tracking-wider text-[10px]">
                        Evaluation status
                      </p>
                      <p className="text-ink font-medium">
                        {q.outcomeStatus === 'MANUAL_EVALUATED'
                          ? 'Manually evaluated by Placement Officer'
                          : q.outcomeStatus === 'UNANSWERED'
                          ? 'No response submitted'
                          : 'Awaiting manual evaluation'}
                      </p>
                    </div>
                  )}
                </div>

                {/* Officer Explanation */}
                {q.explanation && q.explanation.trim() && (
                  <div className="p-3 rounded-lg border border-primary/25 bg-primary/5 text-xs space-y-1">
                    <p className="font-semibold text-primary uppercase tracking-wider text-[10px]">Explanation</p>
                    <MathText text={q.explanation} className="text-ink leading-relaxed" />
                  </div>
                )}

                {/* Evaluator Remarks for manually evaluated / descriptive questions */}
                {q.evaluatorRemarks && q.evaluatorRemarks.trim() && (
                  <div className="p-3 rounded-lg border border-secondary/30 bg-secondary/10 text-xs space-y-1">
                    <p className="font-semibold text-secondary uppercase tracking-wider text-[10px]">Officer Feedback</p>
                    <p className="text-ink leading-relaxed whitespace-pre-wrap">{q.evaluatorRemarks}</p>
                  </div>
                )}

                {subjective && q.markingRubric && q.markingRubric.trim() && (
                  <div className="p-3 rounded-lg border border-border bg-surface-alt/40 text-xs space-y-1">
                    <p className="font-semibold text-ink-muted uppercase tracking-wider text-[10px]">Marking Rubric</p>
                    <p className="text-ink-muted leading-relaxed whitespace-pre-wrap">{q.markingRubric}</p>
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}
