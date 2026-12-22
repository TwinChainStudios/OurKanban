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

/** The first free spot anywhere, preferring big ones. */
export function firstBoardSpot(board: BlackboardInfo, elements: PreviewElement[]): PlacementRect | null {
  for (const [width, height] of BOARD_SIZES) {
    for (let row = board.minRow; row <= board.maxRow; row++) {
      for (let col = board.minCol; col <= board.maxCol; col++) {
        const rect = { row, col, width, height }
        if (isFree(board, elements, rect)) return rect
      }
    }
  }
  return null
}
