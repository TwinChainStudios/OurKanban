import { apiDelete, apiGet, apiPost } from '@api/client'

/** What the consent screen shows about an app that wants to connect. */
export interface ConsentInfo {
  appName: string
  /** The site that vouches for the app's identity, or null if the name is only what it claims. */
  verifiedHost: string | null
  /** Where the user is sent afterwards. */
  redirectHost: string
  /** The app runs on the user's own computer. */
  local: boolean
  canWrite: boolean
}

export interface ConnectedApp {
  id: string
  appName: string
  scopes: string[]
  createdAt: string
  lastUsedAt: string | null
}

export type ConsentDecision = 'deny' | 'read' | 'write'

export const getConsentInfo = (params: URLSearchParams) =>
  apiGet<ConsentInfo>(`/v1/oauth/authorize?${params}`)

export const decideConsent = (params: URLSearchParams, decision: ConsentDecision) =>
  apiPost<{ redirectTo: string }>('/v1/oauth/authorize', { request: Object.fromEntries(params), decision })

export const listConnectedApps = () =>
  apiGet<{ data: ConnectedApp[] }>('/v1/oauth/grants').then((p) => p.data)

export const disconnectApp = (id: string) => apiDelete<void>(`/v1/oauth/grants/${id}`)
