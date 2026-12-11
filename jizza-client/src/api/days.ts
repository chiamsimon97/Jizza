import { api } from '@/lib/api'

/** G7: one diary entry per day. */
export interface DayNote { id: string; day: string; text: string; edited: boolean; updatedAt: string }

export const daysApi = {
  list: (limit = 60) => api.get<DayNote[]>(`/api/memory/days?limit=${limit}`),
  edit: (id: string, text: string) => api.patch<DayNote>(`/api/memory/days/${id}`, { text }),
  remove: (id: string) => api.delete<void>(`/api/memory/days/${id}`),
  writeToday: () => api.post<{ day: DayNote | null }>('/api/memory/days/write'),
}
