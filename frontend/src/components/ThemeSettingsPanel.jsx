import React, { useEffect, useMemo, useState } from 'react';
import { Check, Monitor, Moon, RotateCcw, Save, Sliders, Sun } from 'lucide-react';
import { PREDEFINED_THEMES, useTheme } from '../context/ThemeContext';
import PageHeader from './PageHeader';
import TiltCard3D from './3d/TiltCard3D';
import Scene3DBanner from './3d/Scene3DBanner';

const COLOR_FIELDS = [
  { key: 'primary', label: 'Primary Colour', hint: 'Active navigation items & headings' },
  { key: 'secondary', label: 'Secondary Colour', hint: 'Supporting highlights & chart series' },
  { key: 'accent', label: 'Accent Colour', hint: 'Focus rings, links & active indicators' },
  { key: 'sidebar', label: 'Sidebar Colour', hint: 'Left navigation rail background' },
  { key: 'navbar', label: 'Navigation Bar Colour', hint: 'Top institutional header bar' },
  { key: 'background', label: 'Background Colour', hint: 'Main application workspace canvas' },
  { key: 'card', label: 'Card Colour', hint: 'Panels, tables & modal surfaces' },
  { key: 'button', label: 'Button Colour', hint: 'Primary action button fill' },
  { key: 'text', label: 'Text Colour', hint: 'Primary heading & body ink' }
];

function isValidHex(val) {
  return /^#[0-9a-fA-F]{6}$/.test(val);
}

