import { apiGet, apiPost, apiPatch, apiDelete, apiUpload } from '@api/client'
import type {
  AttachmentType,
  BlackboardDto,
  BlackboardElementDto,
  BlackboardInfo,
  BlackboardSummary,
  GridEdge,
  LinkPreviewDto,
} from '@app-types/blackboard'

// Elements are addressed by id alone, whatever board they are on.
const base = (projectId: number) => `/projects/${projectId}/blackboard`
const boardUrl = (projectId: number, boardId: number) => `/projects/${projectId}/blackboards/${boardId}`

export function listBlackboards(projectId: number) {
  return apiGet<BlackboardSummary[]>(`/projects/${projectId}/blackboards`)
}

export function getBlackboard(projectId: number, boardId: number) {
  return apiGet<BlackboardDto>(boardUrl(projectId, boardId))
}

export function createBlackboard(projectId: number, name?: string) {
  return apiPost<BlackboardInfo>(`/projects/${projectId}/blackboards`, { name })
}

export function reorderBlackboards(projectId: number, ids: number[]) {
  return apiPost<void>(`/projects/${projectId}/blackboards/order`, { ids })
}

export function reorderShelf(projectId: number, boardId: number, ids: number[]) {
  return apiPost<void>(`${boardUrl(projectId, boardId)}/shelf/order`, { ids })
}

export function renameBlackboard(projectId: number, boardId: number, name: string) {
  return apiPatch<BlackboardInfo>(boardUrl(projectId, boardId), { name })
}

export function makeMainBlackboard(projectId: number, boardId: number) {
  return apiPost<BlackboardInfo>(`${boardUrl(projectId, boardId)}/main`, {})
}

export function deleteBlackboard(projectId: number, boardId: number) {
  return apiDelete<void>(boardUrl(projectId, boardId))
}

export function addElement(
  projectId: number,
  boardId: number,
  data: {
    row?: number
    col?: number
    width: number
    height: number
    attachmentType: AttachmentType
    textContent?: string
    linkUrl?: string
    linkedBlackboardId?: number
  }
) {
  return apiPost<BlackboardElementDto>(`${boardUrl(projectId, boardId)}/elements`, data)
}

export function updateGeometry(
  projectId: number,
  elementId: number,
  data: { row: number; col: number; width: number; height: number }
) {
  return apiPatch<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/geometry`, data)
}

export function updateContent(projectId: number, elementId: number, data: { textContent: string }) {
  return apiPatch<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/content`, data)
}

export function uploadElementImage(projectId: number, elementId: number, file: File) {
  return apiUpload<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/image`, file)
}

export function uploadElementPdf(projectId: number, elementId: number, file: File) {
  return apiUpload<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/pdf`, file)
}

export function updateElementLink(projectId: number, elementId: number, linkUrl: string) {
  return apiPatch<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/link`, { linkUrl })
}

export function getLinkPreview(projectId: number, url: string) {
  return apiGet<LinkPreviewDto>(`${base(projectId)}/link-preview?url=${encodeURIComponent(url)}`)
}

export function deleteElement(projectId: number, elementId: number) {
  return apiDelete<void>(`${base(projectId)}/elements/${elementId}`)
}

export function addRow(projectId: number, boardId: number, edge: GridEdge) {
  return apiPost<BlackboardDto>(`${boardUrl(projectId, boardId)}/rows/${edge}`, {})
}

export function addColumn(projectId: number, boardId: number, edge: GridEdge) {
  return apiPost<BlackboardDto>(`${boardUrl(projectId, boardId)}/columns/${edge}`, {})
}

export function shrinkToFit(projectId: number, boardId: number) {
  return apiPost<BlackboardDto>(`${boardUrl(projectId, boardId)}/shrink-to-fit`, {})
}

export function unstageElement(projectId: number, elementId: number) {
  return apiPatch<BlackboardElementDto>(`${base(projectId)}/elements/${elementId}/unstage`, {})
}