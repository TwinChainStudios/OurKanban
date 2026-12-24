import { apiDelete, apiGet, apiPost, apiPut } from '@api/client'
import type { Drawer, DrawerData } from '@app-types/drawer'

export function getDrawers(projectId: number): Promise<Drawer[]> {
  return apiGet<Drawer[]>(`/projects/${projectId}/drawers`)
}

export function createDrawer(projectId: number, data: DrawerData): Promise<Drawer> {
  return apiPost<Drawer>(`/projects/${projectId}/drawers`, data)
}

export function updateDrawer(projectId: number, drawerId: number, data: DrawerData): Promise<Drawer> {
  return apiPut<Drawer>(`/projects/${projectId}/drawers/${drawerId}`, data)
}

/** Its tasks stay in the project. */
export function deleteDrawer(projectId: number, drawerId: number): Promise<void> {
  return apiDelete<void>(`/projects/${projectId}/drawers/${drawerId}`)
}

export function reorderDrawers(projectId: number, ids: number[]): Promise<void> {
  return apiPost<void>(`/projects/${projectId}/drawers/order`, { ids })
}
