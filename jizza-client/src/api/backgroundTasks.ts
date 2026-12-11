import { api } from '@/lib/api'

/** G18: background tasks, worked part by part while you're away. */
export interface BackgroundStep { title: string; state: 'pending' | 'running' | 'done' | 'failed'; result?: string | null; startedAt?: string | null; finishedAt?: string | null }
export interface BackgroundTask {
  id: string
  title: string
  ask: string
  status: 'proposed' | 'running' | 'paused' | 'done' | 'stuck' | 'stopped' | 'declined'
  steps: BackgroundStep[]
  maxMinutes: number
  spendLimit: number
  spent: number
  workedMinutes: number
  conversationId?: string | null
  notificationId?: string | null
  lastError?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  createdAt: string
}
export interface NewBackgroundTask { title: string; ask?: string; parts?: string[]; maxMinutes?: number; spendLimit?: number }

export const backgroundTasksApi = {
  list: () => api.get<BackgroundTask[]>('/api/background-tasks'),
  create: (body: NewBackgroundTask) => api.post<BackgroundTask>('/api/background-tasks', body),
  pause: (id: string) => api.post<BackgroundTask>(`/api/background-tasks/${id}/pause`),
  resume: (id: string) => api.post<BackgroundTask>(`/api/background-tasks/${id}/resume`),
  stop: (id: string) => api.post<BackgroundTask>(`/api/background-tasks/${id}/stop`),
}
