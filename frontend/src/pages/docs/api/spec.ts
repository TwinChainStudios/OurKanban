import type { ApiSpec } from './types.ts'
import { guides } from './guides.ts'
import { models } from './models.ts'
import { resources } from './endpoints.ts'

export const apiSpec: ApiSpec = {
  title: 'OurKanban API',
  version: '1.0.0-draft',
  status: 'Design preview: the contract is published for feedback; endpoints are being implemented.',
  baseUrl: '/api/v1',
  guides,
  models,
  resources,
}

export const endpointCount = resources.reduce((n, r) => n + r.endpoints.length, 0)
