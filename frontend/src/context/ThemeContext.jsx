import React, { createContext, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';

export const THEME_STORAGE_KEYS = {
  student: 'uniproctor_student_theme',
  officer: 'uniproctor_officer_theme',
  public: 'uniproctor_public_theme'
};

export function getThemeScope(pathname = '/') {
  if (
    pathname === '/student' ||
    (pathname.startsWith('/student/') &&
      !pathname.startsWith('/student/login') &&
      !pathname.startsWith('/student/register'))
  ) {
    return 'student';
  }
  if (pathname === '/admin' || pathname.startsWith('/admin/')) {
    return 'officer';
  }
  return 'public';
}

export function getThemeStorageKey(pathname = '/') {
  return THEME_STORAGE_KEYS[getThemeScope(pathname)];
}

export const PREDEFINED_THEMES = [
  {
    id: 'institutional-blue',
    name: 'Royal Institutional (Default)',
    description: 'Royal Blue, Teal & Violet university software palette',
    light: {
      primary: '#3157A4',
      secondary: '#159D9A',
      accent: '#7956C9',
      sidebar: '#FFFFFF',
      navbar: '#3157A4',
      background: '#F4F6FA',
      card: '#FFFFFF',
      button: '#3157A4'
    },
    dark: {
      primary: '#4E7AD1',
      secondary: '#26B5B2',
      accent: '#9474E0',
      sidebar: '#131A29',
      navbar: '#0F1523',
      background: '#0B101B',
      card: '#131A29',
      button: '#3157A4'
    }
  },
  {
    id: 'royal-purple',
    name: 'Royal Purple',
    description: 'Academic plum and dignified violet institutional palette',
    light: {
      primary: '#3B2364',
      secondary: '#5B3996',
      accent: '#7C3AED',
      sidebar: '#FFFFFF',
      navbar: '#3B2364',
      background: '#F6F5F9',
      card: '#FFFFFF',
      button: '#4C2D82'
    },
    dark: {
      primary: '#8B5CF6',
      secondary: '#A78BFA',
      accent: '#8B5CF6',
      sidebar: '#161326',
      navbar: '#110E1F',
      background: '#0C0A17',
      card: '#161326',
      button: '#6D28D9'
    }
  },
  {
    id: 'ocean-blue',
    name: 'Ocean Blue',
    description: 'Deep maritime slate with crisp cerulean highlights',
    light: {
      primary: '#0E3B5C',
      secondary: '#1B6698',
      accent: '#0284C7',
      sidebar: '#FFFFFF',
      navbar: '#0E3B5C',
      background: '#F3F7FA',
      card: '#FFFFFF',
      button: '#0E4D78'
    },
    dark: {
      primary: '#38BDF8',
      secondary: '#7DD3FC',
      accent: '#0EA5E9',
      sidebar: '#0F1C28',
      navbar: '#0A1520',
      background: '#081018',
      card: '#0F1C28',
      button: '#0284C7'
    }
  },
  {
    id: 'emerald-green',
    name: 'Emerald Green',
    description: 'Crisp academic emerald with neutral administrative surfaces',
    light: {
      primary: '#114A38',
      secondary: '#1C7357',
      accent: '#059669',
      sidebar: '#FFFFFF',
      navbar: '#114A38',
      background: '#F4F7F5',
      card: '#FFFFFF',
      button: '#145C45'
    },
    dark: {
      primary: '#34D399',
      secondary: '#6EE7B7',
      accent: '#10B981',
      sidebar: '#0F1F1A',
      navbar: '#0A1713',
      background: '#08110E',
      card: '#0F1F1A',
      button: '#059669'
    }
  },
  {
    id: 'teal',
    name: 'Teal',
    description: 'Balanced teal enterprise shell with cool slate contrast',
    light: {
      primary: '#114B54',
      secondary: '#1B7582',
      accent: '#0D9488',
      sidebar: '#FFFFFF',
      navbar: '#114B54',
      background: '#F3F7F7',
      card: '#FFFFFF',
      button: '#135D68'
    },
    dark: {
      primary: '#2DD4BF',
      secondary: '#5EEAD4',
      accent: '#14B8A6',
      sidebar: '#0F1F22',
      navbar: '#0A1618',
      background: '#071112',
      card: '#0F1F22',
      button: '#0D9488'
    }
  },
  {
    id: 'burgundy',
    name: 'Burgundy',
    description: 'Traditional university crimson-burgundy administrative theme',
    light: {
      primary: '#5C1B2A',
      secondary: '#872A3F',
      accent: '#9F1239',
      sidebar: '#FFFFFF',
      navbar: '#5C1B2A',
      background: '#F8F5F6',
      card: '#FFFFFF',
      button: '#6E2032'
    },
    dark: {
      primary: '#FB7185',
      secondary: '#FDA4AF',
      accent: '#E11D48',
      sidebar: '#211217',
      navbar: '#180C10',
      background: '#12090C',
      card: '#211217',
      button: '#BE123C'
    }
  },
  {
    id: 'rose-pink',
    name: 'Rose Pink',
    description: 'Refined muted rose accent with clean neutral panels',
    light: {
      primary: '#7D2646',
      secondary: '#A63A62',
      accent: '#DB2777',
      sidebar: '#FFFFFF',
      navbar: '#7D2646',
      background: '#F9F5F7',
      card: '#FFFFFF',
      button: '#9D2D57'
    },
    dark: {
      primary: '#F472B6',
      secondary: '#F9A8D4',
      accent: '#EC4899',
      sidebar: '#22131B',
      navbar: '#190D14',
      background: '#12090E',
      card: '#22131B',
      button: '#DB2777'
    }
  },
  {
    id: 'orange',
    name: 'Orange',
    description: 'Warm burnt amber & terracotta enterprise accent',
    light: {
      primary: '#7C3613',
      secondary: '#B45309',
      accent: '#EA580C',
      sidebar: '#FFFFFF',
      navbar: '#7C3613',
      background: '#F8F6F4',
      card: '#FFFFFF',
      button: '#C2410C'
    },
    dark: {
      primary: '#FB923C',
      secondary: '#FDBA74',
      accent: '#F97316',
      sidebar: '#211711',
      navbar: '#18100B',
      background: '#120C08',
      card: '#211711',
      button: '#EA580C'
    }
  },
  {
    id: 'midnight-black',
    name: 'Midnight Black',
    description: 'High-contrast obsidian navigation with crisp monochrome structure',
    light: {
      primary: '#111827',
      secondary: '#374151',
      accent: '#2563EB',
      sidebar: '#18181B',
      navbar: '#09090B',
      background: '#F4F4F5',
      card: '#FFFFFF',
      button: '#18181B'
    },
    dark: {
      primary: '#E4E4E7',
      secondary: '#A1A1AA',
      accent: '#3B82F6',
      sidebar: '#09090B',
      navbar: '#000000',
      background: '#09090B',
      card: '#141417',
      button: '#27272A'
    }
  },
  {
    id: 'slate-grey',
    name: 'Slate Grey',
    description: 'Muted steel slate for low-distraction evaluation workflows',
    light: {
      primary: '#334155',
      secondary: '#475569',
      accent: '#0F766E',
      sidebar: '#F8FAFC',
      navbar: '#1E293B',
      background: '#F1F5F9',
      card: '#FFFFFF',
      button: '#334155'
    },
    dark: {
      primary: '#94A3B8',
      secondary: '#CBD5E1',
      accent: '#38BDF8',
      sidebar: '#1E293B',
      navbar: '#0F172A',
      background: '#0F172A',
      card: '#1E293B',
      button: '#475569'
    }
  },
  {
    id: 'minimal-white',
    name: 'Minimal White',
    description: 'Clean ultra-light institutional shell with hairline borders',
    light: {
      primary: '#1E293B',
      secondary: '#475569',
      accent: '#2563EB',
      sidebar: '#FFFFFF',
      navbar: '#FFFFFF',
      background: '#F8FAFC',
      card: '#FFFFFF',
      button: '#1E293B'
    },
    dark: {
      primary: '#E2E8F0',
      secondary: '#94A3B8',
      accent: '#60A5FA',
      sidebar: '#161B22',
      navbar: '#161B22',
      background: '#0D1117',
      card: '#161B22',
      button: '#30363D'
    }
  },
  {
    id: 'forest-green',
    name: 'Forest Green',
    description: 'Deep pine executive dashboard with muted sage surfaces',
    light: {
      primary: '#1A3B2B',
      secondary: '#2B5E45',
      accent: '#15803D',
      sidebar: '#FFFFFF',
      navbar: '#1A3B2B',
      background: '#F4F6F4',
      card: '#FFFFFF',
      button: '#1F4B36'
    },
    dark: {
      primary: '#4ADE80',
      secondary: '#86EFAC',
      accent: '#22C55E',
      sidebar: '#111C16',
      navbar: '#0B140F',
      background: '#080F0B',
      card: '#111C16',
      button: '#15803D'
    }
  }
];

export const DEFAULT_THEME_CONFIG = {
  mode: 'light', // 'light' | 'dark' | 'system'
  presetId: 'institutional-blue',
  useCustomColors: false,
  customColors: { ...PREDEFINED_THEMES[0].light }
};

function parseHex(hex) {
  if (!hex || typeof hex !== 'string') return [22, 45, 76];
  let clean = hex.replace('#', '').trim();
  if (clean.length === 3) {
    clean = clean.split('').map((c) => c + c).join('');
  }
  if (!/^[0-9a-fA-F]{6}$/.test(clean)) return [22, 45, 76];
  return [
    parseInt(clean.slice(0, 2), 16),
    parseInt(clean.slice(2, 4), 16),
    parseInt(clean.slice(4, 6), 16)
  ];
}

function toRgbStr(rgb) {
  return `${rgb[0]} ${rgb[1]} ${rgb[2]}`;
}

function relativeLuminance([r, g, b]) {
  const norm = [r, g, b].map((v) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * norm[0] + 0.7152 * norm[1] + 0.0722 * norm[2];
}

function isDarkColor(hex) {
  return relativeLuminance(parseHex(hex)) < 0.34;
}

function mixRgb(rgb1, rgb2, weight = 0.5) {
  return [
    Math.round(rgb1[0] * (1 - weight) + rgb2[0] * weight),
    Math.round(rgb1[1] * (1 - weight) + rgb2[1] * weight),
    Math.round(rgb1[2] * (1 - weight) + rgb2[2] * weight)
  ];
}

export function resolvePaletteForConfig(config, systemPrefersDark) {
  const effectiveMode =
    config.mode === 'system' ? (systemPrefersDark ? 'dark' : 'light') : config.mode;
  const preset =
    PREDEFINED_THEMES.find((t) => t.id === config.presetId) || PREDEFINED_THEMES[0];
  const basePalette = effectiveMode === 'dark' ? preset.dark : preset.light;
  const colors = config.useCustomColors
    ? { ...basePalette, ...config.customColors }
    : basePalette;
  return { effectiveMode, preset, colors };
}

export function computeThemeVars(config, systemPrefersDark) {
  const { effectiveMode, colors } = resolvePaletteForConfig(config, systemPrefersDark);
  const darkSurface = isDarkColor(colors.card);
  const darkBg = isDarkColor(colors.background);
  const darkSidebar = isDarkColor(colors.sidebar);
  const darkNavbar = isDarkColor(colors.navbar);
  const darkButton = isDarkColor(colors.button);

  const cardRgb = parseHex(colors.card);
  const bgRgb = parseHex(colors.background);
  const sidebarRgb = parseHex(colors.sidebar);
  const navbarRgb = parseHex(colors.navbar);

  const surfaceAlt = darkSurface
    ? mixRgb(cardRgb, [255, 255, 255], 0.06)
    : mixRgb(cardRgb, [15, 23, 42], 0.035);
  const borderRgb = darkSurface || darkBg
    ? mixRgb(cardRgb, [255, 255, 255], 0.14)
    : mixRgb(cardRgb, [15, 23, 42], 0.13);

  const sidebarBorder = darkSidebar
    ? mixRgb(sidebarRgb, [255, 255, 255], 0.14)
    : mixRgb(sidebarRgb, [15, 23, 42], 0.12);
  const navbarBorder = darkNavbar
    ? mixRgb(navbarRgb, [255, 255, 255], 0.14)
    : mixRgb(navbarRgb, [15, 23, 42], 0.12);

  return {
    effectiveMode,
    colors,
    vars: {
      '--color-primary': toRgbStr(parseHex(colors.primary)),
      '--color-secondary': toRgbStr(parseHex(colors.secondary)),
      '--color-accent': toRgbStr(parseHex(colors.accent)),
      '--color-sidebar': toRgbStr(sidebarRgb),
      '--color-sidebar-text': darkSidebar ? '241 245 249' : '30 41 59',
      '--color-sidebar-muted': darkSidebar ? '148 163 184' : '100 116 139',
      '--color-sidebar-border': toRgbStr(sidebarBorder),
      '--color-navbar': toRgbStr(navbarRgb),
      '--color-navbar-text': darkNavbar ? '248 250 252' : '15 23 42',
      '--color-navbar-border': toRgbStr(navbarBorder),
      '--color-bg': toRgbStr(bgRgb),
      '--color-surface': toRgbStr(cardRgb),
      '--color-surface-alt': toRgbStr(surfaceAlt),
      '--color-border': toRgbStr(borderRgb),
      '--color-text': colors.text
        ? toRgbStr(parseHex(colors.text))
        : darkSurface || darkBg
        ? '241 245 249'
        : '32 43 60',
      '--color-text-muted': darkSurface || darkBg ? '148 163 184' : '96 110 130',
      '--color-button': toRgbStr(parseHex(colors.button)),
      '--color-button-text': darkButton ? '255 255 255' : '15 23 42',
      '--color-success': effectiveMode === 'dark' ? '34 197 94' : '21 128 61',
      '--color-warning': effectiveMode === 'dark' ? '245 158 11' : '180 83 9',
      '--color-danger': effectiveMode === 'dark' ? '239 68 68' : '185 28 28'
    }
  };
}

function loadStoredConfig(storageKey) {
  try {
    const raw = localStorage.getItem(storageKey);
    if (!raw) {
      return {
        ...DEFAULT_THEME_CONFIG,
        customColors: { ...DEFAULT_THEME_CONFIG.customColors }
      };
    }
    const parsed = JSON.parse(raw);
    return {
      ...DEFAULT_THEME_CONFIG,
      ...parsed,
      customColors: {
        ...DEFAULT_THEME_CONFIG.customColors,
        ...(parsed.customColors || {})
      }
    };
  } catch {
    return {
      ...DEFAULT_THEME_CONFIG,
      customColors: { ...DEFAULT_THEME_CONFIG.customColors }
    };
  }
}

const ThemeContext = createContext(null);

export function ThemeProvider({ children }) {
  const location = useLocation();
  const themeScope = getThemeScope(location.pathname);
  const storageKey = THEME_STORAGE_KEYS[themeScope];
  const prevKeyRef = useRef(storageKey);

  const [themeConfig, setThemeConfig] = useState(() => loadStoredConfig(storageKey));
  const [systemPrefersDark, setSystemPrefersDark] = useState(() =>
    typeof window !== 'undefined' && window.matchMedia
      ? window.matchMedia('(prefers-color-scheme: dark)').matches
      : false
  );

  // Switch cleanly to each portal's own independent saved theme when navigating between portals
  useEffect(() => {
    if (prevKeyRef.current !== storageKey) {
      prevKeyRef.current = storageKey;
      setThemeConfig(loadStoredConfig(storageKey));
    }
  }, [storageKey]);

  // Keep multiple tabs open to the SAME portal in sync without affecting other portals
  useEffect(() => {
    const onStorage = (e) => {
      if (e.key === storageKey) {
        setThemeConfig(loadStoredConfig(storageKey));
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [storageKey]);

  useEffect(() => {
    if (!window.matchMedia) return;
    const media = window.matchMedia('(prefers-color-scheme: dark)');
    const listener = (e) => setSystemPrefersDark(e.matches);
    media.addEventListener('change', listener);
    return () => media.removeEventListener('change', listener);
  }, []);

  const computed = useMemo(
    () => computeThemeVars(themeConfig, systemPrefersDark),
    [themeConfig, systemPrefersDark]
  );

  useEffect(() => {
    const root = document.documentElement;
    if (computed.effectiveMode === 'dark') {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }

    Object.entries(computed.vars).forEach(([key, val]) => {
      root.style.setProperty(key, val);
    });

    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.setAttribute('content', computed.colors.navbar);
    }
  }, [computed]);

  const saveToStorage = (nextConfig, key = storageKey) => {
    try {
      localStorage.setItem(key, JSON.stringify(nextConfig));
    } catch {}
  };

  const setModeImmediate = (nextMode) => {
    setThemeConfig((prev) => {
      const preset = PREDEFINED_THEMES.find((t) => t.id === prev.presetId) || PREDEFINED_THEMES[0];
      const effDark = nextMode === 'system' ? systemPrefersDark : nextMode === 'dark';
      const updated = {
        ...prev,
        mode: nextMode,
        customColors: prev.useCustomColors
          ? prev.customColors
          : { ...(effDark ? preset.dark : preset.light) }
      };
      saveToStorage(updated);
      return updated;
    });
  };

  const cycleMode = () => {
    const order = ['light', 'dark', 'system'];
    const next = order[(order.indexOf(themeConfig.mode) + 1) % order.length];
    setModeImmediate(next);
  };

  const applyThemeConfig = (nextConfig, persist = true) => {
    setThemeConfig(nextConfig);
    if (persist) {
      saveToStorage(nextConfig);
    }
  };

  const savePreferences = (configToSave = themeConfig) => {
    setThemeConfig(configToSave);
    saveToStorage(configToSave);
  };

  const resetToDefault = () => {
    const resetCfg = {
      ...DEFAULT_THEME_CONFIG,
      customColors: { ...PREDEFINED_THEMES[0].light }
    };
    setThemeConfig(resetCfg);
    saveToStorage(resetCfg);
    return resetCfg;
  };

  return (
    <ThemeContext.Provider
      value={{
        themeConfig,
        themeScope,
        storageKey,
        mode: themeConfig.mode,
        effectiveMode: computed.effectiveMode,
        activePreset: computed.preset || PREDEFINED_THEMES.find((t) => t.id === themeConfig.presetId) || PREDEFINED_THEMES[0],
        activeColors: computed.colors,
        systemPrefersDark,
        setModeImmediate,
        cycleMode,
        applyThemeConfig,
        savePreferences,
        resetToDefault,
        computeThemeVars: (cfg) => computeThemeVars(cfg, systemPrefersDark)
      }}
    >
      {children}
    </ThemeContext.Provider>
  );
}

export function useTheme() {
  const ctx = useContext(ThemeContext);
  if (!ctx) throw new Error('useTheme must be used inside ThemeProvider');
  return ctx;
}
