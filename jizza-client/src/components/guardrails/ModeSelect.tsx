import type { GuardrailMode } from '@/types'
import { HAND_OFF_HINT, HAND_OFF_LABEL, MODE_HINTS, MODE_LABELS, MODES } from './labels'

interface ModeSelectProps {
  value: GuardrailMode
  onChange: (mode: GuardrailMode) => void
  label: string
  disabled?: boolean
  /** Modes that make no sense here, such as Let Jizza decide for Jizza itself. */
  exclude?: GuardrailMode[]
  /** Offer "You do it" after Never: the rule is Never and the agent hands the action over. */
  onHandOff?: () => void
  /** True when the current Never rule is "You do it". */
  handOff?: boolean
}

const tone: Record<GuardrailMode, string> = {
  ALLOW: 'bg-emerald-600 text-white',
  ASK: 'bg-amber-500 text-white',
  JIZZA: 'bg-brand-600 text-white',
  DENY: 'bg-red-600 text-white',
}

/** Auto / Ask me / Let Jizza decide / Never, as one row of buttons. */
export function ModeSelect({ value, onChange, label, disabled, exclude = [], onHandOff, handOff = false }: ModeSelectProps) {
  return (
    <div role="radiogroup" aria-label={label} className="inline-flex flex-wrap gap-1 rounded-lg bg-gray-100 p-1 dark:bg-gray-800">
      {MODES.filter(m => !exclude.includes(m)).map(mode => {
        const selected = mode === value && !(mode === 'DENY' && handOff)
        return (
          <button
            key={mode}
            type="button"
            role="radio"
            aria-checked={selected}
            title={MODE_HINTS[mode]}
            disabled={disabled}
            onClick={() => !selected && onChange(mode)}
            className={`rounded-md px-2.5 py-1 text-xs font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60 ${
              selected ? tone[mode] : 'text-gray-600 hover:bg-white dark:text-gray-300 dark:hover:bg-gray-700'
            }`}
          >
            {MODE_LABELS[mode]}
          </button>
        )
      })}
      {onHandOff && (
        <button
          type="button"
          role="radio"
          aria-checked={value === 'DENY' && handOff}
          title={HAND_OFF_HINT}
          disabled={disabled}
          onClick={() => !(value === 'DENY' && handOff) && onHandOff()}
          className={`rounded-md px-2.5 py-1 text-xs font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60 ${
            value === 'DENY' && handOff ? 'bg-gray-700 text-white' : 'text-gray-600 hover:bg-white dark:text-gray-300 dark:hover:bg-gray-700'
          }`}
        >
          {HAND_OFF_LABEL}
        </button>
      )}
    </div>
  )
}
