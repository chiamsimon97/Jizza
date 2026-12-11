import { api } from '@/lib/api'

/** G36/G38/G40: messaging channels and Away mode. */
export type ChannelChoice = 'everything' | 'questions' | 'urgent' | 'nothing'
export interface ChannelLink { id: string; kind: 'telegram'; displayName?: string | null; verified: boolean; choice: ChannelChoice; verifiedAt?: string | null; createdAt: string }
export interface ChannelPending { linkId: string; code: string; openLink?: string | null; expiresAt: string }
export interface ChannelStatus { kind: 'telegram'; configured: boolean; botName?: string | null; receiving: 'off' | 'polling' | 'webhook' }
export interface Away { from?: string | null; until?: string | null; on: boolean }

export const channelsApi = {
  status: () => api.get<ChannelStatus[]>('/api/channels/status'),
  list: () => api.get<ChannelLink[]>('/api/channels'),
  start: (kind: 'telegram' = 'telegram') => api.post<ChannelPending>('/api/channels', { kind }),
  choose: (id: string, choice: ChannelChoice) => api.patch<ChannelLink>(`/api/channels/${id}`, { choice }),
  unlink: (id: string) => api.delete<void>(`/api/channels/${id}`),
  away: () => api.get<Away>('/api/me/away'),
  setAway: (from: string | null, until: string | null) => api.put<Away>('/api/me/away', { from, until }),
}

export const CHOICE_LABEL: Record<ChannelChoice, string> = {
  everything: 'Everything', questions: 'Questions and urgent notes', urgent: 'Urgent only', nothing: 'Nothing (turned off)',
}
