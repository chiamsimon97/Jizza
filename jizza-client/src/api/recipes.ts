import { api } from '@/lib/api'

/** G14: written instructions for open-ended work, under an agent. */
export interface Recipe {
  id: string
  agentId: string
  name: string
  whenToUse: string
  steps: string
  answerFormat?: string | null
  apps: string[]
  enabled: boolean
  uses: number
  lastUsedAt?: string | null
  updatedAt: string
  /** Every change is a numbered version that can be restored. */
  version: number
  /** person: written by you; review: suggested by the memory review and approved by you; org: your copy of an organization recipe. */
  source: 'person' | 'review' | 'org'
  /** A locked recipe takes no suggestions and no template updates. */
  locked: boolean
  /** Switched on but not used for 60 days. */
  unused: boolean
  templateId?: string | null
  templateVersion?: number | null
  templateLatest?: number | null
}
export type RecipeDraft = Partial<Pick<Recipe, 'name' | 'whenToUse' | 'steps' | 'answerFormat' | 'apps' | 'enabled' | 'locked'>>

export interface RecipeVersion {
  version: number
  name: string
  whenToUse: string
  steps: string
  answerFormat?: string | null
  apps: string[]
  source: Recipe['source']
  reason?: string | null
  at: string
}

/** An organization template this copy came from has a newer version you haven't taken. */
export const updateAvailable = (r: Recipe) =>
  !!r.templateId && r.templateLatest != null && r.templateVersion != null && r.templateLatest > r.templateVersion

export const recipesApi = {
  list: (agentId: string) => api.get<Recipe[]>(`/api/agents/${agentId}/recipes`),
  create: (agentId: string, d: RecipeDraft) => api.post<Recipe>(`/api/agents/${agentId}/recipes`, d),
  update: (id: string, d: RecipeDraft) => api.patch<Recipe>(`/api/recipes/${id}`, d),
  remove: (id: string) => api.delete<void>(`/api/recipes/${id}`),
  versions: (id: string) => api.get<RecipeVersion[]>(`/api/recipes/${id}/versions`),
  restore: (id: string, version: number) => api.post<Recipe>(`/api/recipes/${id}/restore`, { version }),
}

/** What Jizza is asked when a recipe that never changes becomes a fixed workflow. */
export function workflowRequest(r: Recipe, agentName: string): string {
  return `Turn my "${r.name}" recipe (under ${agentName}) into a workflow with fixed steps. `
    + `It's used when: ${r.whenToUse}\nSteps:\n${r.steps}`
    + (r.answerFormat ? `\nAnswer format:\n${r.answerFormat}` : '')
    + (r.apps.length ? `\nApps: ${r.apps.join(', ')}` : '')
    + '\nDraft it for me to review; don\'t turn it on yet.'
}
