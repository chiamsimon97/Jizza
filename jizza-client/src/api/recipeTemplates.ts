import { api } from '@/lib/api'
import type { Recipe } from '@/api/recipes'

/** A recipe an organization shares. Members add their own copy and take later versions when they want. */
export interface RecipeTemplate {
  id: string
  workspaceId: string
  workspaceName: string | null
  name: string
  whenToUse: string
  steps: string
  answerFormat?: string | null
  apps: string[]
  version: number
  published: boolean
  /** Your agents that already have a copy (members' list only). */
  addedTo: string[]
}
export type RecipeTemplateBody = Partial<Pick<RecipeTemplate, 'name' | 'whenToUse' | 'steps' | 'answerFormat' | 'apps'>>

/** Owners and Admins, in the active organization. */
export const orgRecipeTemplatesApi = {
  list: () => api.get<RecipeTemplate[]>('/api/organization/recipe-templates'),
  create: (b: RecipeTemplateBody) => api.post<RecipeTemplate>('/api/organization/recipe-templates', b),
  update: (id: string, b: RecipeTemplateBody) => api.put<RecipeTemplate>(`/api/organization/recipe-templates/${id}`, b),
  publish: (id: string) => api.post<RecipeTemplate>(`/api/organization/recipe-templates/${id}/publish`, {}),
  unpublish: (id: string) => api.post<RecipeTemplate>(`/api/organization/recipe-templates/${id}/unpublish`, {}),
  remove: (id: string) => api.delete<void>(`/api/organization/recipe-templates/${id}`),
}

/** Members, from every organization they belong to. */
export const recipeTemplatesApi = {
  available: () => api.get<RecipeTemplate[]>('/api/recipe-templates'),
  add: (id: string, agentId: string) => api.post<Recipe>(`/api/recipe-templates/${id}/add`, { agentId }),
  takeUpdate: (recipeId: string) => api.post<Recipe>(`/api/recipes/${recipeId}/template-update`, {}),
}
