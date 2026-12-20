import type { ApiSpec } from './types.ts'
import { guides } from './guides.ts'
import { models } from './models.ts'
import { resources } from './endpoints.ts'

export const apiSpec: ApiSpec = {
  title: 'OurKanban API',
  version: '1.0.0-draft',
  status: 'Available: every endpoint below is served at /api/v1.',
  baseUrl: '/api/v1',
  guides,
  models,
  resources,
}

export const endpointCount = resources.reduce((n, r) => n + r.endpoints.length, 0)
