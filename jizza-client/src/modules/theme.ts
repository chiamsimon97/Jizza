import type { CSSProperties } from 'react'
import type { Theme } from './types'

/** Ready-made looks a person picks in one tap; each can then be tuned. */
export const PALETTES: Record<NonNullable<Theme['palette']>, { label: string; accent: string; series: string[] }> = {
  brand: { label: 'Jizza', accent: '#5A3BE0', series: ['#5A3BE0', '#0EA5E9', '#10B981', '#F59E0B', '#EF4444', '#EC4899'] },
  ocean: { label: 'Ocean', accent: '#0284C7', series: ['#0284C7', '#06B6D4', '#6366F1', '#14B8A6', '#94A3B8', '#0EA5E9'] },
  forest: { label: 'Forest', accent: '#15803D', series: ['#15803D', '#65A30D', '#CA8A04', '#0F766E', '#78716C', '#4D7C0F'] },
  sunset: { label: 'Sunset', accent: '#EA580C', series: ['#EA580C', '#DB2777', '#F59E0B', '#7C3AED', '#E11D48', '#FB923C'] },
  mono: { label: 'Ink', accent: '#334155', series: ['#334155', '#64748B', '#94A3B8', '#0F172A', '#CBD5E1', '#475569'] },
}

export const THEME_PRESETS: { name: string; theme: Theme }[] = [
  { name: 'Clean', theme: { palette: 'brand', density: 'cozy', radius: 'soft', surface: 'card', font: 'system' } },
  { name: 'Dense', theme: { palette: 'mono', density: 'compact', radius: 'sharp', surface: 'flat', font: 'system' } },
  { name: 'Calm', theme: { palette: 'ocean', density: 'roomy', radius: 'round', surface: 'card', font: 'rounded' } },
  { name: 'Ledger', theme: { palette: 'forest', density: 'compact', radius: 'sharp', surface: 'card', font: 'serif' } },
  { name: 'Glow', theme: { palette: 'sunset', density: 'cozy', radius: 'round', surface: 'glass', font: 'rounded' } },
]

const RADIUS = { sharp: '4px', soft: '12px', round: '20px' }
const GAP = { compact: '0.5rem', cozy: '1rem', roomy: '1.5rem' }
const PAD = { compact: '0.625rem', cozy: '1rem', roomy: '1.375rem' }
const FONT = {
  system: 'inherit',
  rounded: 'ui-rounded, "SF Pro Rounded", "Nunito", system-ui, sans-serif',
  serif: 'ui-serif, Georgia, "Times New Roman", serif',
  mono: 'ui-monospace, "SFMono-Regular", Menlo, monospace',
}

function hexToRgb(hex: string): string {
  const m = hex.replace('#', '').match(/^([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i)
  if (!m) return '90 59 224'
  return `${parseInt(m[1], 16)} ${parseInt(m[2], 16)} ${parseInt(m[3], 16)}`
}

export function seriesColours(theme: Theme): string[] {
  const p = PALETTES[theme.palette ?? 'brand'] ?? PALETTES.brand
  return theme.accent ? [theme.accent, ...p.series.slice(1)] : p.series
}

/** The CSS variables the page's components read (--mb-accent, --mb-radius, --mb-gap, --mb-pad). */
export function themeStyle(theme: Theme): CSSProperties {
  const p = PALETTES[theme.palette ?? 'brand'] ?? PALETTES.brand
  const accent = theme.accent && /^#[0-9a-f]{6}$/i.test(theme.accent) ? theme.accent : p.accent
  return {
    '--mb-accent': hexToRgb(accent),
    '--mb-radius': RADIUS[theme.radius ?? 'soft'],
    '--mb-gap': GAP[theme.density ?? 'cozy'],
    '--mb-pad': PAD[theme.density ?? 'cozy'],
    fontFamily: FONT[theme.font ?? 'system'],
  } as CSSProperties
}

/** The panel classes for one component, by the theme's surface. */
export function surfaceClass(theme: Theme): string {
  switch (theme.surface ?? 'card') {
    case 'flat': return 'border border-transparent bg-transparent'
    case 'glass': return 'border border-white/40 bg-white/60 shadow-lg backdrop-blur-md dark:border-white/10 dark:bg-gray-900/50'
    default: return 'border border-gray-200 bg-white shadow-sm dark:border-gray-800 dark:bg-gray-900'
  }
}
