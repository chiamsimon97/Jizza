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
}
export type RecipeDraft = Partial<Pick<Recipe, 'name' | 'whenToUse' | 'steps' | 'answerFormat' | 'apps' | 'enabled'>>

export const recipesApi = {
  list: (agentId: string) => api.get<Recipe[]>(`/api/agents/${agentId}/recipes`),
  create: (agentId: string, d: RecipeDraft) => api.post<Recipe>(`/api/agents/${agentId}/recipes`, d),
  update: (id: string, d: RecipeDraft) => api.patch<Recipe>(`/api/recipes/${id}`, d),
  remove: (id: string) => api.delete<void>(`/api/recipes/${id}`),
}

/** What Jizza is asked when a recipe that never changes becomes a fixed workflow. */
export function workflowRequest(r: Recipe, agentName: string): string {
  return `Turn my "${r.name}" recipe (under ${agentName}) into a workflow with fixed steps. `
    + `It's used when: ${r.whenToUse}\nSteps:\n${r.steps}`
    + (r.answerFormat ? `\nAnswer format:\n${r.answerFormat}` : '')
    + (r.apps.length ? `\nApps: ${r.apps.join(', ')}` : '')
    + '\nDraft it for me to review; don\'t turn it on yet.'
}
