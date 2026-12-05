import { api } from '@/lib/api'

/** A fact from chat that went straight into an agent's record (Kai, Vita or Cato). */
export interface StructureChip {
  agentKey: string
  agentName: string
  slot: string
  label: string
  summary: string
  status: 'saved' | 'updated'
  /** Undoes this one write (for a week). */
  token: string
  /** The page that shows the row, e.g. /career?view=skills. */
  screen?: string
}

export interface AgentSlots {
  agentKey: string
  agentName: string
  slots: { id: string; label: string; confirm: 'auto' | 'ask' }[]
}

export const structuresApi = {
  list: () => api.get<AgentSlots[]>('/api/structures'),
  undo: (token: string) => api.post<{ undone: boolean }>('/api/structures/undo', { token }),
}
