import type { BlackboardInfo, PlacementRect, PreviewElement } from '@app-types/blackboard'

export const CELL_SIZE = 96
export const CELL_GAP = 8
export const CELL_PITCH = CELL_SIZE + CELL_GAP
export const GRID_PADDING = 8

/** Drag type of a board taken from the side list (elements use text/plain). */
export const BOARD_DRAG_TYPE = 'application/x-ourkanban-blackboard'

/** Sizes tried for a newly placed board, biggest first. */
const BOARD_SIZES = [
  [2, 2],
  [2, 1],
  [1, 2],
  [1, 1],
]

export function clamp(value: number, min: number, max: number) {
  return Math.min(Math.max(value, min), max)
}

export const spanPx = (cells: number) => cells * CELL_SIZE + (cells - 1) * CELL_GAP

function isFree(board: BlackboardInfo, elements: PreviewElement[], r: PlacementRect) {
  if (r.row < board.minRow || r.col < board.minCol) return false
  if (r.row + r.height - 1 > board.maxRow || r.col + r.width - 1 > board.maxCol) return false
  return !elements.some(
    (e) =>
      e.row !== null &&
      e.col !== null &&
      r.row < e.row + e.height &&
      e.row < r.row + r.height &&
      r.col < e.col + e.width &&
      e.col < r.col + r.width
  )
}

/** The biggest free spot for a board whose top-left corner is this cell. */
export function boardSpotAt(board: BlackboardInfo, elements: PreviewElement[], row: number, col: number): PlacementRect | null {
  for (const [width, height] of BOARD_SIZES) {
    const rect = { row, col, width, height }
    if (isFree(board, elements, rect)) return rect
  }
  return null
}

/** The first free spot anywhere for something of this size. */
export function firstFreeSpot(board: BlackboardInfo, elements: PreviewElement[], width: number, height: number): PlacementRect | null {
  for (let row = board.minRow; row <= board.maxRow; row++) {
    for (let col = board.minCol; col <= board.maxCol; col++) {
      const rect = { row, col, width, height }
      if (isFree(board, elements, rect)) return rect
    }
  }
  return null
}

/** The first free spot anywhere for a board, preferring big ones. */
export function firstBoardSpot(board: BlackboardInfo, elements: PreviewElement[]): PlacementRect | null {
  for (const [width, height] of BOARD_SIZES) {
    const rect = firstFreeSpot(board, elements, width, height)
    if (rect) return rect
  }
  return null
}

export type FormSpot = 'bottom' | 'bottom-left' | 'bottom-right' | 'top' | 'top-left' | 'top-right'

type Box = Pick<DOMRect, 'left' | 'top' | 'right' | 'bottom'>

/** Room the element form takes at most, in px, and its distance to the edges of the view. */
const FORM_WIDTH = 448
export const FORM_HEIGHT = 300
const FORM_MARGIN = 16
/** Leaves the toolbar free when the form is at the top. */
const FORM_TOP = 48

/** Where in the view the form hides the least of the spot being filled. */
export function formSpotAwayFrom(spot: Box, view: Box): FormSpot {
  const center = (view.left + view.right - FORM_WIDTH) / 2
  const right = view.right - FORM_WIDTH
  const low = view.bottom - FORM_MARGIN - FORM_HEIGHT
  const high = view.top + FORM_TOP
  const places: [FormSpot, number, number][] = [
    ['bottom', center, low],
    ['bottom-left', view.left, low],
    ['bottom-right', right, low],
    ['top', center, high],
    ['top-left', view.left, high],
    ['top-right', right, high],
  ]
  const hidden = ([, x, y]: (typeof places)[number]) =>
    Math.max(0, Math.min(spot.right, x + FORM_WIDTH) - Math.max(spot.left, x)) *
    Math.max(0, Math.min(spot.bottom, y + FORM_HEIGHT) - Math.max(spot.top, y))
  return places.reduce((best, place) => (hidden(place) < hidden(best) ? place : best))[0]
}
