import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  FolderUp,
  Image as ImageIcon,
  RefreshCw,
  Search,
  Trash2,
  Upload,
  X
} from 'lucide-react';
import { api } from '../../api/client';

/**
 * Authenticated image preview component — fetches officer-only student photo
 * with Bearer JWT via axios blob response (never exposes public photo URLs).
 */
function AuthenticatedPhotoThumb({ studentCode, versionKey }) {
  const [src, setSrc] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let active = true;
    let objectUrl = null;
    setFailed(false);
    setSrc(null);
    api
      .get(`/student-photos/${encodeURIComponent(studentCode)}/image`, {
        responseType: 'blob',
        params: { v: versionKey || 1 }
      })
      .then((res) => {
        if (!active) return;
        objectUrl = URL.createObjectURL(res.data);
        setSrc(objectUrl);
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => {
      active = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [studentCode, versionKey]);

  if (failed || !src) {
    return (
      <div className="w-10 h-10 rounded-lg bg-surface-alt border border-border flex items-center justify-center text-ink-muted shrink-0">
        <ImageIcon className="w-4 h-4" />
      </div>
    );
  }
  return (
    <img
      src={src}
      alt={`Official photo ${studentCode}`}
      className="w-10 h-10 rounded-lg object-cover border border-border shrink-0"
    />
  );
}

// Extensible image format registry kept consistent with backend StudentPhotoService
const SUPPORTED_PHOTO_EXTS = ['jpg', 'jpeg', 'jpe', 'jfif', 'png', 'webp', 'gif', 'bmp', 'tif', 'tiff', 'avif'];
const KNOWN_IMAGE_EXTS = [...SUPPORTED_PHOTO_EXTS, 'heic', 'heif'];
const UNDECODABLE_RECOGNIZED_EXTS = ['heic', 'heif'];
// Formats whose native <img> decoding varies across browsers — defer deep decode check to server ImageIO/Pillow
const BROWSER_DECODE_SKIP_EXTS = ['tif', 'tiff', 'avif'];
const MAX_PHOTO_BYTES = 5 * 1024 * 1024;
const BATCH_SIZE = 10;

function normalizeRollCode(raw) {
  return String(raw || '').trim().toUpperCase();
}

/**
 * Extract roll number from filename by removing ALL consecutive trailing recognized
 * image extensions (case-insensitively) and trimming whitespace:
 *   "240004.jpg"         -> "240004"
 *   "240005.jpg.jpeg"    -> "240005"
 *   "240006.PNG"         -> "240006"
 *   "240008.tiff"        -> "240008"
 *   "240009.heic"        -> "240009"
 *   "240010.jpg.jpg.png" -> "240010"
 * Never strips non-extension suffixes or matches by student name.
 */
function parsePhotoFilename(rawName) {
  const base = String(rawName || '').replace(/\\/g, '/').split('/').pop().trim();
  const lastDot = base.lastIndexOf('.');
  if (lastDot <= 0 || lastDot === base.length - 1) {
    return { baseName: base, ext: '', stem: base, normalizedRoll: '', strippedRepeatedExt: false };
  }
  const ext = base.slice(lastDot + 1).trim().toLowerCase();
  if (!KNOWN_IMAGE_EXTS.includes(ext)) {
    return { baseName: base, ext, stem: base.slice(0, lastDot).trim(), normalizedRoll: '', strippedRepeatedExt: false };
  }
  let stem = base.slice(0, lastDot).trim();
  let strippedRepeatedExt = false;
  while (true) {
    const prevDot = stem.lastIndexOf('.');
    if (prevDot <= 0 || prevDot >= stem.length - 1) break;
    const inner = stem.slice(prevDot + 1).trim().toLowerCase();
    if (!KNOWN_IMAGE_EXTS.includes(inner)) break;
    stem = stem.slice(0, prevDot).trim();
    strippedRepeatedExt = true;
  }
  return {
    baseName: base,
    ext,
    stem: stem.trim(),
    normalizedRoll: normalizeRollCode(stem),
    strippedRepeatedExt
  };
}

function checkImageReadable(file, ext) {
  if (BROWSER_DECODE_SKIP_EXTS.includes(ext)) {
    return Promise.resolve(true);
  }
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      resolve(img.naturalWidth > 0 && img.naturalHeight > 0);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      resolve(false);
    };
    img.src = url;
  });
}

