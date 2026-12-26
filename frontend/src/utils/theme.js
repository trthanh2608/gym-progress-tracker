export const THEME_STORAGE_KEY = 'gym-theme'
export const THEME_MODES = ['system', 'dark', 'light']

const THEME_LABELS = {
  system: 'Auto',
  dark: 'Dark',
  light: 'Light',
}

export function isValidThemeMode(value) {
  return THEME_MODES.includes(value)
}

export function readStoredTheme() {
  try {
    const stored = globalThis.localStorage?.getItem(THEME_STORAGE_KEY)
    return isValidThemeMode(stored) ? stored : 'system'
  } catch {
    return 'system'
  }
}

export function applyTheme(mode, root = globalThis.document?.documentElement) {
  const safeMode = isValidThemeMode(mode) ? mode : 'system'
  if (root) {
    if (safeMode === 'system') {
      root.removeAttribute('data-theme')
    } else {
      root.dataset.theme = safeMode
    }
  }
  try {
    if (safeMode === 'system') {
      globalThis.localStorage?.removeItem(THEME_STORAGE_KEY)
    } else {
      globalThis.localStorage?.setItem(THEME_STORAGE_KEY, safeMode)
    }
  } catch {
    // Storage may be disabled or unavailable in restricted browser contexts.
  }
  return safeMode
}

export function cycleTheme(mode) {
  const index = THEME_MODES.indexOf(mode)
  return THEME_MODES[(index + 1) % THEME_MODES.length]
}

export function getThemeLabel(mode) {
  return THEME_LABELS[mode] ?? THEME_LABELS.system
}
