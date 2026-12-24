import { apiDelete, apiDownload, apiGet, apiPut, apiUpload } from '@api/client'
import type { ActiveTheme, ProjectTheme, ThemeContent } from '@app-types/theme'

const base = (projectId: number) => `/v1/projects/prj_${projectId}`

export const getActiveTheme = (projectId: number) => apiGet<ActiveTheme>(`${base(projectId)}/theme`)

/** For everyone in the project. Null goes back to the normal look. */
export const setActiveTheme = (projectId: number, themeId: string | null) =>
  apiPut<ActiveTheme>(`${base(projectId)}/theme`, { themeId })

export const listThemes = (projectId: number) =>
  apiGet<{ data: ProjectTheme[] }>(`${base(projectId)}/themes?limit=200`).then((page) => page.data)

export const getThemeContent = (projectId: number, themeId: string) =>
  apiGet<ThemeContent>(`${base(projectId)}/themes/${themeId}/content`)

/** Uploads a theme and makes it the active one. */
export const uploadTheme = (projectId: number, file: File) => apiUpload<ProjectTheme>(`${base(projectId)}/themes`, file)

export const deleteTheme = (projectId: number, themeId: string) => apiDelete<void>(`${base(projectId)}/themes/${themeId}`)

export const downloadTheme = (projectId: number, theme: ProjectTheme) =>
  apiDownload(`${base(projectId)}/themes/${theme.id}/download`, `${theme.name}.zip`)
