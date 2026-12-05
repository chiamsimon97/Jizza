import { api } from '@/lib/api'

/** The agent areas that open with intro slides. */
export type IntroArea = 'health' | 'finance' | 'professional'
export type IntroMark = 'done' | 'skipped'

export const introsApi = {
  /** Each area the signed-in person finished or skipped. */
  marks: () => api.get<Partial<Record<IntroArea, IntroMark>>>('/api/me/intros'),
  /** "done" or "skipped"; an empty status forgets the mark. */
  mark: (area: IntroArea, status: IntroMark | '') =>
    api.put<Partial<Record<IntroArea, IntroMark>>>(`/api/me/intros/${area}`, { status }),
}
