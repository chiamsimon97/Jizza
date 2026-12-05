import type { CatoPath } from '@/api/cato'

/** React Query keys for the Work page: everything sits under ['cato'], which a chat chip's Undo refreshes. */
export const catoKeys = {
  all: ['cato'] as const,
  status: ['cato', '_', 'status'] as const,
  forms: ['cato', '_', 'forms'] as const,
  home: ['cato', 'home'] as const,
  profile: ['cato', 'profile'] as const,
  list: (path: CatoPath) => ['cato', 'list', path] as const,
  skillsMap: ['cato', 'skills-map'] as const,
  gap: (goalId: string) => ['cato', 'gap', goalId] as const,
  appraisal: (from: string, to: string) => ['cato', 'appraisal', from, to] as const,
  config: ['cato', 'config'] as const,
  meetingPrep: (id: string) => ['cato', 'meeting-prep', id] as const,
  prep: (applicationId: string) => ['cato', 'prep', applicationId] as const,
}