export default function StudentPhotoManagementCard({ unlockToken, masterSheetConfigured, onSessionExpired }) {
  const folderInputRef = useRef(null);
  const filesInputRef = useRef(null);
  const replaceInputRef = useRef(null);
  const replaceTargetCodeRef = useRef('');

  const [loading, setLoading] = useState(false);
  const [summary, setSummary] = useState({
    masterSheetActive: false,
    totalStudents: 0,
    uploadedCount: 0,
    missingCount: 0,
    students: []
  });
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState('ALL'); // ALL | UPLOADED | MISSING
  const [overwriteExisting, setOverwriteExisting] = useState(false);
  const [versionTick, setVersionTick] = useState(1);

  const [scanning, setScanning] = useState(false);
  const [pendingScan, setPendingScan] = useState(null);
  const [duplicateChoices, setDuplicateChoices] = useState({});
  const [uploading, setUploading] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadCounts, setUploadCounts] = useState({ done: 0, total: 0 });
  const [uploadReport, setUploadReport] = useState(null);
  const [error, setError] = useState('');
  const [banner, setBanner] = useState('');
  const [busyCode, setBusyCode] = useState('');

  const authHeaders = () => ({
    headers: { 'X-Master-Sheet-Token': unlockToken }
  });

  const handleAuthError = (err) => {
    const msg = String(err?.message || '');
    if (msg.toLowerCase().includes('locked') || msg.toLowerCase().includes('expired')) {
      onSessionExpired?.();
      return true;
    }
    return false;
  };

  const loadPhotoStatus = async () => {
    if (!unlockToken) return;
    setLoading(true);
    setError('');
    try {
      const res = await api.get('/student-photos/status', authHeaders());
      const d = res.data?.data || {};
      setSummary({
        masterSheetActive: Boolean(d.masterSheetActive),
        totalStudents: d.totalStudents ?? 0,
        uploadedCount: d.uploadedCount ?? 0,
        missingCount: d.missingCount ?? 0,
        students: Array.isArray(d.students) ? d.students : []
      });
      setVersionTick((v) => v + 1);
    } catch (err) {
      if (!handleAuthError(err)) {
        setError(err.message || 'Unable to load student photo status.');
      }
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadPhotoStatus();
  }, [unlockToken, masterSheetConfigured]);

  const handleBulkFiles = async (fileList) => {
    const allFiles = Array.from(fileList || []);
    if (allFiles.length === 0) return;

    const candidates = allFiles.filter((f) => {
      const lower = (f.name || '').toLowerCase();
      return !lower.startsWith('.') && lower !== 'thumbs.db' && lower !== 'desktop.ini';
    });
    if (candidates.length === 0) {
      setError('No usable files were found in the selected folder.');
      return;
    }

    setScanning(true);
    setError('');
    setBanner('');
    setUploadReport(null);
    setPendingScan(null);
    setDuplicateChoices({});

    try {
      const studentByRoll = new Map();
      for (const s of summary.students) {
        const key = normalizeRollCode(s.studentCode);
        if (key) studentByRoll.set(key, s);
      }

      const items = [];
      const rollBuckets = new Map();

      for (const f of candidates) {
        const relativePath = f.webkitRelativePath || f.name;
        const parsed = parsePhotoFilename(f.name);
        if (!KNOWN_IMAGE_EXTS.includes(parsed.ext)) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            status: 'INVALID',
            reason: `Unsupported file format '.${parsed.ext || 'none'}'. Supported image formats: JPG, JPEG, JPE, JFIF, PNG, WebP, GIF, BMP, TIFF/TIF, AVIF.`
          });
          continue;
        }
        if (UNDECODABLE_RECOGNIZED_EXTS.includes(parsed.ext)) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            studentCode: parsed.stem,
            status: 'UNSUPPORTED',
            reason: `Format '${parsed.ext.toUpperCase()}' is recognized for roll number '${parsed.stem}', but the current server decoder does not support ${parsed.ext.toUpperCase()}. Convert to JPG, PNG, WebP, GIF, BMP, TIFF, or AVIF.`
          });
          continue;
        }
        if (f.size === 0) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            status: 'INVALID',
            reason: 'File is empty.'
          });
          continue;
        }
        if (f.size > MAX_PHOTO_BYTES) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            status: 'INVALID',
            reason: 'File exceeds maximum allowed size (5 MB).'
          });
          continue;
        }
        if (!parsed.normalizedRoll) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            status: 'INVALID',
            reason: "Filename must be the student's roll number (e.g., 240004.jpg)."
          });
          continue;
        }

        const readable = await checkImageReadable(f, parsed.ext);
        if (!readable) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            status: 'INVALID',
            reason: 'File is unreadable or corrupted image data.'
          });
          continue;
        }

        const matchedStudent = studentByRoll.get(parsed.normalizedRoll);
        if (!matchedStudent) {
          items.push({
            id: `${relativePath}-${f.size}-${f.lastModified}`,
            file: f,
            filename: parsed.baseName,
            relativePath,
            studentCode: parsed.stem,
            normalizedFromDoubleExtension: parsed.strippedRepeatedExt,
            status: 'UNMATCHED',
            reason: `Roll number '${parsed.stem}' was not found in the active Master Sheet.`
          });
          continue;
        }

        const item = {
          id: `${relativePath}-${f.size}-${f.lastModified}`,
          file: f,
          filename: parsed.baseName,
          relativePath,
          studentId: matchedStudent.studentId,
          studentCode: matchedStudent.studentCode,
          studentName: matchedStudent.fullName,
          hasExistingPhoto: Boolean(matchedStudent.hasPhoto),
          normalizedFromDoubleExtension: parsed.strippedRepeatedExt,
          normalizedRoll: parsed.normalizedRoll,
          status: matchedStudent.hasPhoto ? 'EXISTING' : 'MATCHED',
          reason: parsed.strippedRepeatedExt
            ? `Matched ${matchedStudent.studentCode} (repeated image extensions normalized)`
            : `Matched ${matchedStudent.studentCode}`
        };
        items.push(item);
        if (!rollBuckets.has(parsed.normalizedRoll)) {
          rollBuckets.set(parsed.normalizedRoll, []);
        }
        rollBuckets.get(parsed.normalizedRoll).push(item);
      }

      const duplicateGroups = [];
      for (const [roll, group] of rollBuckets.entries()) {
        if (group.length > 1) {
          group.forEach((it) => {
            it.status = 'DUPLICATE';
            it.reason = `Multiple files map to roll number '${it.studentCode}'. Select one below.`;
          });
          duplicateGroups.push({ roll, studentCode: group[0].studentCode, studentName: group[0].studentName, items: group });
        }
      }

      setPendingScan({
        totalFiles: items.length,
        items,
        duplicateGroups,
        matchedCount: items.filter((i) => i.status === 'MATCHED').length,
        existingCount: items.filter((i) => i.status === 'EXISTING').length,
        unmatchedCount: items.filter((i) => i.status === 'UNMATCHED').length,
        duplicateCount: duplicateGroups.reduce((acc, g) => acc + g.items.length, 0),
        invalidCount: items.filter((i) => i.status === 'INVALID' || i.status === 'UNSUPPORTED').length,
        doubleExtCount: items.filter((i) => i.normalizedFromDoubleExtension).length
      });
    } finally {
      setScanning(false);
    }
  };

  const confirmAndUploadScannedFolder = async () => {
    if (!pendingScan) return;
    const preRejectedResults = [];
    const toUpload = [];

    for (const item of pendingScan.items) {
      if (item.status === 'INVALID' || item.status === 'UNSUPPORTED' || item.status === 'UNMATCHED') {
        preRejectedResults.push({
          filename: item.filename,
          relativePath: item.relativePath,
          status: item.status,
          message: item.reason
        });
      } else if (item.status === 'DUPLICATE') {
        const chosenId = duplicateChoices[item.normalizedRoll];
        if (chosenId === item.id) {
          if (item.hasExistingPhoto && !overwriteExisting) {
            preRejectedResults.push({
              filename: item.filename,
              relativePath: item.relativePath,
              status: 'SKIPPED_EXISTING',
              message: `Photo already exists for ${item.studentCode}. Enable replacement to overwrite.`
            });
          } else {
            toUpload.push(item);
          }
        } else {
          preRejectedResults.push({
            filename: item.filename,
            relativePath: item.relativePath,
            status: 'DUPLICATE',
            message: chosenId
              ? `Skipped in favor of selected file for ${item.studentCode}.`
              : `Unresolved duplicate for ${item.studentCode}. Skipped.`
          });
        }
      } else if (item.status === 'EXISTING' && !overwriteExisting) {
        preRejectedResults.push({
          filename: item.filename,
          relativePath: item.relativePath,
          status: 'SKIPPED_EXISTING',
          message: `Photo already exists for ${item.studentCode}. Enable replacement to overwrite.`
        });
      } else {
        toUpload.push(item);
      }
    }

    const aggregate = {
      totalFiles: pendingScan.totalFiles,
      uploadedCount: 0,
      replacedCount: 0,
      skippedExistingCount: preRejectedResults.filter((r) => r.status === 'SKIPPED_EXISTING').length,
      duplicateCount: preRejectedResults.filter((r) => r.status === 'DUPLICATE').length,
      unmatchedCount: preRejectedResults.filter((r) => r.status === 'UNMATCHED').length,
      invalidCount: preRejectedResults.filter((r) => r.status === 'INVALID' || r.status === 'UNSUPPORTED').length,
      results: [...preRejectedResults]
    };

    if (toUpload.length === 0) {
      setUploadReport(aggregate);
      setPendingScan(null);
      setDuplicateChoices({});
      setBanner(
        `Scan finalized for ${aggregate.totalFiles} file(s): 0 uploaded, ${aggregate.skippedExistingCount} skipped existing, ${aggregate.duplicateCount} duplicate, ${aggregate.unmatchedCount} unmatched, ${aggregate.invalidCount} invalid.`
      );
      return;
    }

    setUploading(true);
    setUploadProgress(5);
    setUploadCounts({ done: 0, total: toUpload.length });
    setError('');
    setBanner('');

    try {
      let done = 0;
      for (let i = 0; i < toUpload.length; i += BATCH_SIZE) {
        const batch = toUpload.slice(i, i + BATCH_SIZE);
        const fd = new FormData();
        batch.forEach((item) => fd.append('files', item.file, item.relativePath || item.filename));
        fd.append('overwrite', String(overwriteExisting));

        try {
          const res = await api.post('/student-photos/bulk-upload', fd, authHeaders());
          const d = res.data?.data || {};
          aggregate.uploadedCount += d.uploadedCount || 0;
          aggregate.replacedCount += d.replacedCount || 0;
          aggregate.skippedExistingCount += d.skippedExistingCount || 0;
          aggregate.duplicateCount += d.duplicateCount || 0;
          aggregate.unmatchedCount += d.unmatchedCount || 0;
          aggregate.invalidCount += d.invalidCount || 0;
          if (Array.isArray(d.results)) {
            aggregate.results.push(...d.results);
          }
        } catch (batchErr) {
          if (handleAuthError(batchErr)) return;
          for (const item of batch) {
            aggregate.invalidCount += 1;
            aggregate.results.push({
              filename: item.filename,
              relativePath: item.relativePath,
              status: 'INVALID',
              message: batchErr.message || 'Upload batch failed.'
            });
          }
        }
        done += batch.length;
        setUploadCounts({ done, total: toUpload.length });
        setUploadProgress(Math.min(100, Math.round((done / toUpload.length) * 100)));
      }

      setUploadReport(aggregate);
      setPendingScan(null);
      setDuplicateChoices({});
      setBanner(
        `Processed ${aggregate.totalFiles} file(s): ${aggregate.uploadedCount} uploaded, ${aggregate.replacedCount} replaced, ${aggregate.skippedExistingCount} skipped existing, ${aggregate.duplicateCount} duplicate, ${aggregate.unmatchedCount} unmatched, ${aggregate.invalidCount} invalid.`
      );
      await loadPhotoStatus();
    } finally {
      setUploading(false);
      setUploadProgress(0);
      setUploadCounts({ done: 0, total: 0 });
    }
  };

  const handleReplaceSingle = async (studentCode, file) => {
    if (!file || !studentCode) return;
    setBusyCode(studentCode);
    setError('');
    setBanner('');
    try {
      const fd = new FormData();
      fd.append('file', file, file.name);
      await api.put(`/student-photos/${encodeURIComponent(studentCode)}`, fd, authHeaders());
      setBanner(`Official photograph updated for ${studentCode}.`);
      await loadPhotoStatus();
    } catch (err) {
      if (!handleAuthError(err)) {
        setError(err.message || `Failed to update photograph for ${studentCode}.`);
      }
    } finally {
      setBusyCode('');
    }
  };

  const handleDeletePhoto = async (studentCode) => {
    if (!window.confirm(`Remove the official photograph for roll number ${studentCode}?`)) return;
    setBusyCode(studentCode);
    setError('');
    setBanner('');
    try {
      await api.delete(`/student-photos/${encodeURIComponent(studentCode)}`, authHeaders());
      setBanner(`Official photograph removed for ${studentCode}.`);
      await loadPhotoStatus();
    } catch (err) {
      if (!handleAuthError(err)) {
        setError(err.message || `Failed to remove photograph for ${studentCode}.`);
      }
    } finally {
      setBusyCode('');
    }
  };

  const filteredStudents = useMemo(() => {
    const q = search.trim().toLowerCase();
    return summary.students.filter((s) => {
      if (filter === 'UPLOADED' && !s.hasPhoto) return false;
      if (filter === 'MISSING' && s.hasPhoto) return false;
      if (!q) return true;
      return (
        String(s.studentCode || '').toLowerCase().includes(q) ||
        String(s.fullName || '').toLowerCase().includes(q) ||
        String(s.branch || '').toLowerCase().includes(q) ||
        String(s.department || '').toLowerCase().includes(q)
      );
    });
  }, [summary.students, search, filter]);

  const issueResults = useMemo(
    () => (uploadReport?.results || []).filter((r) => r.status !== 'UPLOADED' && r.status !== 'REPLACED'),
    [uploadReport]
  );

  return (
    <div className="enterprise-card p-6 sm:p-7 space-y-5 flex flex-col justify-between">
      {/* Hidden file inputs */}
      <input
        ref={folderInputRef}
        type="file"
        webkitdirectory=""
        directory=""
        multiple
        accept="image/*,.jpg,.jpeg,.jpe,.jfif,.png,.webp,.gif,.bmp,.tif,.tiff,.avif,.heic,.heif"
        className="hidden"
        onChange={(e) => {
          const files = e.target.files;
          handleBulkFiles(files);
          e.target.value = '';
        }}
      />
      <input
        ref={filesInputRef}
        type="file"
        multiple
        accept="image/*,.jpg,.jpeg,.jpe,.jfif,.png,.webp,.gif,.bmp,.tif,.tiff,.avif,.heic,.heif"
        className="hidden"
        onChange={(e) => {
          const files = e.target.files;
          handleBulkFiles(files);
          e.target.value = '';
        }}
      />
      <input
        ref={replaceInputRef}
        type="file"
        accept="image/*,.jpg,.jpeg,.jpe,.jfif,.png,.webp,.gif,.bmp,.tif,.tiff,.avif,.heic,.heif"
        className="hidden"
        onChange={(e) => {
          const file = e.target.files?.[0];
          const code = replaceTargetCodeRef.current;
          replaceTargetCodeRef.current = '';
          e.target.value = '';
          if (file && code) handleReplaceSingle(code, file);
        }}
      />

      <div className="space-y-4">
        {/* Header + Tabs */}
        <div className="flex flex-wrap items-start justify-between gap-3 border-b border-border pb-3">
          <div className="flex items-start gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-secondary/10 text-secondary flex items-center justify-center shrink-0">
              <Camera className="w-5 h-5" />
            </div>
            <div>
              <h3 className="text-base font-bold text-ink">Student Photo Management</h3>
              <p className="text-xs text-ink-muted">
                Upload passport-size photos named by roll number (e.g., <code className="font-mono">240004.jpg</code>).
              </p>
            </div>
          </div>

          <span className="px-2.5 py-1 rounded-full border border-border bg-surface-alt text-[11px] font-semibold text-ink-muted">
            {summary.uploadedCount}/{summary.totalStudents} Uploaded
          </span>
        </div>

        {/* Status feedback */}
        {banner && (
          <div className="p-3 rounded-lg text-xs text-success border border-emerald-500/40 bg-emerald-500/10 flex items-center justify-between gap-2">
            <span className="inline-flex items-center gap-2">
              <CheckCircle2 className="w-4 h-4 shrink-0" /> {banner}
            </span>
            <button type="button" onClick={() => setBanner('')}><X className="w-3.5 h-3.5" /></button>
          </div>
        )}
        {error && (
          <div className="p-3 rounded-lg text-xs text-danger border border-danger/50 bg-red-500/10 flex items-center justify-between gap-2">
            <span className="inline-flex items-center gap-2">
              <AlertCircle className="w-4 h-4 shrink-0" /> {error}
            </span>
            <button type="button" onClick={() => setError('')}><X className="w-3.5 h-3.5" /></button>
          </div>
        )}

        <div className="space-y-4">
            {/* Compact KPI row */}
            <div className="grid grid-cols-3 gap-2.5 text-center text-xs">
              <div className="p-2.5 rounded-lg bg-surface-alt border border-border">
                <p className="text-lg font-bold text-ink tabular-nums">{summary.totalStudents}</p>
                <p className="text-[11px] text-ink-muted">Master Sheet</p>
              </div>
              <div className="p-2.5 rounded-lg bg-emerald-500/10 border border-emerald-500/30">
                <p className="text-lg font-bold text-success tabular-nums">{summary.uploadedCount}</p>
                <p className="text-[11px] text-ink-muted">Uploaded</p>
              </div>
              <div className="p-2.5 rounded-lg bg-amber-500/10 border border-amber-500/30">
                <p className="text-lg font-bold text-warning tabular-nums">{summary.missingCount}</p>
                <p className="text-[11px] text-ink-muted">Missing</p>
              </div>
            </div>

            {/* Action buttons */}
            <div className="flex flex-wrap items-center gap-2.5">
              <button
                type="button"
                disabled={uploading || scanning || !summary.masterSheetActive}
                onClick={() => folderInputRef.current?.click()}
                className="btn-primary text-xs px-4 py-2"
              >
                <FolderUp className="w-4 h-4" />
                {scanning ? 'Scanning Folder...' : uploading ? `Uploading (${uploadProgress}%)...` : 'Upload Student Photos'}
              </button>
              <button
                type="button"
                disabled={uploading || scanning || !summary.masterSheetActive}
                onClick={() => filesInputRef.current?.click()}
                className="btn-secondary text-xs px-3 py-2"
              >
                <Upload className="w-3.5 h-3.5" /> Select Files
              </button>
              <button
                type="button"
                disabled={loading}
                onClick={loadPhotoStatus}
                className="btn-secondary text-xs px-2.5 py-2"
                title="Refresh photo status"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
              </button>
            </div>

            <label className="inline-flex items-center gap-2 text-[11px] text-ink-muted cursor-pointer select-none">
              <input
                type="checkbox"
                checked={overwriteExisting}
                onChange={(e) => setOverwriteExisting(e.target.checked)}
              />
              Replace existing photo when roll number already has one
            </label>

            {/* Pre-upload folder scan summary & confirmation */}
            {pendingScan && !uploading && (
              <div className="p-3.5 rounded-xl bg-surface-alt border border-primary/30 space-y-3 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <p className="font-semibold text-ink">
                    Folder Scan Summary ({pendingScan.totalFiles} files found)
                  </p>
                  <button
                    type="button"
                    onClick={() => { setPendingScan(null); setDuplicateChoices({}); }}
                    className="text-ink-muted hover:text-ink"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
                <div className="flex flex-wrap gap-1.5 text-[11px]">
                  <span className="px-2 py-0.5 rounded bg-emerald-500/15 text-success font-medium">Matched: {pendingScan.matchedCount}</span>
                  <span className="px-2 py-0.5 rounded bg-primary/15 text-primary font-medium">Existing: {pendingScan.existingCount}</span>
                  {pendingScan.duplicateCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-amber-500/15 text-warning font-medium">Duplicates: {pendingScan.duplicateCount}</span>
                  )}
                  {pendingScan.unmatchedCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-red-500/15 text-danger font-medium">Unmatched: {pendingScan.unmatchedCount}</span>
                  )}
                  {pendingScan.invalidCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-red-500/15 text-danger font-medium">Invalid: {pendingScan.invalidCount}</span>
                  )}
                </div>
                {pendingScan.existingCount > 0 && (
                  <p className="text-[11px] text-ink-muted">
                    {overwriteExisting
                      ? `${pendingScan.existingCount} existing photo(s) WILL be replaced because replacement is enabled.`
                      : `${pendingScan.existingCount} existing photo(s) will be skipped unless you enable replacement above.`}
                  </p>
                )}
                {pendingScan.doubleExtCount > 0 && (
                  <p className="text-[11px] text-primary">
                    {pendingScan.doubleExtCount} file(s) had a redundant double image extension (e.g., <code>.jpg.jpg</code>) and were normalized to the roll number.
                  </p>
                )}
                {pendingScan.duplicateGroups.length > 0 && (
                  <div className="space-y-2 border-t border-border pt-2">
                    <p className="font-semibold text-warning text-[11px]">
                      Resolve duplicate roll numbers (choose one file per student or leave skipped):
                    </p>
                    {pendingScan.duplicateGroups.map((g) => (
                      <div key={g.roll} className="p-2 rounded-lg bg-surface border border-border space-y-1 text-[11px]">
                        <p className="font-semibold text-ink">
                          <span className="font-mono">{g.studentCode}</span> — {g.studentName}
                        </p>
                        {g.items.map((it) => (
                          <label key={it.id} className="flex items-center gap-2 cursor-pointer text-ink-muted">
                            <input
                              type="radio"
                              name={`dup-${g.roll}`}
                              checked={duplicateChoices[g.roll] === it.id}
                              onChange={() => setDuplicateChoices((prev) => ({ ...prev, [g.roll]: it.id }))}
                            />
                            <span className="font-mono text-ink truncate">{it.relativePath || it.filename}</span>
                          </label>
                        ))}
                      </div>
                    ))}
                  </div>
                )}
                <div className="flex items-center justify-end gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => { setPendingScan(null); setDuplicateChoices({}); }}
                    className="btn-secondary text-xs px-3 py-1.5 min-h-[30px]"
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    onClick={confirmAndUploadScannedFolder}
                    className="btn-primary text-xs px-3.5 py-1.5 min-h-[30px]"
                  >
                    <Upload className="w-3.5 h-3.5" /> Confirm &amp; Upload
                  </button>
                </div>
              </div>
            )}

            {uploading && (
              <div className="space-y-1.5 text-xs">
                <div className="flex justify-between">
                  <span className="font-medium text-ink">
                    Uploading student photos ({uploadCounts.done}/{uploadCounts.total})...
                  </span>
                  <span className="tabular-nums text-ink-muted">{uploadProgress}%</span>
                </div>
                <div className="w-full h-2 bg-border rounded-full overflow-hidden">
                  <div className="h-full bg-secondary transition-all duration-200" style={{ width: `${uploadProgress}%` }} />
                </div>
              </div>
            )}

            {/* Upload report summary */}
            {uploadReport && (
              <div className="p-3 rounded-lg bg-surface-alt border border-border space-y-2 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2 font-semibold text-ink">
                  <span>Last Bulk Upload Report ({uploadReport.totalFiles} files)</span>
                  <button type="button" onClick={() => setUploadReport(null)} className="text-ink-muted hover:text-ink">
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
                <div className="flex flex-wrap gap-2 text-[11px]">
                  <span className="px-2 py-0.5 rounded bg-emerald-500/15 text-success font-medium">Uploaded: {uploadReport.uploadedCount}</span>
                  <span className="px-2 py-0.5 rounded bg-primary/15 text-primary font-medium">Replaced: {uploadReport.replacedCount}</span>
                  {(uploadReport.skippedExistingCount || 0) > 0 && (
                    <span className="px-2 py-0.5 rounded bg-amber-500/15 text-warning font-medium">Skipped Existing: {uploadReport.skippedExistingCount}</span>
                  )}
                  {uploadReport.duplicateCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-amber-500/15 text-warning font-medium">Duplicates: {uploadReport.duplicateCount}</span>
                  )}
                  {uploadReport.unmatchedCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-red-500/15 text-danger font-medium">Unmatched: {uploadReport.unmatchedCount}</span>
                  )}
                  {uploadReport.invalidCount > 0 && (
                    <span className="px-2 py-0.5 rounded bg-red-500/15 text-danger font-medium">Invalid: {uploadReport.invalidCount}</span>
                  )}
                </div>
                {issueResults.length > 0 && (
                  <ul className="max-h-36 overflow-y-auto divide-y divide-border text-[11px] text-ink-muted pt-1">
                    {issueResults.slice(0, 50).map((r, i) => (
                      <li key={`${r.relativePath || r.filename}-${i}`} className="py-1 flex items-start justify-between gap-2">
                        <span className="font-mono text-ink truncate" title={r.relativePath || r.filename}>
                          {r.relativePath || r.filename}
                        </span>
                        <span className="text-right text-danger shrink-0">{r.status}: {r.message}</span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            )}

            {/* Search & filter for Master Sheet student photo statuses */}
            {summary.masterSheetActive ? (
              <div className="space-y-2.5">
                <div className="flex flex-wrap items-center gap-2">
                  <div className="relative flex-1 min-w-[160px]">
                    <Search className="w-3.5 h-3.5 text-ink-muted absolute left-2.5 top-1/2 -translate-y-1/2" />
                    <input
                      value={search}
                      onChange={(e) => setSearch(e.target.value)}
                      placeholder="Search roll no. or name..."
                      className="enterprise-input pl-8 py-1.5 text-xs"
                    />
                  </div>
                  <div className="inline-flex rounded-lg border border-border overflow-hidden text-[11px]">
                    {['ALL', 'UPLOADED', 'MISSING'].map((f) => (
                      <button
                        key={f}
                        type="button"
                        onClick={() => setFilter(f)}
                        className={`px-2.5 py-1.5 font-semibold ${
                          filter === f ? 'bg-secondary text-white' : 'bg-surface-alt text-ink-muted hover:text-ink'
                        }`}
                      >
                        {f === 'ALL' ? 'All' : f === 'UPLOADED' ? 'Uploaded' : 'Missing'}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="border border-border rounded-xl max-h-64 overflow-y-auto divide-y divide-border">
                  {filteredStudents.length === 0 ? (
                    <p className="p-4 text-xs text-center text-ink-muted">No students match the selected filter.</p>
                  ) : (
                    filteredStudents.map((s) => (
                      <div key={s.studentId} className="p-2.5 flex items-center justify-between gap-2.5 text-xs">
                        <div className="flex items-center gap-2.5 min-w-0">
                          {s.hasPhoto ? (
                            <AuthenticatedPhotoThumb studentCode={s.studentCode} versionKey={versionTick} />
                          ) : (
                            <div className="w-10 h-10 rounded-lg bg-amber-500/10 border border-amber-400/40 flex items-center justify-center text-warning shrink-0">
                              <Camera className="w-4 h-4" />
                            </div>
                          )}
                          <div className="min-w-0">
                            <p className="font-mono font-semibold text-ink truncate">{s.studentCode}</p>
                            <p className="text-[11px] text-ink-muted truncate">{s.fullName}</p>
                          </div>
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0">
                          <span
                            className={`text-[10px] font-semibold px-2 py-0.5 rounded-full ${
                              s.hasPhoto
                                ? 'bg-emerald-500/10 text-success border border-emerald-400/40'
                                : 'bg-amber-500/10 text-warning border border-amber-400/40'
                            }`}
                          >
                            {s.hasPhoto ? 'Uploaded' : 'Missing'}
                          </span>
                          <button
                            type="button"
                            disabled={busyCode === s.studentCode}
                            onClick={() => {
                              replaceTargetCodeRef.current = s.studentCode;
                              replaceInputRef.current?.click();
                            }}
                            className="btn-secondary text-[10px] px-2 py-1 min-h-[26px]"
                            title={s.hasPhoto ? 'Replace photo' : 'Upload photo'}
                          >
                            {s.hasPhoto ? 'Replace' : 'Upload'}
                          </button>
                          {s.hasPhoto && (
                            <button
                              type="button"
                              disabled={busyCode === s.studentCode}
                              onClick={() => handleDeletePhoto(s.studentCode)}
                              className="p-1.5 rounded border border-red-400/50 text-danger hover:bg-red-500/10"
                              title="Remove photo"
                            >
                              <Trash2 className="w-3 h-3" />
                            </button>
                          )}
                        </div>
                      </div>
                    ))
                  )}
                </div>
              </div>
            ) : (
              <p className="text-xs text-ink-muted p-3 rounded-lg bg-surface-alt border border-border">
                Upload and activate a Master Sheet first to map student passport photographs by roll number.
              </p>
            )}
          </div>
      </div>

      <p className="text-[11px] text-ink-muted leading-relaxed border-t border-border pt-3">
        Photos are stored privately on the server, never exposed through public URLs, and matched strictly by Master Sheet roll number for exam-entry identity verification.
      </p>
    </div>
  );
}
