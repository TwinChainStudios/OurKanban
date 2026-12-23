import { apiDelete, apiGet, apiPost } from '@api/client'
import type { BoardColumn } from '@app-types/board'

export function getColumns(projectId: number): Promise<BoardColumn[]> {
  return apiGet<BoardColumn[]>(`/projects/${projectId}/columns`)
}

export function addColumn(projectId: number, name: string): Promise<BoardColumn> {
  return apiPost<BoardColumn>(`/projects/${projectId}/columns`, { name })
}

export function reorderColumns(projectId: number, ids: number[]): Promise<void> {
  return apiPost<void>(`/projects/${projectId}/columns/order`, { ids })
}

export function deleteColumn(projectId: number, columnIndex: number){
  return apiDelete<void>(`/projects/${projectId}/columns/${columnIndex}`)
}