import { Check } from 'lucide-react'
import type { Theme } from '../types'
import { PALETTES, THEME_PRESETS, seriesColours } from '../theme'
import { Labelled, Section, Seg } from './atoms'

/** The page's look: one tap on a ready look, then tune colours, spacing, corners and type. */
export function ThemePanel({ theme, onChange }: { theme: Theme; onChange: (t: Theme) => void }) {
  const set = (patch: Partial<Theme>) => onChange({ ...theme, ...patch })
  return (
    <>
      <Section title="Ready looks">
        <div className="grid grid-cols-2 gap-2">
          {THEME_PRESETS.map(p => {
            const on = (Object.keys(p.theme) as (keyof Theme)[]).every(k => theme[k] === p.theme[k]) && !theme.accent
            const cols = seriesColours(p.theme)
            return (
              <button key={p.name} type="button" onClick={() => onChange({ ...p.theme })} aria-pressed={on}
                className={`relative overflow-hidden rounded-xl border p-2 text-left transition hover:-translate-y-0.5 hover:shadow-md ${on ? 'border-brand-500 ring-2 ring-brand-500/20' : 'border-gray-200 dark:border-gray-700'}`}>
                <div className="mb-1.5 flex h-8 items-end gap-0.5" style={{ borderRadius: p.theme.radius === 'round' ? 10 : p.theme.radius === 'sharp' ? 2 : 6 }}>
                  {cols.slice(0, 5).map((c, i) => <span key={i} className="flex-1 rounded-sm transition-all" style={{ background: c, height: `${40 + ((i * 37) % 60)}%` }} />)}
                </div>
                <span className="text-xs font-medium">{p.name}</span>
                {on && <Check className="absolute right-1.5 top-1.5 h-3.5 w-3.5 text-brand-600" />}
              </button>
            )
          })}
        </div>
      </Section>
      <Section title="Colours">
        <div className="flex flex-wrap gap-2">
          {(Object.keys(PALETTES) as (keyof typeof PALETTES)[]).map(k => (
            <button key={k} type="button" title={PALETTES[k].label} aria-label={PALETTES[k].label} aria-pressed={(theme.palette ?? 'brand') === k}
              onClick={() => set({ palette: k, accent: undefined })}
              className={`grid h-9 w-9 place-items-center rounded-full ring-offset-2 transition hover:scale-110 dark:ring-offset-gray-900 ${(theme.palette ?? 'brand') === k && !theme.accent ? 'ring-2 ring-gray-900 dark:ring-white' : ''}`}
              style={{ background: `conic-gradient(${PALETTES[k].series.slice(0, 4).map((c, i) => `${c} ${i * 25}% ${(i + 1) * 25}%`).join(',')})` }} />
          ))}
          <label className="relative grid h-9 w-9 cursor-pointer place-items-center overflow-hidden rounded-full border-2 border-dashed border-gray-300 text-[10px] text-gray-500 dark:border-gray-600" title="Your own colour">
            <input type="color" value={theme.accent ?? PALETTES[theme.palette ?? 'brand'].accent} onChange={e => set({ accent: e.target.value })} className="absolute inset-0 cursor-pointer opacity-0" />
            {theme.accent ? <span className="h-full w-full" style={{ background: theme.accent }} /> : 'own'}
          </label>
        </div>
      </Section>
      <Section title="Feel">
        <Labelled label="Spacing"><Seg label="Spacing" value={theme.density ?? 'cozy'} onChange={v => set({ density: v })} options={[{ value: 'compact', label: 'Tight' }, { value: 'cozy', label: 'Normal' }, { value: 'roomy', label: 'Roomy' }]} /></Labelled>
        <Labelled label="Corners"><Seg label="Corners" value={theme.radius ?? 'soft'} onChange={v => set({ radius: v })} options={[{ value: 'sharp', label: 'Sharp' }, { value: 'soft', label: 'Soft' }, { value: 'round', label: 'Round' }]} /></Labelled>
        <Labelled label="Panels"><Seg label="Panels" value={theme.surface ?? 'card'} onChange={v => set({ surface: v })} options={[{ value: 'card', label: 'Cards' }, { value: 'flat', label: 'Flat' }, { value: 'glass', label: 'Glass' }]} /></Labelled>
        <Labelled label="Type"><Seg label="Type" value={theme.font ?? 'system'} onChange={v => set({ font: v })} options={[{ value: 'system', label: 'Plain' }, { value: 'rounded', label: 'Round' }, { value: 'serif', label: 'Serif' }, { value: 'mono', label: 'Mono' }]} /></Labelled>
      </Section>
    </>
  )
}
