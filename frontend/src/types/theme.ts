export interface ProjectTheme {
  id: string
  name: string
  description: string | null
  active: boolean
  uploadedBy: string | null
  size: number
  createdAt: string
  lastActivatedAt: string | null
}

export interface ActiveTheme {
  activeThemeId: string | null
  theme: ProjectTheme | null
}

export interface ThemeFile {
  path: string
  mimeType: string
  /** Base64. */
  data: string
}

/** A theme ready to be shown. See the "Themes" guide in docs/api/reference.md. */
export interface ThemeContent {
  id: string
  name: string
  mode: 'light' | 'dark' | null
  /** Already checked by the server. Its files appear as url("theme-asset:path"). */
  css: string
  background: string | null
  overlay: string | null
  files: ThemeFile[]
}

/** What the scripts of a theme can know about the app. Never names, titles or other content. */
export interface ThemeState {
  mode: 'light' | 'dark'
  view: string
  reducedMotion: boolean
}

export type ThemeEventName =
  | 'task-created'
  | 'task-moved'
  | 'task-deleted'
  | 'event-created'
  | 'event-deleted'
  | 'pointer'
