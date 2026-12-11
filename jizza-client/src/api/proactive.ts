import { api } from '@/lib/api'

/** G33 and G26: the morning brief and check-ins. Times are HH:mm or HH:mm:ss. */
export interface ProactiveSettings {
  briefEnabled: boolean
  briefAt: string
  routineToBrief: boolean
  checkInsEnabled: boolean
  checkInEveryMinutes: number
  checkInFrom: string
  checkInUntil: string
  checkInMonthlyLimit: number
  timeZone: string
  lastBriefOn?: string | null
  lastCheckInAt?: string | null
  checkInSpentThisMonth: number
  heldForBrief: number
}
export type ProactiveChange = Partial<Pick<ProactiveSettings, 'briefEnabled' | 'briefAt' | 'routineToBrief' | 'checkInsEnabled' | 'checkInEveryMinutes' | 'checkInFrom' | 'checkInUntil' | 'checkInMonthlyLimit' | 'timeZone'>>
export interface CheckInResult { ran: boolean; spoke: boolean; level?: 'now' | 'brief' | null; message?: string | null; why?: string | null; looked: string[] }

export const proactiveApi = {
  get: () => api.get<ProactiveSettings>('/api/me/proactive'),
  update: (body: ProactiveChange) => api.put<ProactiveSettings>('/api/me/proactive', body),
  sendBrief: () => api.post<{ notificationId: string | null }>('/api/me/proactive/brief'),
  checkIn: () => api.post<CheckInResult>('/api/me/proactive/check-in'),
}
