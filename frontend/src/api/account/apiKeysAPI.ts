import { apiDelete, apiGet, apiPost } from '@api/client'

export interface ApiKey {
  id: string
  name: string
  prefix: string
  scopes: string[]
  expiresAt: string | null
  lastUsedAt: string | null
  createdAt: string
  /** Only present right after creation or rotation. */
  secret?: string
}

interface Page<T> {
  data: T[]
}

export const listApiKeys = () => apiGet<Page<ApiKey>>('/v1/api-keys').then((p) => p.data)

export const createApiKey = (name: string, scopes: string[], expiresAt: string | null) =>
  apiPost<ApiKey>('/v1/api-keys', { name, scopes, ...(expiresAt ? { expiresAt } : {}) })

export const revokeApiKey = (id: string) => apiDelete<void>(`/v1/api-keys/${id}`)