export default function ThemeSettingsPanel() {
  const {
    themeConfig,
    systemPrefersDark,
    applyThemeConfig,
    savePreferences,
    resetToDefault,
    computeThemeVars
  } = useTheme();

  const [draft, setDraft] = useState(themeConfig);
  const [statusMsg, setStatusMsg] = useState('');

  useEffect(() => {
    setDraft(themeConfig);
  }, [themeConfig]);

  const effectiveDraftDark =
    draft.mode === 'system' ? systemPrefersDark : draft.mode === 'dark';

  const previewComputed = useMemo(() => computeThemeVars(draft), [draft, systemPrefersDark]);

  const handleModeChange = (nextMode) => {
    const preset = PREDEFINED_THEMES.find((p) => p.id === draft.presetId) || PREDEFINED_THEMES[0];
    const effDark = nextMode === 'system' ? systemPrefersDark : nextMode === 'dark';
    setDraft((prev) => ({
      ...prev,
      mode: nextMode,
      customColors: prev.useCustomColors
        ? prev.customColors
        : { ...(effDark ? preset.dark : preset.light) }
    }));
    setStatusMsg('');
  };

  const handleSelectPreset = (preset) => {
    const palette = effectiveDraftDark ? preset.dark : preset.light;
    setDraft((prev) => ({
      ...prev,
      presetId: preset.id,
      useCustomColors: false,
      customColors: { ...palette }
    }));
    setStatusMsg('');
  };

  const handleColorTokenChange = (key, value) => {
    setDraft((prev) => ({
      ...prev,
      useCustomColors: true,
      customColors: {
        ...prev.customColors,
        [key]: value
      }
    }));
    setStatusMsg('');
  };

  const handleApplyTheme = () => {
    applyThemeConfig(draft, false);
    setStatusMsg('Theme applied to active session. Click "Save Preferences" to persist across reloads.');
  };

  const handleSavePreferences = () => {
    savePreferences(draft);
    setStatusMsg('Preferences saved to browser storage and applied across the portal.');
  };

  const handleReset = () => {
    const resetCfg = resetToDefault();
    setDraft(resetCfg);
    setStatusMsg('Appearance reset to Institutional Blue (Light Mode) defaults.');
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="System Preferences"
        title="Appearance & Theme Customization"
        description="Configure display mode, select from 12 institutional colour palettes, or fine-tune individual UI surface tokens with live preview."
        actions={
          <>
            <button type="button" onClick={handleReset} className="btn-secondary">
              <RotateCcw className="w-3.5 h-3.5" />
              Reset to Default
            </button>
            <button type="button" onClick={handleApplyTheme} className="btn-secondary">
              Apply Theme
            </button>
            <button type="button" onClick={handleSavePreferences} className="btn-primary">
              <Save className="w-3.5 h-3.5" />
              Save Preferences
            </button>
          </>
        }
      />

      {statusMsg && (
        <div className="enterprise-card px-4 py-2.5 text-xs font-medium text-ink bg-surface-alt flex items-center gap-2">
          <Check className="w-4 h-4 text-success shrink-0" />
          <span>{statusMsg}</span>
        </div>
      )}

      <Scene3DBanner
        scene="settings"
        badge="3D Theme & Colour Studio"
        title="Live Appearance Customisation"
        subtitle="Customize Light/Dark mode, 12 institutional palettes, and individual HEX colour tokens."
      />

      {/* 1. Display Mode */}
      <section className="enterprise-card p-5 space-y-3">
        <div>
          <h3 className="text-sm font-semibold text-ink">Display Mode</h3>
          <p className="text-xs text-ink-muted">
            Choose Light, Dark, or follow your operating system appearance automatically.
          </p>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
          {[
            { id: 'light', label: 'Light Mode', desc: 'Crisp institutional daylight surfaces', icon: Sun },
            { id: 'dark', label: 'Dark Mode', desc: 'Low-glare slate surfaces for extended monitoring', icon: Moon },
            { id: 'system', label: 'System Default', desc: `Follows OS setting (${systemPrefersDark ? 'Dark' : 'Light'})`, icon: Monitor }
          ].map((opt) => {
            const Icon = opt.icon;
            const active = draft.mode === opt.id;
            return (
              <button
                key={opt.id}
                type="button"
                onClick={() => handleModeChange(opt.id)}
                className={`p-3.5 rounded border text-left transition flex items-start gap-3 ${
                  active
                    ? 'border-accent bg-surface-alt ring-1 ring-accent'
                    : 'border-border hover:bg-surface-alt/60'
                }`}
              >
                <Icon className={`w-4 h-4 mt-0.5 shrink-0 ${active ? 'text-accent' : 'text-ink-muted'}`} />
                <div className="min-w-0 flex-1">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-ink">{opt.label}</span>
                    {active && <Check className="w-3.5 h-3.5 text-accent shrink-0" />}
                  </div>
                  <p className="text-[11px] text-ink-muted mt-0.5">{opt.desc}</p>
                </div>
              </button>
            );
          })}
        </div>
      </section>

      {/* 2. Predefined Colour Themes (12 Palettes) */}
      <section className="enterprise-card p-5 space-y-3">
        <div>
          <h3 className="text-sm font-semibold text-ink">Predefined Institutional Colour Themes</h3>
          <p className="text-xs text-ink-muted">
            Select a curated university palette. Each theme adapts automatically for Light and Dark modes.
          </p>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
          {PREDEFINED_THEMES.map((preset) => {
            const selected = !draft.useCustomColors && draft.presetId === preset.id;
            const swatch = effectiveDraftDark ? preset.dark : preset.light;
            return (
              <TiltCard3D
                key={preset.id}
                as="button"
                type="button"
                onClick={() => handleSelectPreset(preset)}
                maxTilt={6}
                className={`p-3.5 text-left transition ${
                  selected
                    ? 'border-accent bg-surface-alt ring-2 ring-accent/70'
                    : 'border-border hover:bg-surface-alt/60'
                }`}
              >
                <div className="flex items-center justify-between mb-2.5">
                  <div className="flex items-center gap-1.5">
                    {[swatch.primary, swatch.secondary, swatch.accent, swatch.navbar, swatch.background].map((hex, i) => (
                      <span
                        key={i}
                        className="w-4 h-4 rounded-md border border-black/15 shadow-sm"
                        style={{ backgroundColor: hex }}
                      />
                    ))}
                  </div>
                  {selected && <Check className="w-3.5 h-3.5 text-accent shrink-0" />}
                </div>
                <p className="text-xs font-semibold text-ink">{preset.name}</p>
                <p className="text-[11px] text-ink-muted mt-0.5 line-clamp-1">{preset.description}</p>
              </TiltCard3D>
            );
          })}
        </div>
      </section>

      {/* 3. Custom Colour Picker + Live Preview */}
      <div className="grid grid-cols-1 xl:grid-cols-5 gap-6 items-start">
        <section className="xl:col-span-3 enterprise-card p-5 space-y-4">
          <div className="flex items-center justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
                <Sliders className="w-4 h-4 text-accent" />
                Custom Colour Picker
              </h3>
              <p className="text-xs text-ink-muted">
                Fine-tune individual surface and brand colours using HEX codes or the visual picker.
              </p>
            </div>
            {draft.useCustomColors && (
              <span className="text-[11px] font-semibold px-2 py-0.5 rounded bg-surface-alt border border-border text-accent">
                Custom Palette Active
              </span>
            )}
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            {COLOR_FIELDS.map((field) => {
              const currentHex =
                draft.customColors[field.key] ||
                (field.key === 'text' ? (effectiveDraftDark ? '#F1F5F9' : '#202B3C') : '#162D4C');
              return (
                <div key={field.key} className="p-3 rounded border border-border bg-surface-alt/40 space-y-1.5">
                  <div className="flex items-center justify-between">
                    <label htmlFor={`color-${field.key}`} className="text-xs font-semibold text-ink">
                      {field.label}
                    </label>
                    <span className="text-[10px] text-ink-muted">{field.hint}</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <input
                      id={`color-${field.key}`}
                      type="color"
                      value={isValidHex(currentHex) ? currentHex : '#162D4C'}
                      onChange={(e) => handleColorTokenChange(field.key, e.target.value.toUpperCase())}
                      className="w-9 h-9 rounded border border-border bg-transparent cursor-pointer shrink-0 p-0.5"
                    />
                    <input
                      type="text"
                      aria-label={`${field.label} HEX`}
                      value={currentHex}
                      maxLength={7}
                      onChange={(e) => handleColorTokenChange(field.key, e.target.value.toUpperCase())}
                      className="enterprise-input font-mono text-xs"
                      placeholder="#162D4C"
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </section>

        {/* Live Preview Panel */}
        <section className="xl:col-span-2 enterprise-card p-5 space-y-3">
          <div>
            <h3 className="text-sm font-semibold text-ink">Live Theme Preview</h3>
            <p className="text-xs text-ink-muted">
              Preview how your selected colours look before applying or saving.
            </p>
          </div>

          <div
            style={previewComputed.vars}
            className="rounded border border-border overflow-hidden bg-canvas text-ink shadow-sm"
          >
            {/* Mini Navbar */}
            <div className="h-9 px-3 bg-navbar text-navbar-ink border-b border-navbar-border flex items-center justify-between text-[11px] font-semibold">
              <span>UniProctor Portal</span>
              <span className="px-1.5 py-0.5 rounded bg-black/15 dark:bg-white/15 text-[10px]">
                Officer
              </span>
            </div>

            <div className="flex min-h-[210px]">
              {/* Mini Sidebar */}
              <div className="w-28 shrink-0 bg-sidebar text-sidebar-ink border-r border-sidebar-border p-2 space-y-1 text-[11px]">
                <div className="px-2 py-1 rounded bg-primary text-white font-medium">
                  Dashboard
                </div>
                <div className="px-2 py-1 rounded text-sidebar-ink opacity-80">
                  Examinations
                </div>
                <div className="px-2 py-1 rounded text-sidebar-ink opacity-80">
                  Monitoring
                </div>
                <div className="px-2 py-1 rounded text-sidebar-ink opacity-80">
                  Settings
                </div>
              </div>

              {/* Mini Content */}
              <div className="flex-1 p-3 space-y-2.5 bg-canvas">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-ink">Assessment Overview</span>
                  <span className="text-[10px] font-semibold text-accent">Live Sync</span>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  <div className="p-2 rounded bg-surface border border-border">
                    <span className="text-[10px] text-ink-muted block">Active Exams</span>
                    <span className="text-sm font-bold text-ink tabular-nums">04</span>
                  </div>
                  <div className="p-2 rounded bg-surface border border-border">
                    <span className="text-[10px] text-ink-muted block">Flagged Alerts</span>
                    <span className="text-sm font-bold text-secondary tabular-nums">02</span>
                  </div>
                </div>

                <div className="p-2.5 rounded bg-surface border border-border space-y-2">
                  <div className="flex items-center justify-between text-[11px]">
                    <span className="font-medium text-ink">PLC-2026-CS01</span>
                    <span className="text-[10px] px-1.5 py-0.5 rounded bg-surface-alt border border-border text-ink-muted">
                      Active
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <span className="px-2.5 py-1 rounded bg-btn text-btn-ink text-[10px] font-semibold">
                      Primary Action
                    </span>
                    <span className="px-2.5 py-1 rounded bg-surface border border-border text-ink text-[10px] font-medium">
                      Secondary
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div className="flex flex-wrap gap-2 pt-1">
            <button type="button" onClick={handleApplyTheme} className="btn-secondary flex-1">
              Apply Theme
            </button>
            <button type="button" onClick={handleSavePreferences} className="btn-primary flex-1">
              Save Preferences
            </button>
          </div>
        </section>
      </div>
    </div>
  );
}
