export type AttachmentType = 'NONE' | 'IMAGE' | 'PDF' | 'LINK' | 'BLACKBOARD_REFERENCE'
export type GridEdge = 'TOP' | 'BOTTOM' | 'LEFT' | 'RIGHT'

export interface BlackboardElementDto {
  id: number
  blackboardId: number
  row: number | null
  col: number | null
  /** Sorts the shelf, then the id. Only meaningful while row and col are null. */
  shelfPosition: number
  width: number
  height: number
  attachmentType: AttachmentType
  textContent: string | null
  imageUrl: string | null
  pdfUrl: string | null
  pdfThumbnailUrl: string | null
  pdfFileName: string | null
  linkUrl: string | null
  /** The board a BLACKBOARD_REFERENCE shows. Only its id: boards may contain each other in cycles. */
  linkedBlackboardId: number | null
  creatorId: number | null
  creatorName: string | null
  creatorProfilePicture: string | null
  createdAt: string | null
  version: number
}

export interface PlacedBlackboardElement extends BlackboardElementDto {
  row: number
  col: number
}

/** A board without its elements. */
export interface BlackboardInfo {
  id: number
  name: string
  main: boolean
  minRow: number
  maxRow: number
  minCol: number
  maxCol: number
  revision: number
}

export interface BlackboardDto extends BlackboardInfo {
  elements: BlackboardElementDto[]
}

/** The part of an element a miniature draws. */
export type PreviewElement = Pick<
  BlackboardElementDto,
  | 'id'
  | 'row'
  | 'col'
  | 'width'
  | 'height'
  | 'attachmentType'
  | 'textContent'
  | 'imageUrl'
  | 'pdfThumbnailUrl'
  | 'linkUrl'
  | 'linkedBlackboardId'
  | 'version'
>

export interface BlackboardSummary {
  info: BlackboardInfo
  elements: PreviewElement[]
}

/** Saved change, pushed to everyone in the project. */
export type BlackboardUpdate =
  | { type: 'ELEMENT_SAVED'; seq: number; blackboardId: number; element: BlackboardElementDto }
  | { type: 'ELEMENT_DELETED'; seq: number; blackboardId: number; elementId: number }
  | { type: 'BOARDS_CHANGED'; seq: number; boards: BlackboardInfo[] }

export type LiveKind = 'PRESENCE' | 'CURSOR' | 'GEOMETRY' | 'TEXT' | 'END' | 'LEAVE'

/** Unsaved activity (who is here, cursors, drags, typing). Never stored. */
export interface BlackboardLiveMessage {
  kind: LiveKind
  projectId: number
  clientId: string
  blackboardId?: number
  elementId?: number
  row?: number
  col?: number
  width?: number
  height?: number
  x?: number
  y?: number
  text?: string
  /** Set by the server. */
  userId?: number
  username?: string
}

export interface LinkPreviewDto {
  title: string | null
  description: string | null
  imageUrl: string | null
  siteName: string | null
  url: string
}

export interface PlacementRect {
  row: number
  col: number
  width: number
  height: number
}